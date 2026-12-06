# SPDX-License-Identifier: AGPL-3.0-or-later
import copy
import hashlib
import json
import os
import subprocess
from pathlib import Path
from uuid import uuid4

import pytest
from fastapi.testclient import TestClient
from gc_store.api import create_app, CATALOG_PATH
from gc_store.catalog import Catalog
from gc_store.custody import QuarantineStore
from gc_store.manifest import PackageManifest
from gc_store.inspection import inspect_sbom, canonical_report
from gc_store.apk_inspection import inspect_apk, parse_apksigner
from gc_store.quarantine import IntegrityMismatch
from gc_store.trust import TrustFailure
from test_publisher import manifest, header, OTHER_TOKEN
from test_quarantine import qa, upload, review
from test_postgres import DSN, database


def sha(raw): return hashlib.sha256(raw).hexdigest()


def fixture(artifact=b"synthetic fixture"):
    data=manifest(version="0.7.0-dev."+uuid4().hex,artifact_sha256=sha(artifact),artifact_size=len(artifact))
    bom={"bomFormat":"CycloneDX","specVersion":"1.6","version":1,
         "metadata":{"component":{"type":"application","name":data["product_id"],"version":data["version"],"bom-ref":"root","hashes":[{"alg":"SHA-256","content":data["artifact_sha256"]}]}},
         "components":[{"type":"library","name":"sample","version":"1.0","bom-ref":"lib","purl":"pkg:pypi/sample@1.0","licenses":[{"license":{"id":"MIT"}}]},
                       {"type":"library","name":"another","version":"2.0","bom-ref":"other"}],
         "dependencies":[{"ref":"root","dependsOn":["lib","other"]},{"ref":"lib","dependsOn":[]}]}
    return data,bom


def bound(data,bom):
    raw=json.dumps(bom).encode()
    data=copy.deepcopy(data)
    data["evidence"]["sbom_sha256"]=sha(raw)
    return PackageManifest.model_validate(data),raw


def test_real_sbom_content():
    data,bom=fixture()
    m,raw=bound(data,bom)
    result=inspect_sbom(m,raw)
    assert result["component_count"]==2 and result["dependency_edges"]==2
    assert result["components_missing_license"]==1 and result["components_missing_purl"]==1
    assert result["distinct_license_declarations"]==1
    assert result["state"]=="inventory-inspected" and result["installation_enabled"] is False
    assert result["distribution"]=="not-admitted"
    assert json.loads(canonical_report(result))==result
    with pytest.raises(IntegrityMismatch): inspect_sbom(m,raw+b" ")


@pytest.mark.parametrize("case",["version","artifact","root","duplicate","nested","dangling","self","duplicate-edge","license","purl","services","too-many","bad-type"])
def test_reject_invalid_sbom(case):
    data,bom=fixture()
    if case=="version":bom["specVersion"]="1.5"
    if case=="artifact":bom["metadata"]["component"]["hashes"][0]["content"]="0"*64
    if case=="root":bom["metadata"]["component"]["name"]="boards"
    if case=="duplicate":bom["components"][1]["bom-ref"]="lib"
    if case=="nested":bom["components"][0]["components"]=[]
    if case=="dangling":bom["dependencies"][0]["dependsOn"]=["unknown"]
    if case=="self":bom["dependencies"][0]["dependsOn"]=["root"]
    if case=="duplicate-edge":bom["dependencies"][0]["dependsOn"]=["lib","lib"]
    if case=="license":bom["components"][0]["licenses"]=[{"license":{"id":"MIT","name":"MIT"}}]
    if case=="purl":bom["components"][0]["purl"]="https://example.test"
    if case=="services":bom["services"]=[]
    if case=="too-many":bom["components"]=[{}]*2001
    if case=="bad-type":bom["version"]=True
    m,raw=bound(data,bom)
    with pytest.raises(TrustFailure):inspect_sbom(m,raw)


def output(cert="a"*64):
    return "Verifies\nVerified using v2 scheme (APK Signature Scheme v2): true\nVerified using v3 scheme (APK Signature Scheme v3): true\nNumber of signers: 1\nSigner #1 certificate SHA-256 digest: "+cert+"\n"


def test_apksigner_output_contract():
    assert parse_apksigner(output(),"a"*64)["v3_verified"]
    for raw in [output("b"*64),output().replace("signers: 1","signers: 2"),output().replace("v2): true","v2): false"),output()+output(),"Verifies"]:
        with pytest.raises(TrustFailure):parse_apksigner(raw,"a"*64)


