"""Read a TUF-authorized catalog; no install or publisher authority."""
import json
import re
from datetime import date
from dataclasses import dataclass
from tuf.ngclient import Updater

MAX_CATALOG = 1_048_576
MAX_APPS = 1000
APP_ID = re.compile(r"[a-z0-9]+(?:[.-][a-z0-9]+)*", re.ASCII)
PLATFORMS = frozenset({"android", "linux", "web", "server", "cli"})
HASH = re.compile(r"[0-9a-f]{64}", re.ASCII)
DAY = re.compile(r"[0-9]{4}-[0-9]{2}-[0-9]{2}", re.ASCII)
PERMISSION = re.compile(r"[A-Za-z0-9_.]{1,200}", re.ASCII)
SOURCE = re.compile(r"https://github\.com/GoreeCloud/[A-Za-z0-9][A-Za-z0-9._-]{0,99}", re.ASCII)
DETAILS = frozenset({"summary", "version", "code", "size", "sha256", "signer", "test_key", "license", "source", "listed", "permissions", "icon"})

@dataclass(frozen=True)
class Application:
    id: str
    name: str
    platform: str
    details: dict | None = None

def _plain(value, longest):
    return isinstance(value, str) and bool(value.strip()) and len(value) <= longest and value.isprintable()

def _count(value, most):
    return type(value) is int and 0 < value <= most

def _day(value):
    try:
        return isinstance(value, str) and DAY.fullmatch(value) and date.fromisoformat(value)
    except ValueError:
        return False

def _check_details(row):
    """What the store shows about one version of an Android app. The same rules as the Android reader."""
    if not isinstance(row, dict) or set(row) - {"notes"} != DETAILS:
        raise ValueError("unexpected application details")
    allowed = row["permissions"]
    if not (
        _plain(row["summary"], 120) and _plain(row["version"], 60) and _plain(row["license"], 60)
        and ("notes" not in row or _plain(row["notes"], 400))
        and _count(row["code"], 999_999_999_999_999) and _count(row["size"], 2**31)
        and all(isinstance(row[key], str) and HASH.fullmatch(row[key]) for key in ("sha256", "signer", "icon"))
        and type(row["test_key"]) is bool and isinstance(row["source"], str) and SOURCE.fullmatch(row["source"])
        and _day(row["listed"]) and isinstance(allowed, list) and len(allowed) <= 200
        and all(isinstance(name, str) and PERMISSION.fullmatch(name) for name in allowed) and len(set(allowed)) == len(allowed)
    ):
        raise ValueError("invalid application details")

def _unique(pairs):
    result = {}
    for key, value in pairs:
        if key in result:
            raise ValueError("duplicate JSON key")
        result[key] = value
    return result

def read_verified_catalog(updater: Updater, content: bytes) -> tuple[Application, ...]:
    """Caller supplies an owner-configured updater with an independently trusted root.

    A new updater per refresh, exclusive protected metadata cache, and no untrusted
    URLs or root selection are required. This is an internal contract, not an API.
    """
    if type(content) is not bytes or len(content) > MAX_CATALOG:
        raise ValueError("catalog size or type rejected")
    updater.refresh()
    target = updater.get_targetinfo("catalog.json")
    if target is None:
        raise ValueError("catalog not authorized by trusted metadata")
    target.verify_length_and_hashes(content)
    return parse_catalog(content)


def parse_catalog(content: bytes) -> tuple[Application, ...]:
    """Reads a catalog whose signature and size were already checked. Anything unexpected is refused."""
    data = json.loads(content.decode("utf-8"), object_pairs_hook=_unique)
    if not isinstance(data, dict) or set(data) - {"featured"} != {"schema", "apps"} or type(data["schema"]) is not int or data["schema"] != 1:
        raise ValueError("unsupported catalog schema")
    if not isinstance(data["apps"], list) or len(data["apps"]) > MAX_APPS:
        raise ValueError("invalid application list")
    seen = set()
    result = []
    for row in data["apps"]:
        if not isinstance(row, dict) or set(row) - {"details"} != {"id", "name", "platform"}:
            raise ValueError("unexpected application fields")
        ident, name, platform = row["id"], row["name"], row["platform"]
        if not all(isinstance(x, str) for x in (ident, name, platform)):
            raise ValueError("invalid application field types")
        if len(ident) > 128 or not APP_ID.fullmatch(ident) or not name.strip() or len(name) > 120 or not name.isprintable() or platform not in PLATFORMS:
            raise ValueError("invalid application fields")
        if (ident, platform) in seen:
            raise ValueError("duplicate application platform")
        seen.add((ident, platform))
        if "details" in row:
            if platform != "android":
                raise ValueError("details are for Android applications")
            _check_details(row["details"])
        result.append(Application(ident, name, platform, row.get("details")))
    if "featured" in data:
        top = data["featured"]
        if not isinstance(top, dict) or set(top) != {"id", "title", "text"} or not _plain(top["title"], 60) or not _plain(top["text"], 120):
            raise ValueError("invalid featured application")
        if not any(app.id == top["id"] and app.details for app in result):
            raise ValueError("featured application is not in the catalog")
    return tuple(result)
