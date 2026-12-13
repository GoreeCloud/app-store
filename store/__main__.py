"""Read-only owner-local application catalog CLI."""
import argparse
import json
import sys
from dataclasses import asdict
from pathlib import Path

from tuf.api.exceptions import RepositoryError, DownloadError

from store.trust import enroll, inspect_catalog


def main(argv=None):
    parser = argparse.ArgumentParser(prog="python -m store")
    sub = parser.add_subparsers(dest="action", required=True)
    init = sub.add_parser("enroll", help="explicitly enroll a pinned trusted root")
    init.add_argument("--state", type=Path, required=True)
    init.add_argument("--root", type=Path, required=True)
    init.add_argument("--sha256", required=True)
    inspect = sub.add_parser("inspect", help="verify local signed metadata and catalog")
    inspect.add_argument("--state", type=Path, required=True)
    inspect.add_argument("--metadata", type=Path, required=True)
    inspect.add_argument("--catalog", type=Path, required=True)
    args = parser.parse_args(argv)
    try:
        if args.action == "enroll":
            enroll(args.state, args.root, args.sha256)
            print(json.dumps({"status": "enrolled"}))
        else:
            print(json.dumps({"apps": [asdict(app) for app in inspect_catalog(args.state, args.metadata, args.catalog)]}))
        return 0
    except (ValueError, OSError, RepositoryError, DownloadError, RecursionError):
        # Do not expose repository-controlled text, local paths or partial data.
        print("App Store: verification or enrollment refused", file=sys.stderr)
        return 1


if __name__ == "__main__":
    sys.exit(main())
