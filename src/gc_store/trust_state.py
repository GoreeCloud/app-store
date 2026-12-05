# SPDX-License-Identifier: AGPL-3.0-or-later
"""Explicit local trust lifecycle; no network fetching or release promotion."""
from __future__ import annotations

import base64
import hashlib
import json
import re
from datetime import datetime, timezone

import psycopg
from psycopg.types.json import Jsonb
from tuf.api.metadata import Metadata, Root
from tuf.api.exceptions import RepositoryError
from securesystemslib.exceptions import Error as SecurityError

from .storage import StorageUnavailable
from .trust import Policy, Bundle, TrustFailure, strict_json, MAX_METADATA
from .manifest import PackageManifest

ROLES = ("root", "timestamp", "snapshot", "targets")
TRACKED = ROLES[1:]
REASONS = ("security-hold", "key-compromise", "rights-unresolved")
KINDS = ("manifest", "builder-key", "assessment-key")


def sha(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def parse_root(raw: bytes, policy: Policy):
    try:
        obj = strict_json(raw, MAX_METADATA)
        version = obj["signed"]["version"]
        if type(version) is not int or not 1 <= version <= 2**31-1:
            raise TrustFailure("invalid root version")
        root = Metadata.from_bytes(raw)
        if not isinstance(root.signed, Root) or set(root.signed.roles) != set(ROLES):
            raise TrustFailure("invalid root roles")
        seen = set()
        materials = set()
        for role in root.signed.roles.values():
            keys = set(role.keyids)
            if not keys or len(keys) != len(role.keyids) or seen.intersection(keys) or type(role.threshold) is not int or not 1 <= role.threshold <= len(keys):
                raise TrustFailure("invalid role threshold or separation")
            for keyid in keys:
                key = root.signed.keys[keyid]
                material = key.keyval["public"]
                if key.keytype != "ed25519" or key.scheme != "ed25519" or not isinstance(material,str) or not re.fullmatch(r"[0-9a-f]{64}",material) or material in materials:
                    raise TrustFailure("invalid key material")
                materials.add(material)
            seen.update(keys)
        if materials.intersection(b.public_key for b in policy.builders):
            raise TrustFailure("builder and metadata key reuse")
        root.verify_delegate("root", root)
        return root
    except (RepositoryError, SecurityError, KeyError, TypeError, ValueError, RecursionError, OverflowError, AttributeError, IndexError):
        raise TrustFailure("invalid root metadata") from None


def validate_rotation(old: bytes, new: bytes, policy: Policy, now: datetime):
    previous = parse_root(old, policy)
    candidate = parse_root(new, policy)
    if candidate.signed.version != previous.signed.version + 1 or candidate.signed.is_expired(now):
        raise TrustFailure("root must advance exactly one version and be unexpired")
    try:
        previous.verify_delegate("root", candidate)
    except (RepositoryError, SecurityError, ValueError, KeyError, TypeError):
        raise TrustFailure("old root threshold not satisfied") from None
    return candidate


def check_watermark(previous: tuple[int,str] | None, version: int, digest: str):
    if previous is not None and (version < previous[0] or (version == previous[0] and digest != previous[1])):
        raise TrustFailure("metadata rollback or same-version equivocation")


def check_clock(floor: datetime, now: datetime):
    if now < floor:
        raise TrustFailure("clock moved backwards")


def policy_digest(policy: Policy) -> str:
    return sha(json.dumps(policy.model_dump(mode="json"),sort_keys=True,separators=(",",":")).encode("ascii"))


def builder_fingerprint(policy: Policy, key_id: str) -> str:
    builder = next((b for b in policy.builders if b.key_id == key_id),None)
    if builder is None:
        raise TrustFailure("builder unavailable")
    return sha(bytes.fromhex(builder.public_key))


def release_policy(report: dict | None, *, revoked: bool=False) -> dict:
    # No user-supplied boolean can satisfy the production gates. This is a
    # denial-only policy, not an authorization token.
    return {"status":"blocked", "distribution":"not-admitted","installation_enabled":False,
            "blockers": (["revoked"] if revoked else []) +
                ([] if report else ["current-development-evidence"]) +
                ["platform-signature","sbom-content","ci-attestation","malware-scan",
                 "license-rights","production-identity","release-admission"]}


class TrustState:
    def __init__(self, store):
        self.store = store

    def _head(self, conn, policy):
        row=conn.execute(
            "SELECT h.bootstrap_digest,h.root_version,h.clock_floor,r.digest,r.payload "
            "FROM gc_trust_head h JOIN gc_trust_root r ON r.version=h.root_version "
            "WHERE h.singleton=TRUE FOR UPDATE OF h").fetchone()
        if row is None or row["bootstrap_digest"] != policy.root_sha256:
            raise TrustFailure("trust state not bootstrapped for policy")
        if sha(row["payload"]) != row["digest"]:
            raise TrustFailure("stored root corrupted")
        return row

    def ready(self, policy):
        try:
            with self.store._connect() as conn:
                row=self._head(conn,policy)
                history=conn.execute("SELECT version,digest,payload FROM gc_trust_root ORDER BY version LIMIT 129").fetchall()
                if not history or len(history)>128 or history[0]["digest"]!=policy.root_sha256 or history[0]["version"]!=policy.floors.root or history[-1]["version"]!=row["root_version"]:
                    raise TrustFailure("root history invalid")
                previous=None
                for entry in history:
                    if sha(entry["payload"])!=entry["digest"]:
                        raise TrustFailure("root history corrupted")
                    root=parse_root(entry["payload"],policy)
                    if root.signed.version!=entry["version"]:
                        raise TrustFailure("root version mismatch")
                    if previous:
                        if root.signed.version!=previous.signed.version+1:
                            raise TrustFailure("root history gap")
                        previous.verify_delegate("root",root)
                    previous=root
                if previous.signed.is_expired(datetime.now(timezone.utc)):
                    raise TrustFailure("active root expired")
                conn.execute("SELECT product_id,role,version,digest,payload FROM gc_trust_watermark LIMIT 0")
                conn.execute("SELECT kind,digest,reason FROM gc_trust_revocation LIMIT 0")
                conn.execute("SELECT submission_id,manifest_digest,builder_fingerprint,policy_digest,root_version,metadata,expires,verified_at FROM gc_trust_receipt LIMIT 0")
                conn.execute("SELECT submission_id,subject FROM gc_trust_verifier LIMIT 0")
        except (RepositoryError, SecurityError):
            raise TrustFailure("root history signature invalid") from None
        except psycopg.Error:
            raise StorageUnavailable("trust state unavailable") from None

    def bootstrap(self, policy: Policy, raw: bytes):
        now=datetime.now(timezone.utc)
        root=parse_root(raw,policy)
        if sha(raw)!=policy.root_sha256 or root.signed.version!=policy.floors.root or root.signed.is_expired(now):
            raise TrustFailure("bootstrap root pin, version or expiry invalid")
        try:
            with self.store._connect() as conn:
                # Serialize even when no singleton row exists.
                conn.execute("LOCK TABLE gc_trust_head IN SHARE ROW EXCLUSIVE MODE")
                existing=conn.execute("SELECT bootstrap_digest FROM gc_trust_head WHERE singleton=TRUE").fetchone()
                if existing:
                    self._head(conn,policy)
                    return False
                conn.execute("INSERT INTO gc_trust_root(version,digest,payload) VALUES (%s,%s,%s)",(root.signed.version,sha(raw),raw))
                conn.execute("INSERT INTO gc_trust_head(singleton,bootstrap_digest,root_version,clock_floor) VALUES (TRUE,%s,%s,%s)",(sha(raw),root.signed.version,now))
                return True
        except psycopg.Error:
            raise StorageUnavailable("trust bootstrap unavailable") from None

    def rotate(self, policy, raw: bytes):
        try:
            with self.store._connect() as conn:
                row=self._head(conn,policy)
                now=datetime.now(timezone.utc)
                check_clock(row["clock_floor"],now)
                if row["payload"]==raw:
                    return False
                if row["root_version"]-policy.floors.root>=127:
                    raise TrustFailure("root history limit reached")
                candidate=validate_rotation(row["payload"],raw,policy,now)
                conn.execute("INSERT INTO gc_trust_root(version,digest,payload) VALUES (%s,%s,%s)",(candidate.signed.version,sha(raw),raw))
                conn.execute("UPDATE gc_trust_head SET root_version=%s,clock_floor=%s WHERE singleton=TRUE",(candidate.signed.version,now))
                return True
        except psycopg.Error:
            raise StorageUnavailable("trust rotation unavailable") from None

    def revoke(self, policy, kind: str, digest: str, reason: str):
        if kind not in KINDS or not re.fullmatch(r"[0-9a-f]{64}",digest) or reason not in REASONS:
            raise TrustFailure("invalid revocation")
        try:
            with self.store._connect() as conn:
                row=self._head(conn,policy)
                now=datetime.now(timezone.utc)
                check_clock(row["clock_floor"],now)
                previous=conn.execute("SELECT reason FROM gc_trust_revocation WHERE kind=%s AND digest=%s",(kind,digest)).fetchone()
                if previous:
                    if previous["reason"]!=reason:
                        raise TrustFailure("revocation already exists")
                    return False
                conn.execute("INSERT INTO gc_trust_revocation(kind,digest,reason) VALUES (%s,%s,%s)",(kind,digest,reason))
                conn.execute("UPDATE gc_trust_head SET clock_floor=%s WHERE singleton=TRUE",(now,))
                return True
        except psycopg.Error:
            raise StorageUnavailable("revocation unavailable") from None

    def verify(self, conn, submission_id, manifest: PackageManifest, blobs, bundle, policy):
        from .trust import verify_bundle
        row=self._head(conn,policy)
        now=datetime.now(timezone.utc)
        check_clock(row["clock_floor"],now)
        if bundle.raw("root")!=row["payload"]:
            raise TrustFailure("bundle does not use active root")
        active=policy.model_copy(update={"root_sha256":row["digest"],"floors":policy.floors.model_copy(update={"root":row["root_version"]})})
        report=verify_bundle(manifest,blobs,bundle,active,now=now)
        fp=builder_fingerprint(policy,report["builder"])
        revoked=conn.execute("SELECT 1 FROM gc_trust_revocation WHERE (kind='manifest' AND digest=%s) OR (kind='builder-key' AND digest=%s)",(manifest.digest(),fp)).fetchone()
        if revoked:
            raise TrustFailure("evidence revoked")
        # Per-product version stream; bundles are exact single-submission target sets.
        # Root changes never erase these high-water marks.
        accepted={}
        for role in TRACKED:
            version=report["metadata_versions"][role]
            payload=bundle.raw(role)
            digest=sha(payload)
            accepted[role]={"version":version,"digest":digest}
            previous=conn.execute("SELECT version,digest,payload FROM gc_trust_watermark WHERE product_id=%s AND role=%s",(manifest.product_id,role)).fetchone()
            if previous and sha(previous["payload"])!=previous["digest"]:
                raise TrustFailure("stored metadata corrupted")
            check_watermark((previous["version"],previous["digest"]) if previous else None,version,digest)
            conn.execute("INSERT INTO gc_trust_watermark(product_id,role,version,digest,payload) VALUES (%s,%s,%s,%s,%s) ON CONFLICT (product_id,role) DO UPDATE SET version=EXCLUDED.version,digest=EXCLUDED.digest,payload=EXCLUDED.payload",(manifest.product_id,role,version,digest,payload))
        conn.execute(
            "INSERT INTO gc_trust_receipt(submission_id,manifest_digest,builder_fingerprint,policy_digest,root_version,metadata,expires,verified_at) "
            "VALUES (%s,%s,%s,%s,%s,%s,%s,%s) ON CONFLICT (submission_id) DO UPDATE SET "
            "manifest_digest=EXCLUDED.manifest_digest,builder_fingerprint=EXCLUDED.builder_fingerprint,"
            "policy_digest=EXCLUDED.policy_digest,root_version=EXCLUDED.root_version,metadata=EXCLUDED.metadata,"
            "expires=EXCLUDED.expires,verified_at=EXCLUDED.verified_at",
            (submission_id,manifest.digest(),fp,policy_digest(policy),row["root_version"],Jsonb(accepted),
             datetime.fromisoformat(report["expires"]),now))
        conn.execute("UPDATE gc_trust_head SET clock_floor=%s WHERE singleton=TRUE",(now,))
        return report

    def status(self, conn, submission_id, manifest: PackageManifest, blobs, policy, *, reviewed: bool):
        head=self._head(conn,policy)
        now=datetime.now(timezone.utc)
        check_clock(head["clock_floor"],now)
        receipt=conn.execute("SELECT * FROM gc_trust_receipt WHERE submission_id=%s",(submission_id,)).fetchone()
        revoked=conn.execute("SELECT 1 FROM gc_trust_revocation WHERE kind='manifest' AND digest=%s",(manifest.digest(),)).fetchone() is not None
        if receipt:
            revoked=revoked or conn.execute("SELECT 1 FROM gc_trust_revocation WHERE kind='builder-key' AND digest=%s",(receipt["builder_fingerprint"],)).fetchone() is not None
        independent=conn.execute("SELECT 1 FROM gc_trust_verifier WHERE submission_id=%s LIMIT 1",(submission_id,)).fetchone() is not None
        current=bool(reviewed and receipt and independent and not revoked and receipt["manifest_digest"]==manifest.digest()
                     and receipt["policy_digest"]==policy_digest(policy) and receipt["root_version"]==head["root_version"]
                     and receipt["expires"]>now and receipt["verified_at"]<=now)
        if current:
            marks=conn.execute("SELECT role,version,digest,payload FROM gc_trust_watermark WHERE product_id=%s",(manifest.product_id,)).fetchall()
            current={m["role"]:{"version":m["version"],"digest":m["digest"]} for m in marks}==receipt["metadata"]
            if current:
                from .trust import verify_bundle
                if any(sha(m["payload"])!=m["digest"] for m in marks):
                    raise TrustFailure("stored metadata corrupted")
                active=policy.model_copy(update={"root_sha256":head["digest"],"floors":policy.floors.model_copy(update={"root":head["root_version"]})})
                raw={"root":head["payload"],**{m["role"]:m["payload"] for m in marks}}
                bundle=Bundle.model_validate({role:base64.b64encode(payload).decode("ascii") for role,payload in raw.items()})
                verified=verify_bundle(manifest,blobs,bundle,active,now=now)
                current=(builder_fingerprint(policy,verified["builder"])==receipt["builder_fingerprint"])
        conn.execute("UPDATE gc_trust_head SET clock_floor=%s WHERE singleton=TRUE",(now,))
        return {"submission_id":str(submission_id),"evidence_state":"revoked" if revoked else
                "current" if current else "stale" if receipt else "unverified",
                **release_policy({"current":True} if current else None,revoked=revoked)}
