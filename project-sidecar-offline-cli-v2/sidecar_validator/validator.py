"""Semantic validation for plan and receipts against evaluation time."""

from __future__ import annotations

from datetime import datetime
from typing import Any

from sidecar_validator.errors import HoldError
from sidecar_validator.time_utils import parse_utc_instant


def validate_plan_semantics(plan: dict[str, Any]) -> None:
    """Enforce strictly increasing version codes and unique artifact digests in plan."""
    expected = plan["expected"]
    prev_code: int | None = None
    seen_digests: set[str] = set()

    for idx, entry in enumerate(expected):
        prefix = f"plan.expected[{idx}]"
        version_code = entry["version_code"]
        if prev_code is not None and version_code <= prev_code:
            raise HoldError("VERSION", f"{prefix}.version_code")
        prev_code = version_code

        sha256 = entry["sha256"]
        if sha256 in seen_digests:
            raise HoldError("ARTIFACT", f"{prefix}.sha256")
        seen_digests.add(sha256)


def validate_receipts_semantics(
    plan: dict[str, Any],
    receipts: dict[str, Any],
    as_of_dt: datetime,
) -> None:
    """Cross-check receipts against plan and evaluation timestamp in canonical order."""
    if receipts["run"] != plan["run"]:
        raise HoldError("RUN", "receipts.run")

    expected = plan["expected"]
    observations = receipts["observations"]
    max_age_seconds: int = plan["max_age_seconds"]
    prev_observed_at: datetime | None = None

    for idx in range(len(expected)):
        exp = expected[idx]
        obs = observations[idx]
        prefix = f"receipts.observations[{idx}]"

        if obs["revision"] != exp["revision"]:
            raise HoldError("REVISION", f"{prefix}.revision")

        if obs["version_code"] != exp["version_code"]:
            raise HoldError("VERSION", f"{prefix}.version_code")

        if obs["bytes"] != exp["bytes"]:
            raise HoldError("ARTIFACT", f"{prefix}.bytes")

        if obs["sha256"] != exp["sha256"]:
            raise HoldError("ARTIFACT", f"{prefix}.sha256")

        if obs["package"] != plan["package"]:
            raise HoldError("PACKAGE", f"{prefix}.package")

        if obs["signer_sha256"] != plan["signer_sha256"]:
            raise HoldError("SIGNER", f"{prefix}.signer_sha256")

        obs_dt = parse_utc_instant(obs["observed_at"], f"{prefix}.observed_at")
        if prev_observed_at is not None and obs_dt <= prev_observed_at:
            raise HoldError("ORDER", f"{prefix}.observed_at")
        if obs_dt > as_of_dt:
            raise HoldError("FUTURE", f"{prefix}.observed_at")

        delta = as_of_dt - obs_dt
        age_seconds = delta.days * 86400 + delta.seconds
        if age_seconds > max_age_seconds:
            raise HoldError("STALE", f"{prefix}.observed_at")
        prev_observed_at = obs_dt

        expected_prev = None if idx == 0 else expected[idx - 1]["sha256"]
        if obs["previous_sha256"] != expected_prev:
            raise HoldError("CHAIN", f"{prefix}.previous_sha256")

        if obs["signature_report"] != "pass":
            raise HoldError("SIGNATURE", f"{prefix}.signature_report")

        if idx > 0:
            if obs["in_place"] is not True:
                raise HoldError("IN_PLACE", f"{prefix}.in_place")
            if obs["before_sha256"] != exp["state_sha256"]:
                raise HoldError("STATE", f"{prefix}.before_sha256")
            if obs["restored_sha256"] != exp["state_sha256"]:
                raise HoldError("STATE", f"{prefix}.restored_sha256")

        if obs["reopened_sha256"] != exp["state_sha256"]:
            raise HoldError("STATE", f"{prefix}.reopened_sha256")
