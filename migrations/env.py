# SPDX-License-Identifier: AGPL-3.0-or-later
"""Explicit online-only migrations against a caller-selected database."""
import os

import psycopg
from alembic import context
from sqlalchemy import create_engine
from sqlalchemy.pool import NullPool

if context.is_offline_mode():
    raise RuntimeError("offline migration is unsupported")
dsn = os.environ.get("GC_STORE_DATABASE_DSN")
if not dsn:
    raise RuntimeError("GC_STORE_DATABASE_DSN is required")
engine = create_engine("postgresql+psycopg://", poolclass=NullPool,
                       creator=lambda: psycopg.connect(dsn, connect_timeout=3))
with engine.connect() as connection:
    context.configure(connection=connection, transactional_ddl=True)
    with context.begin_transaction():
        context.run_migrations()
engine.dispose()
