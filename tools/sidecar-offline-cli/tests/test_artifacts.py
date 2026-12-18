"""Tests for local artifact verification, safety boundaries, and input immutability."""

from __future__ import annotations

import os
from pathlib import Path
import tempfile
import unittest
from unittest import mock

from sidecar_validator.cli import run_validation
from tests.helpers import copy_golden_workspace


class ArtifactTests(unittest.TestCase):
    def setUp(self) -> None:
        self._tmp = tempfile.TemporaryDirectory()
        self.tmp_dir = Path(self._tmp.name)
        self.plan_path, self.receipts_path, self.files_dir = copy_golden_workspace(self.tmp_dir)

    def tearDown(self) -> None:
        self._tmp.cleanup()

    def _run_with_artifacts(self, artifacts_path: Path | str) -> tuple[int, str]:
        return run_validation(
            [
                "--plan",
                str(self.plan_path),
                "--receipts",
                str(self.receipts_path),
                "--as-of",
                "2030-01-01T11:00:00Z",
                "--artifacts",
                str(artifacts_path),
            ]
        )

    def test_missing_artifacts_dir_or_missing_stage_file(self) -> None:
        self.assertEqual(
            self._run_with_artifacts(self.tmp_dir / "no_such_dir"),
            (2, '{"status":"HOLD","code":"FILE_ACCESS","at":"files.baseline"}\n'),
        )

        (self.files_dir / "rescue.bin").unlink()
        self.assertEqual(
            self._run_with_artifacts(self.files_dir),
            (2, '{"status":"HOLD","code":"FILE_ACCESS","at":"files.rescue"}\n'),
        )

    def test_symlink_file_and_symlink_dir_rejected(self) -> None:
        # Symlink replacing update.bin
        real_copy = self.tmp_dir / "real_update.bin"
        real_copy.write_bytes(b"update")
        update_bin = self.files_dir / "update.bin"
        update_bin.unlink()
        update_bin.symlink_to(real_copy)
        self.assertEqual(
            self._run_with_artifacts(self.files_dir),
            (2, '{"status":"HOLD","code":"FILE_ACCESS","at":"files.update"}\n'),
        )

        # Symlink directory passed as --artifacts
        link_dir = self.tmp_dir / "files_link"
        link_dir.symlink_to(self.files_dir)
        self.assertEqual(
            self._run_with_artifacts(link_dir),
            (2, '{"status":"HOLD","code":"FILE_ACCESS","at":"files.baseline"}\n'),
        )

    def test_nonregular_file_rejected(self) -> None:
        # Directory named update.bin
        update_bin = self.files_dir / "update.bin"
        update_bin.unlink()
        update_bin.mkdir()
        self.assertEqual(
            self._run_with_artifacts(self.files_dir),
            (2, '{"status":"HOLD","code":"FILE_ACCESS","at":"files.update"}\n'),
        )

    def test_wrong_size_and_equal_size_substitution(self) -> None:
        (self.files_dir / "baseline.bin").write_bytes(b"base")
        self.assertEqual(
            self._run_with_artifacts(self.files_dir),
            (2, '{"status":"HOLD","code":"FILE_SIZE","at":"files.baseline"}\n'),
        )

        (self.files_dir / "baseline.bin").write_bytes(b"BASELINE")
        self.assertEqual(
            self._run_with_artifacts(self.files_dir),
            (2, '{"status":"HOLD","code":"FILE_DIGEST","at":"files.baseline"}\n'),
        )

    def test_stage_and_check_precedence_and_input_immutability(self) -> None:
        # Break update.bin (wrong digest) AND rescue.bin (wrong size): files.update must fail first.
        (self.files_dir / "update.bin").write_bytes(b"UPDATE")
        (self.files_dir / "rescue.bin").write_bytes(b"res")

        snapshot_before = {
            "plan": self.plan_path.read_bytes(),
            "receipts": self.receipts_path.read_bytes(),
            "baseline": (self.files_dir / "baseline.bin").read_bytes(),
            "update": (self.files_dir / "update.bin").read_bytes(),
            "rescue": (self.files_dir / "rescue.bin").read_bytes(),
        }

        code, out = self._run_with_artifacts(self.files_dir)
        self.assertEqual(code, 2)
        self.assertEqual(out, '{"status":"HOLD","code":"FILE_DIGEST","at":"files.update"}\n')

        snapshot_after = {
            "plan": self.plan_path.read_bytes(),
            "receipts": self.receipts_path.read_bytes(),
            "baseline": (self.files_dir / "baseline.bin").read_bytes(),
            "update": (self.files_dir / "update.bin").read_bytes(),
            "rescue": (self.files_dir / "rescue.bin").read_bytes(),
        }
        self.assertEqual(snapshot_before, snapshot_after)

    def test_mocked_unreadable_file_permission_error(self) -> None:
        """[MOCKED] Simulates platform EACCES when opening update.bin (e.g., when running as uid 0)."""
        real_open = os.open

        def fake_open(path: str, flags: int, *args: object, **kwargs: object) -> int:
            if os.path.basename(path) == "update.bin":
                raise PermissionError(13, "Permission denied")
            return real_open(path, flags, *args, **kwargs)  # type: ignore[arg-type]

        with mock.patch("sidecar_validator.artifact_check.os.open", side_effect=fake_open):
            code, out = self._run_with_artifacts(self.files_dir)

        self.assertEqual(code, 2)
        self.assertEqual(out, '{"status":"HOLD","code":"FILE_ACCESS","at":"files.update"}\n')

    def test_mocked_changing_file_during_hash(self) -> None:
        """[MOCKED] Simulates concurrent file modification between pre-read and post-read fstat."""
        real_fstat = os.fstat
        update_ino = (self.files_dir / "update.bin").stat().st_ino
        update_calls = {"count": 0}

        def fake_fstat(fd: int) -> os.stat_result:
            st = real_fstat(fd)
            if st.st_ino == update_ino:
                update_calls["count"] += 1
                if update_calls["count"] == 2:
                    vals = list(st)
                    vals[6] = st.st_size + 1
                    return os.stat_result(vals)
            return st

        with mock.patch("sidecar_validator.artifact_check.os.fstat", side_effect=fake_fstat):
            code, out = self._run_with_artifacts(self.files_dir)

        self.assertEqual(code, 2)
        self.assertEqual(out, '{"status":"HOLD","code":"FILE_ACCESS","at":"files.update"}\n')


if __name__ == "__main__":
    unittest.main()
