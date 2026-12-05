# SPDX-License-Identifier: AGPL-3.0-or-later
"""Offline, pinned, top-level TUF verification and signed development provenance.

This is NOT a TUF updater, platform signature verifier or admission engine.
"""
from __future__ import annotations

import base64
import binascii
import hashlib
import json
import os
import re
import stat
from datetime import datetime, timezone, timedelta
from pathlib import Path
from typing import Annotated

from cryptography.exceptions import InvalidSignature
from cryptography.hazmat.primitives.asymmetric.ed25519 import Ed25519PublicKey
from pydantic import BaseModel, ConfigDict, Field, StringConstraints, model_validator
from tuf.api.metadata import Metadata, Root, Targets, Snapshot, Timestamp
from tuf.api.exceptions import RepositoryError
from securesystemslib.exceptions import Error as SecurityError

from .catalog import Slug
from .manifest import Digest, PackageManifest
from .quarantine import validate_bytes, KINDS, IntegrityMismatch

MAX_BUNDLE = 512 * 1024
MAX_METADATA = 96 * 1024
MAX_POLICY = 64 * 1024
MAX_PROVENANCE = 64 * 1024
HexSignature = Annotated[str, StringConstraints(pattern=r"^[0-9a-f]{128}$")]
Counter = Annotated[int, Field(ge=1, le=2**31-1)]


class TrustFailure(ValueError):
    pass


def strict_json(data: bytes, limit: int):
    if not data or len(data) > limit:
        raise TrustFailure("invalid input size")
    def unique(pairs):
        result = {}
        for k, v in pairs:
            if k in result:
                raise TrustFailure("duplicate JSON key")
            result[k] = v
        return result
    def invalid(_):
        raise TrustFailure("invalid JSON constant")
    try:
        return json.loads(data.decode("utf-8"), object_pairs_hook=unique, parse_constant=invalid)
    except (ValueError, RecursionError, UnicodeError):
        raise TrustFailure("invalid JSON") from None


class Floors(BaseModel):
    model_config = ConfigDict(extra="forbid", frozen=True, strict=True)
    root: Counter
    timestamp: Counter
    snapshot: Counter
    targets: Counter


class Builder(BaseModel):
    model_config = ConfigDict(extra="forbid", frozen=True, strict=True)
    key_id: Slug
    public_key: Digest
    products: Annotated[tuple[Slug, ...], Field(min_length=1, max_length=100)]


class Policy(BaseModel):
    model_config = ConfigDict(extra="forbid", frozen=True, strict=True)
    root_sha256: Digest
    floors: Floors
    builders: Annotated[tuple[Builder, ...], Field(min_length=1, max_length=100)]

    @model_validator(mode="after")
    def unique_builders(self):
        if len({b.key_id for b in self.builders}) != len(self.builders):
            raise ValueError("duplicate builder identity")
        if len({b.public_key for b in self.builders}) != len(self.builders):
            raise ValueError("duplicate builder key")
        return self

    @classmethod
    def from_file(cls, path: Path):
        fd = os.open(path, os.O_RDONLY | os.O_NOFOLLOW | os.O_NONBLOCK)
        with os.fdopen(fd, "rb") as f:
            info = os.fstat(f.fileno())
            if not stat.S_ISREG(info.st_mode) or info.st_uid != os.getuid() or info.st_mode & 0o022:
                raise TrustFailure("trust policy must be owner-controlled regular file")
            data = f.read(MAX_POLICY + 1)
        strict_json(data, MAX_POLICY)
        try:
            return cls.model_validate_json(data, strict=True)
        except ValueError:
            raise TrustFailure("invalid policy") from None


