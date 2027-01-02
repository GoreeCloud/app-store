import contextlib
import hashlib
import io
import json
import os
import tempfile
import unittest
import zipfile
from datetime import date
from pathlib import Path

from tuf.api.exceptions import DownloadError, RepositoryError

from store import publish
from store.publish import Refused, freshen, judge, make_list, new_key, newest, read_badging, sign_root, signer_for, tidy
from store.trust import enroll, inspect_catalog

OWN = "ab" * 32
PNG = b"\x89PNG\r\n\x1a\n" + b"picture"
BADGING = """package: name='example.app' versionCode='{code}' versionName='1.{code}' platformBuildVersionName='17'
uses-permission: name='android.permission.INTERNET'
uses-permission: name='example.app.OWN'
uses-permission: name='android.permission.INTERNET'
application-label:'{label}'
application-label-de:'Beispiel'
{more}"""
ENTRY = {"id": "example.app", "name": "Example", "signer": OWN, "summary": "Does one thing", "license": "MIT",
         "source": "https://github.com/GoreeCloud/example", "notes": {"2": "Fewer steps."}}


class PublishTests(unittest.TestCase):
    def setUp(self):
        # The files made here must not depend on how the computer is set up.
        self.addCleanup(os.umask, os.umask(0o022))
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.home = Path(folder.name)
        self.site, self.apks, self.tools, self.icons, self.keys = (self.home / name for name in ("site", "apks", "tools", "icons", "keys"))
        for path in (self.site, self.apks, self.tools, self.icons, self.keys):
            path.mkdir(mode=0o700)
        self.main_key, self.list_key, self.fresh_key = signer_for(new_key()), new_key(), new_key()
        for name, key in (("catalog", self.list_key), ("fresh", self.fresh_key)):
            (self.keys / f"{name}.pem").write_bytes(publish.key_file(key))
            (self.keys / f"{name}.pem").chmod(0o600)
        self.root = sign_root(self.main_key, signer_for(self.list_key).public_key, signer_for(self.fresh_key).public_key, 1, publish.later(400))
        (self.site / "1.root.json").write_bytes(self.root)
        (self.icons / "example.app.png").write_bytes(PNG)
        # Stand-ins for Android's tools: they repeat what lies beside the file.
        for name, ending in (("aapt2", "facts"), ("apksigner", "keys")):
            (self.tools / name).write_text(f'#!/bin/sh\nfor last; do :; done\nexec cat "$last.{ending}"\n')
            (self.tools / name).chmod(0o700)
        self.apps = self.home / "apps.json"
        self.plan()

    def plan(self, *entries, **top):
        self.apps.write_text(json.dumps({"apps": list(entries) or [ENTRY], **top}))

    def app(self, code=1, label="Example", more="", signers=(OWN,), inside=b"code", name=None):
        path = self.apks / (name or f"example-{code}.apk")
        with zipfile.ZipFile(path, "w") as archive:
            archive.writestr("classes.dex", inside + str(code).encode())
        Path(f"{path}.facts").write_text(BADGING.format(code=code, label=label, more=more))
        Path(f"{path}.keys").write_text("".join(f"Signer #1 certificate SHA-256 digest: {key}\n" for key in signers))
        return path

    def run_it(self, action, *more):
        out, err = io.StringIO(), io.StringIO()
        with contextlib.redirect_stdout(out), contextlib.redirect_stderr(err):
            if action == "fresh":
                code = publish.main(["fresh", "--key", str(self.keys / "fresh.pem"), "--site", str(self.site)])
            else:
                extra = ["--icons", str(self.icons), "--keys", str(self.keys), "--site", str(self.site)] if action == "list" else []
                code = publish.main([action, "--apps", str(self.apps), "--apks", str(self.apks), "--tools", str(self.tools), *extra, *more])
        return code, out.getvalue() + err.getvalue()

    def as_a_phone(self):
        """Reads the public folder with the same rules as a phone that knows only the first root."""
        state = self.home / "phone"
        if not state.exists():
            enroll(state, self.site / "1.root.json", hashlib.sha256(self.root).hexdigest())
        catalog, = [p for p in self.site.glob("*.catalog.json") if self.is_current(p)]
        return inspect_catalog(state, self.site, catalog)

    def is_current(self, path):
        _, targets, _ = publish.open_list(self.site, newest(self.site, "snapshot"))
        return path.name.startswith(targets.signed.targets["catalog.json"].hashes["sha256"])

    def test_a_phone_accepts_what_was_published(self):
        apk = self.app(2)
        self.assertEqual(self.run_it("list")[0], 0)
        with self.assertRaises(DownloadError):
            self.as_a_phone()  # signed, but not public before it is named as the newest
        self.assertEqual(self.run_it("fresh"), (0, "List 1 is the newest, for the next 7 days.\n"))
        app, = self.as_a_phone()
        self.assertEqual((app.details["code"], app.details["notes"], app.details["test_key"]), (2, "Fewer steps.", False))
        self.assertEqual(app.details["permissions"], ["android.permission.INTERNET", "example.app.OWN"],
                         "all requested permissions, including names in the app's namespace, named once")
        self.assertEqual((self.site / f"{app.details['sha256']}.apk").read_bytes(), apk.read_bytes())
        self.assertEqual((self.site / f"{app.details['icon']}.png").read_bytes(), PNG)
        self.assertFalse([p.name for p in self.site.iterdir() if p.stat().st_mode & 0o022 or p.name.startswith(".")])

    def test_an_update_keeps_the_day_of_an_unchanged_app(self):
        first = publish.describe(ENTRY, {**read_badging(BADGING.format(code=1, label="Example", more="")), "size": 1, "sha256": OWN}, OWN, None, date(2026, 12, 1))
        again = publish.describe(ENTRY, {**read_badging(BADGING.format(code=1, label="Example", more="")), "size": 1, "sha256": OWN}, OWN, first["details"], date(2026, 12, 9))
        newer = publish.describe(ENTRY, {**read_badging(BADGING.format(code=2, label="Example", more="")), "size": 1, "sha256": OWN}, OWN, first["details"], date(2026, 12, 9))
        self.assertEqual([d["details"]["listed"] for d in (first, again, newer)], ["2026-12-01", "2026-12-01", "2026-12-09"])

    def test_refuses_every_unfit_file_and_signs_nothing(self):
        cases = {
            "test build": dict(more="application-debuggable"),
            "only for testing": dict(more="application: testOnly='-1'"),
            "this app's own key": dict(signers=("cd" * 32,)),
            "with this app's own key": dict(signers=(OWN, OWN)),
            "contains GoreeCloud": dict(label="GoreeCloud Example"),
            "private network address": dict(inside=b"http://192.168.1.20:80/"),
            "folder of someone's computer": dict(inside=b"/home/somebody/key"),
            "a private key": dict(inside=b"-----BEGIN RSA PRIVATE KEY-----"),
            "GoreeCloud's own servers": dict(inside=b"https://sign-in.goreecloud.com/"),
            "access token": dict(inside=b" ghp_" + b"a1" * 18),
        }
        for words, change in cases.items():
            with self.subTest(words):
                self.app(1, **change)
                code, said = self.run_it("list")
                self.assertEqual(code, 1)
                self.assertIn(words, said)
                self.assertNotIn("192.168", said, "a finding is named, never shown")
                self.assertEqual(newest(self.site, "snapshot"), 0)
                self.assertFalse(list(self.site.glob("*.apk")))

    def test_public_addresses_and_version_numbers_are_not_private(self):
        self.app(1, inside=b"https://store.goreecloud.com https://example.com 8.8.8.8 110.1.2.3 1.10.2.3.4 /home/ ")
        self.assertEqual(self.run_it("check"), (0, "Example: 1.1 is ready\n"))

    def test_refuses_to_go_back_or_swap_a_public_file(self):
        facts = {**read_badging(BADGING.format(code=5, label="Example", more=""))}
        public = {"code": 5, "sha256": "11" * 32, "signer": OWN}
        self.assertEqual(judge(ENTRY, facts, [OWN], set(), "11" * 32, public), [])
        self.assertIn("isn't the same file", judge(ENTRY, facts, [OWN], set(), "22" * 32, public)[0])
        self.assertIn("older", judge(ENTRY, facts, [OWN], set(), "22" * 32, {**public, "code": 6})[0])
        self.assertIn("key changed", judge(ENTRY, facts, [OWN], set(), "11" * 32, {**public, "signer": "33" * 32})[0])
        shared = next(iter(publish.SHARED_KEYS))
        self.assertIn("shared test key", judge({**ENTRY, "signer": shared}, facts, [shared], set(), "", None)[0])

    def test_takes_the_newest_file_and_refuses_two_alike(self):
        self.app(1)
        self.app(3)
        self.assertIn("1.3 is ready", self.run_it("check")[1])
        self.app(3, inside=b"other", name="copy.apk")
        self.assertIn("same version number", self.run_it("check")[1])
        self.plan({**ENTRY, "id": "missing.app"})
        self.assertIn("there is no file", self.run_it("check")[1])

    def test_an_app_on_hold_is_left_out_with_its_reason(self):
        self.app(1)
        self.plan(ENTRY, {**ENTRY, "id": "later.app", "name": "Later", "hold": "it has no key yet"}, featured={"id": "later.app", "title": "A", "text": "B"})
        code, said = self.run_it("list")
        self.assertEqual(code, 0, said)
        self.assertIn("Later: on hold\n  - it has no key yet", said)
        self.run_it("fresh")
        self.assertEqual([app.id for app in self.as_a_phone()], ["example.app"])

    def test_the_public_server_cannot_change_the_list(self):
        self.app(1)
        self.run_it("list")
        with self.assertRaises(Refused):
            make_list(self.site, signer_for(self.fresh_key), [], None)
        with self.assertRaises(Refused):
            freshen(self.site, signer_for(self.list_key))
        with self.assertRaises(Refused):
            sign_root(self.main_key, signer_for(self.list_key).public_key, signer_for(self.list_key).public_key, 1, publish.later(1))

    def test_never_names_a_list_that_a_phone_would_refuse(self):
        self.app(1)
        self.run_it("list")
        for pattern, change in (("*.apk", b"x"), ("*.png", b"x"), ("*.catalog.json", b" "), ("*.targets.json", b" "), ("*.snapshot.json", b"x")):
            with self.subTest(pattern):
                path, = self.site.glob(pattern)
                kept = path.read_bytes()
                path.write_bytes(kept + change)
                self.assertEqual(self.run_it("fresh")[0], 1)
                path.unlink()
                self.assertEqual(self.run_it("fresh")[0], 1)
                path.write_bytes(kept)
        self.assertFalse((self.site / "timestamp.json").exists())
        self.assertEqual(self.run_it("fresh")[0], 0)

    def test_never_goes_back_to_an_earlier_list(self):
        for code in (1, 2):
            self.app(code)
            self.assertEqual(self.run_it("list")[0], 0)
            self.assertEqual(self.run_it("fresh")[0], 0)
        (self.site / "2.snapshot.json").unlink()
        code, said = self.run_it("fresh")
        self.assertEqual(code, 1)
        self.assertIn("newer list was public before", said)

    def test_tidies_only_what_no_list_needs(self):
        for code in (1, 2, 3):
            self.app(code)
            self.run_it("list")
            self.run_it("fresh")
        self.assertEqual(len(list(self.site.glob("*.apk"))), 3, "nothing new is removed at once")
        gone = tidy(self.site, resting=0)
        self.assertEqual(len([name for name in gone if name.endswith(".apk")]), 1)
        self.assertEqual({p.name for p in self.site.glob("*.snapshot.json")}, {"2.snapshot.json", "3.snapshot.json"})
        self.assertEqual(self.as_a_phone()[0].details["code"], 3)
        self.assertEqual(tidy(self.site, resting=0), [])

    def test_follows_a_new_main_key(self):
        self.app(1)
        self.run_it("list")
        self.run_it("fresh")
        self.as_a_phone()
        other = signer_for(new_key())
        keys = (signer_for(self.list_key).public_key, signer_for(self.fresh_key).public_key)
        (self.site / "2.root.json").write_bytes(sign_root(other, *keys, 2, publish.later(400), also=self.main_key))
        self.run_it("fresh")
        self.assertEqual(len(self.as_a_phone()), 1)
        (self.site / "3.root.json").write_bytes(sign_root(signer_for(new_key()), *keys, 3, publish.later(400)))
        self.run_it("fresh")
        with self.assertRaises(RepositoryError):
            self.as_a_phone()

    def test_key_files_must_be_private(self):
        self.app(1)
        (self.keys / "catalog.pem").chmod(0o640)
        self.assertIn("can read the key file", self.run_it("list")[1])
        locked = self.keys / "main.pem"
        locked.write_bytes(publish.key_file(new_key(), b"a long passphrase"))
        locked.chmod(0o600)
        self.assertIn(b"ENCRYPTED", locked.read_bytes())
        publish.read_key(locked, b"a long passphrase")
        with self.assertRaises((ValueError, TypeError)):
            publish.read_key(locked, b"a wrong passphrase")


if __name__ == "__main__":
    unittest.main()
