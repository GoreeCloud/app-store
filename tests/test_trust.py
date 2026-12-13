import hashlib
import contextlib
import io
import json
import os
import tempfile
import unittest
from datetime import datetime, timedelta, timezone
from pathlib import Path

from tests.repository_simulator import RepositorySimulator
from tuf.api.exceptions import RepositoryError, DownloadError
from store.trust import enroll, inspect_catalog, _locked, OfflineFetcher
from store.__main__ import main


class TrustTests(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.root = Path(self.tmp.name)
        self.state = self.root / "state"
        self.media = self.root / "media"
        self.media.mkdir()
        self.rootfile = self.root / "root.json"
        self.catalog = self.root / "catalog.json"
        self.sim = RepositorySimulator()
        self.sim.root.consistent_snapshot = False
        self.sim.signed_roots.clear()
        self.sim.publish_root()
        self.rootfile.write_bytes(self.sim.signed_roots[0])
        self.pin = hashlib.sha256(self.rootfile.read_bytes()).hexdigest()
        self.publish("Example")

    def publish(self, name):
        content = json.dumps({"schema":1,"apps":[{"id":"example.app","name":name,"platform":"android"}]}).encode()
        self.catalog.write_bytes(content)
        self.sim.targets.version += 1
        self.sim.add_target("targets",content,"catalog.json")
        self.sim.update_snapshot()
        self.export()

    def export(self):
        for index, data in enumerate(self.sim.signed_roots, 1):
            (self.media / f"{index}.root.json").write_bytes(data)
        for role in ("timestamp","snapshot","targets"):
            (self.media / f"{role}.json").write_bytes(self.sim.fetch_metadata(role))

    def setup_state(self):
        enroll(self.state,self.rootfile,self.pin)

    def inspect(self):
        return inspect_catalog(self.state,self.media,self.catalog)

    def test_pin_and_reenrollment(self):
        with self.assertRaises(ValueError):
            enroll(self.state,self.rootfile,"0"*64)
        self.assertFalse(self.state.exists())
        self.setup_state()
        with self.assertRaises(FileExistsError):
            self.setup_state()
        self.assertEqual(self.inspect()[0].name,"Example")

    def test_update_and_rollback(self):
        self.setup_state()
        self.assertEqual(self.inspect()[0].name,"Example")
        previous = {p.name:p.read_bytes() for p in self.media.iterdir()}
        old_catalog=self.catalog.read_bytes()
        self.publish("New")
        self.assertEqual(self.inspect()[0].name,"New")
        for name,data in previous.items():
            (self.media/name).write_bytes(data)
        self.catalog.write_bytes(old_catalog)
        with self.assertRaises(RepositoryError):
            self.inspect()

    def test_expiry(self):
        self.setup_state()
        self.sim.timestamp.expires=datetime.now(timezone.utc)-timedelta(days=1)
        self.export()
        with self.assertRaises(RepositoryError):
            self.inspect()

    def test_root_rotation(self):
        self.setup_state()
        self.inspect()
        old_signers = list(self.sim.signers["root"].values())
        self.sim.root.version += 1
        self.sim.rotate_keys("root")
        # TUF rotation needs signatures from both the old and new root keys.
        self.sim.publish_root()
        for signer in old_signers:
            self.sim.md_root.sign(signer, append=True)
        from tuf.api.serialization.json import JSONSerializer
        self.sim.signed_roots[-1] = self.sim.md_root.to_bytes(JSONSerializer())
        self.publish("Rotated")
        self.assertEqual(self.inspect()[0].name,"Rotated")
        self.assertEqual(os.readlink(self.state/"metadata/root.json"),"root_history/2.root.json")

    def test_wrong_signed_repository(self):
        self.setup_state()
        self.sim=RepositorySimulator()
        self.sim.root.consistent_snapshot=False
        self.publish("Attacker")
        with self.assertRaises(RepositoryError):
            self.inspect()

    def test_lock_contention(self):
        self.setup_state()
        with _locked(self.state):
            with self.assertRaises(BlockingIOError):
                self.inspect()

    def test_lost_root_fails_closed(self):
        self.setup_state()
        self.inspect()
        (self.state/"metadata/root.json").unlink()
        with self.assertRaises(OSError):
            self.inspect()

    def test_lost_timestamp_fails_closed(self):
        self.setup_state()
        self.inspect()
        (self.state/"metadata/timestamp.json").unlink()
        with self.assertRaises(OSError):
            self.inspect()

    def test_untrusted_symlink(self):
        self.setup_state()
        self.catalog.unlink()
        self.catalog.symlink_to(self.rootfile)
        with self.assertRaises(OSError):
            self.inspect()

    def test_metadata_symlink(self):
        self.setup_state()
        stamp=self.media/"timestamp.json"
        replacement=self.root/"timestamp-copy.json"
        stamp.rename(replacement)
        stamp.symlink_to(replacement)
        with self.assertRaises(DownloadError):
            self.inspect()

    def test_cli_failure(self):
        result=main(["inspect","--state",str(self.state),"--metadata",str(self.media),"--catalog",str(self.catalog)])
        self.assertEqual(result,1)

    def test_fetcher_rejects_foreign_path(self):
        with self.assertRaises(DownloadError):
            OfflineFetcher(-1).fetch("https://example.org/metadata/timestamp.json")
        with self.assertRaises(DownloadError):
            OfflineFetcher(-1).fetch("https://offline.invalid/metadata/../timestamp.json")

    def test_cli_success(self):
        with contextlib.redirect_stdout(io.StringIO()) as output:
            self.assertEqual(main(["enroll","--state",str(self.state),"--root",str(self.rootfile),"--sha256",self.pin]),0)
        self.assertEqual(json.loads(output.getvalue())["status"],"enrolled")
        with contextlib.redirect_stdout(io.StringIO()) as output:
            self.assertEqual(main(["inspect","--state",str(self.state),"--metadata",str(self.media),"--catalog",str(self.catalog)]),0)
        self.assertEqual(json.loads(output.getvalue())["apps"][0]["name"],"Example")

    def test_fifo_refused(self):
        self.setup_state()
        self.catalog.unlink()
        os.mkfifo(self.catalog)
        with self.assertRaises(ValueError):
            self.inspect()

    def test_wrong_root_rotation_signature(self):
        self.setup_state()
        self.inspect()
        self.sim.root.version += 1
        self.sim.rotate_keys("root")
        self.sim.publish_root()  # signed by new keys only
        self.publish("Untrusted")
        with self.assertRaises(RepositoryError):
            self.inspect()
        self.assertEqual(os.readlink(self.state/"metadata/root.json"),"root_history/1.root.json")

    def test_public_state_refused(self):
        self.setup_state()
        self.state.chmod(0o755)
        with self.assertRaises(ValueError):
            self.inspect()
