# Features

Document revision: rev.3 | Edition: 0.1.0 | Last saved: 2026-12-27T04:45:00+00:00 | Status: Active development record | Location: docs/FEATURES.md

Kept as the record of December 13, 2026. The current lists are [implemented features](IMPLEMENTED%20FEATURES.md) and [planned features](PLANNED%20FEATURES.md).

Verified local: read a TUF-authorized catalog; validate hash and length, schema, fields, duplicate IDs/platform editions and size limits. New: Linux offline enrollment/inspection CLI, pinned root, persistent TUF metadata, nonblocking exclusive refresh lock, bounded regular-file-only fetcher, rollback/expiry/signature rejection and cache-loss refusal. No publication, installation, graphical interface, actual integration or remote service.

Planned: F-Droid Android repository adapter; Flatpak Linux native install adapter; AppStream metadata; web/PWA; private repositories; publisher and deployment studios; application passport; collections, device library, release timeline, recovery, offline catalog, smart compatibility, authorized device deployment.
Recommendation: keep native package managers authoritative for installed state; acceptance: compare inventory against platform-native APIs and deny unauthorized installs.
