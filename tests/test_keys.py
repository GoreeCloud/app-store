import contextlib
import io
import tempfile
import unittest
from pathlib import Path
from unittest import mock

from store import keys
from store.publish import Refused, read_key, trusted_root

GOOD = "a passphrase that is long enough"


class KeyTests(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.home = Path(folder.name)
        self.keys, self.site = self.home / "keys", self.home / "site"
        self.site.mkdir()

    def make(self, *typed):
        with mock.patch("getpass.getpass", side_effect=typed), contextlib.redirect_stdout(io.StringIO()):
            return keys.create(self.keys, self.site)

    def test_makes_three_private_keys_and_a_list_that_names_them(self):
        self.assertRegex(self.make(GOOD, GOOD, "wrong", GOOD), "^[0-9a-f]{64}$")
        self.assertEqual({p.name: p.stat().st_mode & 0o777 for p in self.keys.glob("*.pem")}, {"main.pem": 0o600, "catalog.pem": 0o600, "fresh.pem": 0o600})
        root = trusted_root(self.site)
        named = {role: root.roles[role].keyids for role in root.roles}
        key = lambda name, word=None: [read_key(self.keys / name, word).public_key.keyid]
        self.assertEqual(named, {"root": key("main.pem", GOOD.encode()), "targets": key("catalog.pem"), "snapshot": key("catalog.pem"), "timestamp": key("fresh.pem")})
        with self.assertRaises(TypeError):
            read_key(self.keys / "main.pem")

    def test_keeps_nothing_when_something_is_wrong(self):
        for typed in (("short", "short"), (GOOD, GOOD + "x"), (GOOD, GOOD, "no", "no", "no")):
            with self.subTest(typed), self.assertRaises(Refused):
                self.make(*typed)
            self.assertEqual([p.name for p in self.home.rglob("*")], ["site"])

    def test_never_replaces_anything(self):
        self.keys.mkdir()
        with self.assertRaises(Refused):
            self.make()
        self.keys.rmdir()
        (self.site / "1.root.json").write_text("{}")
        with self.assertRaises(Refused):
            self.make()

    def test_must_be_run_by_a_person(self):
        said = io.StringIO()
        with contextlib.redirect_stderr(said):
            self.assertEqual(keys.main(["--keys", str(self.keys), "--site", str(self.site)]), 1)
        self.assertIn("yourself in a terminal", said.getvalue())


if __name__ == "__main__":
    unittest.main()
