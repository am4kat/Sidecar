"""Strict bounded UTF-8 JSON loader with duplicate-key and nonfinite rejection."""

from __future__ import annotations

import json
import os
import stat
from typing import Any

from sidecar_validator.errors import HoldError

MAX_JSON_BYTES = 1024 * 1024  # 1 MiB
_CHUNK_BYTES = 65536


class DuplicateKeyError(ValueError):
    """Raised when a JSON object contains duplicate keys at any depth."""


def _reject_duplicate_keys(pairs: list[tuple[str, Any]]) -> dict[str, Any]:
    obj: dict[str, Any] = {}
    for key, value in pairs:
        if key in obj:
            raise DuplicateKeyError(key)
        obj[key] = value
    return obj


def _reject_nonfinite(token: str) -> Any:
    raise ValueError(f"nonfinite:{token}")


def read_and_parse_json(path_str: str, doc_label: str) -> Any:
    """Read a local regular JSON file (<= 1 MiB) and parse it strictly."""
    if not path_str or "\x00" in path_str:
        raise HoldError("INPUT", doc_label)

    open_flags = os.O_RDONLY | getattr(os, "O_NONBLOCK", 0)
    try:
        fd = os.open(path_str, open_flags)
    except OSError as exc:
        raise HoldError("INPUT", doc_label) from exc

    chunks: list[bytes] = []
    total = 0
    try:
        try:
            st = os.fstat(fd)
        except OSError as exc:
            raise HoldError("INPUT", doc_label) from exc

        if not stat.S_ISREG(st.st_mode):
            raise HoldError("INPUT", doc_label)

        if st.st_size > MAX_JSON_BYTES:
            raise HoldError("TOO_LARGE", doc_label)

        while True:
            try:
                chunk = os.read(fd, _CHUNK_BYTES)
            except OSError as exc:
                raise HoldError("INPUT", doc_label) from exc
            if not chunk:
                break
            total += len(chunk)
            if total > MAX_JSON_BYTES:
                raise HoldError("TOO_LARGE", doc_label)
            chunks.append(chunk)
    finally:
        os.close(fd)

    raw = b"".join(chunks)
    try:
        text = raw.decode("utf-8")
    except UnicodeDecodeError as exc:
        raise HoldError("JSON", doc_label) from exc

    if text.startswith("\ufeff"):
        raise HoldError("JSON", doc_label)

    try:
        return json.loads(
            text,
            object_pairs_hook=_reject_duplicate_keys,
            parse_constant=_reject_nonfinite,
        )
    except DuplicateKeyError as exc:
        raise HoldError("DUPLICATE_KEY", doc_label) from exc
    except (json.JSONDecodeError, ValueError, RecursionError) as exc:
        raise HoldError("JSON", doc_label) from exc
