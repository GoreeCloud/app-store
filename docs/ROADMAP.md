# Roadmap

Document revision: rev.3 | Edition: 0.1.0 | Last saved: 2026-12-27T04:45:00+00:00 | Status: Active development record | Location: docs/ROADMAP.md

**Order since December 26, 2026: Android first, then Linux, then Windows.** The steps are in [planned features](PLANNED%20FEATURES.md). The Android preview has its screens and its signed test catalog. Installing comes next.

The plan of December 13 follows.

P0: import qualification and signed catalog; offline trust root/rollback/cache tests delivered locally; crash-safe state recovery, real repository fixtures, consistent-snapshot coverage and service authorization remain. F-Droid 2.4.6 source tag verified; mixed-license, dependency and APK signature qualification pending; web/PWA and native Android/Linux read-only discovery. P1: installation and update contracts, Publisher Studio, server catalog compatibility and Deployment Studio; DEB/RPM/AppImage and CLI binaries after security qualification. P2: extensions, Windows and macOS; assess legally and technically permitted iOS distribution. MIPS verification and release gates precede Anchor.
Recommendation: complete trust gates before publishing; acceptance: rejected unsigned, expired, rollback and tampered metadata and denied untrusted root enrollment; never claim release from unit tests.
