# App Store for Android

The Android app, in Kotlin and Jetpack Compose, for Android 12 and later. It has two parts: `app` has the screens, and `trust` decides whether a catalog can be believed. There are no downloads and no installing yet.

## What `app` does

It shows the approved screens: setup, Discover, an app's page with its passport, Library and Updates. Everything it says about an app comes from the signed catalog or from Android itself.

- **The catalog is inside the app.** `tools/make_preview_catalog.py` signs [`catalog/apps.json`](catalog/apps.json) before every build, with new keys that are never saved.
- **It asks only about apps in the catalog.** It never asks Android for the full list.
- **Buttons that can't work yet say so.** Nothing pretends to download.

## What `trust` does

`CatalogTrust` returns the list of apps only when the catalog:

- is signed by the keys that come inside the app
- is not past its last day
- is not older than the one this phone accepted last
- has not been changed since it was signed
- follows the same rules as [`store/catalog.py`](../store/catalog.py)

Anything else is a refusal with a reason, so the app can say what went wrong.

## How it works

The rules are those of [The Update Framework](https://theupdateframework.io). [sigstore-tuf](https://github.com/sigstore/sigstore-java/tree/v3.0.0-rc1/sigstore-tuf) 3.0.0-rc1 (Apache-2.0) applies them. This module adds what a phone needs:

| Addition | Why |
| --- | --- |
| Signatures are checked with Android's own cryptography, ECDSA P-256 only | The library uses Bouncy Castle under a name that Android already uses for a smaller one |
| A damaged or missing record of the last catalog is a refusal | The library would start over, and an old catalog would be accepted again |
| A limit on every file that is read, and plain file names only | The source may be hostile |
| Google's core library desugaring | The library uses functions that came after Android 12. An app that uses this module must turn it on as well |
| One check at a time | Two at once could mix their records |

**Publishing a catalog:** use consistent snapshots and ECDSA P-256 keys. Ed25519 keys are refused.

## Limits

- The library is a release candidate. The store can't be called Stable before its final version is used and tested.
- Android 12 or later. On Android 8 the library stopped at once, because it uses a function that Android has only since version 12.
- The app's private folder is trusted. Someone with full control of the phone can change it.
- The phone's clock decides whether a catalog is out of date.
- Nothing connects to a server yet, and no real catalog or signing key exists.
- `catalog/apps.json` was read from the APKs on December 26, 2026. It goes out of date when those apps change.

## Test it

The test catalogs are signed with new keys on every run, by a different library than the one that checks them. Run this from the top folder, with the packages from `requirements-linux-x86_64-py312.lock` installed:

```sh
PYTHONPATH=engines/python-tuf python android/tools/make_test_catalogs.py android/trust/build/test-catalogs/catalogs
PYTHONPATH=engines/python-tuf:. python android/tools/make_preview_catalog.py android/app/build/preview-catalog
cd android
gradle testDebugUnitTest            # on this computer
gradle connectedDebugAndroidTest    # on an emulator, never on a real phone
gradle :app:assembleDebug           # the preview app
```

GitHub runs both on Android 12 (API 31), the oldest supported version, and Android 15 (API 35). It keeps a picture of every screen, to compare with the approved drawings.
