# App Store for Android

The Android app, in Kotlin and Jetpack Compose, for Android 12 and later. It has three parts: `app` has the screens, `trust` decides whether a catalog can be believed, and `install` gets an app and hands it to Android. The screens show the steps of `install`, but there is no address to get apps from yet, so the preview can't download or install.

## What `app` does

It shows the approved screens: setup, Discover, an app's page with its passport, an app's way to the phone, Library, Updates, settings, and what to do when something is wrong. Everything it says about an app comes from the signed catalog or from Android itself.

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

## What `install` does

`Installer` takes one app at a time through these steps, and says which one it is at:

1. **May it begin?** The person has allowed the store in Android's settings. An app that is already here has the listed key and an older version.
2. **Get the file.** It reads exactly the listed number of bytes, and the SHA-256 must be the listed one.
3. **Look inside.** Name, version and key are the listed ones, and the file asks for no permission that its passport doesn't show.
4. **Hand it to Android,** with the bytes checked once more on the way. Android asks the person.
5. **Look at the phone.** It says "installed" only when the listed version with the listed key is really there. Android hides apps that have no icon on the home screen. For those, the store says that it couldn't look.

An update goes over the old version, so Android keeps the app's data. The store never removes an app. A refusal before step 4 means that Android was given nothing. Its session and answer handling come from [APK Installer](https://github.com/GoreeCloud/apk-installer).

**Missing:** a source on the network, a download that goes on when the store is closed, and updates without a question.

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
python3 tools/make_test_apps.py "$ANDROID_HOME" install/build/test-apps
gradle testDebugUnitTest            # on this computer
gradle connectedDebugAndroidTest    # on an emulator, never on a real phone
gradle :app:assembleDebug           # the preview app
```

GitHub runs both on Android 12 (API 31), the oldest supported version, and Android 15 (API 35). It keeps a picture of every screen, to compare with the approved drawings.
