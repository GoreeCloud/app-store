"""Makes the store's three keys and the first list of trusted keys. Run it yourself in a terminal.

It never shows, stores or sends the passphrase, and it never replaces a key that exists.

    python -m store.keys --keys FOLDER --site FOLDER
"""
import argparse
import getpass
import hashlib
import hmac
import os
import sys
import tempfile
from pathlib import Path

from store.publish import Refused, key_file, later, new_key, read_key, sign_root, signer_for

ENTRY = "App Store — Main Signing Key Passphrase — Production"
ROOT_DAYS = 730
LONG_ENOUGH = 20


def ask() -> bytes:
    print(f"In your password vault, make a new entry named:\n\n  {ENTRY}\n\n"
          f"Let it generate a passphrase of {LONG_ENOUGH} characters or more, and save the entry first.\n")
    first = getpass.getpass("Paste the passphrase (hidden): ").encode()
    if len(first) < LONG_ENOUGH:
        raise Refused(f"use at least {LONG_ENOUGH} characters")
    if not hmac.compare_digest(first, getpass.getpass("Paste it again (hidden): ").encode()):
        raise Refused("the two entries differ")
    return first


def create(keys: Path, site: Path) -> str:
    if keys.exists():
        raise Refused("the key folder already exists, and nothing was changed")
    if not site.is_dir() or any(site.iterdir()):
        raise Refused("the folder for the public files must exist and be empty")
    passphrase = ask()
    with tempfile.TemporaryDirectory(dir=keys.parent, prefix=".store-keys-") as made:
        work = Path(made) / "keys"
        work.mkdir(mode=0o700)
        secrets = {"main.pem": key_file(new_key(), passphrase), "catalog.pem": key_file(new_key()), "fresh.pem": key_file(new_key())}
        del passphrase
        for name, content in secrets.items():
            with open(os.open(work / name, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600), "wb") as out:
                out.write(content)
        print("\nThe keys are made. Now test the main key with what your vault really saved.")
        main = None
        for left in (2, 1, 0):
            again = getpass.getpass("Open the saved entry, copy it, and paste it here (hidden): ").encode()
            try:
                main = read_key(work / "main.pem", again)
                break
            except (ValueError, TypeError):
                if left:
                    print("That did not open it. Try again.")
        if main is None:
            raise Refused("the main key did not open, and nothing was kept")
        root = sign_root(main, read_key(work / "catalog.pem").public_key, read_key(work / "fresh.pem").public_key, 1, later(ROOT_DAYS))
        (work / "1.root.json").write_bytes(root)
        os.rename(work, keys)
    (site / "1.root.json").write_bytes(root)
    return hashlib.sha256(root).hexdigest()


def main(argv=None) -> int:
    parser = argparse.ArgumentParser(prog="python -m store.keys")
    parser.add_argument("--keys", type=Path, required=True)
    parser.add_argument("--site", type=Path, required=True)
    args = parser.parse_args(argv)
    try:
        if not (sys.stdin.isatty() and sys.stderr.isatty()):
            raise Refused("run this yourself in a terminal, because the passphrase must be typed")
        os.umask(0o077)
        print(f"\nDone. The list of trusted keys has this fingerprint:\n{create(args.keys, args.site)}")
        return 0
    except Refused as reason:
        print(f"App Store keys: {reason}.", file=sys.stderr)
    except KeyboardInterrupt:
        print("\nApp Store keys: stopped, and nothing was kept.", file=sys.stderr)
    return 1


if __name__ == "__main__":
    sys.exit(main())
