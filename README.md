# GoreeCloud App Store

Document revision: rev.1 | Edition: 0.1.0 | Last saved: 2026-12-13T17:37:42+00:00 | Status: Active development record | Location: README.md

Your apps. Your devices. Your control.

Independent multi-engine Rebranded Import for private, self-hosted, local-first application distribution. Intended for personal and family use; no advertising, subscriptions or paywalls. Development-only source; no installable product, endpoint, release or deployment exists.

## Verified initial scope
An immutable Python TUF engine import and an original internal signed-catalog reader. Eight first-party and five upstream tests passed in isolated Python 3.12. The root trust and metadata cache must be managed by a trusted caller. Do not use the preview to distribute real software. No install, publisher, network service or UI exists.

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
