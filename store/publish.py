"""Makes the signed files that the store's public address serves.

Three keys, in three places:
  root     says which other keys count. It stays offline, behind a passphrase.
  catalog  signs the app list. It stays on the publisher's own computer.
  fresh    says "this is still the newest list" for a few days. The public server holds it.

The public server can't add or change an app: phones check the list against the catalog key,
and every app file against the list.

    python -m store.publish check  --apps publish/apps.json --apks FOLDER --tools BUILD_TOOLS
    python -m store.publish list   --apps publish/apps.json --apks FOLDER --tools BUILD_TOOLS --icons FOLDER --keys FOLDER --site FOLDER
    python -m store.publish fresh  --key FILE --site FOLDER
"""
import argparse
import hashlib
import json
import os
import re
import subprocess
import sys
import tempfile
import time
import zipfile
from datetime import date, datetime, timedelta, timezone
from pathlib import Path

from cryptography.hazmat.primitives import serialization
from cryptography.hazmat.primitives.asymmetric import ec
from securesystemslib.exceptions import StorageError
from securesystemslib.signer import CryptoSigner, SSlibKey
from tuf.api.exceptions import RepositoryError
from tuf.api.metadata import Metadata, MetaFile, Root, Snapshot, TargetFile, Targets, Timestamp

from store.catalog import MAX_CATALOG, parse_catalog

LIST_DAYS = 180
FRESH_DAYS = 7
MAX_ICON = 262_144
HASH = re.compile(r"[0-9a-f]{64}", re.ASCII)
# Public keys that everyone can sign with, or that several apps share. An app that starts with one can't change
# to its own key later without being removed first.
SHARED_KEYS = {"1182a19bd68de4fc95cd513a509391026c8e64173f00a38028190fae2f3b68d9"}
# What must not be inside a file that strangers can download. Findings are named by kind and never printed.
PRIVATE = {
    "a private network address": re.compile(
        rb"(?<![\d.])(?:10\.\d{1,3}\.\d{1,3}\.\d{1,3}|192\.168\.\d{1,3}\.\d{1,3}|172\.(?:1[6-9]|2\d|3[01])\.\d{1,3}\.\d{1,3}"
        rb"|100\.(?:6[4-9]|[7-9]\d|1[01]\d|12[0-7])\.\d{1,3}\.\d{1,3})(?![\d.])"),
    "a folder of someone's computer": re.compile(rb"/home/[a-z][a-z0-9_-]*/"),
    "a private key": re.compile(rb"-----BEGIN [A-Z ]*PRIVATE KEY-----"),
    # People run their own servers. An app for everyone must not start by calling mine.
    "the address of one of GoreeCloud's own servers": re.compile(rb"\b(?!store\.)[a-z0-9-]+\.goreecloud\.com\b"),
    "an access token": re.compile(rb"\b(?:ghp|gho|github_pat|sk-ant|sk-proj|xox[bp])[_-][A-Za-z0-9_-]{16,}"),
}


class Refused(Exception):
    """A reason, in plain words, for not publishing."""


# ---- Reading an app -------------------------------------------------------------------------------------------------

def read_badging(text: str) -> dict:
    """What `aapt2 dump badging` says. Android reads the same manifest."""
    top = re.search(r"^package: name='([^']+)' versionCode='([0-9]+)' versionName='([^']*)'", text, re.M)
    if not top:
        raise Refused("the file's manifest can't be read")
    return {
        "package": top[1], "code": int(top[2]), "version": top[3],
        "labels": set(re.findall(r"^application-label(?:-[^:]+)?:'([^']*)'", text, re.M)),
        "permissions": list(dict.fromkeys(re.findall(r"^uses-permission(?:-sdk-23)?: name='([^']+)'", text, re.M))),
        "debuggable": "application-debuggable" in text, "test_only": "testOnly='" in text,
    }


def read_signers(text: str) -> list[str]:
    """Every certificate that `apksigner verify --print-certs` accepted."""
    return re.findall(r"certificate SHA-256 digest: ([0-9a-f]{64})$", text, re.M)


