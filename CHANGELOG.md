# Changelog

Document revision: rev.3 | Edition: 0.1.0 | Last saved: 2026-12-13T17:50:16+00:00 | Status: Active development record | Location: CHANGELOG.md

Unreleased development foundation, 2026-12-13: imported pinned TUF source and retained notices; original verified catalog reader; hash-locked Linux dependency set; eight first-party and five upstream tests passed. Sandbox first invocation failed because /bin/sh was absent; fixed by explicitly mapping /bin and invoking /usr/bin/sh, reran successfully. Upstream lock contained yanked securesystemslib 1.5.0; replaced with 1.5.1, verified tests. No release, deployment or production data.
Recommendation: retain test evidence for subsequent changes; acceptance: source revision and exact checks linked to each release.

CI remediation: hosted run 49141695892 failed without jobs or logs. actionlint found YAML mapping error at the unquoted colon in --only-binary=:all:. Changed the run step to a block scalar, checked with actionlint; hosted qualification remains required. No protection change.

2026-12-13 trust lifecycle: owner-local Linux enrollment/inspect CLI, serialized TUF cache, bounded offline metadata reader; 24 first-party, 5 selected upstream fetch tests, 70 additional exact-upstream trust tests passed in network-isolated sandbox. Root rotation using both old/new keys accepted and unauthorized rotation rejected. pip-audit detected three urllib3 2.7.0 advisories (PYSEC-2026-4175/4176/4177); hash-locked 2.8.0 fixed them, all five locked packages re-audited with zero known vulnerabilities. F-Droid 2.4.6 signed tag verified against official published primary key in isolated keyring, staged privately for further license/dependency/execution qualification. No F-Droid code admitted; no real artifacts, key creation, public endpoint, service, UI or release.
