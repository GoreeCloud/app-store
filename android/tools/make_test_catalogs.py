"""Makes signed test catalogs, good and bad, for the Android checks.

The keys are new on every run and are never written to disk. python-tuf signs, and the app checks
with a different library, so the two have to agree on the rules.

    PYTHONPATH=engines/python-tuf python android/tools/make_test_catalogs.py FOLDER
"""
import json
import shutil
import sys
from datetime import datetime, timedelta, timezone
from hashlib import sha256
from pathlib import Path

from securesystemslib.signer import CryptoSigner
from tuf.api.metadata import Metadata, MetaFile, Root, Snapshot, TargetFile, Targets, Timestamp

ROLES = ("root", "timestamp", "snapshot", "targets")
SOON = datetime.now(timezone.utc).replace(microsecond=0) + timedelta(days=30)
GONE = SOON - timedelta(days=31)


def app(name="Example", id="example.app", platform="android", **more):
    return {"id": id, "name": name, "platform": platform, **more}


class Repository:
    def __init__(self, make_key=CryptoSigner.generate_ecdsa):
        self.make_key = make_key
        self.keys = {role: make_key() for role in ROLES}
        self.root = Root(expires=SOON, consistent_snapshot=True)
        for role, key in self.keys.items():
            self.root.add_key(key.public_key, role)
        self.version = 0
        self.root_file = self.sign_root([self.keys["root"]])

    def sign_root(self, keys):
        signed = Metadata(self.root)
        for key in keys:
            signed.sign(key, append=True)
        return signed.to_bytes()

    def change_key(self, role, signed_by_old=True):
        old = self.keys["root"]
        self.root.revoke_key(self.keys[role].public_key.keyid, role)
        self.keys[role] = self.make_key()
        self.root.add_key(self.keys[role].public_key, role)
        self.root.version += 1
        keys = [old] if signed_by_old else []
        self.root_file = self.sign_root(keys + ([self.keys["root"]] if self.keys["root"] is not old or not keys else []))

    def publish(self, folder, content, expires=SOON, list_catalog=True):
        """Writes one complete, correctly signed catalog."""
        if not isinstance(content, bytes):
            content = json.dumps(content).encode()
        self.version += 1
        folder.mkdir(parents=True, exist_ok=True)
        targets = Targets(self.version, expires=SOON)
        if list_catalog:
            targets.targets["catalog.json"] = TargetFile.from_data("catalog.json", content, ["sha256"])
        targets_file = self.signed(targets, "targets")
        snapshot = Snapshot(self.version, expires=SOON)
        snapshot.meta["targets.json"] = MetaFile.from_data(self.version, targets_file, ["sha256"])
        snapshot_file = self.signed(snapshot, "snapshot")
        timestamp = Timestamp(self.version, expires=expires)
        timestamp.snapshot_meta = MetaFile.from_data(self.version, snapshot_file, ["sha256"])
        (folder / f"{self.root.version}.root.json").write_bytes(self.root_file)
        (folder / f"{self.version}.targets.json").write_bytes(targets_file)
        (folder / f"{self.version}.snapshot.json").write_bytes(snapshot_file)
        (folder / "timestamp.json").write_bytes(self.signed(timestamp, "timestamp"))
        (folder / f"{sha256(content).hexdigest()}.catalog.json").write_bytes(content)
        return folder

    def signed(self, part, role):
        meta = Metadata(part)
        meta.sign(self.keys[role])
        return meta.to_bytes()


def catalog(*apps):
    return {"schema": 1, "apps": list(apps) or [app()]}


def swap(folder, pattern, old, new):
    (path,) = folder.glob(pattern)
    data = path.read_bytes()
    assert data.count(old) >= 1 and len(old) == len(new)
    path.write_bytes(data.replace(old, new, 1))


def main(out):
    shutil.rmtree(out, ignore_errors=True)
    out.mkdir(parents=True)
    repo = Repository()
    (out / "trusted-root.json").write_bytes(repo.root_file)
    first = repo.publish(out / "first", catalog())

    def copy(name):
        return Path(shutil.copytree(first, out / name))

    # Changed after signing
    swap(copy("changed-catalog"), "*.catalog.json", b"Example", b"Exomple")
    swap(copy("changed-list"), "*.targets.json", b"catalog.json", b"cotalog.json")
    swap(copy("changed-timestamp"), "timestamp.json", b'"version":1', b'"version":9')
    # Missing or far too big
    next(copy("no-catalog").glob("*.catalog.json")).unlink()
    (copy("no-timestamp") / "timestamp.json").unlink()
    (copy("huge-timestamp") / "timestamp.json").write_bytes(b" " * 200_000)
    (copy("nonsense-timestamp") / "timestamp.json").write_bytes(b'{"signed": 5, "signatures": "no"}')
    # Signed by somebody else, with and without keys of their own on offer
    stranger = Repository()
    stranger.publish(out / "stranger", catalog(app("Stranger")))
    (out / "stranger/1.root.json").unlink()
    stranger.change_key("root")
    stranger.publish(out / "stranger-keys", catalog(app("Stranger")))

    # Correctly signed, but not acceptable
    repo.publish(out / "expired", catalog(), expires=GONE)
    repo.publish(out / "not-listed", catalog(), list_catalog=False)
    bad = {
        "bad-two-alike": catalog(app(), app("Again")),
        "bad-extra-field": catalog(app(price="1")),
        "bad-platform": catalog(app(platform="toaster")),
        "bad-id": catalog(app(id="../up")),
        "bad-hidden-name": catalog(app("Exam\u202eple")),
        "bad-schema": {"schema": 2, "apps": []},
        "bad-schema-true": {"schema": True, "apps": []},
        "bad-repeated-key": b'{"schema": 1, "apps": [], "apps": []}',
        "bad-loose-json": b"{schema: 1, apps: []}",
        "bad-trailing": b'{"schema": 1, "apps": []} {}',
        "bad-bytes": b'{"schema": 1, "apps": [{"id": "a", "name": "\xff", "platform": "android"}]}',
        "bad-too-many": catalog(*(app(id=f"a{n}") for n in range(1001))),
    }
    for name, content in bad.items():
        repo.publish(out / name, content)

    # Later versions, and new keys that the old ones vouch for
    repo.publish(out / "newer", catalog(app("Newer"), app("Newer", platform="linux")))
    repo.change_key("timestamp")
    repo.publish(out / "new-timestamp-key", catalog(app("New timestamp key")))
    repo.change_key("root")
    repo.publish(out / "new-root-key", catalog(app("New root key")))
    shutil.copy(out / "new-timestamp-key/2.root.json", out / "new-root-key/2.root.json")

    # A kind of key that the phone doesn't accept
    other = Repository(CryptoSigner.generate_ed25519)
    other.publish(out / "ed25519", catalog())
    (out / "ed25519-root.json").write_bytes(other.root_file)
    (out / "index.txt").write_text("".join(f"{p.relative_to(out)}\n" for p in sorted(out.rglob("*.json"))))
    print(f"{sum(1 for p in out.iterdir() if p.is_dir())} test catalogs")


if __name__ == "__main__":
    main(Path(sys.argv[1]))