class Bundle(BaseModel):
    model_config = ConfigDict(extra="forbid", frozen=True, strict=True)
    root: str
    timestamp: str
    snapshot: str
    targets: str

    @classmethod
    def parse(cls, data: bytes):
        try:
            return cls.model_validate(strict_json(data, MAX_BUNDLE), strict=True)
        except ValueError:
            raise TrustFailure("invalid metadata bundle") from None

    def raw(self, role: str) -> bytes:
        encoded = getattr(self, role)
        if len(encoded) > ((MAX_METADATA + 2) // 3) * 4:
            raise TrustFailure("metadata too large")
        try:
            raw = base64.b64decode(encoded, validate=True)
        except (ValueError, binascii.Error):
            raise TrustFailure("invalid metadata encoding") from None
        if base64.b64encode(raw).decode("ascii") != encoded:
            raise TrustFailure("noncanonical metadata encoding")
        strict_json(raw, MAX_METADATA)
        return raw


def statement_bytes(manifest: PackageManifest, key_id: str) -> bytes:
    # Domain-separated, exact contract; provenance digest is omitted to avoid a
    # circular dependency on the signed provenance envelope itself.
    data = {"type":"goreecloud-development-provenance-v1", "builder":key_id,
            "source_repository":"https://github.com/GoreeCloud/"+manifest.product_id,
            "source_commit":manifest.source_commit, "product_id":manifest.product_id,
            "version":manifest.version, "channel":manifest.channel, "platform":manifest.platform,
            "architecture":manifest.architecture,"package_format":manifest.package_format,
            "artifact_sha256":manifest.artifact_sha256,"artifact_size":manifest.artifact_size,
            "sbom_sha256":manifest.evidence.sbom_sha256}
    return json.dumps(data,sort_keys=True,separators=(",",":"),ensure_ascii=True).encode("ascii")


def verify_provenance(manifest: PackageManifest, data: bytes, policy: Policy) -> str:
    envelope = strict_json(data, MAX_PROVENANCE)
    if not isinstance(envelope, dict) or set(envelope) != {"builder","statement","signature"}:
        raise TrustFailure("invalid provenance envelope")
    key_id = envelope["builder"]
    if not isinstance(key_id,str):
        raise TrustFailure("invalid builder identity")
    builder = next((b for b in policy.builders if b.key_id == key_id and manifest.product_id in b.products),None)
    if builder is None:
        raise TrustFailure("builder not trusted for product")
    signature = envelope["signature"]
    if not isinstance(signature,str) or len(signature)!=128 or any(c not in "0123456789abcdef" for c in signature):
        raise TrustFailure("invalid signature encoding")
    expected = statement_bytes(manifest,key_id)
    try:
        supplied = json.dumps(envelope["statement"],sort_keys=True,separators=(",",":"),ensure_ascii=True).encode("ascii")
        if supplied != expected:
            raise TrustFailure("provenance statement mismatch")
        Ed25519PublicKey.from_public_bytes(bytes.fromhex(builder.public_key)).verify(bytes.fromhex(signature),expected)
    except (InvalidSignature, TypeError, ValueError, RecursionError):
        raise TrustFailure("provenance signature or binding invalid") from None
    return builder.key_id


def target_prefix(manifest: PackageManifest) -> str:
    return f"manifests/{manifest.product_id}/{manifest.digest()}"


def verify_bundle(manifest: PackageManifest, blobs: dict[str,bytes], bundle: Bundle, policy: Policy,
                  *, now: datetime | None = None) -> dict:
    now = now or datetime.now(timezone.utc)
    if now.tzinfo is None:
        raise TrustFailure("timezone-aware clock required")
    if set(blobs) != set(KINDS):
        raise TrustFailure("incomplete quarantine")
    try:
        for kind in KINDS:
            validate_bytes(manifest,kind,blobs[kind])
        raw = {role:bundle.raw(role) for role in ("root","timestamp","snapshot","targets")}
        if hashlib.sha256(raw["root"]).hexdigest() != policy.root_sha256:
            raise TrustFailure("root pin mismatch")
        for role, value in raw.items():
            parsed = strict_json(value, MAX_METADATA)
            if not isinstance(parsed,dict) or not isinstance(parsed.get("signed"),dict):
                raise TrustFailure("invalid metadata shape")
            version = parsed["signed"].get("version")
            if type(version) is not int or not 1 <= version <= 2**31-1:
                raise TrustFailure("invalid metadata version")
        metadata = {role:Metadata.from_bytes(value) for role,value in raw.items()}
        types = {"root":Root,"timestamp":Timestamp,"snapshot":Snapshot,"targets":Targets}
        for role, kind in types.items():
            signed = metadata[role].signed
            if not isinstance(signed,kind):
                raise TrustFailure("unexpected metadata role")
            if type(signed.version) is not int or signed.version < getattr(policy.floors,role):
                raise TrustFailure("metadata below configured version floor")
            if signed.is_expired(now):
                raise TrustFailure("expired metadata")
        root = metadata["root"]
        if root.signed.version != policy.floors.root:
            raise TrustFailure("root version must match pin policy")
        # This deliberately restricted offline profile uses independent top-level
        # roles and no delegated targets or root rotation.
        roles = root.signed.roles
        if set(roles) != set(types):
            raise TrustFailure("unexpected root roles")
        seen = set()
        seen_material = set()
        for name in types:
            role = roles[name]
            keys = set(role.keyids)
            if not keys or len(keys)!=len(role.keyids) or not 1<=role.threshold<=len(keys) or seen.intersection(keys):
                raise TrustFailure("role separation or threshold invalid")
            for keyid in keys:
                key = root.signed.keys[keyid]
                if key.keytype != "ed25519" or key.scheme != "ed25519":
                    raise TrustFailure("unsupported key scheme")
                material = key.keyval["public"]
                if not isinstance(material,str) or re.fullmatch(r"[0-9a-f]{64}",material) is None or material in seen_material:
                    raise TrustFailure("reused role key material")
                seen_material.add(material)
            seen.update(keys)
            root.verify_delegate(name,metadata[name])
        if metadata["timestamp"].signed.expires > now + timedelta(hours=48):
            raise TrustFailure("timestamp validity exceeds development policy")
        snapshot_ref=metadata["timestamp"].signed.snapshot_meta
        target_refs=metadata["snapshot"].signed.meta
        if set(target_refs)!={"targets.json"} or metadata["targets"].signed.delegations is not None:
            raise TrustFailure("delegations unsupported")
        for ref,role in [(snapshot_ref,"snapshot"),(target_refs["targets.json"],"targets")]:
            if type(ref.version) is not int or ref.version!=metadata[role].signed.version or type(ref.length) is not int or ref.length < 1 or not ref.hashes or set(ref.hashes)!={"sha256"}:
                raise TrustFailure("metadata length/hash/version binding missing")
            ref.verify_length_and_hashes(raw[role])
        prefix=target_prefix(manifest)
        expected={prefix+"/manifest.json":manifest.canonical_bytes(),
                  prefix+"/artifact":blobs["artifact"],prefix+"/sbom":blobs["sbom"],prefix+"/provenance":blobs["provenance"]}
        targets=metadata["targets"].signed.targets
        if set(targets)!=set(expected):
            raise TrustFailure("target set mismatch")
        for path,data in expected.items():
            target=targets[path]
            if type(target.length) is not int or target.length < 1 or set(target.hashes)!={"sha256"}:
                raise TrustFailure("target hash policy mismatch")
            target.verify_length_and_hashes(data)
        if seen_material.intersection(b.public_key for b in policy.builders):
            raise TrustFailure("builder and metadata signing key reuse")
        builder=verify_provenance(manifest,blobs["provenance"],policy)
    except (RepositoryError, SecurityError, IntegrityMismatch, KeyError, TypeError, ValueError, RecursionError, OverflowError, AttributeError, IndexError):
        raise TrustFailure("trust verification failed") from None
    return {"manifest_sha256":manifest.digest(),"builder":builder,
            "metadata_versions":{role:metadata[role].signed.version for role in types},
            "expires":min(m.signed.expires for m in metadata.values()).isoformat(),
            "status":"development-evidence-verified","distribution":"not-admitted","installation_enabled":False,
            "unverified":["platform-signature","sbom-content","ci-attestation","malware-scan","license-rights","production-identity","release-admission"]}
