# Durable catalog and publisher staging — 0.2.0-dev

## Scope and current boundaries
The default source JSON mode remains available and has no publisher routes. Explicit PostgreSQL configuration changes the catalog to a durable, bounded JSONB snapshot; there is no fallback to JSON on database failure. An explicitly provisioned database and Alembic migration are required, and a create-only seed command refuses replacing a different existing snapshot. No public mutation, artifact bytes, upload, download, promotion, installation, TUF, or verified signature/admission is implemented. PostgreSQL is not deployed.

The optional publisher API is a **local development harness** only, not production Identity, OIDC, multi-tenant or release authorization. Do not expose it to the internet. Each configured credential is a SHA-256 digest of an independently generated high-entropy random bearer token (at least 32 random bytes encoded base64url, no padding), bound to an explicit subject, product IDs and read/stage scopes. Do not reuse test tokens or put raw credentials in files, commits, shell history, URLs or logs. Use a privately enrolled secret manager for real credentials; no real publisher credentials were generated here. Configuration requires an owner-only regular file and rejects symlinks, duplicate credentials/subjects/keys, invalid schemas, and overly large files. Token rotation requires restart with a new config; no production authentication, expiration or rate-limiting infrastructure is established.

## Local database setup (disposable development only)
Use an isolated PostgreSQL 16 database, never a production database. With the exact locked environment installed, privately configure GC_STORE_DATABASE_DSN (libpq connection string; do not print it). From repository root:

```sh
.venv/bin/python -m alembic upgrade head
PYTHONPATH=src .venv/bin/python -m gc_store.manage seed
```

Do not run destructive downgrade; the migration rejects it. A database with an incompatible schema or different catalog requires an explicitly reviewed migration, not a reset. Store the optional publisher configuration path in GC_STORE_PUBLISHER_CONFIG; its JSON schema is a principals array of subject, token_sha256, products and scopes (submission:read, submission:stage). Start the API on 127.0.0.1 using the existing command. Without explicit configuration, publisher routes remain absent. No secret values or real user data are provided by this repository. Production must use separate migration/seed and least-privilege runtime roles, TLS, rate limiting, audited Identity and scoped revocation; those are outstanding requirements.

## Versioned manifest
See [schema v1](../schemas/package-manifest-v1.json). The server also enforces platform/package pairing, explicit Linux architecture, prerelease channel/version suffix match, exact integer schema version, bounded 16 KiB body, duplicate JSON key rejection and known product/platform. No Stable/Anchor or arbitrary URL/installation flags. The submitted artifact digest, size, source commit, SBOM digest and provenance digest are **unverified claims**, not evidence of the actual artifact. Canonical bytes are ASCII JSON sorted by keys with compact separators; SHA-256 identifies exact metadata. Not a TUF signed manifest.

## Endpoints
- POST /api/v1/publisher/submissions: JSON manifest + bearer stage scope. 201 on first insert, 200 on exact idempotent replay, 409 on conflicting metadata for the same product/version/platform/architecture/package format; 401/403 on authorization failure, 413 for oversized input, 415 for incorrect content type, 422 for invalid manifest or unknown product/target, 503 for storage failure.
- GET /api/v1/publisher/submissions/{uuid}: read scope and assigned product; 404 for absent or out-of-scope record. No publisher subject or credential in response.
- All responses use no-store. Public catalog and installation status are unchanged by staging. No listing or administrative promotion API is exposed.

Submission and single staged audit event commit in one PostgreSQL transaction; unique target constraint handles concurrent identical submissions. Submission IDs are UUIDs. Audit events record subject and database timestamp; there is no API to update/delete events. Database-owner tamper resistance and production role segregation are not yet implemented. Do not equate metadata staging with artifact quarantine or trust.

## Qualification
Unit and boundary tests run locally. Real PostgreSQL integration tests are gated by GC_STORE_TEST_DSN and verify the exact disposable database name gc_store_test. Hosted CI provisions PostgreSQL 16, runs migrations twice, verifies create-only seed, restart persistence, replay/conflict, audit and concurrent deduplication. No production DB touched. Source-only browser suite remains in the required workflow. Review CI exact commit before promotion of source.
