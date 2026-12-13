import json
import tempfile
import unittest
from pathlib import Path
from tuf.ngclient import Updater
from tuf.api.exceptions import RepositoryError
from tests.repository_simulator import RepositorySimulator
from store.catalog import read_verified_catalog

class CatalogTests(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.sim = RepositorySimulator()
        self.data = {"schema":1,"apps":[{"id":"example.app","name":"Example","platform":"android"}]}
    def signed(self, data):
        self.sim.targets.version += 1
        self.sim.add_target("targets", data, "catalog.json")
        self.sim.update_snapshot()
        return data
    def updater(self):
        return Updater(str(Path(self.tmp.name)/"metadata"),"https://example.invalid/metadata/",fetcher=self.sim,bootstrap=self.sim.signed_roots[0])
    def test_valid(self):
        data = self.signed(json.dumps(self.data).encode())
        self.assertEqual(read_verified_catalog(self.updater(),data)[0].id,"example.app")
    def test_tamper(self):
        data = self.signed(json.dumps(self.data).encode())
        with self.assertRaises(RepositoryError):
            read_verified_catalog(self.updater(),data+b" ")
    def test_missing(self):
        with self.assertRaises(ValueError):
            read_verified_catalog(self.updater(),b"{}")
    def test_duplicate(self):
        self.data["apps"] *= 2
        data = self.signed(json.dumps(self.data).encode())
        with self.assertRaises(ValueError):
            read_verified_catalog(self.updater(),data)
    def test_unknown_field(self):
        self.data["apps"][0]["command"]="never run"
        with self.assertRaises(ValueError):
            read_verified_catalog(self.updater(),self.signed(json.dumps(self.data).encode()))
    def test_duplicate_json(self):
        with self.assertRaises(ValueError):
            read_verified_catalog(self.updater(),self.signed(b'{"schema":1,"schema":1,"apps":[]}'))
    def test_oversize(self):
        with self.assertRaises(ValueError):
            read_verified_catalog(self.updater(),b"x"*1048577)
    def test_invalid_platform(self):
        self.data["apps"][0]["platform"]="unknown"
        with self.assertRaises(ValueError):
            read_verified_catalog(self.updater(),self.signed(json.dumps(self.data).encode()))
