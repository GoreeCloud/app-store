# SPDX-License-Identifier: AGPL-3.0-or-later
"""Bounded local-development quarantine. Digest matching is NOT signature trust."""
from __future__ import annotations

import hashlib
from typing import Literal

from pydantic import BaseModel, ConfigDict, Field

from .manifest import PackageManifest

BlobKind = Literal["artifact", "sbom", "provenance"]
Decision = Literal["reviewed", "rejected"]
KINDS = ("artifact", "sbom", "provenance")
MAX_ARTIFACT = 8 * 1024 * 1024
MAX_EVIDENCE = 1024 * 1024


class IntegrityMismatch(RuntimeError):
    pass


class ReviewDenied(RuntimeError):
    pass


class QuarantineConflict(RuntimeError):
    pass


class QuarantineNotFound(RuntimeError):
    pass


class ReviewRequest(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True)
    decision: Decision
    reason: Literal["digest-evidence-reviewed", "security-hold", "invalid-evidence", "rights-unresolved"]

    def valid(self) -> bool:
        return (self.decision == "reviewed") == (self.reason == "digest-evidence-reviewed")


def blob_limit(kind: BlobKind) -> int:
    return MAX_ARTIFACT if kind == "artifact" else MAX_EVIDENCE


def expected_digest(manifest: PackageManifest, kind: BlobKind) -> str:
    if kind == "artifact":
        return manifest.artifact_sha256
    if kind == "sbom":
        return manifest.evidence.sbom_sha256
    return manifest.evidence.provenance_sha256


def validate_bytes(manifest: PackageManifest, kind: BlobKind, data: bytes) -> str:
    if not data or len(data) > blob_limit(kind):
        raise IntegrityMismatch("invalid blob length")
    if kind == "artifact" and len(data) != manifest.artifact_size:
        raise IntegrityMismatch("artifact length mismatch")
    digest = hashlib.sha256(data).hexdigest()
    if digest != expected_digest(manifest, kind):
        raise IntegrityMismatch("digest mismatch")
    return digest
