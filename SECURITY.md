# Security

Document revision: rev.1 | Edition: 0.1.0 | Last saved: 2026-12-13T17:37:42+00:00 | Status: Active development record | Location: SECURITY.md

Preview only. No live network API, installer, key generation service, publication, credentials or real package ingestion. Trust root must be independently provisioned; new updater per refresh with exclusive protected persistent cache. Untrusted repository URLs, trust roots and artifact paths must not reach this adapter. Target bytes verified before JSON parsing; strict schema and bounded inputs. No claim of full TUF trust lifecycle qualification.
Threats: compromised publishers, malicious artifacts, replay, freeze, rollback, cache races, key theft, malicious metadata, cross-tenant leakage and unauthorized deployment. Require scoped Identity, independent signing, key rotation/revocation, secure storage, logs without secrets, native permission boundaries, SBOM and dependency scans.
Recommendation: add explicit expiry/rollback tests and isolation boundary for trust state before HTTP API; gate all distribution and deployment until qualification.
