# SPDX-License-Identifier: AGPL-3.0-or-later
"""Operator-only APK signature check using a pinned Android SDK apksigner JAR.

Never called by the HTTP service. Use a disposable isolated worker, not a production host.
"""
import hashlib
import os
import re
import subprocess
import stat
import tempfile
from pathlib import Path
from .manifest import PackageManifest
from .quarantine import validate_bytes
from .trust import TrustFailure

MAX_TOOL=32*1024*1024
MAX_OUTPUT=128*1024
HEX=re.compile(r"[0-9a-f]{64}")


def bounded_file(path:Path, maximum:int)->bytes:
    fd=os.open(path,os.O_RDONLY|os.O_NOFOLLOW|os.O_NONBLOCK)
    with os.fdopen(fd,"rb") as f:
        if not stat.S_ISREG(os.fstat(f.fileno()).st_mode):
            raise TrustFailure("regular file required")
        value=f.read(maximum+1)
    if not value or len(value)>maximum:
        raise TrustFailure("file exceeds inspection profile")
    return value


def parse_apksigner(output:str, expected_cert:str)->dict:
    if not HEX.fullmatch(expected_cert):
        raise TrustFailure("invalid certificate pin")
    lines=output.splitlines()
    def one(pattern):
        matches=[m.group(1) for line in lines if (m:=re.fullmatch(pattern,line))]
        if len(matches)!=1:
            raise TrustFailure("ambiguous signature verifier output")
        return matches[0]
    if lines.count("Verifies")!=1:
        raise TrustFailure("verification result missing")
    count=one(r"Number of signers: ([0-9]+)")
    cert=one(r"Signer #1 certificate SHA-256 digest: ([0-9a-f]{64})")
    v2=one(r"Verified using v2 scheme \(APK Signature Scheme v2\): (true|false)")
    v3=one(r"Verified using v3 scheme \(APK Signature Scheme v3\): (true|false)")
    if count!="1" or cert!=expected_cert or v2!="true":
        raise TrustFailure("APK signer or signature scheme mismatch")
    if any(line.startswith("Signer #") and not line.startswith("Signer #1 ") for line in lines):
        raise TrustFailure("unexpected signer")
    return {"certificate_sha256":cert,"v2_verified":True,"v3_verified":v3=="true"}


def inspect_apk(manifest:PackageManifest, artifact:bytes, *, java:Path, jar:Path,
                jar_sha256:str, certificate_sha256:str)->dict:
    if manifest.platform!="android" or manifest.package_format!="apk":
        raise TrustFailure("APK target required")
    validate_bytes(manifest,"artifact",artifact)
    if not java.is_absolute() or not jar.is_absolute() or not HEX.fullmatch(jar_sha256) or not HEX.fullmatch(certificate_sha256):
        raise TrustFailure("explicit tool and certificate pins required")
    tool=bounded_file(jar,MAX_TOOL)
    if hashlib.sha256(tool).hexdigest()!=jar_sha256:
        raise TrustFailure("apksigner JAR pin mismatch")
    # Copy the exact checked bytes into private staging. The JVM is operator-trusted.
    with tempfile.TemporaryDirectory(prefix="gc-apk-check-") as tmp:
        work=Path(tmp)
        (work/"apksigner.jar").write_bytes(tool)
        (work/"artifact.apk").write_bytes(artifact)
        # No inherited credentials, JVM flags or network configuration. No shell.
        env={"PATH":"/usr/bin:/bin","HOME":tmp,"LANG":"C.UTF-8","LC_ALL":"C.UTF-8","TMPDIR":tmp}
        command=[str(java),"-Xmx256m","-Djava.io.tmpdir="+tmp,"-jar",str(work/"apksigner.jar"),
                 "verify","--verbose","--print-certs","-Werr",str(work/"artifact.apk")]
        # File-size limit for diagnostic output, with a separate child process group.
        import resource
        def limits():
            resource.setrlimit(resource.RLIMIT_FSIZE,(MAX_OUTPUT,MAX_OUTPUT))
            resource.setrlimit(resource.RLIMIT_CPU,(20,20))
            resource.setrlimit(resource.RLIMIT_CORE,(0,0))
        try:
            with (work/"stdout").open("wb") as out,(work/"stderr").open("wb") as err:
                run=subprocess.run(command,cwd=tmp,env=env,stdin=subprocess.DEVNULL,stdout=out,stderr=err,
                                   timeout=30,check=False,start_new_session=True,preexec_fn=limits)
            if run.returncode!=0 or (work/"stderr").stat().st_size:
                raise TrustFailure("APK verification failed")
            result=parse_apksigner(bounded_file(work/"stdout",MAX_OUTPUT).decode("utf-8"),certificate_sha256)
        except (OSError,UnicodeError,subprocess.SubprocessError):
            raise TrustFailure("APK tool unavailable or verification failed") from None
    return {"profile":"android-apksigner-single-v2-v1","manifest_sha256":manifest.digest(),
            "artifact_sha256":manifest.artifact_sha256,"tool_sha256":jar_sha256,**result,
            "state":"native-signature-inspected","distribution":"not-admitted","installation_enabled":False,
            "unverified":["android-package-identity","key-lineage","production-key-enrollment","malware","release-admission"]}
