# SPDX-License-Identifier: AGPL-3.0-or-later
import hashlib
import json
import os
from concurrent.futures import ThreadPoolExecutor
from uuid import uuid4

import psycopg
import pytest
from fastapi.testclient import TestClient

from gc_store.api import CATALOG_PATH, create_app
from gc_store.catalog import Catalog
from gc_store.custody import QuarantineStore
from gc_store.manifest import PackageManifest
from gc_store.publisher_auth import PublisherAuth
from gc_store.quarantine import (
    validate_bytes, IntegrityMismatch, ReviewRequest, MAX_EVIDENCE, MAX_ARTIFACT,
)
from test_publisher import configuration, header, manifest, TOKEN, OTHER_TOKEN
from test_postgres import database

ARTIFACT=b"synthetic artifact fixture, never executable"
SBOM=b'{"fixture":"synthetic SBOM"}'
PROVENANCE=b'{"fixture":"synthetic provenance"}'
UPLOADER="u"*43
REVIEWER="r"*43
OTHER_REVIEWER="v"*43
DSN=os.environ.get("GC_STORE_TEST_DSN")


def digest(data):
    return hashlib.sha256(data).hexdigest()


def metadata():
    return manifest(version="0.3.0-dev."+uuid4().hex,artifact_size=len(ARTIFACT),
                    artifact_sha256=digest(ARTIFACT),
                    evidence={"sbom_sha256":digest(SBOM),"provenance_sha256":digest(PROVENANCE)})


def qa():
    config=configuration()
    config["principals"][0]["scopes"]+=["quarantine:upload","quarantine:review"]
    for name,token,products,scopes in [
        ("uploader",UPLOADER,["launcher"],["submission:read","quarantine:upload","quarantine:review"]),
        ("reviewer",REVIEWER,["launcher"],["submission:read","quarantine:review"]),
        ("other-reviewer",OTHER_REVIEWER,["boards"],["submission:read","quarantine:review"]),
    ]:
        config["principals"].append({"subject":name,"token_sha256":digest(token.encode()),"products":products,"scopes":scopes})
    return PublisherAuth.model_validate_json(json.dumps(config))


def test_digest_length_and_limits():
    m=PackageManifest.from_bytes(json.dumps(metadata()).encode())
    for kind,data in [("artifact",ARTIFACT),("sbom",SBOM),("provenance",PROVENANCE)]:
        assert validate_bytes(m,kind,data)==digest(data)
        for invalid in [b"",b"x",data+b"x",b"x"*len(data)]:
            with pytest.raises(IntegrityMismatch):
                validate_bytes(m,kind,invalid)
    with pytest.raises(IntegrityMismatch):
        validate_bytes(m,"sbom",b"x"*(MAX_EVIDENCE+1))
    with pytest.raises(IntegrityMismatch):
        validate_bytes(m,"artifact",b"x"*(MAX_ARTIFACT+1))


def test_review_reason_and_opt_in():
    assert ReviewRequest(decision="reviewed",reason="digest-evidence-reviewed").valid()
    assert not ReviewRequest(decision="reviewed",reason="security-hold").valid()
    assert not ReviewRequest(decision="rejected",reason="digest-evidence-reviewed").valid()
    with pytest.raises(ValueError):
        create_app(quarantine_enabled=True)
    with TestClient(create_app()) as c:
        assert c.get("/api/v1/publisher/submissions/"+str(uuid4())+"/quarantine").status_code==404


@pytest.fixture
def service(database):
    database.seed(Catalog.from_path(CATALOG_PATH))
    store=QuarantineStore(DSN)
    with TestClient(create_app(store=store,publisher_auth=qa(),quarantine_enabled=True)) as c:
        data=metadata()
        response=c.post("/api/v1/publisher/submissions",json=data,headers=header())
        assert response.status_code==201
        key=response.json()["id"]
        yield c,store,key


def upload(c,key,kind,data,token=UPLOADER,content_type="application/octet-stream"):
    return c.put(f"/api/v1/publisher/submissions/{key}/quarantine/{kind}",content=data,
                 headers={**header(token),"Content-Type":content_type})


def review(c,key,token=REVIEWER,decision="reviewed",reason="digest-evidence-reviewed"):
    return c.post(f"/api/v1/publisher/submissions/{key}/review",
                  json={"decision":decision,"reason":reason},headers=header(token))


