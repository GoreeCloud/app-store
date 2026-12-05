# SPDX-License-Identifier: AGPL-3.0-or-later
"""PostgreSQL persistence; no artifact bytes, admission, or publishing authority."""
from __future__ import annotations

import json
from dataclasses import dataclass
from typing import Protocol
from uuid import UUID, uuid4

import psycopg
from psycopg.rows import dict_row
from psycopg.types.json import Jsonb

from .catalog import Catalog, MAX_CATALOG_BYTES
from .manifest import PackageManifest


class StorageUnavailable(RuntimeError):
    pass


class SubmissionConflict(RuntimeError):
    pass


class UnknownProduct(RuntimeError):
    pass


@dataclass(frozen=True)
class Submission:
    id: UUID
    manifest: PackageManifest
    manifest_sha256: str

    def public_record(self) -> dict:
        return {"id": str(self.id), "manifest": self.manifest.model_dump(mode="json"),
                "manifest_sha256": self.manifest_sha256, "status": "staged-unverified",
                "distribution": "not-admitted", "installation_enabled": False}


class Store(Protocol):
    def catalog(self) -> Catalog: ...
    def stage(self, manifest: PackageManifest, subject: str) -> tuple[Submission, bool]: ...
    def get_submission(self, submission_id: UUID) -> Submission | None: ...


class PostgresStore:
    def __init__(self, dsn: str):
        self._dsn = dsn

    def _connect(self):
        return psycopg.connect(self._dsn, row_factory=dict_row, connect_timeout=3,
                               options="-c statement_timeout=5000 -c lock_timeout=3000")

    @staticmethod
    def _catalog(conn) -> Catalog:
        row = conn.execute(
            "SELECT payload FROM gc_catalog WHERE singleton = TRUE AND octet_length(payload::text) <= %s",
            (MAX_CATALOG_BYTES,)).fetchone()
        if row is None:
            raise StorageUnavailable("catalog is not seeded")
        try:
            return Catalog.model_validate_json(json.dumps(row["payload"]), strict=True)
        except ValueError:
            raise StorageUnavailable("invalid stored catalog") from None

    def catalog(self) -> Catalog:
        try:
            with self._connect() as conn:
                return self._catalog(conn)
        except psycopg.Error:
            raise StorageUnavailable("catalog storage unavailable") from None

    def seed(self, catalog: Catalog) -> bool:
        """Create exactly once; identical rerun is a no-op; never overwrite."""
        try:
            with self._connect() as conn:
                inserted = conn.execute(
                    "INSERT INTO gc_catalog (singleton,payload) VALUES (TRUE,%s) "
                    "ON CONFLICT (singleton) DO NOTHING RETURNING singleton",
                    (Jsonb(catalog.model_dump(mode="json")),)).fetchone()
                if inserted is None and self._catalog(conn) != catalog:
                    raise SubmissionConflict("existing catalog differs; explicit migration required")
                return inserted is not None
        except psycopg.Error:
            raise StorageUnavailable("catalog seed failed") from None

    @staticmethod
    def _submission(row) -> Submission:
        try:
            manifest = PackageManifest.from_bytes(json.dumps(row["manifest"]).encode("utf-8"))
            if manifest.digest() != row["manifest_sha256"]:
                raise ValueError("manifest digest mismatch")
            return Submission(row["id"], manifest, row["manifest_sha256"])
        except ValueError:
            raise StorageUnavailable("invalid stored submission") from None

    def stage(self, manifest: PackageManifest, subject: str) -> tuple[Submission, bool]:
        digest = manifest.digest()
        key = (manifest.product_id, manifest.version, manifest.platform,
               manifest.architecture, manifest.package_format)
        try:
            with self._connect() as conn:
                product = self._catalog(conn).get(manifest.product_id)
                if product is None or manifest.platform not in product.platforms:
                    raise UnknownProduct("unknown product or intended platform")
                inserted = conn.execute(
                    "INSERT INTO gc_submission "
                    "(id,product_id,version,platform,architecture,package_format,manifest,manifest_sha256,subject) "
                    "VALUES (%s,%s,%s,%s,%s,%s,%s,%s,%s) "
                    "ON CONFLICT (product_id,version,platform,architecture,package_format) "
                    "DO NOTHING RETURNING id,manifest,manifest_sha256",
                    (uuid4(), *key, Jsonb(manifest.model_dump(mode="json")), digest, subject)).fetchone()
                if inserted is not None:
                    conn.execute(
                        "INSERT INTO gc_publisher_audit (submission_id,subject,event) VALUES (%s,%s,'staged')",
                        (inserted["id"], subject))
                    return self._submission(inserted), True
                existing = conn.execute(
                    "SELECT id,manifest,manifest_sha256 FROM gc_submission "
                    "WHERE product_id=%s AND version=%s AND platform=%s AND architecture=%s AND package_format=%s",
                    key).fetchone()
                if existing is None:
                    raise StorageUnavailable("submission conflict lookup unavailable")
                record = self._submission(existing)
                if record.manifest_sha256 != digest or record.manifest != manifest:
                    raise SubmissionConflict("version target already has different metadata")
                return record, False
        except psycopg.Error:
            raise StorageUnavailable("submission storage unavailable") from None

    def get_submission(self, submission_id: UUID) -> Submission | None:
        try:
            with self._connect() as conn:
                row = conn.execute(
                    "SELECT id,manifest,manifest_sha256 FROM gc_submission WHERE id=%s",
                    (submission_id,)).fetchone()
                return self._submission(row) if row else None
        except psycopg.Error:
            raise StorageUnavailable("submission storage unavailable") from None
