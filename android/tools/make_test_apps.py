"""Makes small made-up apps for the install tests.

They hold no code. The keys are new on every run and go away with the temporary folder. They are test
builds on purpose, so that the test can put a file into an app's own folder and look for it later.

    python android/tools/make_test_apps.py ANDROID_SDK FOLDER
"""
import json
import re
import shutil
import subprocess
import sys
import tempfile
from hashlib import sha256
from pathlib import Path

SAMPLE = "com.goreecloud.appstore.sample"
PASSWORD = "only-for-made-up-apps"
MANIFEST = """<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="{id}" android:versionCode="{code}" android:versionName="{code}.0">
  <uses-sdk android:minSdkVersion="{oldest}" android:targetSdkVersion="36"/>
  {declares}
  {asks}
  <application android:label="Store Sample" android:hasCode="false" android:allowBackup="false" android:debuggable="true">
    {icon}
  </application>
</manifest>
"""
ICON = """<activity android:name="android.app.Activity" android:exported="true">
      <intent-filter><action android:name="android.intent.action.MAIN"/><category android:name="android.intent.category.LAUNCHER"/></intent-filter>
    </activity>"""
# Older signed lists left out the app's actual signature-only declaration; the name alone is not enough.
OWN = SAMPLE + ".DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"
# Without an icon on the home screen, so Android hides it from the store.
UNSEEN = SAMPLE + ".unseen"
# name: (app, version, key, permissions, oldest Android)
APPS = {
    "first": (SAMPLE, 1, "maker", [], 31),
    "second": (SAMPLE, 2, "maker", ["android.permission.VIBRATE", OWN], 31),
    "same-prefix-undeclared": (SAMPLE, 2, "maker", [OWN], 31),
    "same-prefix-normal": (SAMPLE, 2, "maker", [OWN], 31),
    "second-by-a-stranger": (SAMPLE, 2, "stranger", ["android.permission.VIBRATE"], 31),
    "for-a-later-android": (SAMPLE, 3, "maker", [], 99),
    "another-app": (SAMPLE + ".other", 2, "maker", [], 31),
    "unseen": (UNSEEN, 1, "maker", [], 31),
    "unseen-by-a-stranger": (UNSEEN, 2, "stranger", [], 31),
}


def run(*command):
    return subprocess.run([str(part) for part in command], check=True, capture_output=True, text=True).stdout


def main(sdk, out):
    tools = sdk / "build-tools" / "36.0.0"
    platform = sdk / "platforms" / "android-37.1" / "android.jar"
    shutil.rmtree(out, ignore_errors=True)
    out.mkdir(parents=True)
    facts = {}
    with tempfile.TemporaryDirectory() as name:
        work = Path(name)
        for key in {app[2] for app in APPS.values()}:
            run("keytool", "-genkeypair", "-noprompt", "-alias", "app", "-keystore", work / f"{key}.p12", "-storetype", "PKCS12",
                "-storepass", PASSWORD, "-keyalg", "RSA", "-keysize", "2048", "-validity", "30", "-dname", f"CN=Made-up {key}")
        for label, (app, code, key, asks, oldest) in APPS.items():
            words = "".join(f'<uses-permission android:name="{one}"/>' for one in asks)
            # "second" really declares a signature-only permission. The two negative cases either
            # request the same name with no declaration, or declare it with normal protection.
            protection = {"second": "signature", "same-prefix-normal": "normal"}.get(label)
            declares = f'<permission android:name="{OWN}" android:protectionLevel="{protection}"/>' if protection else ""
            (work / "AndroidManifest.xml").write_text(MANIFEST.format(id=app, code=code, asks=words, declares=declares, oldest=oldest, icon="" if app == UNSEEN else ICON))
            run(tools / "aapt2", "link", "--manifest", work / "AndroidManifest.xml", "-I", platform, "-o", work / "plain.apk")
            run(tools / "zipalign", "-f", "4", work / "plain.apk", work / "even.apk")
            run(tools / "apksigner", "sign", "--ks", work / f"{key}.p12", "--ks-pass", f"pass:{PASSWORD}", "--min-sdk-version", "31",
                "--v4-signing-enabled", "false", "--out", out / f"{label}.apk", work / "even.apk")
            seen = run(tools / "apksigner", "verify", "--min-sdk-version", "31", "--print-certs", out / f"{label}.apk")
            (signer,) = set(re.findall(r"certificate SHA-256 digest: ([0-9a-f]{64})", seen))
            data = (out / f"{label}.apk").read_bytes()
            facts[label] = {"id": app, "code": code, "signer": signer, "sha256": sha256(data).hexdigest(), "size": len(data), "permissions": [one for one in asks if not (label == "second" and one == OWN)]}
    (out / "apps.json").write_text(json.dumps(facts, indent=1))
    print(f"{len(facts)} made-up apps")


if __name__ == "__main__":
    main(Path(sys.argv[1]), Path(sys.argv[2]))