@pytest.mark.skipif(not DSN,reason="explicit disposable PostgreSQL service required")
def test_full_custody_and_independent_review(service):
    c,store,key=service
    path=f"/api/v1/publisher/submissions/{key}/quarantine"
    assert c.get(path).status_code==401
    assert c.get(path,headers=header(OTHER_TOKEN)).status_code==404
    assert c.get(path,headers=header()).json()["status"]=="awaiting-evidence"
    assert review(c,key).status_code==409
    assert review(c,key,TOKEN).status_code==403
    assert review(c,key,OTHER_REVIEWER).status_code==404
    assert upload(c,key,"artifact",ARTIFACT,REVIEWER).status_code==403
    assert upload(c,key,"artifact",b"incorrect").status_code==422
    assert upload(c,key,"artifact",ARTIFACT,content_type="application/json").status_code==415
    assert upload(c,key,"sbom",b"x"*(MAX_EVIDENCE+1)).status_code==413
    assert c.get(path,headers=header()).json()["receipts"]==[]
    for kind,data in [("artifact",ARTIFACT),("sbom",SBOM),("provenance",PROVENANCE)]:
        first=upload(c,key,kind,data)
        assert first.status_code==201
        repeat=upload(c,key,kind,data)
        assert repeat.status_code==200 and repeat.json()==first.json()
    matched=c.get(path,headers=header()).json()
    assert matched["status"]=="digest-matched" and len(matched["receipts"])==3
    assert review(c,key,UPLOADER).status_code==403
    result=review(c,key)
    assert result.status_code==201
    assert result.json()["status"]=="digest-reviewed"
    assert result.json()["distribution"]=="not-admitted"
    assert result.json()["installation_enabled"] is False
    assert review(c,key).status_code==200
    assert review(c,key,decision="rejected",reason="security-hold").status_code==409
    assert c.get("/api/v1/downloads/launcher").status_code==404
    assert c.get(path+"/artifact",headers=header()).status_code==405
    assert c.get("/api/v1/products/launcher").json()["distribution"]=="not-admitted"
    with TestClient(create_app(store=QuarantineStore(DSN),publisher_auth=qa(),quarantine_enabled=True)) as restarted:
        assert restarted.get(path,headers=header()).json()==result.json()
    with psycopg.connect(DSN) as conn:
        assert conn.execute("SELECT count(*) FROM gc_quarantine_blob WHERE submission_id=%s",(key,)).fetchone()[0]==3
        assert conn.execute("SELECT count(*) FROM gc_quarantine_review WHERE submission_id=%s",(key,)).fetchone()[0]==1


@pytest.mark.skipif(not DSN,reason="explicit disposable PostgreSQL service required")
def test_rejection_prevents_new_bytes(service):
    c,_,key=service
    r=review(c,key,decision="rejected",reason="security-hold")
    assert r.status_code==201 and r.json()["status"]=="rejected"
    assert upload(c,key,"artifact",ARTIFACT).status_code==409
    assert review(c,key).status_code==409
    assert review(c,key,decision="rejected",reason="security-hold").status_code==200


@pytest.mark.skipif(not DSN,reason="explicit disposable PostgreSQL service required")
def test_concurrent_ingest_and_rehash_on_review(service):
    c,store,key=service
    with ThreadPoolExecutor(max_workers=4) as pool:
        results=list(pool.map(lambda _:store.ingest(__import__("uuid").UUID(key),"artifact",ARTIFACT,"uploader"),range(4)))
    assert sum(created for _,created in results)==1
    assert upload(c,key,"sbom",SBOM).status_code==201
    assert upload(c,key,"provenance",PROVENANCE).status_code==201
    # Deliberate corruption in disposable test DB only; actual data is never changed.
    with psycopg.connect(DSN) as conn:
        conn.execute("UPDATE gc_quarantine_blob SET payload=%s WHERE submission_id=%s AND kind='sbom'",(b"tampered",key))
    assert c.get(f"/api/v1/publisher/submissions/{key}/quarantine",headers=header()).status_code==422
    assert review(c,key).status_code==422
    with psycopg.connect(DSN) as conn:
        assert conn.execute("SELECT count(*) FROM gc_quarantine_review WHERE submission_id=%s",(key,)).fetchone()[0]==0
