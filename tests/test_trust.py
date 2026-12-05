# SPDX-License-Identifier: AGPL-3.0-or-later
import base64
import hashlib
import json
from datetime import datetime, timedelta, timezone
from uuid import uuid4

import pytest
from cryptography.hazmat.primitives.asymmetric.ed25519 import Ed25519PrivateKey
from cryptography.hazmat.primitives.serialization import Encoding, PublicFormat
from fastapi.testclient import TestClient
from securesystemslib.signer import CryptoSigner
from tuf.api.metadata import Metadata, Root, Timestamp, Snapshot, Targets, MetaFile, TargetFile, Role

from gc_store.api import CATALOG_PATH, create_app
from gc_store.catalog import Catalog
from gc_store.custody import QuarantineStore
from gc_store.manifest import PackageManifest
from gc_store.trust import Bundle, Policy, TrustFailure, verify_bundle, statement_bytes, target_prefix
from test_postgres import database, DSN
from test_publisher import header, manifest
from test_quarantine import qa, upload, review


def digest(data):
    return hashlib.sha256(data).hexdigest()


def encoded(data):
    return base64.b64encode(data).decode("ascii")


def fixture(*, expired=False, reused=False, extra_target=False, builder_product="launcher",
            wrong_statement=False, wrong_signature=False, old_timestamp=False,
            bad_snapshot_hash=False, missing_target_hash=False, long_timestamp=False):
    now=datetime.now(timezone.utc).replace(microsecond=0)
    keys={role:CryptoSigner.generate_ed25519() for role in ("root","timestamp","snapshot","targets")}
    if reused:
        keys["targets"]=keys["timestamp"]
    builder=Ed25519PrivateKey.generate()
    artifact=b"synthetic package bytes - not executable"
    sbom=b'{"fixture":"synthetic SBOM"}'
    data=manifest(version="0.4.0-dev."+uuid4().hex,artifact_size=len(artifact),
        artifact_sha256=digest(artifact),evidence={"sbom_sha256":digest(sbom),"provenance_sha256":"0"*64})
    m=PackageManifest.model_validate(data)
    raw=statement_bytes(m,"builder-one")
    stmt=json.loads(raw)
    if wrong_statement:
        stmt["source_commit"]="f"*40
    signature=builder.sign(raw).hex()
    if wrong_signature:
        signature="0"*128
    provenance=json.dumps({"builder":"builder-one","statement":stmt,"signature":signature},sort_keys=True).encode()
    data["evidence"]["provenance_sha256"]=digest(provenance)
    m=PackageManifest.model_validate(data)
    blobs={"artifact":artifact,"sbom":sbom,"provenance":provenance}
    expiry=now+timedelta(days=1)
    root=Metadata(Root(version=1,expires=expiry,
        keys={s.public_key.keyid:s.public_key for s in keys.values()},
        roles={name:Role([s.public_key.keyid],1) for name,s in keys.items()}))
    root.sign(keys["root"])
    root_bytes=root.to_bytes()
    targets_data={target_prefix(m)+"/manifest.json":m.canonical_bytes(),
                  **{target_prefix(m)+"/"+k:v for k,v in blobs.items()}}
    if extra_target:
        targets_data["unrelated"]=b"x"
    targets=Metadata(Targets(version=3,expires=expiry,targets={
        name:TargetFile(len(value),{"sha256":digest(value)},name) for name,value in targets_data.items()}))
    if missing_target_hash:
        targets.signed.targets[target_prefix(m)+"/artifact"].hashes={"sha512":hashlib.sha512(artifact).hexdigest()}
    targets.sign(keys["targets"])
    target_bytes=targets.to_bytes()
    snapshot=Metadata(Snapshot(version=4,expires=expiry,meta={"targets.json":MetaFile(3,len(target_bytes),{"sha256":digest(target_bytes)})}))
    snapshot.sign(keys["snapshot"])
    snapshot_bytes=snapshot.to_bytes()
    timestamp=Metadata(Timestamp(version=1 if old_timestamp else 5,
        expires=now-timedelta(seconds=1) if expired else now+timedelta(days=3) if long_timestamp else expiry,
        snapshot_meta=MetaFile(4,len(snapshot_bytes),{"sha256":"0"*64 if bad_snapshot_hash else digest(snapshot_bytes)})))
    timestamp.sign(keys["timestamp"])
    bundle=Bundle(root=encoded(root_bytes),timestamp=encoded(timestamp.to_bytes()),snapshot=encoded(snapshot_bytes),targets=encoded(target_bytes))
    policy=Policy.model_validate_json(json.dumps({
        "root_sha256":digest(root_bytes),"floors":{"root":1,"timestamp":2,"snapshot":4,"targets":3},
        "builders":[{"key_id":"builder-one","public_key":builder.public_key().public_bytes(Encoding.Raw,PublicFormat.Raw).hex(),"products":[builder_product]}]}))
    return m,blobs,bundle,policy,now


