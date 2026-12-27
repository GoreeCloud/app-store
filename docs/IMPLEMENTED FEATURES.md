# Implemented features

Document revision: rev.2 | Edition: 0.1.0 | Last saved: 2026-12-27T07:55:00+00:00 | Status: Active development record | Location: docs/IMPLEMENTED FEATURES.md

Only what exists in this source is listed. "Tested" means by the hosted checks of the pull request that added it. Nothing has been released.

## Android preview, 0.1.0-dev.1
Android 12 or later. The debug build is a separate app, `com.goreecloud.appstore.preview`.

| What | How it works now |
| --- | --- |
| Setup in three steps | A welcome, Android's own switch for installing apps, and how apps should update. The choices are saved on the phone. Nothing uses the update choice yet, except the three-day wait in lists |
| Discover | One featured app, a flat list, and search by name and purpose |
| App page with a passport | Who must have signed it, license and source, what Android lets it do, internet use, and every permission by name. Each line opens to say more |
| Library | The catalog's apps that are on this phone, their versions, and whether each one is signed with the right key |
| Updates | Ready, waiting on purpose, and updated earlier. The apps in the bag look around when there is nothing to do |
| Signed catalog | The app shows nothing from a catalog that isn't signed, has run out, was changed or is older than the last one. Icons are checked by their SHA-256 |
| Light and dark, reduced motion | Follows Android |

**The catalog inside the preview is a test catalog.** It is signed during the build with keys that are thrown away. Its facts were read from the real APKs on December 26, 2026.

**Not there yet:** downloads, installing and updating. Their buttons say so when tapped. The preview has no internet permission.

## Publishing
`python -m store.publish` checks app files, signs the app list and says which list is the newest. It refuses test builds, wrong or shared keys, older versions and files with something private inside. The [file server](../server/README.md) gives phones only the signed files. Tested with made-up apps, and rehearsed with real ones and throwaway keys. **Nothing is deployed, and no real key exists.**

## Checking a catalog on Linux
`python -m store` enrolls a trusted root and reads a local signed catalog. It accepts the same files as the Android app. See the [README](../README.md).

## Known limits
- The TUF library on Android is a release candidate, so the store can't be called Stable.
- The debug build carries whole libraries. A shrunk release build has not been made.
- Not tested with TalkBack, on a tablet or on a foldable.
