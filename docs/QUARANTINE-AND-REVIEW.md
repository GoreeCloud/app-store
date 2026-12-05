# Quarantine and independent digest review — 0.3.0-dev

## Boundary

This is an opt-in, loopback-only development harness, not production artifact custody or signature trust. No public binary read, publish, install, execution, extraction, or promotion API is implemented. Byte matching against publisher-supplied hashes does not prove the publisher, the source, signature validity, SBOM contents or provenance. The public catalog remains not-admitted in every state. No actual package or credentials were created.

## Configuration

Apply Alembic upgrade head in an explicitly provisioned disposable PostgreSQL database using the existing instructions. Migration 0002_quarantine creates two additive tables. Default source and metadata-only modes are unchanged. Set GC_STORE_QUARANTINE=1 only with GC_STORE_DATABASE_DSN and the existing owner-only GC_STORE_PUBLISHER_CONFIG; bind API to 127.0.0.1. The optional publisher config supports quarantine:upload and quarantine:review in addition to submission:read and submission:stage. Use separate authorized subjects, never a real production token. Review subject must differ from the staging subject and every original uploader. Only assigned product IDs are visible. No automatic production authorization or browser deployment.

## Custody contract

- GET /api/v1/publisher/submissions/{uuid}/quarantine — read-scoped metadata only; no actor identifiers or bytes returned.
- PUT /api/v1/publisher/submissions/{uuid}/quarantine/{artifact|sbom|provenance} — upload scope, raw application/octet-stream only, no content encoding, 8 MiB artifact / 1 MiB per evidence blob; exact artifact length and SHA-256 against manifest; evidence SHA-256 against its declared digest. 201 new, 200 identical replay, 409 immutable state conflict, 422 digest/size mismatch, 413 request bound.
- POST /api/v1/publisher/submissions/{uuid}/review — independent review scope, JSON 1 KiB maximum, fixed reasons. reviewed/digest-evidence-reviewed requires all three blobs; rejected/security-hold, invalid-evidence or rights-unresolved closes staging even if incomplete. 201 first, 200 identical same-actor replay, 409 incompatible or incomplete review, 403 nonindependent actor.
- Every operation locks the parent submission row in a transaction. Unique submission/kind and submission/review keys ensure append-only application-level records and idempotency; original actor and database timestamp are stored. Review and inspection rehash persisted bytes; corruption fails closed. No update/delete or byte-serving endpoints. Startup/readiness check quarantine schema when enabled.
- Bounded PostgreSQL bytea was chosen for atomic development custody, not production-scale blob storage. Per-request caps are not aggregate quotas. Database owners can still alter rows; production requires least-privilege roles, immutable object custody, quotas, retention/recovery, malware/license/SBOM/provenance inspection, verified platform signatures, TUF roles/expiry/rotation and independent real approval. No key or signer verification is performed here.

## Publisher Studio

The separate /publisher.html build entry is a read-only inspection preview on loopback browser origins. Enter a UUID and explicitly configured read token. The password input clears immediately on request, there is no local/session storage, no token in URL, redirects are disallowed, and responses are validated for exact fields, bounded receipts, consistent review state and not-admitted status. Clear removes displayed result and aborts a pending request. No upload or review forms and no public navigation to the privileged preview. Browser tests use synthetic intercepted responses; actual custody API is tested in PostgreSQL CI. Do not deploy this harness publicly.
