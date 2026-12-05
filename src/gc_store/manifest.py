# SPDX-License-Identifier: AGPL-3.0-or-later
"""Versioned, metadata-only submission contract; never an admission decision."""
from __future__ import annotations

import hashlib
import json
from typing import Annotated, Literal

from pydantic import BaseModel, ConfigDict, Field, StringConstraints, model_validator

from .catalog import Slug

Digest = Annotated[str, StringConstraints(pattern=r"^[0-9a-f]{64}$")]
Commit = Annotated[str, StringConstraints(pattern=r"^[0-9a-f]{40}$")]
Version = Annotated[str, StringConstraints(
    pattern=r"^(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)(?:-[a-z0-9]+(?:[.-][a-z0-9]+)*)?$", max_length=64)]
ManifestPlatform = Literal["android", "linux"]
Architecture = Literal["arm64", "x86_64", "universal"]
Format = Literal["apk", "flatpak", "deb", "rpm", "appimage"]
Channel = Literal["development", "alpha", "beta", "rc"]
MAX_MANIFEST_BYTES = 16384


class Evidence(BaseModel):
    model_config = ConfigDict(extra="forbid", frozen=True, strict=True)
    sbom_sha256: Digest
    provenance_sha256: Digest


class PackageManifest(BaseModel):
    model_config = ConfigDict(extra="forbid", frozen=True, strict=True)
    schema_version: Literal[1]
    product_id: Slug
    version: Version
    channel: Channel
    platform: ManifestPlatform
    architecture: Architecture
    package_format: Format
    source_commit: Commit
    artifact_sha256: Digest
    artifact_size: Annotated[int, Field(ge=1, le=20 * 1024**3)]
    evidence: Evidence

    @model_validator(mode="after")
    def package_matches_platform(self) -> PackageManifest:
        if (self.platform == "android") != (self.package_format == "apk"):
            raise ValueError("package format incompatible with platform")
        if self.platform == "linux" and self.architecture == "universal":
            raise ValueError("Linux architecture must be explicit")
        suffix = self.version.partition("-")[2]
        prefixes = {"development": "dev", "alpha": "alpha", "beta": "beta", "rc": "rc"}
        prefix = prefixes[self.channel]
        if suffix != prefix and not suffix.startswith(prefix + "."):
            raise ValueError("version suffix must match prerelease channel")
        return self

    def canonical_bytes(self) -> bytes:
        return json.dumps(self.model_dump(mode="json"), sort_keys=True,
                          separators=(",", ":"), ensure_ascii=True).encode("ascii")

    def digest(self) -> str:
        return hashlib.sha256(self.canonical_bytes()).hexdigest()

    @classmethod
    def from_bytes(cls, data: bytes) -> PackageManifest:
        if len(data) > MAX_MANIFEST_BYTES:
            raise ValueError("manifest too large")
        def unique(pairs):
            result = {}
            for key, value in pairs:
                if key in result:
                    raise ValueError("duplicate JSON key")
                result[key] = value
            return result
        def invalid(value):
            raise ValueError("non-finite JSON value")
        raw = json.loads(data, object_pairs_hook=unique, parse_constant=invalid)
        if not isinstance(raw, dict) or type(raw.get("schema_version")) is not int:
            raise ValueError("schema_version must be an integer")
        return cls.model_validate_json(data, strict=True)
