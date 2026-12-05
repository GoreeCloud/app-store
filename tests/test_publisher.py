# SPDX-License-Identifier: AGPL-3.0-or-later
import hashlib
import json
from uuid import uuid4

import pytest
from fastapi.testclient import TestClient
from pydantic import ValidationError

from gc_store.api import CATALOG_PATH, create_app
from gc_store.catalog import Catalog
from gc_store.manifest import PackageManifest, MAX_MANIFEST_BYTES
from gc_store.publisher_auth import PublisherAuth
from gc_store.storage import Submission, StorageUnavailable, SubmissionConflict, UnknownProduct

TOKEN = "a" * 43
READ_TOKEN = "b" * 43
OTHER_TOKEN = "c" * 43
STAGE_TOKEN = "d" * 43


def configuration():
    def actor(subject, token, products, scopes):
        return {"subject":subject,"token_sha256":hashlib.sha256(token.encode()).hexdigest(),
                "products":products,"scopes":scopes}
    return {"principals":[
        actor("publisher",TOKEN,["launcher"],["submission:read","submission:stage"]),
        actor("reader",READ_TOKEN,["launcher"],["submission:read"]),
        actor("other",OTHER_TOKEN,["boards"],["submission:read","submission:stage"]),
        actor("stage",STAGE_TOKEN,["launcher"],["submission:stage"]),
    ]}


def auth():
    return PublisherAuth.model_validate_json(json.dumps(configuration()))


def manifest(**patch):
    return {"schema_version":1,"product_id":"launcher","version":"0.2.0-dev.1",
            "channel":"development","platform":"android","architecture":"arm64","package_format":"apk",
            "source_commit":"1"*40,"artifact_sha256":"2"*64,"artifact_size":12345,
            "evidence":{"sbom_sha256":"3"*64,"provenance_sha256":"4"*64},**patch}


def header(token=TOKEN):
    return {"Authorization":"Bearer "+token}


class MemoryStore:
    """Boundary double; not a substitute for PostgreSQL integration tests."""
    def __init__(self):
        self.rows = {}
        self.available = True

    def catalog(self):
        if not self.available:
            raise StorageUnavailable()
        return Catalog.from_path(CATALOG_PATH)

    def stage(self, value, subject):
        catalog = self.catalog()
        product = catalog.get(value.product_id)
        if product is None or value.platform not in product.platforms:
            raise UnknownProduct()
        key = (value.product_id,value.version,value.platform,value.architecture,value.package_format)
        if key in self.rows:
            row = self.rows[key]
            if row.manifest != value:
                raise SubmissionConflict()
            return row,False
        row = Submission(uuid4(),value,value.digest())
        self.rows[key] = row
        return row,True

    def get_submission(self, key):
        self.catalog()
        return next((r for r in self.rows.values() if r.id==key),None)


@pytest.fixture
def service():
    store = MemoryStore()
    with TestClient(create_app(store=store,publisher_auth=auth())) as client:
        yield client,store


def test_default_disables_publisher_and_requires_storage():
    with TestClient(create_app()) as c:
        assert c.post("/api/v1/publisher/submissions",json=manifest(),headers=header()).status_code == 404
    with pytest.raises(ValueError):
        create_app(publisher_auth=auth())


def test_database_without_publisher_config():
    with TestClient(create_app(store=MemoryStore())) as c:
        assert c.get("/api/v1/products").json()["total"] == 4
        assert c.post("/api/v1/publisher/submissions",json=manifest(),headers=header()).status_code == 404


def test_manifest_deterministic_and_strict():
    data = manifest()
    a = PackageManifest.from_bytes(json.dumps(data).encode())
    b = PackageManifest.from_bytes(json.dumps(dict(reversed(list(data.items()))),indent=2).encode())
    assert a == b and a.digest() == b.digest()
    assert a.digest() == hashlib.sha256(a.canonical_bytes()).hexdigest()


@pytest.mark.parametrize("patch",[
    {"schema_version":2},{"schema_version":True},{"schema_version":1.0},{"version":"00.2.0-dev.1"},{"product_id":"../evil"},{"version":"0.2.0"},{"version":"0.2.0-beta.1"},
    {"channel":"stable"},{"channel":"anchor"},{"package_format":"deb"},{"platform":"web"},
    {"architecture":"mips"},{"platform":"linux","package_format":"rpm","architecture":"universal"},
    {"artifact_sha256":"G"*64},{"artifact_size":0},{"artifact_size":True},{"artifact_size":20*1024**3+1},
    {"source_commit":"1"*39},{"evidence":{"sbom_sha256":"3"*64}},
    {"download_url":"https://example.test"},{"publisher":"Other"},{"admitted":True},
    {"installation_enabled":True},
])
def test_bad_manifest(patch):
    with pytest.raises(ValueError):
        PackageManifest.from_bytes(json.dumps(manifest(**patch)).encode())


