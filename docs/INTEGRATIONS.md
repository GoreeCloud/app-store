# Integrations

Document revision: rev.2 | Edition: 0.1.0 | Last saved: 2027-01-02T02:05:34+00:00 | Status: Active development record | Location: docs/INTEGRATIONS.md

| System | State | Notes |
| --- | --- | --- |
| GoreeCloud UI | In use | Library 1.3.0 from its GitHub release, checked by SHA-256 when building |
| GoreeCloud Mesh | Planned | Mesh could tell which apps have a new version |
| GoreeCloud Identity | Planned | Only for people who want their app list on more than one device. Browsing and installing will never need an account |
| Open Sync | Planned | The app list and choices, encrypted, only if turned on |
| Wardveil | Planned | Findings about an app, shown in its passport |
| GoreeShield | Planned | What an app can do, checked against its own privacy record |
| APK Installer | Opens it | "Install from a file" opens APK Installer when it is on the phone. Its install code is reused in `android/install` |
| Android | In use | Versions and signing certificates of the catalog's apps. The full list of apps is never asked for |
| TUF, through sigstore-tuf and python-tuf | In use | See [the import register](../IMPORTS.md) |

No data leaves the phone. The preview has no internet permission.
