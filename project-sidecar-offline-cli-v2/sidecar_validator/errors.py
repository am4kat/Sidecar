"""Error model and single-line JSON output formatting."""

from __future__ import annotations

import json


class HoldError(Exception):
    """Deterministic validation failure mapped to a HOLD result."""

    def __init__(self, code: str, at: str) -> None:
        super().__init__(code)
        self.code = code
        self.at = at


def format_pass(*, files_checked: bool) -> str:
    """Return compact single-line PASS JSON without trailing newline."""
    payload = {
        "status": "PASS",
        "metadata": "consistent",
        "files": "matched" if files_checked else "unchecked",
        "signature": "reported",
        "recovery": "reported",
    }
    return json.dumps(payload, separators=(",", ":"), ensure_ascii=True)


def format_hold(code: str, at: str) -> str:
    """Return compact single-line HOLD JSON without trailing newline."""
    payload = {
        "status": "HOLD",
        "code": code,
        "at": at,
    }
    return json.dumps(payload, separators=(",", ":"), ensure_ascii=True)
