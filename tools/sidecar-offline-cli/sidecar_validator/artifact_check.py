"""Safe bounded-chunk local artifact verification without directory scanning."""

from __future__ import annotations

import hashlib
import os
import stat
from typing import Any

from sidecar_validator.errors import HoldError

_CHUNK_BYTES = 65536


def _verify_single_artifact(
    artifacts_dir: str,
    dir_real: str,
    stage: str,
    expected_bytes: int,
    expected_sha256: str,
) -> None:
    at = f"files.{stage}"
    filename = f"{stage}.bin"
    candidate = os.path.join(artifacts_dir, filename)

    try:
        lstat_res = os.lstat(candidate)
    except OSError as exc:
        raise HoldError("FILE_ACCESS", at) from exc

    if stat.S_ISLNK(lstat_res.st_mode) or not stat.S_ISREG(lstat_res.st_mode):
        raise HoldError("FILE_ACCESS", at)

    real_candidate = os.path.realpath(candidate)
    if os.path.dirname(real_candidate) != dir_real or os.path.basename(real_candidate) != filename:
        raise HoldError("FILE_ACCESS", at)

    open_flags = os.O_RDONLY | getattr(os, "O_NOFOLLOW", 0) | getattr(os, "O_NONBLOCK", 0)
    try:
        fd = os.open(candidate, open_flags)
    except OSError as exc:
        raise HoldError("FILE_ACCESS", at) from exc

    try:
        try:
            st_before = os.fstat(fd)
        except OSError as exc:
            raise HoldError("FILE_ACCESS", at) from exc

        if not stat.S_ISREG(st_before.st_mode):
            raise HoldError("FILE_ACCESS", at)

        if (st_before.st_dev, st_before.st_ino) != (lstat_res.st_dev, lstat_res.st_ino):
            raise HoldError("FILE_ACCESS", at)

        if st_before.st_size != expected_bytes:
            raise HoldError("FILE_SIZE", at)

        hasher = hashlib.sha256()
        total_read = 0
        while True:
            try:
                chunk = os.read(fd, _CHUNK_BYTES)
            except OSError as exc:
                raise HoldError("FILE_ACCESS", at) from exc
            if not chunk:
                break
            total_read += len(chunk)
            if total_read > expected_bytes:
                raise HoldError("FILE_ACCESS", at)
            hasher.update(chunk)

        try:
            st_after = os.fstat(fd)
        except OSError as exc:
            raise HoldError("FILE_ACCESS", at) from exc

        if (
            (st_after.st_dev, st_after.st_ino) != (st_before.st_dev, st_before.st_ino)
            or st_after.st_size != st_before.st_size
            or st_after.st_mtime_ns != st_before.st_mtime_ns
            or total_read != expected_bytes
        ):
            raise HoldError("FILE_ACCESS", at)

        if hasher.hexdigest() != expected_sha256:
            raise HoldError("FILE_DIGEST", at)
    finally:
        os.close(fd)


def verify_artifacts(artifacts_dir: str, expected: list[dict[str, Any]]) -> None:
    """Verify baseline.bin, update.bin, and rescue.bin in stage order."""
    if not artifacts_dir or "\x00" in artifacts_dir:
        raise HoldError("FILE_ACCESS", "files.baseline")

    try:
        dir_lstat = os.lstat(artifacts_dir)
    except OSError as exc:
        raise HoldError("FILE_ACCESS", "files.baseline") from exc

    if stat.S_ISLNK(dir_lstat.st_mode) or not stat.S_ISDIR(dir_lstat.st_mode):
        raise HoldError("FILE_ACCESS", "files.baseline")

    dir_real = os.path.realpath(artifacts_dir)

    for entry in expected:
        _verify_single_artifact(
            artifacts_dir=artifacts_dir,
            dir_real=dir_real,
            stage=entry["stage"],
            expected_bytes=entry["bytes"],
            expected_sha256=entry["sha256"],
        )
