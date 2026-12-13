# Architecture

Document revision: rev.2 | Edition: 0.1.0 | Last saved: 2026-12-13T17:50:16+00:00 | Status: Active development record | Location: ARCHITECTURE.md

Original Android (Kotlin/Jetpack Compose), Linux (Qt Quick 6.12.0), Web/PWA and CLI -> versioned API -> catalog and orchestration -> replaceable engines. TUF protects repository metadata and target hashes; F-Droid candidate owns Android index and signing, Flatpak owns native Linux transactions, AppStream normalizes metadata, CasaOS format adapter evaluates server definitions with qualified container management. No engine may bypass Identity or native permissions. Catalog owns logical app identities, publisher records, artifact metadata and events; native managers own installed inventory. Separate private artifact store and metadata DB. No live database, endpoint or privileges yet.
Recommendation: isolate engine processes, serialize metadata refresh per repository, separate signing from serving, implement scoped authorization, idempotency, bounded timeouts and recovery; acceptance: concurrency and fault-injection tests.

## Offline trust boundary
First-party store.trust explicitly enrolls a root by an independently obtained SHA-256. It opens local metadata through a fixed offline fetcher; TUF owns root rotation and version/expiry enforcement, using a private persistent cache. State lock serializes refresh; verified JSON is printed only after TUF metadata and catalog length/hash verification. State UID and ancestor directories are trusted. No HTTP requests, privilege change or real signing. Root enrollment authority, secure state recovery, cross-process crash durability and multi-user service design remain separate gates.
