# SPDX-License-Identifier: AGPL-3.0-or-later
"""PostgreSQL transactional quarantine receipts; no public artifact reader."""
from uuid import UUID

import psycopg

from .quarantine import (
    BlobKind, KINDS, ReviewRequest, IntegrityMismatch, ReviewDenied,
    QuarantineConflict, QuarantineNotFound, validate_bytes,
)
from .storage import PostgresStore, StorageUnavailable


class QuarantineStore(PostgresStore):
    def _locked_submission(self, conn, key: UUID):
        row = conn.execute(
            "SELECT id,manifest,manifest_sha256,subject FROM gc_submission WHERE id=%s FOR UPDATE",
            (key,)).fetchone()
        if row is None:
            raise QuarantineNotFound()
        return self._submission(row), row["subject"]

    def _review(self, conn, key):
        return conn.execute(
            "SELECT decision,reason,subject,created_at FROM gc_quarantine_review WHERE submission_id=%s",
            (key,)).fetchone()

    def _receipts(self, conn, key):
        return conn.execute(
            "SELECT kind,digest,octet_length(payload) AS size,subject,created_at "
            "FROM gc_quarantine_blob WHERE submission_id=%s ORDER BY kind", (key,)).fetchall()

    def verify_schema(self):
        try:
            with self._connect() as conn:
                conn.execute("SELECT submission_id,kind,digest,payload,subject,created_at FROM gc_quarantine_blob LIMIT 0")
                conn.execute("SELECT submission_id,decision,reason,subject,created_at FROM gc_quarantine_review LIMIT 0")
        except psycopg.Error:
            raise StorageUnavailable("quarantine schema unavailable") from None

    def _snapshot(self, conn, key, record):
        receipts = self._receipts(conn, key)
        rows = conn.execute(
            "SELECT kind,digest,payload FROM gc_quarantine_blob WHERE submission_id=%s",
            (key,)).fetchall()
        for row in rows:
            if validate_bytes(record.manifest, row["kind"], row["payload"]) != row["digest"]:
                raise IntegrityMismatch()
        review = self._review(conn, key)
        return {
            "submission_id": str(key),
            "receipts": [{"kind": r["kind"], "sha256": r["digest"], "size": r["size"]} for r in receipts],
            "review": {"decision": review["decision"], "reason": review["reason"]} if review else None,
            "status": ("rejected" if review["decision"] == "rejected" else "digest-reviewed") if review
                else ("digest-matched" if len(receipts) == 3 else "awaiting-evidence"),
            "distribution": "not-admitted",
            "installation_enabled": False,
        }

    def inspect(self, key: UUID):
        try:
            with self._connect() as conn:
                record, _ = self._locked_submission(conn, key)
                return self._snapshot(conn, key, record)
        except psycopg.Error:
            raise StorageUnavailable("quarantine unavailable") from None

    def ingest(self, key: UUID, kind: BlobKind, data: bytes, subject: str):
        try:
            with self._connect() as conn:
                record, _ = self._locked_submission(conn, key)
                digest = validate_bytes(record.manifest, kind, data)
                existing = conn.execute(
                    "SELECT digest,payload FROM gc_quarantine_blob WHERE submission_id=%s AND kind=%s",
                    (key,kind)).fetchone()
                if existing is not None:
                    if existing["digest"] != digest or existing["payload"] != data:
                        raise QuarantineConflict()
                    return self._snapshot(conn, key, record), False
                if self._review(conn, key) is not None:
                    raise QuarantineConflict()
                conn.execute(
                    "INSERT INTO gc_quarantine_blob (submission_id,kind,digest,payload,subject) VALUES (%s,%s,%s,%s,%s)",
                    (key,kind,digest,data,subject))
                return self._snapshot(conn, key, record), True
        except psycopg.Error:
            raise StorageUnavailable("quarantine unavailable") from None

    def review(self, key: UUID, request: ReviewRequest, subject: str):
        if not request.valid():
            raise ReviewDenied()
        try:
            with self._connect() as conn:
                record, submitter = self._locked_submission(conn, key)
                receipts = self._receipts(conn, key)
                if subject == submitter or subject in {r["subject"] for r in receipts}:
                    raise ReviewDenied()
                previous = self._review(conn, key)
                if previous is not None:
                    if (previous["decision"], previous["reason"], previous["subject"]) != (request.decision, request.reason, subject):
                        raise QuarantineConflict()
                    return self._snapshot(conn, key, record), False
                if request.decision == "reviewed":
                    rows = conn.execute(
                        "SELECT kind,digest,payload FROM gc_quarantine_blob WHERE submission_id=%s",
                        (key,)).fetchall()
                    if {r["kind"] for r in rows} != set(KINDS):
                        raise QuarantineConflict()
                    # Rehash the persisted bytes; do not trust receipt metadata.
                    for row in rows:
                        if validate_bytes(record.manifest, row["kind"], row["payload"]) != row["digest"]:
                            raise IntegrityMismatch()
                conn.execute(
                    "INSERT INTO gc_quarantine_review (submission_id,decision,reason,subject) VALUES (%s,%s,%s,%s)",
                    (key,request.decision,request.reason,subject))
                return self._snapshot(conn, key, record), True
        except psycopg.Error:
            raise StorageUnavailable("quarantine unavailable") from None


    def verify_trust(self, key, bundle, policy, subject):
        from .trust_state import TrustState
        try:
            with self._connect() as conn:
                record, submitter = self._locked_submission(conn, key)
                snapshot = self._snapshot(conn, key, record)
                reviewer = self._review(conn,key)
                if subject==submitter or subject in {r["subject"] for r in self._receipts(conn,key)} or (reviewer and subject==reviewer["subject"]) or conn.execute("SELECT 1 FROM gc_assessment WHERE submission_id=%s AND subject=%s LIMIT 1",(key,subject)).fetchone():
                    raise ReviewDenied()
                if snapshot["status"] != "digest-reviewed":
                    raise QuarantineConflict()
                rows = conn.execute("SELECT kind,payload FROM gc_quarantine_blob WHERE submission_id=%s",(key,)).fetchall()
                report=TrustState(self).verify(conn,key,record.manifest,{r["kind"]:r["payload"] for r in rows},bundle,policy)
                conn.execute("INSERT INTO gc_trust_verifier(submission_id,subject) VALUES (%s,%s) ON CONFLICT DO NOTHING",(key,subject))
                return {"submission_id":str(key), **report}
        except psycopg.Error:
            raise StorageUnavailable("trust storage unavailable") from None


    def release_status(self, key, policy):
        from .trust_state import TrustState
        try:
            with self._connect() as conn:
                record, _ = self._locked_submission(conn, key)
                snapshot = self._snapshot(conn, key, record)
                rows = conn.execute("SELECT kind,payload FROM gc_quarantine_blob WHERE submission_id=%s",(key,)).fetchall()
                return TrustState(self).status(conn,key,record.manifest,{r["kind"]:r["payload"] for r in rows},policy,reviewed=snapshot["status"]=="digest-reviewed")
        except psycopg.Error:
            raise StorageUnavailable("trust storage unavailable") from None

    def inspect_sbom(self,key):
        from .inspection import inspect_sbom
        try:
            with self._connect() as conn:
                record,_=self._locked_submission(conn,key)
                snapshot=self._snapshot(conn,key,record)
                if snapshot["status"]!="digest-reviewed":
                    raise QuarantineConflict()
                row=conn.execute("SELECT payload FROM gc_quarantine_blob WHERE submission_id=%s AND kind='sbom'",(key,)).fetchone()
                if row is None:
                    raise QuarantineConflict()
                return {"submission_id":str(key),**inspect_sbom(record.manifest,row["payload"])}
        except psycopg.Error:
            raise StorageUnavailable("inspection storage unavailable") from None
