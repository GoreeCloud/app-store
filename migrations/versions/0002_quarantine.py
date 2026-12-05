# SPDX-License-Identifier: AGPL-3.0-or-later
from alembic import op

revision = "0002_quarantine"
down_revision = "0001_catalog"
branch_labels = None
depends_on = None


def upgrade():
    op.execute("""
        CREATE TABLE gc_quarantine_blob (
            submission_id uuid NOT NULL REFERENCES gc_submission(id),
            kind text NOT NULL CHECK (kind IN ('artifact','sbom','provenance')),
            digest text NOT NULL CHECK (digest ~ '^[0-9a-f]{64}$'),
            payload bytea NOT NULL,
            subject text NOT NULL CHECK (length(subject) BETWEEN 1 AND 64),
            created_at timestamptz NOT NULL DEFAULT now(),
            CHECK (octet_length(payload) BETWEEN 1 AND
                CASE WHEN kind = 'artifact' THEN 8388608 ELSE 1048576 END),
            PRIMARY KEY (submission_id,kind)
        )
    """)
    op.execute("""
        CREATE TABLE gc_quarantine_review (
            submission_id uuid PRIMARY KEY REFERENCES gc_submission(id),
            decision text NOT NULL CHECK (decision IN ('reviewed','rejected')),
            reason text NOT NULL CHECK (
                (decision = 'reviewed' AND reason = 'digest-evidence-reviewed')
                OR (decision = 'rejected' AND reason IN ('security-hold','invalid-evidence','rights-unresolved'))),
            subject text NOT NULL CHECK (length(subject) BETWEEN 1 AND 64),
            created_at timestamptz NOT NULL DEFAULT now()
        )
    """)


def downgrade():
    raise RuntimeError("destructive downgrade is disabled")