def private_findings(path: Path) -> set[str]:
    found = set()
    with zipfile.ZipFile(path) as archive:
        for entry in archive.infolist():
            data = archive.read(entry)
            # Text in resources and the manifest can use two bytes for each letter.
            wide = data.replace(b"\0", b"") if entry.filename in ("resources.arsc", "AndroidManifest.xml") else b""
            found |= {kind for kind, pattern in PRIVATE.items() if pattern.search(data) or pattern.search(wide)}
    return found


def judge(entry: dict, facts: dict, signers: list[str], findings: set[str], sha256: str, before: dict | None) -> list[str]:
    """Every reason not to publish this file. `before` is what the public list says now."""
    why = []
    if facts["package"] != entry["id"]:
        why.append("it is a different app than the list expects")
    if signers != [entry["signer"]]:
        why.append("it isn't signed with this app's own key")
    if entry["signer"] in SHARED_KEYS:
        why.append("the app still uses a shared test key")
    if facts["debuggable"]:
        why.append("it is a test build that other tools can open while it runs")
    if facts["test_only"]:
        why.append("Android marks it as only for testing")
    if any("goreecloud" in label.lower() for label in facts["labels"]):
        why.append("its name under the icon contains GoreeCloud")
    why += [f"it contains {kind}" for kind in sorted(findings)]
    if before and facts["code"] < before["code"]:
        why.append("it is older than the public version")
    if before and facts["code"] == before["code"] and sha256 != before["sha256"]:
        why.append("it has the same version number as the public file, but isn't the same file")
    if before and before["signer"] != entry["signer"]:
        why.append("its key changed since the last list, so phones could not update it")
    return why


def tool(*command) -> str:
    done = subprocess.run([str(part) for part in command], capture_output=True, text=True, timeout=300)
    if done.returncode:
        raise Refused(f"{Path(command[0]).name} could not read the file, or its signature is not valid")
    return done.stdout


def look(entry: dict, apks: Path, tools: Path, before: dict | None) -> tuple[Path, dict, list[str]]:
    """The newest file for this app, what it says, and every reason against it."""
    options = []
    for path in sorted(apks.rglob("*.apk")):
        try:
            facts = read_badging(tool(tools / "aapt2", "dump", "badging", path))
        except Refused:
            continue
        if facts["package"] == entry["id"]:
            options.append((facts["code"], path, facts))
    if not options:
        raise Refused("there is no file for it")
    code, path, facts = max(options, key=lambda option: option[0])
    if sum(option[0] == code for option in options) > 1:
        raise Refused("two files have the same version number")
    sha256 = hashlib.sha256(path.read_bytes()).hexdigest()
    facts |= {"sha256": sha256, "size": path.stat().st_size}
    signers = read_signers(tool(tools / "apksigner", "verify", "--print-certs", path))
    return path, facts, judge(entry, facts, signers, private_findings(path), sha256, before)


# ---- Signing --------------------------------------------------------------------------------------------------------

def new_key() -> ec.EllipticCurvePrivateKey:
    return ec.generate_private_key(ec.SECP256R1())


def key_file(key, passphrase: bytes | None = None) -> bytes:
    lock = serialization.BestAvailableEncryption(passphrase) if passphrase else serialization.NoEncryption()
    return key.private_bytes(serialization.Encoding.PEM, serialization.PrivateFormat.PKCS8, lock)


def signer_for(key) -> CryptoSigner:
    return CryptoSigner(key, SSlibKey.from_crypto(key.public_key()))


def read_key(path: Path, passphrase: bytes | None = None) -> CryptoSigner:
    if path.stat().st_mode & 0o077:
        raise Refused("other people on this computer can read the key file")
    return signer_for(serialization.load_pem_private_key(path.read_bytes(), passphrase))


