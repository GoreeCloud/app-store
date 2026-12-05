# SPDX-License-Identifier: AGPL-3.0-or-later
"""Explicit create-only catalog seed command."""
import argparse
import os
from pathlib import Path

from .catalog import Catalog
from .storage import PostgresStore, StorageUnavailable, SubmissionConflict


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("command", choices=["seed"])
    parser.add_argument("--catalog", type=Path, default=Path("catalog/products.json"))
    args = parser.parse_args()
    dsn = os.environ.get("GC_STORE_DATABASE_DSN")
    if not dsn:
        parser.error("GC_STORE_DATABASE_DSN is required")
    try:
        inserted = PostgresStore(dsn).seed(Catalog.from_path(args.catalog))
    except (OSError, ValueError, StorageUnavailable, SubmissionConflict):
        parser.exit(1, "Catalog seed failed; no replacement attempted.\n")
    print("Catalog seeded" if inserted else "Existing identical catalog verified")


if __name__ == "__main__":
    main()