def test_duplicates_and_nonfinite_manifest():
    for data in [b'{"schema_version":1,"schema_version":1}',b'{"schema_version":NaN}', b" "*(MAX_MANIFEST_BYTES+1)]:
        with pytest.raises(ValueError):
            PackageManifest.from_bytes(data)


def test_auth_file_permission_and_duplicates(tmp_path):
    path = tmp_path / "auth.json"
    path.write_text(json.dumps(configuration()))
    path.chmod(0o644)
    with pytest.raises(ValueError):
        PublisherAuth.from_file(path)
    path.chmod(0o600)
    assert PublisherAuth.from_file(path).authenticate(["Bearer "+TOKEN]).subject=="publisher"
    link=tmp_path/"link.json"
    link.symlink_to(path)
    with pytest.raises(OSError):
        PublisherAuth.from_file(link)
    data=configuration()
    data["principals"][1]["token_sha256"]=data["principals"][0]["token_sha256"]
    path.write_text(json.dumps(data))
    with pytest.raises(ValueError):
        PublisherAuth.from_file(path)


@pytest.mark.parametrize("value",["", "Basic "+TOKEN,"Bearer wrong","Bearer "+TOKEN+" ","Bearer "+"z"*43])
def test_unauthorized(service,value):
    c,store=service
    r=c.post("/api/v1/publisher/submissions",json=manifest(),headers={"Authorization":value})
    assert r.status_code==401 and not store.rows
    assert r.headers["WWW-Authenticate"]=="Bearer"


def test_duplicate_auth_headers_rejected(service):
    c,_=service
    assert c.post("/api/v1/publisher/submissions",json=manifest(),headers=[
        ("Authorization","Bearer "+TOKEN),("Authorization","Bearer "+TOKEN)]).status_code==401


def test_scope_and_product_boundary(service):
    c,store=service
    assert c.post("/api/v1/publisher/submissions",json=manifest(),headers=header(READ_TOKEN)).status_code==403
    assert c.post("/api/v1/publisher/submissions",json=manifest(),headers=header(OTHER_TOKEN)).status_code==403
    assert not store.rows
    r=c.post("/api/v1/publisher/submissions",json=manifest(),headers=header())
    assert r.status_code==201
    path="/api/v1/publisher/submissions/"+r.json()["id"]
    assert c.get(path).status_code==401
    assert c.get(path,headers=header(OTHER_TOKEN)).status_code==404
    assert c.get(path,headers=header(STAGE_TOKEN)).status_code==403
    assert c.get(path,headers=header(READ_TOKEN)).json()==r.json()
    assert "subject" not in r.json()


def test_idempotent_conflict_and_public_isolation(service):
    c,store=service
    before=c.get("/api/v1/products").json()
    r=c.post("/api/v1/publisher/submissions",json=manifest(),headers=header())
    assert r.status_code==201
    assert r.json()["status"]=="staged-unverified" and not r.json()["installation_enabled"]
    assert r.json()["distribution"]=="not-admitted"
    repeat=c.post("/api/v1/publisher/submissions",json=manifest(),headers=header())
    assert repeat.status_code==200 and repeat.json()==r.json() and len(store.rows)==1
    assert c.post("/api/v1/publisher/submissions",json=manifest(artifact_sha256="5"*64),headers=header()).status_code==409
    assert c.get("/api/v1/products").json()==before
    assert c.post("/api/v1/publisher/promote",json={},headers=header()).status_code==404
    assert c.get("/api/v1/downloads/launcher").status_code==404


def test_size_type_invalid_json_and_storage_outage(service):
    c,store=service
    assert c.post("/api/v1/publisher/submissions",content=b"x",headers=header()).status_code==415
    h={**header(),"Content-Type":"application/json"}
    assert c.post("/api/v1/publisher/submissions",content=b" "*(MAX_MANIFEST_BYTES+1),headers=h).status_code==413
    assert c.post("/api/v1/publisher/submissions",content=b"{",headers=h).status_code==422
    store.available=False
    assert c.get("/readyz").status_code==503
    assert c.get("/api/v1/products").status_code==503
    assert c.post("/api/v1/publisher/submissions",json=manifest(),headers=header()).status_code==503
    assert c.get("/healthz").status_code==200


def test_committed_schema_matches_contract():
    from pathlib import Path
    schema = Path("schemas/package-manifest-v1.json")
    assert json.loads(schema.read_text()) == PackageManifest.model_json_schema()


def test_duplicate_auth_config_key(tmp_path):
    p = tmp_path / "publisher.json"
    p.write_text('{"principals":[],"principals":'+json.dumps(configuration()["principals"])+'}')
    p.chmod(0o600)
    with pytest.raises(ValueError):
        PublisherAuth.from_file(p)
