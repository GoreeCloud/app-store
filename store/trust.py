"""Linux owner-local TUF enrollment and offline catalog inspection.

The caller's UID and the private state directory's ancestors are trusted.
Repository media are not trusted. No network, installation, or signing occurs.
"""
import fcntl
import hashlib
import hmac
import os
import re
import stat
from contextlib import contextmanager
from pathlib import Path

from tuf.api.exceptions import DownloadError, DownloadHTTPError
from tuf.ngclient import Updater
from tuf.ngclient.fetcher import FetcherInterface

from store.catalog import MAX_CATALOG, Application, read_verified_catalog

BASE = "https://offline.invalid/metadata/"
ROOT_LIMIT = 512_000
METADATA_LIMIT = 5_000_000
FILENAME = re.compile(r"[A-Za-z0-9][A-Za-z0-9_.-]{0,150}\.json", re.ASCII)
PIN = re.compile(r"[0-9a-f]{64}", re.ASCII)


def _read_at(directory_fd: int, name: str, limit: int) -> bytes:
    fd = os.open(name, os.O_RDONLY | os.O_NOFOLLOW | os.O_NONBLOCK, dir_fd=directory_fd)
    with os.fdopen(fd, "rb") as stream:
        info = os.fstat(stream.fileno())
        if not stat.S_ISREG(info.st_mode) or info.st_size > limit:
            raise ValueError("not a bounded regular file")
        data = stream.read(limit + 1)
        if len(data) > limit:
            raise ValueError("file exceeds limit")
        return data


def read_file(path: Path, limit: int) -> bytes:
    """No symlink at the file or its immediate parent; no FIFO/device reads."""
    fd = os.open(path.parent, os.O_RDONLY | os.O_DIRECTORY | os.O_NOFOLLOW)
    try:
        return _read_at(fd, path.name, limit)
    finally:
        os.close(fd)


class OfflineFetcher(FetcherInterface):
    """Only named metadata files in one opened directory; no URL dereferencing."""

    def __init__(self, directory_fd: int):
        self.directory_fd = directory_fd

    def _fetch(self, url: str):
        name = url.removeprefix(BASE)
        if not url.startswith(BASE) or not FILENAME.fullmatch(name):
            raise DownloadError("offline metadata path rejected")
        try:
            return iter((_read_at(self.directory_fd, name, METADATA_LIMIT),))
        except FileNotFoundError as exc:
            raise DownloadHTTPError("metadata absent", 404) from exc


def _private_directory(path: Path) -> None:
    info = path.lstat()
    if not stat.S_ISDIR(info.st_mode) or info.st_uid != os.getuid() or info.st_mode & 0o077:
        raise ValueError("state must be a real owner-private directory")


def enroll(state: Path, root: Path, expected_sha256: str) -> None:
    """Explicit one-time bootstrap from an independently obtained root pin.

    Never overwrite or reset any existing state, even an incomplete enrollment.
    """
    if not PIN.fullmatch(expected_sha256):
        raise ValueError("expected SHA-256 must be lowercase hexadecimal")
    content = read_file(root, ROOT_LIMIT)
    if not hmac.compare_digest(hashlib.sha256(content).hexdigest(), expected_sha256):
        raise ValueError("root digest mismatch")
    state.mkdir(mode=0o700)
    metadata = state / "metadata"
    metadata.mkdir(mode=0o700)
    (state / "lock").touch(mode=0o600, exist_ok=False)
    # Updater performs the initial TUF root parsing and self-signature check.
    # An OfflineFetcher with invalid fd cannot make external requests.
    Updater(str(metadata), BASE, fetcher=OfflineFetcher(-1), bootstrap=content)
    with (state / "enrolled.sha256").open("x", encoding="ascii") as marker:
        marker.write(expected_sha256 + "\n")
    os.chmod(state / "enrolled.sha256", 0o600)


@contextmanager
def _locked(state: Path):
    _private_directory(state)
    _private_directory(state / "metadata")
    fd = os.open(state / "lock", os.O_RDONLY | os.O_NOFOLLOW | os.O_NONBLOCK)
    try:
        info = os.fstat(fd)
        if not stat.S_ISREG(info.st_mode) or info.st_uid != os.getuid() or info.st_mode & 0o077:
            raise ValueError("invalid state lock")
        fcntl.flock(fd, fcntl.LOCK_EX | fcntl.LOCK_NB)
        marker = read_file(state / "enrolled.sha256", 65).decode("ascii")
        if not PIN.fullmatch(marker.strip()):
            raise ValueError("incomplete enrollment")
        metadata = state / "metadata"
        # TUF itself maintains this narrowly scoped relative symlink.
        link = os.readlink(metadata / "root.json")
        if not re.fullmatch(r"root_history/[1-9][0-9]*\.root\.json", link):
            raise ValueError("invalid cached root link")
        read_file(metadata / link, ROOT_LIMIT)
        if (state / "refreshed").exists():
            for name in ("timestamp.json", "snapshot.json", "targets.json"):
                read_file(metadata / name, METADATA_LIMIT)
        yield metadata
    finally:
        os.close(fd)


def inspect_catalog(state: Path, metadata_directory: Path, catalog: Path) -> tuple[Application, ...]:
    """Refresh trusted metadata, authenticate bytes, and return validated entries.

    Reuse the existing protected TUF cache. Failed refreshes never trigger
    re-enrollment, stale results, or fallback to an unsigned catalog.
    """
    with _locked(state) as metadata:
        fd = os.open(metadata_directory, os.O_RDONLY | os.O_DIRECTORY | os.O_NOFOLLOW)
        try:
            content = read_file(catalog, MAX_CATALOG)
            updater = Updater(str(metadata), BASE, fetcher=OfflineFetcher(fd), bootstrap=None)
            result = read_verified_catalog(updater, content)
            marker = state / "refreshed"
            if not marker.exists():
                marker.touch(mode=0o600, exist_ok=False)
            return result
        finally:
            os.close(fd)