def sign_root(root: CryptoSigner, catalog: SSlibKey, fresh: SSlibKey, version: int, until: datetime, also: CryptoSigner | None = None) -> bytes:
    """The list of keys that count. `also` is the old main key, when the main key itself changes."""
    if len({root.public_key.keyid, catalog.keyid, fresh.keyid}) != 3:
        raise Refused("each job needs a key of its own")
    content = Root(version=version, expires=until.replace(microsecond=0), consistent_snapshot=True)
    content.add_key(root.public_key, "root")
    for role in ("targets", "snapshot"):
        content.add_key(catalog, role)
    content.add_key(fresh, "timestamp")
    signed = Metadata(content)
    signed.sign(root)
    if also:
        signed.sign(also, append=True)
    return signed.to_bytes()


def later(days: int) -> datetime:
    return datetime.now(timezone.utc).replace(microsecond=0) + timedelta(days=days)


def newest(site: Path, role: str) -> int:
    """The highest version of a signed file in the folder, or 0."""
    return max((int(p.name.split(".")[0]) for p in site.glob(f"*.{role}.json") if p.name.split(".")[0].isdigit()), default=0)


def save(path: Path, content: bytes) -> None:
    """Readers see the whole file or none of it."""
    fd, name = tempfile.mkstemp(dir=path.parent, prefix=".new-")
    with os.fdopen(fd, "wb") as out:
        out.write(content)
        out.flush()
        os.fsync(out.fileno())
        os.fchmod(out.fileno(), 0o644)
    os.replace(name, path)


def trusted_root(site: Path) -> Root:
    version = newest(site, "root")
    if not version:
        raise Refused("the folder has no list of trusted keys")
    signed = Metadata[Root].from_file(str(site / f"{version}.root.json"))
    signed.signed.verify_delegate(Root.type, signed.signed_bytes, signed.signatures)
    if signed.signed.version != version or signed.signed.is_expired():
        raise Refused("the list of trusted keys has run out or has the wrong name")
    return signed.signed


def open_list(site: Path, version: int) -> tuple[Metadata, Metadata, bytes]:
    """One complete app list, checked the way a phone would: signatures, sizes and hashes."""
    root = trusted_root(site)
    snapshot_file = (site / f"{version}.snapshot.json").read_bytes()
    snapshot = Metadata[Snapshot].from_bytes(snapshot_file)
    root.verify_delegate(Snapshot.type, snapshot.signed_bytes, snapshot.signatures)
    meta = snapshot.signed.meta["targets.json"]
    targets_file = (site / f"{meta.version}.targets.json").read_bytes()
    meta.verify_length_and_hashes(targets_file)
    targets = Metadata[Targets].from_bytes(targets_file)
    root.verify_delegate(Targets.type, targets.signed_bytes, targets.signatures)
    target = targets.signed.targets["catalog.json"]
    content = (site / f"{target.hashes['sha256']}.catalog.json").read_bytes()
    target.verify_length_and_hashes(content)
    if snapshot.signed.version != version or targets.signed.version != meta.version:
        raise Refused("a file has the wrong name")
    if snapshot.signed.is_expired() or targets.signed.is_expired():
        raise Refused("the app list has run out")
    return snapshot, targets, content


def named_files(content: bytes) -> dict[str, int | None]:
    """Every file that this app list promises, with its size when the list gives one."""
    files = {}
    for app in parse_catalog(content):
        if app.details:
            files[f"{app.details['sha256']}.apk"] = app.details["size"]
            files[f"{app.details['icon']}.png"] = None
    return files


def make_list(site: Path, catalog_key: CryptoSigner, entries: list[dict], featured: dict | None) -> int:
    """Signs a new app list. It isn't public before `fresh` has checked and named it."""
    root = trusted_root(site)
    for role in ("targets", "snapshot"):
        if catalog_key.public_key.keyid not in root.roles[role].keyids:
            raise Refused("this isn't the key that may sign the app list")
    data = {"schema": 1, "apps": entries} | ({"featured": featured} if featured else {})
    content = json.dumps(data, ensure_ascii=False, separators=(",", ":")).encode()
    if len(content) > MAX_CATALOG:
        raise Refused("the app list is too long")
    parse_catalog(content)
    version = max(newest(site, "targets"), newest(site, "snapshot")) + 1
    targets = Targets(version, expires=later(LIST_DAYS))
    targets.targets["catalog.json"] = TargetFile.from_data("catalog.json", content, ["sha256"])
    targets_file = sign(targets, catalog_key)
    snapshot = Snapshot(version, expires=later(LIST_DAYS))
    snapshot.meta["targets.json"] = MetaFile.from_data(version, targets_file, ["sha256"])
    save(site / f"{hashlib.sha256(content).hexdigest()}.catalog.json", content)
    save(site / f"{version}.targets.json", targets_file)
    save(site / f"{version}.snapshot.json", sign(snapshot, catalog_key))
    return version


