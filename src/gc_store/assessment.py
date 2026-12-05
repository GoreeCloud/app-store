# SPDX-License-Identifier: AGPL-3.0-or-later
"""Independent signed development assessments. Claims are not production clearance."""
from __future__ import annotations

import hashlib
import json
import os
import stat
from pathlib import Path
from datetime import datetime, timezone, timedelta
from typing import Annotated, Literal

from cryptography.exceptions import InvalidSignature
from cryptography.hazmat.primitives.asymmetric.ed25519 import Ed25519PublicKey
from pydantic import BaseModel, ConfigDict, Field, model_validator

from .catalog import Slug
from .manifest import Digest, Commit, PackageManifest
from .trust import HexSignature, TrustFailure, strict_json

Kind = Literal["ci-attestation", "sbom-content", "malware-scan", "license-rights", "platform-signature"]
KINDS = ("ci-attestation", "sbom-content", "malware-scan", "license-rights", "platform-signature")
MAX_ASSESSMENT = 16384


class Issuer(BaseModel):
    model_config = ConfigDict(extra="forbid", frozen=True, strict=True)
    key_id: Slug
    public_key: Digest
    products: Annotated[tuple[Slug, ...], Field(min_length=1,max_length=100)]
    kind: Kind


class AssessmentPolicy(BaseModel):
    model_config = ConfigDict(extra="forbid", frozen=True, strict=True)
    issuers: Annotated[tuple[Issuer, ...], Field(min_length=1,max_length=100)]

    @classmethod
    def from_file(cls,path:Path):
        fd=os.open(path,os.O_RDONLY|os.O_NOFOLLOW|os.O_NONBLOCK)
        with os.fdopen(fd,"rb") as f:
            info=os.fstat(f.fileno())
            if not stat.S_ISREG(info.st_mode) or info.st_uid!=os.getuid() or info.st_mode&0o077:
                raise TrustFailure("owner-only assessment policy required")
            raw=f.read(65537)
        strict_json(raw,65536)
        try:
            return cls.model_validate_json(raw,strict=True)
        except ValueError:
            raise TrustFailure("invalid assessment policy") from None

    @model_validator(mode="after")
    def separate_keys(self):
        if len({i.key_id for i in self.issuers})!=len(self.issuers) or len({i.public_key for i in self.issuers})!=len(self.issuers):
            raise ValueError("duplicate assessment authority")
        return self


class Statement(BaseModel):
    model_config = ConfigDict(extra="forbid", frozen=True, strict=True)
    type: Literal["goreecloud-development-assessment-v1"]
    issuer: Slug
    kind: Kind
    product_id: Slug
    manifest_sha256: Digest
    artifact_sha256: Digest
    source_commit: Commit
    report_sha256: Digest
    issued_at: Annotated[int, Field(ge=1,le=4102444800)]
    expires_at: Annotated[int, Field(ge=1,le=4102444800)]
    verdict: Literal["pass","fail"]

    def canonical(self):
        return json.dumps(self.model_dump(mode="json"),sort_keys=True,separators=(",",":"),ensure_ascii=True).encode("ascii")


class Assessment(BaseModel):
    model_config = ConfigDict(extra="forbid", frozen=True, strict=True)
    statement: Statement
    signature: HexSignature

    @classmethod
    def parse(cls, raw: bytes):
        try:
            return cls.model_validate(strict_json(raw,MAX_ASSESSMENT),strict=True)
        except ValueError:
            raise TrustFailure("invalid assessment") from None

    def digest(self):
        return hashlib.sha256(json.dumps(self.model_dump(mode="json"),sort_keys=True,separators=(",",":")).encode("ascii")).hexdigest()


def verify_assessment(value: Assessment, manifest: PackageManifest, policy: AssessmentPolicy,
                      excluded_keys: set[str], *, now: datetime | None=None):
    now=now or datetime.now(timezone.utc)
    s=value.statement
    issuer=next((i for i in policy.issuers if i.key_id==s.issuer and i.kind==s.kind and manifest.product_id in i.products),None)
    if issuer is None or issuer.public_key in excluded_keys:
        raise TrustFailure("independent assessment authority required")
    if (s.product_id,s.manifest_sha256,s.artifact_sha256,s.source_commit)!=(manifest.product_id,manifest.digest(),manifest.artifact_sha256,manifest.source_commit):
        raise TrustFailure("assessment target mismatch")
    instant=int(now.timestamp())
    if not s.issued_at<=instant<s.expires_at or not 0<s.expires_at-s.issued_at<=int(timedelta(days=7).total_seconds()):
        raise TrustFailure("assessment outside validity window")
    try:
        Ed25519PublicKey.from_public_bytes(bytes.fromhex(issuer.public_key)).verify(bytes.fromhex(value.signature),s.canonical())
    except (InvalidSignature, ValueError):
        raise TrustFailure("assessment signature invalid") from None
    return hashlib.sha256(bytes.fromhex(issuer.public_key)).hexdigest()


def check_revision(previous, value: Assessment):
    if previous is None:
        return True
    if previous.digest()==value.digest():
        return False
    if value.statement.issued_at<=previous.statement.issued_at:
        raise TrustFailure("assessment rollback or equivocation")
    # A verified failure cannot be silently cleared in this development profile.
    if previous.statement.verdict=="fail" and value.statement.verdict=="pass":
        raise TrustFailure("failed assessment requires a new submission")
    return True
