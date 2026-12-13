"""Read a TUF-authorized catalog; no install or publisher authority."""
import json
import re
from dataclasses import dataclass
from tuf.ngclient import Updater

MAX_CATALOG = 1_048_576
MAX_APPS = 1000
APP_ID = re.compile(r"[a-z0-9]+(?:[.-][a-z0-9]+)*", re.ASCII)
PLATFORMS = frozenset({"android", "linux", "web", "server", "cli"})

@dataclass(frozen=True)
class Application:
    id: str
    name: str
    platform: str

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
    data = json.loads(content.decode("utf-8"), object_pairs_hook=_unique)
    if not isinstance(data, dict) or set(data) != {"schema", "apps"} or type(data["schema"]) is not int or data["schema"] != 1:
        raise ValueError("unsupported catalog schema")
    if not isinstance(data["apps"], list) or len(data["apps"]) > MAX_APPS:
        raise ValueError("invalid application list")
    seen = set()
    result = []
    for row in data["apps"]:
        if not isinstance(row, dict) or set(row) != {"id", "name", "platform"}:
            raise ValueError("unexpected application fields")
        ident, name, platform = row["id"], row["name"], row["platform"]
        if not all(isinstance(x, str) for x in (ident, name, platform)):
            raise ValueError("invalid application field types")
        if len(ident) > 128 or not APP_ID.fullmatch(ident) or not name.strip() or len(name) > 120 or not name.isprintable() or platform not in PLATFORMS:
            raise ValueError("invalid application fields")
        if (ident, platform) in seen:
            raise ValueError("duplicate application platform")
        seen.add((ident, platform))
        result.append(Application(ident, name, platform))
    return tuple(result)
