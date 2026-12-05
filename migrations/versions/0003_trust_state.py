# SPDX-License-Identifier: AGPL-3.0-or-later
from alembic import op

revision = "0003_trust_state"
down_revision = "0002_quarantine"
branch_labels = None
depends_on = None


def upgrade():
    op.execute("""
        CREATE TABLE gc_trust_root (
            version integer PRIMARY KEY CHECK (version > 0),
            digest text NOT NULL UNIQUE CHECK (digest ~ '^[0-9a-f]{64}$'),
            payload bytea NOT NULL CHECK (octet_length(payload) BETWEEN 1 AND 98304),
            created_at timestamptz NOT NULL DEFAULT now()
        )
    """)
    op.execute("""
        CREATE TABLE gc_trust_head (
            singleton boolean PRIMARY KEY CHECK (singleton),
            bootstrap_digest text NOT NULL REFERENCES gc_trust_root(digest),
            root_version integer NOT NULL REFERENCES gc_trust_root(version),
            clock_floor timestamptz NOT NULL
        )
    """)
    op.execute("""
        CREATE TABLE gc_trust_watermark (
            product_id text NOT NULL,
            role text NOT NULL CHECK (role IN ('timestamp','snapshot','targets')),
            version integer NOT NULL CHECK (version > 0),
            digest text NOT NULL CHECK (digest ~ '^[0-9a-f]{64}$'),
            payload bytea NOT NULL CHECK (octet_length(payload) BETWEEN 1 AND 98304),
            PRIMARY KEY (product_id,role)
        )
    """)
    op.execute("""
        CREATE TABLE gc_trust_revocation (
            kind text NOT NULL CHECK (kind IN ('manifest','builder-key')),
            digest text NOT NULL CHECK (digest ~ '^[0-9a-f]{64}$'),
            reason text NOT NULL CHECK (reason IN ('security-hold','key-compromise','rights-unresolved')),
            created_at timestamptz NOT NULL DEFAULT now(),
            PRIMARY KEY (kind,digest)
        )
    """)

    op.execute("""
        CREATE TABLE gc_trust_receipt (
            submission_id uuid PRIMARY KEY REFERENCES gc_submission(id),
            manifest_digest text NOT NULL CHECK (manifest_digest ~ '^[0-9a-f]{64}$'),
            builder_fingerprint text NOT NULL CHECK (builder_fingerprint ~ '^[0-9a-f]{64}$'),
            policy_digest text NOT NULL CHECK (policy_digest ~ '^[0-9a-f]{64}$'),
            root_version integer NOT NULL REFERENCES gc_trust_root(version),
            metadata jsonb NOT NULL CHECK (jsonb_typeof(metadata)='object'),
            expires timestamptz NOT NULL,
            verified_at timestamptz NOT NULL
        )
    """)


def downgrade():
    raise RuntimeError("destructive downgrade is disabled")
