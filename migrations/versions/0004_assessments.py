# SPDX-License-Identifier: AGPL-3.0-or-later
from alembic import op

revision = "0004_assessments"
down_revision = "0003_trust_state"
branch_labels = None
depends_on = None


def upgrade():
    op.execute("ALTER TABLE gc_trust_revocation DROP CONSTRAINT gc_trust_revocation_kind_check")
    op.execute("ALTER TABLE gc_trust_revocation ADD CONSTRAINT gc_trust_revocation_kind_check CHECK (kind IN ('manifest','builder-key','assessment-key'))")
    op.execute("""
        CREATE TABLE gc_trust_verifier (
            submission_id uuid NOT NULL REFERENCES gc_submission(id),
            subject text NOT NULL CHECK (length(subject) BETWEEN 1 AND 64),
            created_at timestamptz NOT NULL DEFAULT now(),
            PRIMARY KEY (submission_id,subject)
        )
    """)
    op.execute("""
        CREATE TABLE gc_assessment (
            submission_id uuid NOT NULL REFERENCES gc_submission(id),
            kind text NOT NULL CHECK (kind IN ('ci-attestation','sbom-content','malware-scan','license-rights','platform-signature')),
            payload bytea NOT NULL CHECK (octet_length(payload) BETWEEN 1 AND 16384),
            digest text NOT NULL CHECK (digest ~ '^[0-9a-f]{64}$'),
            issuer_fingerprint text NOT NULL CHECK (issuer_fingerprint ~ '^[0-9a-f]{64}$'),
            subject text NOT NULL CHECK (length(subject) BETWEEN 1 AND 64),
            created_at timestamptz NOT NULL DEFAULT now(),
            PRIMARY KEY (submission_id,kind,digest)
        )
    """)
    op.execute("""
        CREATE TABLE gc_assessment_head (
            submission_id uuid NOT NULL,
            kind text NOT NULL,
            digest text NOT NULL,
            PRIMARY KEY (submission_id,kind),
            FOREIGN KEY (submission_id,kind,digest) REFERENCES gc_assessment(submission_id,kind,digest)
        )
    """)


def downgrade():
    raise RuntimeError("destructive downgrade is disabled")
