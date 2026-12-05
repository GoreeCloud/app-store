# SPDX-License-Identifier: AGPL-3.0-or-later
"""Runs only against explicitly provisioned, disposable PostgreSQL test service."""
import json
import os
import subprocess
import sys
from concurrent.futures import ThreadPoolExecutor
from uuid import uuid4

import psycopg
import pytest
from fastapi.testclient import TestClient

from gc_store.api import CATALOG_PATH, create_app
from gc_store.catalog import Catalog
from gc_store.manifest import PackageManifest
from gc_store.storage import PostgresStore, StorageUnavailable, SubmissionConflict
from test_publisher import auth, header, manifest

DSN=os.environ.get("GC_STORE_TEST_DSN")
pytestmark=pytest.mark.skipif(not DSN, reason="explicit disposable PostgreSQL service required")


@pytest.fixture(scope="module")
def database():
    # Explicit test database only, no default or production DSN fallback.
    with psycopg.connect(DSN) as conn:
        assert conn.execute("SELECT current_database()").fetchone()[0]=="gc_store_test"
    env={**os.environ,"GC_STORE_DATABASE_DSN":DSN}
    subprocess.run([sys.executable,"-m","alembic","upgrade","head"],env=env,check=True)
    subprocess.run([sys.executable,"-m","alembic","upgrade","head"],env=env,check=True)
    return PostgresStore(DSN)


def test_create_only_seed_and_restart(database):
    catalog=Catalog.from_path(CATALOG_PATH)
    database.seed(catalog)
    assert not database.seed(catalog)
    assert PostgresStore(DSN).catalog()==catalog
    different=Catalog.model_validate_json('{"schema_version":1,"products":[]}')
    with pytest.raises(SubmissionConflict):
        database.seed(different)
    assert database.catalog()==catalog


def test_postgres_api_restart_conflict_and_audit(database):
    database.seed(Catalog.from_path(CATALOG_PATH))
    data=manifest(version="0.2.0-dev."+uuid4().hex)
    with TestClient(create_app(store=database,publisher_auth=auth())) as c:
        r=c.post("/api/v1/publisher/submissions",json=data,headers=header())
        assert r.status_code==201
        record=r.json()
        assert c.post("/api/v1/publisher/submissions",json=data,headers=header()).json()==record
        assert c.post("/api/v1/publisher/submissions",json={**data,"artifact_sha256":"7"*64},headers=header()).status_code==409
        assert c.get("/api/v1/products/launcher").json()["distribution"]=="not-admitted"
    with TestClient(create_app(store=PostgresStore(DSN),publisher_auth=auth())) as c:
        assert c.get("/api/v1/publisher/submissions/"+record["id"],headers=header()).json()==record
    with psycopg.connect(DSN) as conn:
        assert conn.execute("SELECT count(*) FROM gc_publisher_audit WHERE submission_id=%s",(record["id"],)).fetchone()[0]==1


def test_concurrent_stage_same_target_is_atomic(database):
    database.seed(Catalog.from_path(CATALOG_PATH))
    data=PackageManifest.from_bytes(json.dumps(manifest(version="0.2.0-dev."+uuid4().hex)).encode())
    with ThreadPoolExecutor(max_workers=4) as pool:
        rows=list(pool.map(lambda _: database.stage(data,"publisher"),range(4)))
    assert sum(created for _,created in rows)==1
    assert len({row.id for row,_ in rows})==1
    with psycopg.connect(DSN) as conn:
        assert conn.execute("SELECT count(*) FROM gc_publisher_audit WHERE submission_id=%s",(rows[0][0].id,)).fetchone()[0]==1
