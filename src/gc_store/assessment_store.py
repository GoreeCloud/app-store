# SPDX-License-Identifier: AGPL-3.0-or-later
"""Transactional signed assessment custody; never satisfies production gates."""
from datetime import datetime, timezone
import psycopg
from .assessment import Assessment, KINDS, verify_assessment, check_revision
from .trust import TrustFailure
from .trust_state import TrustState, parse_root, check_clock
from .quarantine import ReviewDenied, QuarantineConflict
from .storage import StorageUnavailable


class AssessmentStore:
    def __init__(self, store, policy, assessments):
        self.store=store
        self.policy=policy
        self.assessments=assessments

    def ready(self):
        try:
            with self.store._connect() as conn:
                conn.execute("SELECT submission_id,kind,digest,payload,issuer_fingerprint,subject FROM gc_assessment LIMIT 0")
                conn.execute("SELECT submission_id,kind,digest FROM gc_assessment_head LIMIT 0")
        except psycopg.Error:
            raise StorageUnavailable("assessment schema unavailable") from None

    def _context(self, conn, key):
        record, submitter=self.store._locked_submission(conn,key)
        snapshot=self.store._snapshot(conn,key,record)
        head=TrustState(self.store)._head(conn,self.policy)
        now=datetime.now(timezone.utc)
        check_clock(head["clock_floor"],now)
        root=parse_root(head["payload"],self.policy)
        if root.signed.is_expired(now):
            raise TrustFailure("root expired")
        # Exclude every historical metadata key, not only the active role set.
        excluded={b.public_key for b in self.policy.builders}
        history=conn.execute("SELECT payload FROM gc_trust_root ORDER BY version LIMIT 129").fetchall()
        if not history or len(history)>128:
            raise TrustFailure("root history invalid")
        for item in history:
            r=parse_root(item["payload"],self.policy)
            excluded.update(r.signed.keys[keyid].keyval["public"] for role in r.signed.roles.values() for keyid in role.keyids)
        return record,submitter,snapshot,excluded,now

    @staticmethod
    def _latest(conn,key,kind):
        return conn.execute("SELECT a.payload,a.digest,a.issuer_fingerprint FROM gc_assessment_head h JOIN gc_assessment a USING(submission_id,kind,digest) WHERE h.submission_id=%s AND h.kind=%s",(key,kind)).fetchone()

    @staticmethod
    def _parse(row):
        value=Assessment.parse(row["payload"])
        if value.digest()!=row["digest"]:
            raise TrustFailure("stored assessment corrupted")
        return value

    @staticmethod
    def _revoked(conn,manifest,fp):
        return conn.execute("SELECT 1 FROM gc_trust_revocation WHERE (kind='manifest' AND digest=%s) OR (kind='assessment-key' AND digest=%s)",(manifest.digest(),fp)).fetchone() is not None

    def record(self,key,value,subject):
        try:
            with self.store._connect() as conn:
                record,submitter,snapshot,excluded,now=self._context(conn,key)
                reviewer=self.store._review(conn,key)
                if subject==submitter or subject in {r["subject"] for r in self.store._receipts(conn,key)} or (reviewer and reviewer["subject"]==subject) or conn.execute("SELECT 1 FROM gc_trust_verifier WHERE submission_id=%s AND subject=%s",(key,subject)).fetchone():
                    raise ReviewDenied()
                if snapshot["status"]!="digest-reviewed":
                    raise QuarantineConflict()
                fp=verify_assessment(value,record.manifest,self.assessments,excluded,now=now)
                if self._revoked(conn,record.manifest,fp):
                    raise TrustFailure("revoked assessment")
                kind=value.statement.kind
                old=self._latest(conn,key,kind)
                changed=check_revision(self._parse(old) if old else None,value)
                if changed:
                    payload=value.model_dump_json().encode("ascii")
                    conn.execute("INSERT INTO gc_assessment(submission_id,kind,digest,payload,issuer_fingerprint,subject) VALUES (%s,%s,%s,%s,%s,%s)",(key,kind,value.digest(),payload,fp,subject))
                    conn.execute("INSERT INTO gc_assessment_head(submission_id,kind,digest) VALUES (%s,%s,%s) ON CONFLICT (submission_id,kind) DO UPDATE SET digest=EXCLUDED.digest",(key,kind,value.digest()))
                conn.execute("UPDATE gc_trust_head SET clock_floor=%s WHERE singleton=TRUE",(now,))
                return {"submission_id":str(key),"kind":kind,"status":"signed-development-"+value.statement.verdict,"distribution":"not-admitted","installation_enabled":False},changed
        except psycopg.Error:
            raise StorageUnavailable("assessment storage unavailable") from None

    def status(self,key):
        try:
            with self.store._connect() as conn:
                record,_,snapshot,excluded,now=self._context(conn,key)
                results=[]
                for kind in KINDS:
                    row=self._latest(conn,key,kind)
                    status="missing"
                    if row:
                        value=self._parse(row)
                        if value.statement.kind!=kind:
                            raise TrustFailure("stored assessment kind mismatch")
                        if self._revoked(conn,record.manifest,row["issuer_fingerprint"]):
                            status="revoked"
                        else:
                            try:
                                fp=verify_assessment(value,record.manifest,self.assessments,excluded,now=now)
                                if fp!=row["issuer_fingerprint"]:
                                    raise TrustFailure("issuer changed")
                                status="signed-development-"+value.statement.verdict if snapshot["status"]=="digest-reviewed" else "unverified"
                            except TrustFailure:
                                status="unverified"
                    results.append({"kind":kind,"state":status})
                conn.execute("UPDATE gc_trust_head SET clock_floor=%s WHERE singleton=TRUE",(now,))
                return {"submission_id":str(key),"assessments":results,"distribution":"not-admitted","installation_enabled":False}
        except psycopg.Error:
            raise StorageUnavailable("assessment storage unavailable") from None
