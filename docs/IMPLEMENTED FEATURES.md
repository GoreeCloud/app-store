# Implemented features

Document revision: rev.4 | Edition: 0.1.0 | Last saved: 2027-01-02T08:03:55+00:00 | Status: Active development record | Location: docs/IMPLEMENTED FEATURES.md

Only what exists in this source is listed. "Tested" means by the hosted checks of the pull request that added it. Nothing has been released.

## Android preview, 0.1.0-dev.2
Android 12 or later. The debug build is a separate app, `com.goreecloud.appstore.preview`.

| What | How it works now |
| --- | --- |
| Setup in three steps | A welcome, Android's own switch for installing apps, and how apps should update. The choices are saved on the phone. Nothing uses the update choice yet, except the three-day wait in lists |
| Discover | One featured app, a flat list, and search by name and purpose |
| App page with a passport | Who must have signed it, license and source, what Android lets it do, internet use, and every requested permission by name. Each line opens to say more. For an older signed list, only a same-namespace permission that the APK itself declares with plain signature protection may be omitted; this check awaits hosted qualification. |
| Library | The catalog's apps that are on this phone, their versions, and whether each one is signed with the right key |
| Updates | Ready, waiting on purpose, and updated earlier. The apps in the bag look around when there is nothing to do |
| Signed catalog | The app shows nothing from a catalog that isn't signed, has run out, was changed or is older than the last one. Icons are checked by their SHA-256 |
| An app's way to the phone | One page for every step and every ending, with the real steps of `android/install`. The app drops into the bag, the handle fills up with the download, and the finished app pops out. Updates show a bar in the list |
| Settings | Only on Wi-Fi and Android's install switch work. Profile, How apps update, Labs and Screenshots say how things are. AI can be filled in but not saved. The pages behind How apps update, Screenshots, Support and About say that they are still being made |
| Problems | No connection, a refused list, an empty library and the wait for the list each have a page of their own. A list that was accepted earlier stays readable without a connection until the store is closed |
| Light and dark, reduced motion | Follows Android |

**The catalog inside the preview is a test catalog.** It is signed during the build with keys that are thrown away. Its facts were read from the real APKs on December 26, 2026.

**Not there yet:** downloads. The preview has no address to get apps from and no internet permission, so Install and Update say so when tapped. The pages for installing were tested with made-up steps, and the installing code by itself with made-up apps.

## Publishing
`python -m store.publish` checks app files, signs the app list and says which list is the newest. It refuses test builds, wrong or shared keys, older versions and files with something private inside. The [file server](../server/README.md) gives phones only the signed files. Tested with made-up apps, and rehearsed with real ones and throwaway keys. **Nothing is deployed, and no real key exists.**

## Checking a catalog on Linux
`python -m store` enrolls a trusted root and reads a local signed catalog. It accepts the same files as the Android app. See the [README](../README.md).

## Known limits
- The TUF library on Android is a release candidate, so the store can't be called Stable.
- The debug build carries whole libraries. A shrunk release build has not been made.
- Not tested with TalkBack, on a tablet or on a foldable.