def sign(content, key: CryptoSigner) -> bytes:
    signed = Metadata(content)
    signed.sign(key)
    return signed.to_bytes()


def freshen(site: Path, key: CryptoSigner) -> int:
    """Says that the newest complete list is still the newest. Refuses to name one that a phone would refuse."""
    root = trusted_root(site)
    if key.public_key.keyid not in root.roles["timestamp"].keyids:
        raise Refused("this isn't the key that may say which list is newest")
    version = newest(site, "snapshot")
    if not version:
        raise Refused("there is no app list")
    _, _, content = open_list(site, version)
    for name, size in named_files(content).items():
        path = site / name
        if not path.is_file() or (size is not None and path.stat().st_size != size) or file_hash(path) != name.split(".")[0]:
            raise Refused("a file from the app list is missing or damaged")
    number = 1
    now = site / "timestamp.json"
    if now.exists():
        # Its version counts even when an earlier key signed it. Phones remember the number, not the key.
        old = Metadata[Timestamp].from_bytes(now.read_bytes())
        if old.signed.snapshot_meta.version > version:
            raise Refused("a newer list was public before. Going back would lock out every phone that saw it")
        number = old.signed.version + 1
    fresh = Timestamp(number, expires=later(FRESH_DAYS))
    fresh.snapshot_meta = MetaFile.from_data(version, (site / f"{version}.snapshot.json").read_bytes(), ["sha256"])
    save(now, sign(fresh, key))
    return version


def file_hash(path: Path) -> str:
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def tidy(site: Path, keep: int = 2, resting: int = 86_400) -> list[str]:
    """Removes what no kept list names. The one before stays, for phones in the middle of a download.

    A file that came in the last `resting` seconds also stays. Its list may still be on the way.
    """
    kept = {"timestamp.json"} | {p.name for p in site.glob("*.root.json")}
    versions = sorted((int(p.name.split(".")[0]) for p in site.glob("*.snapshot.json")), reverse=True)[:keep]
    for version in versions:
        try:
            _, targets, content = open_list(site, version)
        except (Refused, RepositoryError, OSError):
            if version == versions[0]:
                raise
            continue
        kept |= {f"{version}.snapshot.json", f"{targets.signed.version}.targets.json",
                 f"{targets.signed.targets['catalog.json'].hashes['sha256']}.catalog.json", *named_files(content)}
    if not versions:
        return []
    settled = time.time() - resting
    gone = [p for p in site.iterdir() if p.is_file() and p.name not in kept and p.stat().st_ctime <= settled]
    for path in gone:
        path.unlink()
    return sorted(p.name for p in gone)


# ---- The commands ---------------------------------------------------------------------------------------------------

def public_now(site: Path | None) -> dict[str, dict]:
    if site is None or not newest(site, "snapshot"):
        return {}
    _, _, content = open_list(site, newest(site, "snapshot"))
    return {app.id: app.details for app in parse_catalog(content) if app.details}


