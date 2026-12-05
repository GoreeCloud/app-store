# SPDX-License-Identifier: AGPL-3.0-or-later
"""Explicitly enabled local-development bearer credentials; not Identity/OIDC."""
from __future__ import annotations

import hashlib
import hmac
import json
import os
import re
import stat
from time import time
from pathlib import Path
from typing import Annotated, Literal

from pydantic import BaseModel, ConfigDict, Field, StringConstraints, model_validator

from .catalog import Slug
from .manifest import Digest

_TOKEN = re.compile(r"[A-Za-z0-9_-]{43,128}", re.ASCII)
Scope = Literal["submission:read", "submission:stage", "quarantine:upload", "quarantine:review", "trust:verify", "assessment:record"]
Subject = Annotated[str, StringConstraints(pattern=r"^[a-zA-Z0-9_-]{1,64}$")]
MAX_CONFIG_BYTES = 65536


class Principal(BaseModel):
    model_config = ConfigDict(extra="forbid", frozen=True, strict=True)
    subject: Subject
    token_sha256: Digest = Field(repr=False)
    products: Annotated[tuple[Slug, ...], Field(min_length=1, max_length=100)]
    scopes: Annotated[tuple[Scope, ...], Field(min_length=1, max_length=6)]

    expires_at: Annotated[int, Field(ge=1,le=4102444800)] | None = None

    @model_validator(mode="after")
    def unique_values(self) -> Principal:
        if len(set(self.products)) != len(self.products) or len(set(self.scopes)) != len(self.scopes):
            raise ValueError("duplicate scope or product")
        privileged={"trust:verify","assessment:record"}.intersection(self.scopes)
        if privileged and (self.expires_at is None or len(privileged)!=1 or set(self.scopes)-privileged-{"submission:read"}):
            raise ValueError("independent expiring verification principal required")
        return self

    def permits(self, product_id: str, scope: Scope) -> bool:
        return product_id in self.products and scope in self.scopes


class PublisherAuth(BaseModel):
    model_config = ConfigDict(extra="forbid", frozen=True, strict=True)
    principals: Annotated[tuple[Principal, ...], Field(min_length=1, max_length=100)]

    @model_validator(mode="after")
    def unique_credentials(self) -> PublisherAuth:
        if len({p.token_sha256 for p in self.principals}) != len(self.principals):
            raise ValueError("duplicate credential")
        if len({p.subject for p in self.principals}) != len(self.principals):
            raise ValueError("duplicate subject")
        return self

    @classmethod
    def from_file(cls, path: Path) -> PublisherAuth:
        # Linux/local development only. No symlink following; owner-only regular file.
        fd = os.open(path, os.O_RDONLY | os.O_NOFOLLOW | os.O_NONBLOCK)
        with os.fdopen(fd, "rb") as handle:
            info = os.fstat(handle.fileno())
            if not stat.S_ISREG(info.st_mode) or info.st_uid != os.getuid() or info.st_mode & 0o077:
                raise ValueError("publisher configuration must be owner-only regular file")
            data = handle.read(MAX_CONFIG_BYTES + 1)
        if len(data) > MAX_CONFIG_BYTES:
            raise ValueError("publisher configuration too large")
        def unique(pairs):
            result = {}
            for key, value in pairs:
                if key in result:
                    raise ValueError("duplicate configuration key")
                result[key] = value
            return result
        def invalid(value):
            raise ValueError("non-finite configuration value")
        try:
            json.loads(data, object_pairs_hook=unique, parse_constant=invalid)
            return cls.model_validate_json(data, strict=True)
        except (ValueError, RecursionError):
            raise ValueError("invalid publisher configuration") from None

    def authenticate(self, headers: list[str]) -> Principal | None:
        if len(headers) != 1:
            return None
        scheme, separator, token = headers[0].partition(" ")
        if scheme.lower() != "bearer" or separator != " " or not _TOKEN.fullmatch(token):
            return None
        digest = hashlib.sha256(token.encode("ascii")).hexdigest()
        matched = None
        # Compare every configured digest without an early match return.
        for principal in self.principals:
            if hmac.compare_digest(digest, principal.token_sha256):
                matched = principal
        if matched is not None and matched.expires_at is not None and matched.expires_at <= int(time()):
            return None
        return matched
