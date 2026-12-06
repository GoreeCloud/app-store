# SPDX-License-Identifier: AGPL-3.0-or-later
"""Bounded local inspection profile, not a full CycloneDX schema or license audit."""
import hashlib
import json
import re
from .manifest import PackageManifest
from .quarantine import validate_bytes
from .trust import strict_json, TrustFailure

MAX_SBOM=1024*1024
MAX_COMPONENTS=2000
MAX_EDGES=20000
PROFILE="cyclonedx-1.6-flat-inventory-v1"


def digest(data:bytes)->str:
    return hashlib.sha256(data).hexdigest()


def canonical_report(value:dict)->bytes:
    return json.dumps(value,sort_keys=True,separators=(",",":"),ensure_ascii=True).encode("ascii")


def text(value,limit=256):
    if not isinstance(value,str) or not 1<=len(value)<=limit or any(ord(c)<32 or ord(c)==127 for c in value):
        raise TrustFailure("invalid inventory text")
    return value


def obj(value):
    if not isinstance(value,dict):
        raise TrustFailure("invalid inventory object")
    return value


def items(value,limit):
    if not isinstance(value,list) or len(value)>limit:
        raise TrustFailure("invalid inventory collection")
    return value


def inspect_sbom(manifest:PackageManifest, raw:bytes)->dict:
    validate_bytes(manifest,"sbom",raw)
    bom=obj(strict_json(raw,MAX_SBOM))
    if bom.get("bomFormat")!="CycloneDX" or bom.get("specVersion")!="1.6" or type(bom.get("version")) is not int or bom["version"]<1:
        raise TrustFailure("unsupported SBOM profile")
    # Do not silently ignore alternate component inventories.
    if any(k in bom for k in ("services","externalDefinitions","formulation")):
        raise TrustFailure("unsupported alternate inventory")
    root=obj(obj(bom.get("metadata")).get("component"))
    if root.get("type")!="application" or root.get("name")!=manifest.product_id or root.get("version")!=manifest.version:
        raise TrustFailure("SBOM root identity mismatch")
    hashes=items(root.get("hashes"),32)
    sha256=[obj(h).get("content") for h in hashes if obj(h).get("alg")=="SHA-256"]
    if sha256!=[manifest.artifact_sha256]:
        raise TrustFailure("SBOM root artifact binding mismatch")
    components=items(bom.get("components"),MAX_COMPONENTS)
    refs=set()
    purls=set()
    missing_purl=0
    missing_license=0
    declared_licenses=set()
    for index,c in enumerate([root,*components]):
        c=obj(c)
        if any(k in c for k in ("components","pedigree","evidence")):
            raise TrustFailure("unsupported nested inventory")
        ref=text(c.get("bom-ref"))
        if ref in refs or ref.startswith("urn:cdx:"):
            raise TrustFailure("invalid or duplicate component reference")
        refs.add(ref)
        text(c.get("type"),64)
        text(c.get("name"))
        text(c.get("version"),128)
        if not index:
            continue
        if "purl" in c:
            purl=text(c["purl"],512)
            # Shape and uniqueness only, not full Package URL canonical validation.
            if re.fullmatch(r"pkg:[a-z][a-z0-9.+-]*/[^\s?#]+",purl) is None or purl in purls:
                raise TrustFailure("invalid or duplicate package URL")
            purls.add(purl)
        else:
            missing_purl+=1
        licenses=items(c.get("licenses",[]),32)
        if not licenses:
            missing_license+=1
        for entry in licenses:
            entry=obj(entry)
            if set(entry)=={"expression"}:
                declared_licenses.add(text(entry["expression"]))
            elif set(entry)=={"license"}:
                license_obj=obj(entry["license"])
                labels=[license_obj[k] for k in ("id","name") if k in license_obj]
                if len(labels)!=1:
                    raise TrustFailure("invalid license declaration")
                declared_licenses.add(text(labels[0]))
            else:
                raise TrustFailure("unsupported license declaration")
    seen=set()
    edges=0
    for entry in items(bom.get("dependencies",[]),MAX_COMPONENTS+1):
        entry=obj(entry)
        if set(entry)-{"ref","dependsOn"}:
            raise TrustFailure("unsupported dependency relation")
        ref=text(entry.get("ref"))
        if ref not in refs or ref in seen:
            raise TrustFailure("unknown or duplicate dependency reference")
        seen.add(ref)
        targets=items(entry.get("dependsOn",[]),MAX_COMPONENTS+1)
        unique=set()
        for target in targets:
            target=text(target)
            if target not in refs or target in unique or target==ref:
                raise TrustFailure("invalid dependency target")
            unique.add(target)
        edges+=len(unique)
        if edges>MAX_EDGES:
            raise TrustFailure("dependency limit exceeded")
    return {"profile":PROFILE,"manifest_sha256":manifest.digest(),"sbom_sha256":digest(raw),
            "artifact_sha256":manifest.artifact_sha256,"component_count":len(components),
            "dependency_edges":edges,"components_missing_purl":missing_purl,
            "components_missing_license":missing_license,"distinct_license_declarations":len(declared_licenses),
            "state":"inventory-inspected","distribution":"not-admitted","installation_enabled":False,
            "unverified":["inventory-completeness","license-rights","vulnerabilities","malware","release-admission"]}
