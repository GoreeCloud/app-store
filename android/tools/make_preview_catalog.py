"""Signs the catalog that the preview app carries inside itself.

The words and numbers come from android/catalog/apps.json. The keys are new on every run and are
never written to disk, so this can never become the real catalog. Nothing here is a way to publish.

    PYTHONPATH=engines/python-tuf:. python android/tools/make_preview_catalog.py FOLDER
"""
import json
import shutil
import sys
from datetime import datetime, timedelta, timezone
from hashlib import sha256
from pathlib import Path

from android.tools.make_test_catalogs import Repository

HERE = Path(__file__).resolve().parent.parent / "catalog"
MAX_ICON = 262_144
LASTS = timedelta(days=180)


def main(out):
    content = json.loads((HERE / "apps.json").read_text())
    shutil.rmtree(out, ignore_errors=True)
    files = out / "catalog" / "files"
    files.mkdir(parents=True)
    for app in content["apps"]:
        icon = (HERE / "icons" / f"{app['id']}.png").read_bytes()
        if len(icon) > MAX_ICON or not icon.startswith(b"\x89PNG"):
            raise SystemExit(f"{app['id']}: not a small PNG icon")
        app["details"]["icon"] = sha256(icon).hexdigest()
        (files / f"{app['details']['icon']}.png").write_bytes(icon)
    repo = Repository(until=datetime.now(timezone.utc).replace(microsecond=0) + LASTS)
    repo.publish(files, content)
    (out / "catalog" / "trusted-root.json").write_bytes(repo.root_file)
    print(f"signed a preview catalog with {len(content['apps'])} apps")


if __name__ == "__main__":
    main(Path(sys.argv[1]))