def gather(args) -> tuple[list, dict | None]:
    """Looks at every app that should be public. One bad file stops everything."""
    plan = json.loads(args.apps.read_text())
    before = public_now(getattr(args, "site", None))
    good, bad = [], 0
    for entry in plan["apps"]:
        try:
            path, facts, why = look(entry, args.apks, args.tools, before.get(entry["id"]))
        except Refused as reason:
            path, facts, why = None, None, [str(reason)]
        held = "hold" in entry
        print(f"{entry['name']}: " + ("on hold" if held else "NOT READY" if why else f"{facts['version']} is ready"))
        for reason in ([entry["hold"]] if held else []) + why:
            print(f"  - {reason}")
        if held:
            continue
        bad += bool(why)
        good.append((entry, path, facts))
    for gone in sorted(set(before) - {entry["id"] for entry in plan["apps"] if "hold" not in entry}):
        print(f"{gone}: would disappear from the store")
    if bad:
        raise Refused(f"{bad} of {len(good)} apps are not ready, so nothing was signed")
    top = plan.get("featured")
    return good, top if top and any(entry["id"] == top["id"] for entry, _, _ in good) else None


def describe(entry: dict, facts: dict, icon: str, before: dict | None, today: date) -> dict:
    """What the list says about an app. Only its words are written by hand. The rest is read from the file."""
    details = {
        "summary": entry["summary"], "version": facts["version"], "code": facts["code"], "size": facts["size"],
        "sha256": facts["sha256"], "signer": entry["signer"], "test_key": False, "license": entry["license"], "source": entry["source"],
        # The waiting time counts from the first day that this version was listed.
        "listed": before["listed"] if before and before["code"] == facts["code"] else today.isoformat(),
        # The prefix of a requested permission does not prove which APK declared it.
        "permissions": facts["permissions"], "icon": icon,
    }
    if entry.get("notes", {}).get(str(facts["code"])):
        details["notes"] = entry["notes"][str(facts["code"])]
    return {"id": entry["id"], "name": entry["name"], "platform": "android", "details": details}


def command_list(args) -> None:
    key = read_key(args.keys / "catalog.pem")
    good, featured = gather(args)
    before = public_now(args.site)
    entries = []
    for entry, path, facts in good:
        picture = (args.icons / f"{entry['id']}.png").read_bytes()
        if len(picture) > MAX_ICON or not picture.startswith(b"\x89PNG\r\n\x1a\n"):
            raise Refused(f"{entry['name']}: its icon isn't a small PNG picture")
        icon = hashlib.sha256(picture).hexdigest()
        content = path.read_bytes()
        if hashlib.sha256(content).hexdigest() != facts["sha256"]:
            raise Refused(f"{entry['name']}: the file changed while it was being checked")
        save(args.site / f"{icon}.png", picture)
        save(args.site / f"{facts['sha256']}.apk", content)
        entries.append(describe(entry, facts, icon, before.get(entry["id"]), datetime.now(timezone.utc).date()))
    print(f"Signed list {make_list(args.site, key, entries, featured)} with {len(entries)} apps. It isn't public yet.")


def main(argv=None) -> int:
    parser = argparse.ArgumentParser(prog="python -m store.publish")
    sub = parser.add_subparsers(dest="action", required=True)
    for name in ("check", "list"):
        part = sub.add_parser(name)
        part.add_argument("--apps", type=Path, required=True)
        part.add_argument("--apks", type=Path, required=True)
        part.add_argument("--tools", type=Path, required=True, help="Android's build-tools folder")
        part.add_argument("--site", type=Path, required=name == "list")
        if name == "list":
            part.add_argument("--icons", type=Path, required=True)
            part.add_argument("--keys", type=Path, required=True)
    part = sub.add_parser("fresh")
    part.add_argument("--key", type=Path, required=True)
    part.add_argument("--site", type=Path, required=True)
    args = parser.parse_args(argv)
    try:
        if args.action == "check":
            gather(args)
        elif args.action == "list":
            command_list(args)
        else:
            version = freshen(args.site, read_key(args.key))
            tidy(args.site)
            print(f"List {version} is the newest, for the next {FRESH_DAYS} days.")
        return 0
    except Refused as reason:
        print(f"App Store: {reason}.", file=sys.stderr)
    except (RepositoryError, StorageError, ValueError, KeyError, OSError) as error:
        # Never print the content of a file or key.
        print(f"App Store: refused ({type(error).__name__}).", file=sys.stderr)
    return 1


if __name__ == "__main__":
    sys.exit(main())
