"""Tests for golden commands, alternate fixture, key shuffling, and recovery replay."""

from __future__ import annotations

import hashlib
from pathlib import Path
import tempfile
import unittest

from tests.helpers import (
    ALTERNATE_DIR,
    EXAMPLES_DIR,
    copy_golden_workspace,
    load_json_file,
    run_cli_subprocess,
    shuffle_dict_keys,
    write_json_file,
)


class GoldenAndAlternateTests(unittest.TestCase):
    def test_help_exits_zero_and_empty_stderr(self) -> None:
        res = run_cli_subprocess(["--help"])
        self.assertEqual(res.returncode, 0)
        self.assertEqual(res.stderr, "")
        self.assertIn("--plan", res.stdout)
        self.assertIn("--receipts", res.stdout)
        self.assertIn("--as-of", res.stdout)
        self.assertIn("--artifacts", res.stdout)

    def test_golden_metadata_only_pass(self) -> None:
        res = run_cli_subprocess(
            [
                "--plan",
                "examples/plan.json",
                "--receipts",
                "examples/receipts.json",
                "--as-of",
                "2030-01-01T11:00:00Z",
            ]
        )
        self.assertEqual(res.returncode, 0)
        self.assertEqual(res.stderr, "")
        self.assertEqual(
            res.stdout,
            '{"status":"PASS","metadata":"consistent","files":"unchecked","signature":"reported","recovery":"reported"}\n',
        )

    def test_golden_with_artifacts_pass(self) -> None:
        res = run_cli_subprocess(
            [
                "--plan",
                "examples/plan.json",
                "--receipts",
                "examples/receipts.json",
                "--as-of",
                "2030-01-01T11:00:00Z",
                "--artifacts",
                "examples/files",
            ]
        )
        self.assertEqual(res.returncode, 0)
        self.assertEqual(res.stderr, "")
        self.assertEqual(
            res.stdout,
            '{"status":"PASS","metadata":"consistent","files":"matched","signature":"reported","recovery":"reported"}\n',
        )

    def test_golden_stale_one_second_beyond_boundary(self) -> None:
        res = run_cli_subprocess(
            [
                "--plan",
                "examples/plan.json",
                "--receipts",
                "examples/receipts.json",
                "--as-of",
                "2030-01-01T11:00:01Z",
            ]
        )
        self.assertEqual(res.returncode, 2)
        self.assertEqual(res.stderr, "")
        self.assertEqual(
            res.stdout,
            '{"status":"HOLD","code":"STALE","at":"receipts.observations[0].observed_at"}\n',
        )

    def test_golden_disposable_update_bin_digest_mismatch(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            plan_path, receipts_path, files_dir = copy_golden_workspace(Path(tmp))
            (files_dir / "update.bin").write_bytes(b"UPDATE")

            res = run_cli_subprocess(
                [
                    "--plan",
                    str(plan_path),
                    "--receipts",
                    str(receipts_path),
                    "--as-of",
                    "2030-01-01T11:00:00Z",
                    "--artifacts",
                    str(files_dir),
                ]
            )
            self.assertEqual(res.returncode, 2)
            self.assertEqual(res.stderr, "")
            self.assertEqual(
                res.stdout,
                '{"status":"HOLD","code":"FILE_DIGEST","at":"files.update"}\n',
            )

    def test_golden_disposable_rescue_reopened_seed_state_hold(self) -> None:
        seed_sha256 = hashlib.sha256(b"seed").hexdigest()
        with tempfile.TemporaryDirectory() as tmp:
            plan_path, receipts_path, files_dir = copy_golden_workspace(Path(tmp))
            receipts = load_json_file(receipts_path)
            receipts["observations"][2]["reopened_sha256"] = seed_sha256
            write_json_file(receipts_path, receipts)

            res = run_cli_subprocess(
                [
                    "--plan",
                    str(plan_path),
                    "--receipts",
                    str(receipts_path),
                    "--as-of",
                    "2030-01-01T11:00:00Z",
                    "--artifacts",
                    str(files_dir),
                ]
            )
            self.assertEqual(res.returncode, 2)
            self.assertEqual(res.stderr, "")
            self.assertEqual(
                res.stdout,
                '{"status":"HOLD","code":"STATE","at":"receipts.observations[2].reopened_sha256"}\n',
            )

    def test_alternate_valid_package_and_version_sequence(self) -> None:
        res_meta = run_cli_subprocess(
            [
                "--plan",
                str(ALTERNATE_DIR / "plan.json"),
                "--receipts",
                str(ALTERNATE_DIR / "receipts.json"),
                "--as-of",
                "2031-06-15T08:30:00Z",
            ]
        )
        self.assertEqual(res_meta.returncode, 0)
        self.assertEqual(res_meta.stderr, "")
        self.assertEqual(
            res_meta.stdout,
            '{"status":"PASS","metadata":"consistent","files":"unchecked","signature":"reported","recovery":"reported"}\n',
        )

        res_files = run_cli_subprocess(
            [
                "--plan",
                str(ALTERNATE_DIR / "plan.json"),
                "--receipts",
                str(ALTERNATE_DIR / "receipts.json"),
                "--as-of",
                "2031-06-15T08:30:00Z",
                "--artifacts",
                str(ALTERNATE_DIR / "files"),
            ]
        )
        self.assertEqual(res_files.returncode, 0)
        self.assertEqual(res_files.stderr, "")
        self.assertEqual(
            res_files.stdout,
            '{"status":"PASS","metadata":"consistent","files":"matched","signature":"reported","recovery":"reported"}\n',
        )

    def test_shuffled_json_keys_pass_identically(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            plan_path, receipts_path, files_dir = copy_golden_workspace(Path(tmp))
            write_json_file(plan_path, shuffle_dict_keys(load_json_file(plan_path)))
            write_json_file(receipts_path, shuffle_dict_keys(load_json_file(receipts_path)))

            res = run_cli_subprocess(
                [
                    "--plan",
                    str(plan_path),
                    "--receipts",
                    str(receipts_path),
                    "--as-of",
                    "2030-01-01T11:00:00Z",
                    "--artifacts",
                    str(files_dir),
                ]
            )
            self.assertEqual(res.returncode, 0)
            self.assertEqual(res.stderr, "")
            self.assertEqual(
                res.stdout,
                '{"status":"PASS","metadata":"consistent","files":"matched","signature":"reported","recovery":"reported"}\n',
            )

    def test_interrupted_receipt_then_completed_copy_and_double_replay(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            tmp_dir = Path(tmp)
            plan_path, receipts_path, files_dir = copy_golden_workspace(tmp_dir)
            full_receipts_bytes = receipts_path.read_bytes()

            # Simulate interrupted receipt write (truncated mid-object).
            interrupted_path = tmp_dir / "receipts_interrupted.json"
            interrupted_path.write_bytes(full_receipts_bytes[: len(full_receipts_bytes) // 2])

            hold_res = run_cli_subprocess(
                [
                    "--plan",
                    str(plan_path),
                    "--receipts",
                    str(interrupted_path),
                    "--as-of",
                    "2030-01-01T11:00:00Z",
                    "--artifacts",
                    str(files_dir),
                ]
            )
            self.assertEqual(hold_res.returncode, 2)
            self.assertEqual(hold_res.stderr, "")
            self.assertEqual(hold_res.stdout, '{"status":"HOLD","code":"JSON","at":"receipts"}\n')

            # Complete writing in a separate disposable copy without touching interrupted file.
            completed_path = tmp_dir / "receipts_completed.json"
            completed_path.write_bytes(full_receipts_bytes)
            before_interrupted = interrupted_path.read_bytes()

            args = [
                "--plan",
                str(plan_path),
                "--receipts",
                str(completed_path),
                "--as-of",
                "2030-01-01T11:00:00Z",
                "--artifacts",
                str(files_dir),
            ]
            replay1 = run_cli_subprocess(args)
            replay2 = run_cli_subprocess(args)

            self.assertEqual(replay1.returncode, 0)
            self.assertEqual(replay2.returncode, 0)
            self.assertEqual(replay1.stderr, "")
            self.assertEqual(replay2.stderr, "")
            self.assertEqual(replay1.stdout, replay2.stdout)
            self.assertEqual(
                replay1.stdout,
                '{"status":"PASS","metadata":"consistent","files":"matched","signature":"reported","recovery":"reported"}\n',
            )
            # Original interrupted file was never modified.
            self.assertEqual(interrupted_path.read_bytes(), before_interrupted)


if __name__ == "__main__":
    unittest.main()
