# SPDX-License-Identifier: AGPL-3.0-or-later
import json
import hashlib
from time import time
from datetime import datetime, timezone
import pytest
from cryptography.hazmat.primitives.asymmetric.ed25519 import Ed25519PrivateKey
from cryptography.hazmat.primitives.serialization import Encoding, PublicFormat
from gc_store.assessment import Assessment, AssessmentPolicy, Statement, verify_assessment, check_revision
from gc_store.publisher_auth import PublisherAuth
from gc_store.trust import TrustFailure
from test_trust import fixture

VERIFIER="e"*43
ASSESSOR="f"*43
EXPIRED="g"*43
OTHER_VERIFIER="h"*43

def auth():
    from test_quarantine import qa
    config=qa().model_dump(mode="json")
    for name,token,products,scope,expiry in [
        ("verifier",VERIFIER,["launcher"],"trust:verify",int(time())+3600),
        ("assessor",ASSESSOR,["launcher"],"assessment:record",int(time())+3600),
        ("expired-verifier",EXPIRED,["launcher"],"trust:verify",1),
        ("other-verifier",OTHER_VERIFIER,["boards"],"trust:verify",int(time())+3600)]:
        config["principals"].append({"subject":name,"token_sha256":hashlib.sha256(token.encode()).hexdigest(),"products":products,"scopes":["submission:read",scope],"expires_at":expiry})
    return PublisherAuth.model_validate_json(json.dumps(config))

def authority(kind="ci-attestation",products=("launcher",)):
    key=Ed25519PrivateKey.generate()
    p=AssessmentPolicy.model_validate_json(json.dumps({"issuers":[{"key_id":"independent-assessor","public_key":key.public_key().public_bytes(Encoding.Raw,PublicFormat.Raw).hex(),"products":products,"kind":kind}]}))
    return key,p

def signed(manifest,key,**changes):
    now=int(time())
    stmt=Statement(type="goreecloud-development-assessment-v1",issuer="independent-assessor",kind="ci-attestation",
        product_id=manifest.product_id,manifest_sha256=manifest.digest(),artifact_sha256=manifest.artifact_sha256,
        source_commit=manifest.source_commit,report_sha256="a"*64,issued_at=now-30,expires_at=now+3600,verdict="pass").model_copy(update=changes)
    return Assessment(statement=stmt,signature=key.sign(stmt.canonical()).hex())

def test_signed_assessment_and_revision():
    m,*_=fixture()
    key,policy=authority()
    a=signed(m,key)
    assert verify_assessment(a,m,policy,set())==hashlib.sha256(bytes.fromhex(policy.issuers[0].public_key)).hexdigest()
    assert Assessment.parse(a.model_dump_json().encode())==a
    assert check_revision(None,a)
    assert not check_revision(a,a)
    with pytest.raises(TrustFailure): check_revision(a,signed(m,key,issued_at=a.statement.issued_at,verdict="fail"))
    failed=signed(m,key,issued_at=a.statement.issued_at+1,verdict="fail")
    assert check_revision(a,failed)
    with pytest.raises(TrustFailure): check_revision(failed,signed(m,key,issued_at=a.statement.issued_at+2))

@pytest.mark.parametrize("patch",[
    {"source_commit":"b"*40},{"artifact_sha256":"b"*64},{"manifest_sha256":"b"*64},
    {"product_id":"boards"},{"issuer":"unknown"},{"kind":"malware-scan"},
    {"issued_at":1,"expires_at":2},{"issued_at":4102444000,"expires_at":4102444800},
    {"issued_at":1,"expires_at":4102444800}])
def test_assessment_rejects_binding_and_time(patch):
    m,*_=fixture()
    key,policy=authority()
    with pytest.raises(TrustFailure): verify_assessment(signed(m,key,**patch),m,policy,set())

def test_assessment_rejects_wrong_key_role_and_malformed():
    m,*_=fixture()
    key,policy=authority()
    a=signed(m,key)
    for excluded in [{policy.issuers[0].public_key}]:
        with pytest.raises(TrustFailure): verify_assessment(a,m,policy,excluded)
    for p in [authority()[1],authority(products=("boards",))[1],authority(kind="malware-scan")[1]]:
        with pytest.raises(TrustFailure): verify_assessment(a,m,p,set())
    with pytest.raises(TrustFailure): verify_assessment(a.model_copy(update={"signature":"0"*128}),m,policy,set())
    with pytest.raises(TrustFailure): Assessment.parse(b'{"statement":{},"statement":{},"signature":"bad"}')

def test_expiring_independent_credentials():
    config=auth()
    assert config.authenticate(["Bearer "+VERIFIER]).permits("launcher","trust:verify")
    assert config.authenticate(["Bearer "+ASSESSOR]).permits("launcher","assessment:record")
    assert config.authenticate(["Bearer "+EXPIRED]) is None
    raw=config.model_dump(mode="json")
    for patch in [{"expires_at":None},{"scopes":["trust:verify","quarantine:review"]},{"scopes":["trust:verify","assessment:record"]}]:
        altered=json.loads(json.dumps(raw))
        principal=next(p for p in altered["principals"] if p["subject"]=="verifier")
        principal.update(patch)
        with pytest.raises(ValueError): PublisherAuth.model_validate_json(json.dumps(altered))
