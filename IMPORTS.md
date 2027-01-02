# Import register

Document revision: rev.6 | Edition: 0.1.0 | Last saved: 2027-01-02T00:30:12+00:00 | Status: Active development record | Location: IMPORTS.md

Python TUF v7.0.1, upstream https://github.com/theupdateframework/python-tuf, commit 49eb1da48c58cf0cbb0f2e490f7ad39fbd8c1f15; GitHub commit signature verification returned valid. Imported unmodified via git archive: tuf/, LICENSE, LICENSE-MIT, README.md, pyproject.toml, requirements/pinned.txt, tests/__init__.py, tests/utils.py, tests/repository_simulator.py, tests/test_updater_fetch_target.py. Excluded examples, docs, unrelated tests and CI/release tooling; no production credentials, binaries or historical product code. Upstream copyright and both licenses retained. Original code Apache-2.0. Runtime lock is restricted to CPython 3.12 Linux x86-64 and hashes downloaded wheels. Upstream securesystemslib 1.5.0 yanked; substituted 1.5.1 per upstream corrective release, no vendor source patch. Dependencies: cffi 2.1.1 (MIT-0), cryptography 50.0.0 (Apache-2.0 OR BSD-3-Clause), pycparser 3.0 (BSD-3-Clause), securesystemslib 1.5.1 (MIT), urllib3 2.8.0 (MIT); metadata inspected, full transitive/bundled rights and advisory review remains before distribution of runtime artifacts.
Targeted source inspection covered file/network paths, verification, expiry/rollback controls and dependency metadata; not a complete security audit. 24 first-party and five upstream target-fetch tests passed offline; 70 additional trust-related tests passed on the exact upstream checkout. Full upstream suite, signed release asset verification, SBOM, vulnerability gate, performance, reproducible builds and runtime qualification outstanding.
F-Droid Server (AGPL-3.0; https://gitlab.com/fdroid/fdroidserver), Flatpak, AppStream and CasaOS compatibility remain candidates, not imports. Audit exact revisions and rights before admission.
Recommendation: monitor upstream security and non-yanked dependency releases; rerun full tests on each upgrade.

## December 13 follow-up: F-Droid provenance and dependency correction
F-Droid Server 2.4.6, commit 1e060942a911076d284061fa9974762b2aec5fd2 (2026-11-25), checked out privately from https://gitlab.com/fdroid/fdroidserver.git. Verified signed tag using an isolated GPG keyring, official primary fingerprint EE6620C7136B0D2C456C0A4DE9E28DEA00AA5556 and signing subkey 972239DBE68699F526C06A053E177817BA1B9BFA (https://f-droid.org/en/docs/Release_Channels_and_Signing_Keys/). GnuPG VALIDSIG matched both. No key or service configuration changed. Package declares AGPL-3.0; source headers generally AGPL-3.0-or-later, vendored apksigcopier GPL-3.0-or-later and looseversion Python-2.0. Full corresponding-source/notice inventory, dependencies, external Android/Java tooling, subprocess and signing authority boundaries, and isolated runtime tests remain outstanding. Do not import the package into the Apache-2.0 namespace or execute it until these gates pass; plan independent AGPL component with retained notices and source availability. No F-Droid code has been added to this repository.
Initial pip-audit identified PYSEC-2026-4175/4176/4177 (CVE-2026-97687/97688/97689) in urllib3 2.7.0; upgraded the first-party lock to 2.8.0, compatible with upstream urllib3~=2.0. Exact wheel SHA-256 locked; no vendor source changes. Repeat PyPI advisory audit of all five pinned runtime packages reported zero known vulnerabilities. This is not a bundled native-library audit or guarantee of absence of vulnerabilities.

## December 26 follow-up: urllib3 in the imported requirements file
`engines/python-tuf/requirements/pinned.txt` now names urllib3 2.8.0 instead of 2.7.0, so this one imported file differs from upstream v7.0.1. Nothing here installs from it: the runtime uses `requirements-linux-x86_64-py312.lock`, which has had 2.8.0 since December 13. The change ends three GitHub security alerts and keeps anyone from installing the old version from this file. The imported source code is unchanged.

## December 26: libraries in the Android part
Used as published packages, not copied into this repository. Versions are fixed in `android/trust/build.gradle.kts` and `android/app/build.gradle.kts`.

| Library | Version | License | Use |
| --- | --- | --- | --- |
| [sigstore-tuf](https://github.com/sigstore/sigstore-java), with sigstore-common | 3.0.0-rc1, commit 8338c17f5ddbe6e845b94b88762ae3e214d9e7c1 | Apache-2.0 | Applies the rules of The Update Framework. A release candidate |
| Guava, Gson and Bouncy Castle, brought by sigstore-tuf | 33.7.2-jre, 2.15.0 and 1.86 | Apache-2.0, Apache-2.0 and the Bouncy Castle license | Reading and comparing the files. Bouncy Castle does not check signatures here |
| [GoreeCloud UI for Android](https://github.com/GoreeCloud/gc-ui/releases/tag/v1.3.0) | 1.3.0 | MIT | Colors, type, menus. Its files are pinned by SHA-256 in `android/gradle/verification-metadata.xml` |
| AndroidX Activity, with Compose 1.13.0 and Material 3 1.5.0 | 1.13.0 | Apache-2.0 | The screens |
| desugar_jdk_libs | 2.1.5 | GPL-2.0 with the Classpath Exception | Functions that Android 12 lacks |

The web clients that sigstore-tuf brings are left out. The source of its updater, stores and signature checks was read, which is not a full audit. OSV listed no known vulnerability for these sigstore, Guava, Gson and Bouncy Castle versions on December 26, 2026. desugar_jdk_libs was not looked up there. Check them all again before any release.

## December 26: app icons in the preview catalog
`android/catalog/icons` holds the approved icons of 18 GoreeCloud apps, 192 pixels wide. They were rendered from `products/*/app-icon.svg` in [brand-assets](https://github.com/GoreeCloud/brand-assets). The drawings in `android/app/src/main/res/drawable` were converted from the approved App Store drawings and icon. The icons and names are GoreeCloud's marks. The code license does not cover them.

## January 1, 2027: installing
The session and answer handling in `android/install` was adapted from GoreeCloud's own [APK Installer](https://github.com/GoreeCloud/apk-installer), commit 5c7762c, MIT: `InstallController.kt`, `InstallDoctor.kt` and `ApkInspector.kt`. New published packages: kotlinx-coroutines-android 1.10.2 (Apache-2.0), and for tests only AndroidX UI Automator 2.3.0 (Apache-2.0). OSV listed no known vulnerability for either on January 1, 2027.
