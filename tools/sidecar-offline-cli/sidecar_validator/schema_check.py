"""Structure and stage-sequence validation for plan and receipts documents."""

from __future__ import annotations

import re
from typing import Any

from sidecar_validator.errors import HoldError

STAGES: tuple[str, str, str] = ("baseline", "update", "rescue")
_STAGES_SET = frozenset(STAGES)
_SIGNATURE_REPORTS = frozenset(("pass", "fail", "untested"))

_RUN_RE = re.compile(r"^[a-z0-9][a-z0-9-]{0,63}$")
_PACKAGE_RE = re.compile(r"^[A-Za-z][A-Za-z0-9_]*(\.[A-Za-z][A-Za-z0-9_]*)+$")
_SHA256_RE = re.compile(r"^[0-9a-f]{64}$")
_REVISION_RE = re.compile(r"^[0-9a-f]{40}$")

MAX_VERSION_CODE = 2_100_000_000

_PLAN_TOP_KEYS = frozenset(
    ("schema", "synthetic", "run", "package", "signer_sha256", "max_age_seconds", "expected")
)
_PLAN_STAGE_KEYS = frozenset(
    ("stage", "revision", "version_code", "bytes", "sha256", "state_sha256")
)
_RECEIPTS_TOP_KEYS = frozenset(("schema", "synthetic", "run", "observations"))
_RECEIPTS_OBS_KEYS = frozenset(
    (
        "stage",
        "revision",
        "version_code",
        "bytes",
        "sha256",
        "package",
        "signer_sha256",
        "observed_at",
        "previous_sha256",
        "signature_report",
        "in_place",
        "before_sha256",
        "restored_sha256",
        "reopened_sha256",
    )
)


def _is_exact_int(value: Any) -> bool:
    return type(value) is int


def _is_exact_bool(value: Any) -> bool:
    return type(value) is bool


def _is_exact_str(value: Any) -> bool:
    return type(value) is str


def _require_key(obj: dict[str, Any], key: str, path: str) -> Any:
    if key not in obj:
        raise HoldError("SCHEMA", path)
    return obj[key]


def _check_closed_keys(obj: dict[str, Any], allowed: frozenset[str], prefix: str) -> None:
    extra = sorted(k for k in obj if k not in allowed)
    if extra:
        raise HoldError("SCHEMA", f"{prefix}.{extra[0]}")


def _validate_sha256(value: Any, path: str) -> None:
    if not _is_exact_str(value) or _SHA256_RE.fullmatch(value) is None:
        raise HoldError("SCHEMA", path)


def _validate_revision(value: Any, path: str) -> None:
    if not _is_exact_str(value) or _REVISION_RE.fullmatch(value) is None:
        raise HoldError("SCHEMA", path)


def _validate_package(value: Any, path: str) -> None:
    if not _is_exact_str(value) or _PACKAGE_RE.fullmatch(value) is None:
        raise HoldError("SCHEMA", path)


def _validate_run(value: Any, path: str) -> None:
    if not _is_exact_str(value) or _RUN_RE.fullmatch(value) is None:
        raise HoldError("SCHEMA", path)


def _validate_plan_entry(entry: Any, idx: int) -> None:
    prefix = f"plan.expected[{idx}]"
    if type(entry) is not dict:
        raise HoldError("SCHEMA", prefix)

    stage = _require_key(entry, "stage", f"{prefix}.stage")
    if not _is_exact_str(stage) or stage not in _STAGES_SET:
        raise HoldError("SCHEMA", f"{prefix}.stage")

    revision = _require_key(entry, "revision", f"{prefix}.revision")
    _validate_revision(revision, f"{prefix}.revision")

    version_code = _require_key(entry, "version_code", f"{prefix}.version_code")
    if not _is_exact_int(version_code) or not (1 <= version_code <= MAX_VERSION_CODE):
        raise HoldError("SCHEMA", f"{prefix}.version_code")

    byte_count = _require_key(entry, "bytes", f"{prefix}.bytes")
    if not _is_exact_int(byte_count) or byte_count < 1:
        raise HoldError("SCHEMA", f"{prefix}.bytes")

    sha256 = _require_key(entry, "sha256", f"{prefix}.sha256")
    _validate_sha256(sha256, f"{prefix}.sha256")

    state_sha256 = _require_key(entry, "state_sha256", f"{prefix}.state_sha256")
    _validate_sha256(state_sha256, f"{prefix}.state_sha256")

    _check_closed_keys(entry, _PLAN_STAGE_KEYS, prefix)


def validate_plan_structure(plan: Any) -> None:
    """Validate plan JSON structure and stage sequence."""
    if type(plan) is not dict:
        raise HoldError("SCHEMA", "plan")

    schema_ver = _require_key(plan, "schema", "plan.schema")
    if not _is_exact_int(schema_ver) or schema_ver != 1:
        raise HoldError("SCHEMA", "plan.schema")

    synthetic = _require_key(plan, "synthetic", "plan.synthetic")
    if not _is_exact_bool(synthetic) or synthetic is not True:
        raise HoldError("SCHEMA", "plan.synthetic")

    _validate_run(_require_key(plan, "run", "plan.run"), "plan.run")
    _validate_package(_require_key(plan, "package", "plan.package"), "plan.package")
    _validate_sha256(_require_key(plan, "signer_sha256", "plan.signer_sha256"), "plan.signer_sha256")

    max_age = _require_key(plan, "max_age_seconds", "plan.max_age_seconds")
    if not _is_exact_int(max_age) or max_age < 1:
        raise HoldError("SCHEMA", "plan.max_age_seconds")

    expected = _require_key(plan, "expected", "plan.expected")
    if type(expected) is not list:
        raise HoldError("SCHEMA", "plan.expected")

    for idx, entry in enumerate(expected):
        _validate_plan_entry(entry, idx)

    _check_closed_keys(plan, _PLAN_TOP_KEYS, "plan")

    if len(expected) != len(STAGES):
        raise HoldError("STAGES", "plan.expected")
    for idx, expected_stage in enumerate(STAGES):
        if expected[idx]["stage"] != expected_stage:
            raise HoldError("STAGES", f"plan.expected[{idx}].stage")


