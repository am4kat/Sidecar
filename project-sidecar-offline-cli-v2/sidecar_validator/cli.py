"""Command-line interface and validation pipeline orchestration."""

from __future__ import annotations

from dataclasses import dataclass
import sys

from sidecar_validator.artifact_check import verify_artifacts
from sidecar_validator.errors import HoldError, format_hold, format_pass
from sidecar_validator.schema_check import validate_plan_structure, validate_receipts_structure
from sidecar_validator.strict_json import read_and_parse_json
from sidecar_validator.time_utils import parse_utc_instant
from sidecar_validator.validator import validate_plan_semantics, validate_receipts_semantics

_HELP_TEXT = """Project Sidecar Offline CLI
Validate an Android release handoff against an independently retained plan.

Usage:
  python -B validate.py --plan PLAN --receipts RECEIPTS --as-of UTC_INSTANT [--artifacts DIR]
  python -B validate.py --help

Options:
  --plan PATH        Path to the independently retained plan JSON file (<= 1 MiB).
  --receipts PATH    Path to the submitted receipts JSON file (<= 1 MiB).
  --as-of INSTANT    Explicit UTC evaluation time in YYYY-MM-DDTHH:MM:SSZ form.
  --artifacts DIR    Optional directory containing baseline.bin, update.bin, rescue.bin.
  --help             Show this help message and exit 0.

Exit codes:
  0  PASS (or --help)
  2  HOLD (validation failure, unreadable input, or invalid usage)

Trust boundary:
  Metadata mode verifies structural and cross-file consistency only.
  Artifact mode independently measures lengths and SHA-256 digests of local files.
  Neither mode inspects APK internals, signatures/keys, installation, or runtime data.
"""

_KNOWN_OPTIONS = frozenset(("--plan", "--receipts", "--as-of", "--artifacts"))


@dataclass(frozen=True)
class CliArgs:
    plan_path: str
    receipts_path: str
    as_of_raw: str
    artifacts_dir: str | None


def parse_cli_args(argv: list[str]) -> CliArgs | None:
    """Parse exact CLI arguments. Returns None when --help is requested."""
    if argv == ["--help"]:
        return None
    if "--help" in argv:
        if len(argv) == 1:
            return None
        raise HoldError("USAGE", "cli")

    parsed: dict[str, str] = {}
    idx = 0
    while idx < len(argv):
        token = argv[idx]
        if token in _KNOWN_OPTIONS:
            if token in parsed:
                raise HoldError("USAGE", "cli")
            if idx + 1 >= len(argv):
                raise HoldError("USAGE", "cli")
            value = argv[idx + 1]
            if not value or value.startswith("--"):
                raise HoldError("USAGE", "cli")
            parsed[token] = value
            idx += 2
        elif "=" in token and token.split("=", 1)[0] in _KNOWN_OPTIONS:
            flag, value = token.split("=", 1)
            if flag in parsed or not value:
                raise HoldError("USAGE", "cli")
            parsed[flag] = value
            idx += 1
        else:
            raise HoldError("USAGE", "cli")

    if "--plan" not in parsed or "--receipts" not in parsed or "--as-of" not in parsed:
        raise HoldError("USAGE", "cli")

    return CliArgs(
        plan_path=parsed["--plan"],
        receipts_path=parsed["--receipts"],
        as_of_raw=parsed["--as-of"],
        artifacts_dir=parsed.get("--artifacts"),
    )


def run_validation(argv: list[str]) -> tuple[int, str]:
    """Execute the ordered validation pipeline and return (exit_code, stdout_text)."""
    try:
        args = parse_cli_args(argv)
        if args is None:
            return 0, _HELP_TEXT

        as_of_dt = parse_utc_instant(args.as_of_raw, "as_of")

        plan = read_and_parse_json(args.plan_path, "plan")
        validate_plan_structure(plan)
        validate_plan_semantics(plan)

        receipts = read_and_parse_json(args.receipts_path, "receipts")
        validate_receipts_structure(receipts)
        validate_receipts_semantics(plan, receipts, as_of_dt)

        files_checked = args.artifacts_dir is not None
        if args.artifacts_dir is not None:
            verify_artifacts(args.artifacts_dir, plan["expected"])

        return 0, format_pass(files_checked=files_checked) + "\n"
    except HoldError as exc:
        return 2, format_hold(exc.code, exc.at) + "\n"
    except Exception:
        return 2, format_hold("INPUT", "cli") + "\n"


def main(argv: list[str] | None = None) -> int:
    args = sys.argv[1:] if argv is None else argv
    exit_code, output = run_validation(args)
    sys.stdout.write(output)
    sys.stdout.flush()
    return exit_code