def test_tool_pin_is_checked_before_execution(tmp_path):
    data,bom=fixture()
    m,_=bound(data,bom)
    jar=tmp_path/"tool.jar";jar.write_bytes(b"not a tool")
    with pytest.raises(TrustFailure):
        inspect_apk(m,b"synthetic fixture",java=Path("/nonexistent"),jar=jar,jar_sha256="0"*64,certificate_sha256="a"*64)


@pytest.mark.skipif(not DSN,reason="explicit disposable PostgreSQL service required")
def test_persisted_sbom_inspection(database):
    database.seed(Catalog.from_path(CATALOG_PATH))
    m,raw=bound(*fixture())
    artifact=b"synthetic fixture"
    provenance=b"synthetic provenance"
    m=m.model_copy(update={"evidence":m.evidence.model_copy(update={"provenance_sha256":sha(provenance)})})
    with TestClient(create_app(store=QuarantineStore(DSN),publisher_auth=qa(),quarantine_enabled=True)) as c:
        response=c.post("/api/v1/publisher/submissions",json=m.model_dump(mode="json"),headers=header())
        assert response.status_code==201
        key=response.json()["id"]
        path=f"/api/v1/publisher/submissions/{key}/inspection/sbom"
        assert c.get(path).status_code==401
        assert c.get(path,headers=header(OTHER_TOKEN)).status_code==404
        assert c.get(path,headers=header()).status_code==409
        for kind,content in [("artifact",artifact),("sbom",raw),("provenance",provenance)]:
            assert upload(c,key,kind,content).status_code==201
        assert review(c,key).status_code==201
        result=c.get(path,headers=header())
        assert result.status_code==200,result.text
        assert result.json()=={"submission_id":key,**inspect_sbom(m,raw)}
        assert c.get("/api/v1/products/launcher").json()["distribution"]=="not-admitted"


@pytest.mark.skipif(not os.environ.get("GC_STORE_TEST_ANDROID_SDK"),reason="explicit local Android SDK fixture qualification required")
def test_real_android_sdk_signature(tmp_path):
    sdk=Path(os.environ["GC_STORE_TEST_ANDROID_SDK"])
    java=Path(os.environ["GC_STORE_TEST_JAVA"]).resolve()
    keytool=java.with_name("keytool")
    build=sdk/"build-tools/36.0.0"
    jar=build/"lib/apksigner.jar"
    manifest_xml=tmp_path/"AndroidManifest.xml"
    manifest_xml.write_text('<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="com.example.gcfixture" android:versionCode="1" android:versionName="1.0"><uses-sdk android:minSdkVersion="24" android:targetSdkVersion="36"/><application android:hasCode="false"/></manifest>')
    unsigned=tmp_path/"unsigned.apk";signed=tmp_path/"signed.apk";keystore=tmp_path/"synthetic.p12"
    def run(args):return subprocess.run([str(x) for x in args],check=True,capture_output=True,timeout=60)
    run([build/"aapt2","link","-I",sdk/"platforms/android-36/android.jar","--manifest",manifest_xml,"-o",unsigned])
    run([keytool,"-genkeypair","-alias","fixture","-keyalg","RSA","-keysize","2048","-validity","2","-dname","CN=Synthetic Test Only","-storetype","PKCS12","-keystore",keystore,"-storepass","fixture-only","-keypass","fixture-only"])
    cert=run([keytool,"-exportcert","-alias","fixture","-keystore",keystore,"-storepass","fixture-only"]).stdout
    run([java,"-jar",jar,"sign","--ks",keystore,"--ks-key-alias","fixture","--ks-pass","pass:fixture-only","--key-pass","pass:fixture-only","--v4-signing-enabled","false","--out",signed,unsigned])
    artifact=signed.read_bytes()
    m,_=bound(*fixture(artifact))
    kwargs={"java":java,"jar":jar,"jar_sha256":sha(jar.read_bytes()),"certificate_sha256":sha(cert)}
    report=inspect_apk(m,artifact,**kwargs)
    assert report["v2_verified"] and report["certificate_sha256"]==sha(cert)
    assert report["distribution"]=="not-admitted"
    with pytest.raises(TrustFailure):inspect_apk(m,artifact,**{**kwargs,"certificate_sha256":"0"*64})
    tampered=bytes([artifact[0]^1])+artifact[1:]
    tampered_m,_=bound(*fixture(tampered))
    with pytest.raises(TrustFailure):inspect_apk(tampered_m,tampered,**kwargs)
    raw=unsigned.read_bytes()
    unsigned_m,_=bound(*fixture(raw))
    with pytest.raises(TrustFailure):inspect_apk(unsigned_m,raw,**kwargs)
