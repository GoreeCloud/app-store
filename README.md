# GoreeCloud App Store

Discover. Install. Stay connected.

The official, first-party GoreeCloud software distribution platform. I will build a native, open-source, self-hostable catalog for GoreeCloud applications, services, utilities, extensions and assets, with verified installation, updates, publication and authorized service deployment.

**Status:** 0.7.0-dev source-only catalog foundation. The new FastAPI read-only catalog and React/TypeScript web client expose four manually curated first-party source listings. All packages, downloads, installation, release publication, private user data and service deployments are disabled. Optional PostgreSQL persistence, scoped local-development publisher staging, bounded artifact quarantine and independent digest review are available when explicitly configured. Public distribution remains disabled. Earlier preview source and release records require reconciliation; no production or Stable qualification is claimed.

## Local development
Use Python 3.12 and Node.js 24. Install the exact recorded dependency versions in an isolated environment:

```sh
python3 -m venv .venv
.venv/bin/python -m pip install -r requirements-dev.lock
.venv/bin/python -m pytest -q
cd web
npm ci --ignore-scripts --no-audit --no-fund
npm test
npm run build
```

For local development only, run the API from the repository root:

```sh
.venv/bin/python -m uvicorn gc_store.api:app --app-dir src --host 127.0.0.1 --port 18740
```

In another local terminal, run `cd web && npm run dev -- --port 18741 --strictPort`. Open http://127.0.0.1:18741. The Vite development proxy forwards only the API path to the loopback backend. The browser test suite manages its own loopback servers; stop any manual development servers first.

```sh
cd web
npx playwright install chromium
npm run test:e2e
```

This is not a deployment recipe. The web build needs an explicitly configured same-origin API service. See [durable catalog and publisher staging](docs/DURABLE-CATALOG-AND-PUBLISHER.md) for the optional local PostgreSQL and publisher harness. PWA installation, GC UI integration, production authorization, artifact custody and native packages remain planned.

## Documentation

- [Roadmap](docs/ROADMAP.md)
- [Features](docs/FEATURES.md)
- [Objectives](docs/OBJECTIVES.md)
- [Catalog security boundary](docs/CATALOG-SECURITY.md)
- [Durable catalog and publisher staging](docs/DURABLE-CATALOG-AND-PUBLISHER.md)

## License

New original repository content is licensed under AGPL-3.0-or-later; see [LICENSE](LICENSE). Prior source and third-party contributions require separate provenance and compatibility review before import.

See [quarantine and independent review](docs/QUARANTINE-AND-REVIEW.md) for the opt-in local custody and read-only Publisher Studio preview.

See [development trust verification](docs/TRUST-VERIFICATION.md) for the restricted offline TUF and signed builder evidence verifier and local Trust Center. No production signing, trust-root provisioning or release admission.

0.5.0-dev adds persistent trusted metadata, per-product version high-water marks, explicit dual-threshold sequential root rotation, local revocations and a denial-only release policy. See [trust lifecycle and release policy](docs/TRUST-STATE-AND-RELEASE-POLICY.md). No production admission or full network TUF updater.

0.6.0-dev adds expiring separated local trust-verifier and signed-assessment roles, independent verifier records and scoped signed development claims for CI, SBOM, malware, licensing and native signatures. See [independent assessments](docs/INDEPENDENT-ASSESSMENTS.md). No actual scanner/CI verification or production clearance.

0.7.0-dev adds actual bounded CycloneDX inventory inspection from reviewed custody, Trust Center inventory reporting and an operator-only pinned Android SDK APK signature check. See [local evidence inspection](docs/LOCAL-EVIDENCE-INSPECTION.md). No production clearance, full SBOM schema, vulnerability/malware scanner or native package identity qualification.
