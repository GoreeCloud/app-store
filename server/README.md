# The store's file server

Document revision: rev.3 | Edition: 0.1.0 | Last saved: 2027-01-02T08:03:55+00:00 | Status: Prepared, not deployed | Location: server/README.md

It gives phones the signed app list, icons and app files over HTTPS. It has no accounts, uploads, database, analytics or admin page. **It is not running anywhere yet.**

## Why a break-in isn't enough to change an app

| Key | Where it stays | What it can do |
| --- | --- | --- |
| Main | Offline, behind a passphrase | Says which other keys count |
| App list | On the publisher's own computer | Signs the list of apps, with the SHA-256 and signing key of each |
| Freshness | On this server | Says for 7 days that the newest list is still the newest |

Someone who takes over this server can stop the downloads. They can't add or change an app, or bring back an old list, because phones refuse it.

## What it serves

Only names of these shapes, under `/v1/`. Everything else is a 404, and only reading is allowed.

- `HASH.apk`, `HASH.png` and `HASH.catalog.json`. The name is the file's SHA-256, so it can never change.
- `NUMBER.root.json`, `NUMBER.targets.json`, `NUMBER.snapshot.json` and `timestamp.json`, the signed files of [The Update Framework](https://theupdateframework.io).

The container can't write to the files, has no port of its own, can't reach the internet, and keeps no record of who asked for what. `server/test.sh` checks all of this with made-up files.

## Publishing

`publish/apps.json` lists the apps and the key that each must be signed with. Version, size, every requested permission (including names in the app’s own namespace) and SHA-256 are read from the file itself. A name prefix is not proof of permission ownership.

```sh
export PYTHONPATH=engines/python-tuf:.
python -m store.publish check --apps publish/apps.json --apks FOLDER --tools BUILD_TOOLS
python -m store.publish list  --apps publish/apps.json --apks FOLDER --tools BUILD_TOOLS --icons FOLDER --keys FOLDER --site FOLDER
```

It signs nothing when one app is unfit: a test build, the wrong or a shared key, an older version, a changed file with the same version number, "GoreeCloud" in the name under the icon, or something private inside. That means a private network address, someone's folder, a key, an access token or the address of one of GoreeCloud's own servers. An app with a `hold` reason is left out.

On this server, the packages come from `requirements-linux-x86_64-py313.lock`.

Then the new files go to this server, the snapshot last, and `python -m store.publish fresh` names the list. It first checks the whole list the way a phone would. A daily timer renews it, see `systemd/`.

## Keys

`python -m store.keys --keys FOLDER --site FOLDER` makes them. The owner runs it in a terminal and types the passphrase. A lost main key means that every phone needs a new version of the store.

## Taking it down

Remove the site from the public web server and stop this container. Apps on phones keep working. Phones that saw a list never accept an older one, so keep the folder with the signed files.
