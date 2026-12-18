"""Strict UTC calendar instant parsing."""

from __future__ import annotations

from datetime import datetime, timezone
import re

from sidecar_validator.errors import HoldError

_UTC_RE = re.compile(r"^(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2}):(\d{2})Z$")


def parse_utc_instant(value: str, at: str) -> datetime:
    """Parse an exact YYYY-MM-DDTHH:MM:SSZ UTC instant or raise TIME."""
    match = _UTC_RE.fullmatch(value)
    if match is None:
        raise HoldError("TIME", at)

    year, month, day, hour, minute, second = (int(part) for part in match.groups())
    try:
        return datetime(year, month, day, hour, minute, second, tzinfo=timezone.utc)
    except ValueError as exc:
        raise HoldError("TIME", at) from exc
