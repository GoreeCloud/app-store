# SPDX-License-Identifier: AGPL-3.0-or-later
"""Strict, read-only first-party catalog. No executable artifacts are admitted."""
from __future__ import annotations

import json
from pathlib import Path
from typing import Annotated, Literal

from pydantic import BaseModel, ConfigDict, Field, StringConstraints, model_validator

Slug = Annotated[str, StringConstraints(pattern=r"^[a-z][a-z0-9]*(?:-[a-z0-9]+)*$", min_length=1, max_length=64)]
Title = Annotated[str, StringConstraints(min_length=1, max_length=80, strip_whitespace=True)]
Summary = Annotated[str, StringConstraints(min_length=1, max_length=320, strip_whitespace=True)]
Category = Literal["productivity", "personalization", "system"]
Platform = Literal["android", "linux", "web"]
Maturity = Literal["planned", "source-preview", "historical-release-record"]
License = Literal["AGPL-3.0", "Apache-2.0", "MIT", "GPL-3.0"]
MAX_CATALOG_BYTES = 1_048_576


class Product(BaseModel):
    model_config = ConfigDict(extra="forbid", frozen=True, strict=True)
    id: Slug
    title: Title
    summary: Summary
    category: Category
    platforms: Annotated[tuple[Platform, ...], Field(min_length=1, max_length=3)]
    maturity: Maturity
    license: License

    @model_validator(mode="after")
    def unique_platforms(self) -> Product:
        if len(set(self.platforms)) != len(self.platforms):
            raise ValueError("duplicate platform")
        return self

    def listing(self) -> dict:
        return {
            **self.model_dump(mode="json"),
            "publisher": "GoreeCloud",
            "source_url": f"https://github.com/GoreeCloud/{self.id}",
            "distribution": "not-admitted",
            "installation_enabled": False,
        }


class Catalog(BaseModel):
    model_config = ConfigDict(extra="forbid", frozen=True, strict=True)
    schema_version: Literal[1]
    products: Annotated[tuple[Product, ...], Field(max_length=1000)]

    @model_validator(mode="after")
    def unique_ids(self) -> Catalog:
        if len({p.id for p in self.products}) != len(self.products):
            raise ValueError("duplicate product id")
        return self

    @classmethod
    def from_path(cls, path: Path) -> Catalog:
        with path.open("rb") as source:
            data = source.read(MAX_CATALOG_BYTES + 1)
        if len(data) > MAX_CATALOG_BYTES:
            raise ValueError("catalog exceeds size limit")
        # Reject duplicate keys before Pydantic's normal JSON parsing.
        def unique_pairs(pairs: list[tuple[str, object]]) -> dict:
            result = {}
            for key, value in pairs:
                if key in result:
                    raise ValueError("duplicate JSON key")
                result[key] = value
            return result
        def invalid_constant(value: str) -> None:
            raise ValueError("non-finite JSON constant")
        json.loads(data, object_pairs_hook=unique_pairs, parse_constant=invalid_constant)
        return cls.model_validate_json(data, strict=True)

    def get(self, product_id: str) -> Product | None:
        return next((p for p in self.products if p.id == product_id), None)

    def search(self, q: str = "", category: Category | None = None,
               platform: Platform | None = None) -> tuple[Product, ...]:
        words = q.casefold().split()
        result = (
            p for p in self.products
            if (category is None or p.category == category)
            and (platform is None or platform in p.platforms)
            and all(word in f"{p.id} {p.title} {p.summary}".casefold() for word in words)
        )
        return tuple(sorted(result, key=lambda p: (p.title.casefold(), p.id)))
