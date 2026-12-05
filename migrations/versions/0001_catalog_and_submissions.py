# SPDX-License-Identifier: AGPL-3.0-or-later
"""Create catalog snapshot and append-only submission/audit metadata tables."""
from alembic import op

revision = "0001_catalog"
down_revision = None
branch_labels = None
depends_on = None


def upgrade():
    op.execute("""
        CREATE TABLE gc_catalog (
            singleton boolean PRIMARY KEY CHECK (singleton),
            payload jsonb NOT NULL CHECK (jsonb_typeof(payload) = 'object')
        )
    """)
    op.execute("""
        CREATE TABLE gc_submission (
            id uuid PRIMARY KEY,
            product_id text NOT NULL CHECK (product_id ~ '^[a-z][a-z0-9]*(-[a-z0-9]+)*$' AND length(product_id) <= 64),
            version text NOT NULL CHECK (length(version) BETWEEN 1 AND 64),
            platform text NOT NULL CHECK (platform IN ('android','linux')),
            architecture text NOT NULL CHECK (architecture IN ('arm64','x86_64','universal')),
            package_format text NOT NULL CHECK (package_format IN ('apk','flatpak','deb','rpm','appimage')),
            manifest jsonb NOT NULL CHECK (jsonb_typeof(manifest) = 'object'),
            manifest_sha256 text NOT NULL CHECK (manifest_sha256 ~ '^[0-9a-f]{64}$'),
            subject text NOT NULL CHECK (length(subject) BETWEEN 1 AND 64),
            created_at timestamptz NOT NULL DEFAULT now(),
            UNIQUE (product_id,version,platform,architecture,package_format)
        )
    """)
    op.execute("""
        CREATE TABLE gc_publisher_audit (
            id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
            submission_id uuid NOT NULL REFERENCES gc_submission(id),
            subject text NOT NULL CHECK (length(subject) BETWEEN 1 AND 64),
            event text NOT NULL CHECK (event = 'staged'),
            created_at timestamptz NOT NULL DEFAULT now(),
            UNIQUE (submission_id,event)
        )
    """)


def downgrade():
    # Deliberately refuse destructive schema downgrade. Restore verified disposable
    # environment or use a separately reviewed data-preserving migration.
    raise RuntimeError("destructive downgrade is disabled")
