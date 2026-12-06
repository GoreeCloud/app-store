# Catalog foundation and trust boundary

Status: development candidate, not production distribution. The new source is original; it imports no former App Store code. Product metadata is manually curated from first-party public GitHub records and OpenCloud planning records. Platform labels indicate intended targets, not qualified compatibility. Source links are generated from constrained product IDs and the fixed GoreeCloud namespace; the catalog never imports remote lists or arbitrary source/download URLs. Product admission is a source-review step, not proof of a signed release. Current public catalog has no artifact, install, private device, deployment, secret or user-data interface. An explicitly configured, scoped local-development metadata staging API is separate and cannot admit or alter the public catalog.

Invalid schema, duplicate IDs/JSON keys, unexpected fields, unsupported status/platform, oversized data and unavailable files fail startup. Public list and detail are bounded and read-only. An explicit not-admitted distribution state is returned for every product. No release metadata, signing, TUF root or artifact custody is implemented.

Future threat model: segregate catalog editors, CI submission, isolated artifact quarantine, platform signature and digest verification, TUF offline root and delegated roles, independent publisher approval, immutable artifact storage, private access enforcement and revocation. Validate freshness, signer identity, rollback/freeze resistance, provenance, licensing, native consent, compatibility and recovery before enabling any download/installation route. Do not repurpose source URL as a binary endpoint. Do not accept unknown data or arbitrary publisher namespaces.

Source evidence: initial public baseline aae04fad5363ec161da2f3d50717617e6e76d893; authenticated 2026-12-05 metadata confirms public GoreeCloud app-store, launcher, boards and notebook repositories and licenses. Prior source-only preview remains unresolved; no prior code or data imported.

0.3.0-dev: optional local byte quarantine and independent digest review are separate from public catalog. See [custody boundary](QUARANTINE-AND-REVIEW.md). No signature trust or artifact admission.

0.4.0-dev: opt-in [development trust verification](TRUST-VERIFICATION.md) is read-only and never admits packages. No automatic trust in uploaded metadata, production signing or full updater.

0.5.0-dev: [persistent trust lifecycle](TRUST-STATE-AND-RELEASE-POLICY.md) adds explicit bootstrap, rotation, high-water checks and local revocation; policy always blocks distribution.

0.6.0-dev: [independent assessment authorities](INDEPENDENT-ASSESSMENTS.md) enforce separated scopes, product/kind binding, signature and expiry, revocation and append-only evidence revisions. Signed claims never satisfy production gates.

0.7.0-dev: [local evidence inspection](LOCAL-EVIDENCE-INSPECTION.md) reads bounded actual SBOM bytes and verifies synthetic APK signatures offline with pinned tooling. No HTTP subprocess execution, OS sandbox, full schema/rights/scanner verification or release clearance.
