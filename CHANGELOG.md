# Changelog

Document revision: rev.2 | Edition: 0.1.0 | Last saved: 2026-12-13T17:40:50+00:00 | Status: Active development record | Location: CHANGELOG.md

Unreleased development foundation, 2026-12-13: imported pinned TUF source and retained notices; original verified catalog reader; hash-locked Linux dependency set; eight first-party and five upstream tests passed. Sandbox first invocation failed because /bin/sh was absent; fixed by explicitly mapping /bin and invoking /usr/bin/sh, reran successfully. Upstream lock contained yanked securesystemslib 1.5.0; replaced with 1.5.1, verified tests. No release, deployment or production data.
Recommendation: retain test evidence for subsequent changes; acceptance: source revision and exact checks linked to each release.

CI remediation: hosted run 49141695892 failed without jobs or logs. actionlint found YAML mapping error at the unquoted colon in --only-binary=:all:. Changed the run step to a block scalar, checked with actionlint; hosted qualification remains required. No protection change.
