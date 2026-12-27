# Security

Document revision: rev.4 | Edition: 0.1.0 | Last saved: 2026-12-27T07:55:00+00:00 | Status: Active development record | Location: SECURITY.md

Preview only. No live network API, installer, key generation service, publication, credentials or real package ingestion. Trust root must be independently provisioned; new updater per refresh with exclusive protected persistent cache. Untrusted repository URLs, trust roots and artifact paths must not reach this adapter. Target bytes verified before JSON parsing; strict schema and bounded inputs. No claim of full TUF trust lifecycle qualification.
Threats: compromised publishers, malicious artifacts, replay, freeze, rollback, cache races, key theft, malicious metadata, cross-tenant leakage and unauthorized deployment. Require scoped Identity, independent signing, key rotation/revocation, secure storage, logs without secrets, native permission boundaries, SBOM and dependency scans.
Recommendation: add explicit expiry/rollback tests and isolation boundary for trust state before HTTP API; gate all distribution and deployment until qualification.

## Offline state and dependency remediation
Owner-private state and explicit root digest enrollment; an existing or incomplete state cannot be overwritten. Nonblocking lock denies overlapping refresh; post-success missing top-level metadata is refused, as are symlinked media files, FIFOs and untrusted URL paths. Root rotation with old and new signatures accepted; rotation signed by new keys only refused. Old timestamp/version rollback and expired metadata refused. Failed inspection never emits catalog. Local process UID and private ancestor directory integrity are trusted; malicious cache changes by the same UID and crash-safe storage/restore are not qualified. The offline fetcher has no network implementation; future network adapter must be separately reviewed. Runtime audit initially found three urllib3 vulnerabilities; lock upgraded to 2.8.0 and repeat audit reported no known vulnerabilities. Full SBOM, native bundle advisory scans and release security gate still required.

## Android preview, December 26, 2026
- **What it can reach:** it has no internet permission. It asks Android only about apps that the catalog names. It holds the permission to request installs, because setup opens that switch, and no code installs anything yet.
- **What it trusts:** the root keys inside the signed app. The preview's catalog is signed during the build with keys that are never saved, so it can't become the real one.
- **Another maker's app with the same name:** its signing certificate is compared with the one in the catalog. If they differ, the store says so and offers no update.
- **What it doesn't show:** that an app is safe. A matching key shows who made it.
- **Before a real catalog:** offline root keys, a written way to replace them, a public address over HTTPS, and a review of the download and install code.

## Public address, December 27, 2026, prepared only
- **Three keys in three places:** the main key offline, the app list key on the publisher's computer, and a freshness key on the server. The server's key can't add or change an app, and `freshen` refuses to name a list that a phone would refuse.
- **Going back:** the tool never names an older list than the one before. Phones refuse it as well.
- **What it can't stop:** someone who controls the server can stop the downloads, or keep phones on the current list until it runs out after 7 days.
- **Private things in public files:** every app file is searched for private network addresses, folders of a computer, keys, access tokens and GoreeCloud's own servers. This finds known shapes, not every secret.