def _validate_receipt_observation(obs: Any, idx: int) -> None:
    prefix = f"receipts.observations[{idx}]"
    if type(obs) is not dict:
        raise HoldError("SCHEMA", prefix)

    stage = _require_key(obs, "stage", f"{prefix}.stage")
    if not _is_exact_str(stage) or stage not in _STAGES_SET:
        raise HoldError("SCHEMA", f"{prefix}.stage")

    _validate_revision(_require_key(obs, "revision", f"{prefix}.revision"), f"{prefix}.revision")

    version_code = _require_key(obs, "version_code", f"{prefix}.version_code")
    if not _is_exact_int(version_code) or not (1 <= version_code <= MAX_VERSION_CODE):
        raise HoldError("SCHEMA", f"{prefix}.version_code")

    byte_count = _require_key(obs, "bytes", f"{prefix}.bytes")
    if not _is_exact_int(byte_count) or byte_count < 1:
        raise HoldError("SCHEMA", f"{prefix}.bytes")

    _validate_sha256(_require_key(obs, "sha256", f"{prefix}.sha256"), f"{prefix}.sha256")
    _validate_package(_require_key(obs, "package", f"{prefix}.package"), f"{prefix}.package")
    _validate_sha256(
        _require_key(obs, "signer_sha256", f"{prefix}.signer_sha256"),
        f"{prefix}.signer_sha256",
    )

    observed_at = _require_key(obs, "observed_at", f"{prefix}.observed_at")
    if not _is_exact_str(observed_at):
        raise HoldError("SCHEMA", f"{prefix}.observed_at")

    previous_sha256 = _require_key(obs, "previous_sha256", f"{prefix}.previous_sha256")
    if previous_sha256 is not None:
        _validate_sha256(previous_sha256, f"{prefix}.previous_sha256")

    signature_report = _require_key(obs, "signature_report", f"{prefix}.signature_report")
    if not _is_exact_str(signature_report) or signature_report not in _SIGNATURE_REPORTS:
        raise HoldError("SCHEMA", f"{prefix}.signature_report")

    in_place = _require_key(obs, "in_place", f"{prefix}.in_place")
    before_sha256 = _require_key(obs, "before_sha256", f"{prefix}.before_sha256")
    restored_sha256 = _require_key(obs, "restored_sha256", f"{prefix}.restored_sha256")

    if stage == "baseline":
        if in_place is not None:
            raise HoldError("SCHEMA", f"{prefix}.in_place")
        if before_sha256 is not None:
            raise HoldError("SCHEMA", f"{prefix}.before_sha256")
        if restored_sha256 is not None:
            raise HoldError("SCHEMA", f"{prefix}.restored_sha256")
    else:
        if not _is_exact_bool(in_place):
            raise HoldError("SCHEMA", f"{prefix}.in_place")
        _validate_sha256(before_sha256, f"{prefix}.before_sha256")
        _validate_sha256(restored_sha256, f"{prefix}.restored_sha256")

    _validate_sha256(
        _require_key(obs, "reopened_sha256", f"{prefix}.reopened_sha256"),
        f"{prefix}.reopened_sha256",
    )

    _check_closed_keys(obs, _RECEIPTS_OBS_KEYS, prefix)


def validate_receipts_structure(receipts: Any) -> None:
    """Validate receipts JSON structure and stage sequence."""
    if type(receipts) is not dict:
        raise HoldError("SCHEMA", "receipts")

    schema_ver = _require_key(receipts, "schema", "receipts.schema")
    if not _is_exact_int(schema_ver) or schema_ver != 1:
        raise HoldError("SCHEMA", "receipts.schema")

    synthetic = _require_key(receipts, "synthetic", "receipts.synthetic")
    if not _is_exact_bool(synthetic) or synthetic is not True:
        raise HoldError("SCHEMA", "receipts.synthetic")

    _validate_run(_require_key(receipts, "run", "receipts.run"), "receipts.run")

    observations = _require_key(receipts, "observations", "receipts.observations")
    if type(observations) is not list:
        raise HoldError("SCHEMA", "receipts.observations")

    for idx, obs in enumerate(observations):
        _validate_receipt_observation(obs, idx)

    _check_closed_keys(receipts, _RECEIPTS_TOP_KEYS, "receipts")

    if len(observations) != len(STAGES):
        raise HoldError("STAGES", "receipts.observations")
    for idx, expected_stage in enumerate(STAGES):
        if observations[idx]["stage"] != expected_stage:
            raise HoldError("STAGES", f"receipts.observations[{idx}].stage")
