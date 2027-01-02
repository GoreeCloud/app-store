# Security

Document revision: rev.7 | Edition: 0.1.0 | Last saved: 2027-01-02T02:43:24+00:00 | Status: Active development record | Location: SECURITY.md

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

## Installing, January 1, 2027, not used by the app yet
- **Two checks before Android's own:** the whole file against the signed list, and what Android reads in it: name, version, key and permissions. An app that asks for more than its passport shows is refused.
- **Android's answers:** they come to a receiver that no other app can reach, with a random token for each install. An answer without it is ignored.
- **The person decides:** the store always asks Android to ask. It never removes an app to make room for another.
- **What it can't stop:** someone with full control of the phone, or a bad version that was signed and listed.

## Settings and reports, January 1, 2027
- **AI server token and key:** what is typed stays on the page and is gone when it closes. Nothing is saved or sent, and it is not in the state that Android writes to disk. A test checks that.
- **Reports:** a changed file or list is a security problem. The button opens the private form of GoreeCloud Support on GitHub, and says that it needs an account. The store sends nothing by itself.
- **Without a connection:** only a list that was already accepted is shown, and only until the store is closed. After any other refusal nothing is shown.

## Report a problem

Security problems in App Store go to **GoreeCloud Support**, like those of every GoreeCloud product. Please don't open a public issue.

1. Open the [private form](https://github.com/GoreeCloud/support/security/advisories/new). Only GoreeCloud can read what you write there. You need a GitHub account.
2. Write "App Store", and the version or the commit.
3. Say what happens and how to make it happen again. Leave out passwords, keys and personal data, yours and those of other people.

Support has no server of its own yet. Until it has, this form on GitHub takes its place.
