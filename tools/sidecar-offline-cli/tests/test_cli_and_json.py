"""Tests for CLI invocation, evaluation time, strict JSON parsing, and schema checks."""

from __future__ import annotations

import json
from pathlib import Path
import tempfile
import unittest

from sidecar_validator.cli import run_validation
from tests.helpers import copy_golden_workspace, load_json_file, run_cli_subprocess, write_json_file


class CliAndJsonTests(unittest.TestCase):
    def test_missing_arguments_usage_hold(self) -> None:
        for argv in (
            [],
            ["--plan", "examples/plan.json", "--receipts", "examples/receipts.json"],
            ["--plan", "examples/plan.json", "--as-of", "2030-01-01T11:00:00Z"],
            ["--receipts", "examples/receipts.json", "--as-of", "2030-01-01T11:00:00Z"],
            ["--plan", "examples/plan.json", "--receipts", "examples/receipts.json", "--as-of", "2030-01-01T11:00:00Z", "--unknown", "x"],
            ["--plan", "examples/plan.json", "--plan", "examples/plan.json", "--receipts", "examples/receipts.json", "--as-of", "2030-01-01T11:00:00Z"],
            ["--plan", "examples/plan.json", "--receipts", "examples/receipts.json", "--as-of"],
        ):
            code, out = run_validation(argv)
            self.assertEqual(code, 2, msg=f"argv={argv}")
            self.assertEqual(out, '{"status":"HOLD","code":"USAGE","at":"cli"}\n')

        res = run_cli_subprocess(["--plan", "examples/plan.json"])
        self.assertEqual(res.returncode, 2)
        self.assertEqual(res.stderr, "")
        self.assertEqual(res.stdout, '{"status":"HOLD","code":"USAGE","at":"cli"}\n')

    def test_invalid_evaluation_time(self) -> None:
        for bad_time in (
            "2030-01-01T11:00:00",
            "2030-01-01T11:00:00+00:00",
            "2030-02-29T00:00:00Z",
            "2030-13-01T00:00:00Z",
            "2030-01-01T24:00:00Z",
            "not-a-timestamp",
        ):
            code, out = run_validation(
                [
                    "--plan",
                    "examples/plan.json",
                    "--receipts",
                    "examples/receipts.json",
                    "--as-of",
                    bad_time,
                ]
            )
            self.assertEqual(code, 2, msg=f"bad_time={bad_time}")
            self.assertEqual(out, '{"status":"HOLD","code":"TIME","at":"as_of"}\n')

    def test_missing_and_nonregular_json_inputs(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            tmp_dir = Path(tmp)
            plan_path, receipts_path, _ = copy_golden_workspace(tmp_dir)

            code, out = run_validation(
                [
                    "--plan",
                    str(tmp_dir / "missing_plan.json"),
                    "--receipts",
                    str(receipts_path),
                    "--as-of",
                    "2030-01-01T11:00:00Z",
                ]
            )
            self.assertEqual(code, 2)
            self.assertEqual(out, '{"status":"HOLD","code":"INPUT","at":"plan"}\n')

            code, out = run_validation(
                [
                    "--plan",
                    str(plan_path),
                    "--receipts",
                    str(tmp_dir / "missing_receipts.json"),
                    "--as-of",
                    "2030-01-01T11:00:00Z",
                ]
            )
            self.assertEqual(code, 2)
            self.assertEqual(out, '{"status":"HOLD","code":"INPUT","at":"receipts"}\n')

            # Directory passed as JSON input must fail safely with INPUT.
            code, out = run_validation(
                [
                    "--plan",
                    str(tmp_dir),
                    "--receipts",
                    str(receipts_path),
                    "--as-of",
                    "2030-01-01T11:00:00Z",
                ]
            )
            self.assertEqual(code, 2)
            self.assertEqual(out, '{"status":"HOLD","code":"INPUT","at":"plan"}\n')

    def test_oversized_json_inputs(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            tmp_dir = Path(tmp)
            plan_path, receipts_path, _ = copy_golden_workspace(tmp_dir)

            oversized = tmp_dir / "oversized.json"
            oversized.write_bytes(b" " * (1024 * 1024 + 1))

            code, out = run_validation(
                [
                    "--plan",
                    str(oversized),
                    "--receipts",
                    str(receipts_path),
                    "--as-of",
                    "2030-01-01T11:00:00Z",
                ]
            )
            self.assertEqual(code, 2)
            self.assertEqual(out, '{"status":"HOLD","code":"TOO_LARGE","at":"plan"}\n')

            code, out = run_validation(
                [
                    "--plan",
                    str(plan_path),
                    "--receipts",
                    str(oversized),
                    "--as-of",
                    "2030-01-01T11:00:00Z",
                ]
            )
            self.assertEqual(code, 2)
            self.assertEqual(out, '{"status":"HOLD","code":"TOO_LARGE","at":"receipts"}\n')

    def test_truncated_invalid_utf8_bom_and_nonfinite_json(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            tmp_dir = Path(tmp)
            plan_path, receipts_path, _ = copy_golden_workspace(tmp_dir)
            raw_plan = plan_path.read_bytes()

            truncated = tmp_dir / "truncated.json"
            truncated.write_bytes(raw_plan[:40])
            code, out = run_validation(
                ["--plan", str(truncated), "--receipts", str(receipts_path), "--as-of", "2030-01-01T11:00:00Z"]
            )
            self.assertEqual(code, 2)
            self.assertEqual(out, '{"status":"HOLD","code":"JSON","at":"plan"}\n')

            bad_utf8 = tmp_dir / "bad_utf8.json"
            bad_utf8.write_bytes(b'{"a": "\xff"}')
            code, out = run_validation(
                ["--plan", str(bad_utf8), "--receipts", str(receipts_path), "--as-of", "2030-01-01T11:00:00Z"]
            )
            self.assertEqual(code, 2)
            self.assertEqual(out, '{"status":"HOLD","code":"JSON","at":"plan"}\n')

            bom_file = tmp_dir / "bom.json"
            bom_file.write_bytes(b"\xef\xbb\xbf" + raw_plan)
            code, out = run_validation(
                ["--plan", str(bom_file), "--receipts", str(receipts_path), "--as-of", "2030-01-01T11:00:00Z"]
            )
            self.assertEqual(code, 2)
            self.assertEqual(out, '{"status":"HOLD","code":"JSON","at":"plan"}\n')

            for token in ("NaN", "Infinity", "-Infinity"):
                nonfinite = tmp_dir / f"{token}.json"
                nonfinite.write_text(f'{{"schema": {token}}}', encoding="utf-8")
                code, out = run_validation(
                    ["--plan", str(nonfinite), "--receipts", str(receipts_path), "--as-of", "2030-01-01T11:00:00Z"]
                )
                self.assertEqual(code, 2)
                self.assertEqual(out, '{"status":"HOLD","code":"JSON","at":"plan"}\n')

    def test_duplicate_json_keys_top_and_nested(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            tmp_dir = Path(tmp)
            plan_path, receipts_path, _ = copy_golden_workspace(tmp_dir)

            dup_top = tmp_dir / "dup_top.json"
            dup_top.write_text('{"schema": 1, "schema": 1}', encoding="utf-8")
            code, out = run_validation(
                ["--plan", str(dup_top), "--receipts", str(receipts_path), "--as-of", "2030-01-01T11:00:00Z"]
            )
            self.assertEqual(code, 2)
            self.assertEqual(out, '{"status":"HOLD","code":"DUPLICATE_KEY","at":"plan"}\n')

            dup_nested = tmp_dir / "dup_nested.json"
            dup_nested.write_text(
                '{"schema":1,"synthetic":true,"run":"orchard-01","observations":[{"stage":"baseline","stage":"baseline"}]}',
                encoding="utf-8",
            )
            code, out = run_validation(
                ["--plan", str(plan_path), "--receipts", str(dup_nested), "--as-of", "2030-01-01T11:00:00Z"]
            )
            self.assertEqual(code, 2)
            self.assertEqual(out, '{"status":"HOLD","code":"DUPLICATE_KEY","at":"receipts"}\n')

    def test_schema_failures(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            tmp_dir = Path(tmp)
            plan_path, receipts_path, _ = copy_golden_workspace(tmp_dir)
            base_plan = load_json_file(plan_path)
            base_receipts = load_json_file(receipts_path)

            # Unsupported schema version
            p = json.loads(json.dumps(base_plan))
            p["schema"] = 2
            write_json_file(plan_path, p)
            self.assertEqual(
                run_validation(["--plan", str(plan_path), "--receipts", str(receipts_path), "--as-of", "2030-01-01T11:00:00Z"]),
                (2, '{"status":"HOLD","code":"SCHEMA","at":"plan.schema"}\n'),
            )

            # False synthetic flag
            p = json.loads(json.dumps(base_plan))
            p["synthetic"] = False
            write_json_file(plan_path, p)
            self.assertEqual(
                run_validation(["--plan", str(plan_path), "--receipts", str(receipts_path), "--as-of", "2030-01-01T11:00:00Z"]),
                (2, '{"status":"HOLD","code":"SCHEMA","at":"plan.synthetic"}\n'),
            )

            # Boolean in integer field
            p = json.loads(json.dumps(base_plan))
            p["max_age_seconds"] = True
            write_json_file(plan_path, p)
            self.assertEqual(
                run_validation(["--plan", str(plan_path), "--receipts", str(receipts_path), "--as-of", "2030-01-01T11:00:00Z"]),
                (2, '{"status":"HOLD","code":"SCHEMA","at":"plan.max_age_seconds"}\n'),
            )

            # Fractional number in integer field
            p = json.loads(json.dumps(base_plan))
            p["expected"][0]["version_code"] = 100.5
            write_json_file(plan_path, p)
            self.assertEqual(
                run_validation(["--plan", str(plan_path), "--receipts", str(receipts_path), "--as-of", "2030-01-01T11:00:00Z"]),
                (2, '{"status":"HOLD","code":"SCHEMA","at":"plan.expected[0].version_code"}\n'),
            )

            # Invalid hex (uppercase)
            p = json.loads(json.dumps(base_plan))
            p["expected"][1]["revision"] = "A" * 40
            write_json_file(plan_path, p)
            self.assertEqual(
                run_validation(["--plan", str(plan_path), "--receipts", str(receipts_path), "--as-of", "2030-01-01T11:00:00Z"]),
                (2, '{"status":"HOLD","code":"SCHEMA","at":"plan.expected[1].revision"}\n'),
            )

            # Invalid package (single segment)
            p = json.loads(json.dumps(base_plan))
            p["package"] = "orchard"
            write_json_file(plan_path, p)
            self.assertEqual(
                run_validation(["--plan", str(plan_path), "--receipts", str(receipts_path), "--as-of", "2030-01-01T11:00:00Z"]),
                (2, '{"status":"HOLD","code":"SCHEMA","at":"plan.package"}\n'),
            )

            # Unexpected extra field (closed object)
            p = json.loads(json.dumps(base_plan))
            p["extra"] = 123
            write_json_file(plan_path, p)
            self.assertEqual(
                run_validation(["--plan", str(plan_path), "--receipts", str(receipts_path), "--as-of", "2030-01-01T11:00:00Z"]),
                (2, '{"status":"HOLD","code":"SCHEMA","at":"plan.extra"}\n'),
            )

            # Restore valid plan and test missing field + false synthetic in receipts
            write_json_file(plan_path, base_plan)

            r = json.loads(json.dumps(base_receipts))
            r["synthetic"] = False
            write_json_file(receipts_path, r)
            self.assertEqual(
                run_validation(["--plan", str(plan_path), "--receipts", str(receipts_path), "--as-of", "2030-01-01T11:00:00Z"]),
                (2, '{"status":"HOLD","code":"SCHEMA","at":"receipts.synthetic"}\n'),
            )

            r = json.loads(json.dumps(base_receipts))
            del r["observations"][2]["reopened_sha256"]
            write_json_file(receipts_path, r)
            self.assertEqual(
                run_validation(["--plan", str(plan_path), "--receipts", str(receipts_path), "--as-of", "2030-01-01T11:00:00Z"]),
                (2, '{"status":"HOLD","code":"SCHEMA","at":"receipts.observations[2].reopened_sha256"}\n'),
            )


if __name__ == "__main__":
    unittest.main()