def test_valid_signed_bundle():
    m,blobs,bundle,policy,now=fixture()
    report=verify_bundle(m,blobs,bundle,policy,now=now)
    assert report["status"]=="development-evidence-verified"
    assert report["distribution"]=="not-admitted"
    assert report["installation_enabled"] is False
    assert report["builder"]=="builder-one"
    assert report["metadata_versions"]=={"root":1,"timestamp":5,"snapshot":4,"targets":3}
    assert "platform-signature" in report["unverified"]
    assert Bundle.parse(bundle.model_dump_json().encode())==bundle


@pytest.mark.parametrize("option",[
    {"expired":True},{"reused":True},{"extra_target":True},{"builder_product":"boards"},
    {"wrong_statement":True},{"wrong_signature":True},{"old_timestamp":True},
    {"bad_snapshot_hash":True},{"missing_target_hash":True},{"long_timestamp":True},
])
def test_reject_invalid_signed_bundle(option):
    m,blobs,bundle,policy,now=fixture(**option)
    with pytest.raises(TrustFailure):
        verify_bundle(m,blobs,bundle,policy,now=now)


def test_root_pin_and_corrupt_artifact():
    m,blobs,bundle,policy,now=fixture()
    with pytest.raises(TrustFailure):
        verify_bundle(m,blobs,bundle,policy.model_copy(update={"root_sha256":"0"*64}),now=now)
    with pytest.raises(TrustFailure):
        verify_bundle(m,{**blobs,"artifact":b"corrupt"},bundle,policy,now=now)
    with pytest.raises(TrustFailure):
        verify_bundle(m,{"artifact":blobs["artifact"]},bundle,policy,now=now)


def test_tampered_metadata_and_bundle_parsing():
    m,blobs,bundle,policy,now=fixture()
    timestamp=json.loads(base64.b64decode(bundle.timestamp))
    timestamp["signatures"][0]["sig"]="0"*128
    changed=bundle.model_copy(update={"timestamp":encoded(json.dumps(timestamp).encode())})
    with pytest.raises(TrustFailure):
        verify_bundle(m,blobs,changed,policy,now=now)
    for invalid in [b'{"root":"a","root":"b"}',b'{}',b'[]',b'x'*(512*1024+1)]:
        with pytest.raises(TrustFailure):
            Bundle.parse(invalid)
    with pytest.raises(TrustFailure):
        verify_bundle(m,blobs,bundle.model_copy(update={"root":"!!!"}),policy,now=now)


def test_policy_file_and_disabled_mode(tmp_path):
    m,blobs,bundle,policy,now=fixture()
    p=tmp_path/"policy.json"
    p.write_text(policy.model_dump_json())
    p.chmod(0o600)
    assert Policy.from_file(p)==policy
    p.chmod(0o666)
    with pytest.raises(TrustFailure):
        Policy.from_file(p)
    with pytest.raises(ValueError):
        create_app(trust_policy=policy)
    with TestClient(create_app()) as c:
        assert c.post(f"/api/v1/publisher/submissions/{uuid4()}/trust/verify",json=bundle.model_dump()).status_code==404


@pytest.mark.skipif(not DSN,reason="explicit disposable PostgreSQL service required")
def test_real_custody_trust_endpoint(database):
    database.seed(Catalog.from_path(CATALOG_PATH))
    m,blobs,bundle,policy,now=fixture()
    store=QuarantineStore(DSN)
    with TestClient(create_app(store=store,publisher_auth=qa(),quarantine_enabled=True,trust_policy=policy)) as c:
        staged=c.post("/api/v1/publisher/submissions",json=m.model_dump(mode="json"),headers=header())
        assert staged.status_code==201,staged.text
        key=staged.json()["id"]
        path=f"/api/v1/publisher/submissions/{key}/trust/verify"
        assert c.post(path,json=bundle.model_dump()).status_code==401
        assert c.post(path,json=bundle.model_dump(),headers=header()).status_code==409
        for kind,data in blobs.items():
            assert upload(c,key,kind,data).status_code==201
        assert review(c,key).status_code==201
        result=c.post(path,json=bundle.model_dump(),headers=header())
        assert result.status_code==200,result.text
        assert result.json()["submission_id"]==key
        assert result.json()["distribution"]=="not-admitted"
        assert c.get("/api/v1/products/launcher").json()["distribution"]=="not-admitted"
        assert c.get("/api/v1/downloads/launcher").status_code==404
        assert c.post(path,json={**bundle.model_dump(),"root":"!!!"},headers=header()).status_code==422
