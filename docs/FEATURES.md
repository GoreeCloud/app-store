# Features

## Current baseline
The 0.7.0-dev catalog foundation implements a FastAPI public list and product detail API, health/readiness, strict bounded data validation, first-party source links, search, filters and pagination. The React/TypeScript client implements responsive catalog browsing, keyboard-operable details, light/dark theme, loading, empty, retry and invalid-response states. The four records are manually curated; platform labels indicate intended targets, not installation compatibility. All products explicitly report not-admitted distribution and disabled installation. No artifacts are admitted.

Historical source-only catalog and native CI records do not establish current native implementation. Optional PostgreSQL catalog snapshot, explicit migration and create-only seed, versioned prerelease package manifest, and product-scoped local publisher metadata staging are implemented. All staged metadata is unverified and not admitted. Signed release metadata, TUF, PWA, production publisher authorization, native installation, GC UI/MIPS and production deployment remain unimplemented. See the catalog security boundary and qualification workflow.

## Planned
- First-party-only catalog, product profiles, search, filters, collections, compatibility and transparent release status.
- Signed downloads, resumable queues, native installation adapters, update policies and installation receipts.
- Publisher Studio, source and build provenance, SBOMs, revocation and secure metadata.
- Deployment Studio with scoped host enrollment, validation, explicit authorization and service health.
- Native Android and Linux, web/PWA first, additional platform-compliant clients; CLI/API/MCP.
- Privacy-first account-optional public browsing; no ads, upsells, paywalls or hidden tracking.

0.3.0-dev adds opt-in PostgreSQL bounded artifact/SBOM/provenance byte custody, manifest digest checks, independent immutable review records, persisted-byte rehash on inspection/review and a loopback-only read-only Publisher Studio preview. Digest matching is not signature or provenance trust; no download, promotion or installation.

0.4.0-dev adds opt-in restricted offline TUF role signature, metadata expiry, configured version-floor and exact target validation, product-scoped Ed25519 development provenance verification, and loopback-only Trust Center. No full TUF updater, production root, independent CI verification or release admission.

0.5.0-dev adds persistent trusted metadata, per-product version high-water marks, explicit dual-threshold sequential root rotation, local revocations and a denial-only release policy. See [trust lifecycle and release policy](TRUST-STATE-AND-RELEASE-POLICY.md). No production admission or full network TUF updater.

0.6.0-dev adds expiring separated local trust-verifier and signed-assessment roles, independent verifier records and scoped signed development claims for CI, SBOM, malware, licensing and native signatures. See [independent assessments](INDEPENDENT-ASSESSMENTS.md). No actual scanner/CI verification or production clearance.

0.7.0-dev adds actual bounded CycloneDX inventory inspection from reviewed custody, Trust Center inventory reporting and an operator-only pinned Android SDK APK signature check. See [local evidence inspection](LOCAL-EVIDENCE-INSPECTION.md). No production clearance, full SBOM schema, vulnerability/malware scanner or native package identity qualification.
