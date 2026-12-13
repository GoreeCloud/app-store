# GoreeCloud App Store

Document revision: rev.2 | Edition: 0.1.0 | Last saved: 2026-12-13T17:50:16+00:00 | Status: Active development record | Location: README.md

Your apps. Your devices. Your control.

Independent multi-engine Rebranded Import for private, self-hosted, local-first application distribution. Intended for personal and family use; no advertising, subscriptions or paywalls. Development-only source; no installable product, endpoint, release or deployment exists.

## Verified initial scope
An immutable Python TUF engine import and an original internal signed-catalog reader. 24 first-party and five selected upstream target-fetch tests passed in isolated Python 3.12; 70 additional upstream trust and update tests passed against the exact upstream checkout. The owner-local Linux CLI establishes trust state explicitly. Do not use the preview to distribute real software. No installer, publisher, network service or graphical UI exists.

## Reproduce
On isolated Linux x86-64 CPython 3.12, obtain the hash-locked wheels from PyPI, install into a disposable environment with pip --require-hashes, then run:
```sh
PYTHONPATH=engines/python-tuf:. python -m unittest discover -s tests -v
PYTHONPATH=engines/python-tuf:. python -m unittest tests.test_updater_fetch_target -v
```
Use only synthetic fixtures. No GoreeCloud services or credentials are required; external installations must be independently configured.

## Ownership and license
Original source Apache-2.0; imported TUF retains MIT OR Apache-2.0. See IMPORTS.md and SECURITY.md. Dependencies are not redistributed as wheels.
Recommendation: qualify root enrollment, persistence, expiry and rollback before exposing a catalog API; require negative tests before promotion.

## Offline trust inspection (Linux development preview)
Use an independently obtained trusted root SHA-256, not a hash provided by the same untrusted repository media. State must be a new path under an owner-controlled private parent; preserve that directory and never reset it to bypass rollback checks. With the locked dependencies and vendored engine on PYTHONPATH:

    python -m store enroll --state /path/to/private/state --root /path/to/root.json --sha256 TRUSTED_SHA256
    python -m store inspect --state /path/to/private/state --metadata /path/to/metadata --catalog /path/to/catalog.json

The metadata directory must contain TUF-named JSON files. The command only reads local repository files, verifies signed metadata and catalog bytes, and outputs JSON; it does not install, sign, publish, download over HTTP, or accept remote URLs. Failed verification yields exit 1 and no catalog. Trust state is owner-local; hostile same-UID modification, crash durability, recovery and multi-user authorization remain unqualified. Do not use for real distribution yet.
