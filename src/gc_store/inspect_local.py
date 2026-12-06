# SPDX-License-Identifier: AGPL-3.0-or-later
"""Explicit offline inspection CLI. Outputs canonical report JSON, never publishes."""
import argparse
from pathlib import Path
from .manifest import PackageManifest, MAX_MANIFEST_BYTES
from .inspection import inspect_sbom, canonical_report, MAX_SBOM
from .apk_inspection import inspect_apk, bounded_file
from .quarantine import MAX_ARTIFACT, IntegrityMismatch
from .trust import TrustFailure


def main():
    parser=argparse.ArgumentParser()
    sub=parser.add_subparsers(dest="command",required=True)
    for command in ("sbom","apk"):
        p=sub.add_parser(command)
        p.add_argument("--manifest",required=True,type=Path)
        p.add_argument("--input",required=True,type=Path)
        if command=="apk":
            p.add_argument("--java",required=True,type=Path)
            p.add_argument("--apksigner-jar",required=True,type=Path)
            p.add_argument("--jar-sha256",required=True)
            p.add_argument("--certificate-sha256",required=True)
    a=parser.parse_args()
    try:
        m=PackageManifest.from_bytes(bounded_file(a.manifest,MAX_MANIFEST_BYTES))
        raw=bounded_file(a.input,MAX_SBOM if a.command=="sbom" else MAX_ARTIFACT)
        report=inspect_sbom(m,raw) if a.command=="sbom" else inspect_apk(m,raw,java=a.java,jar=a.apksigner_jar,
            jar_sha256=a.jar_sha256,certificate_sha256=a.certificate_sha256)
    except (OSError,ValueError,IntegrityMismatch,TrustFailure):
        parser.exit(1,"Inspection refused; no release authorization.\n")
    import sys
    sys.stdout.buffer.write(canonical_report(report)+b"\n")


if __name__=="__main__":
    main()
