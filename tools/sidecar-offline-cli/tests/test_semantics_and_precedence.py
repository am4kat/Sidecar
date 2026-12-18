"""Tests for stage sequence, semantic cross-checks, time bounds, and precedence."""

from __future__ import annotations

import copy
import hashlib
from pathlib import Path
import tempfile
import unittest

from sidecar_validator.cli import run_validation
from tests.helpers import copy_golden_workspace, load_json_file, shuffle_dict_keys, write_json_file


class SemanticsAndPrecedenceTests(unittest.TestCase):
    def setUp(self) -> None:
        self._tmp = tempfile.TemporaryDirectory()
        self.tmp_dir = Path(self._tmp.name)
        self.plan_path, self.receipts_path, _ = copy_golden_workspace(self.tmp_dir)
        self.base_plan = load_json_file(self.plan_path)
        self.base_receipts = load_json_file(self.receipts_path)

    def tearDown(self) -> None:
        self._tmp.cleanup()

    def _run(self, as_of: str = "2030-01-01T11:00:00Z") -> tuple[int, str]:
        return run_validation(
            [
                "--plan",
                str(self.plan_path),
                "--receipts",
                str(self.receipts_path),
                "--as-of",
                as_of,
            ]
        )

    def test_stages_missing_repeated_extra_reordered(self) -> None:
        # Missing stage in plan
        p = copy.deepcopy(self.base_plan)
        p["expected"] = p["expected"][:2]
        write_json_file(self.plan_path, p)
        self.assertEqual(self._run(), (2, '{"status":"HOLD","code":"STAGES","at":"plan.expected"}\n'))

        # Extra stage in plan
        p = copy.deepcopy(self.base_plan)
        p["expected"].append(copy.deepcopy(p["expected"][2]))
        write_json_file(self.plan_path, p)
        self.assertEqual(self._run(), (2, '{"status":"HOLD","code":"STAGES","at":"plan.expected"}\n'))

        # Repeated stage in plan
        p = copy.deepcopy(self.base_plan)
        p["expected"][2]["stage"] = "update"
        write_json_file(self.plan_path, p)
        self.assertEqual(self._run(), (2, '{"status":"HOLD","code":"STAGES","at":"plan.expected[2].stage"}\n'))

        # Reordered stages in receipts (whole objects swapped)
        write_json_file(self.plan_path, self.base_plan)
        r = copy.deepcopy(self.base_receipts)
        r["observations"] = [r["observations"][0], r["observations"][2], r["observations"][1]]
        write_json_file(self.receipts_path, r)
        self.assertEqual(self._run(), (2, '{"status":"HOLD","code":"STAGES","at":"receipts.observations[1].stage"}\n'))

    def test_plan_version_and_duplicate_artifact_digest(self) -> None:
        p = copy.deepcopy(self.base_plan)
        p["expected"][1]["version_code"] = 100  # equal to baseline
        write_json_file(self.plan_path, p)
        self.assertEqual(self._run(), (2, '{"status":"HOLD","code":"VERSION","at":"plan.expected[1].version_code"}\n'))

        p = copy.deepcopy(self.base_plan)
        p["expected"][2]["version_code"] = 99  # lower than update
        write_json_file(self.plan_path, p)
        self.assertEqual(self._run(), (2, '{"status":"HOLD","code":"VERSION","at":"plan.expected[2].version_code"}\n'))

        p = copy.deepcopy(self.base_plan)
        p["expected"][2]["sha256"] = p["expected"][0]["sha256"]
        write_json_file(self.plan_path, p)
        self.assertEqual(self._run(), (2, '{"status":"HOLD","code":"ARTIFACT","at":"plan.expected[2].sha256"}\n'))

    def test_receipts_cross_file_mismatches(self) -> None:
        cases = [
            ("RUN", "receipts.run", lambda r: r.__setitem__("run", "other-01")),
            ("REVISION", "receipts.observations[1].revision", lambda r: r["observations"][1].__setitem__("revision", "9" * 40)),
            ("VERSION", "receipts.observations[1].version_code", lambda r: r["observations"][1].__setitem__("version_code", 999)),
            ("ARTIFACT", "receipts.observations[1].bytes", lambda r: r["observations"][1].__setitem__("bytes", 99)),
            ("ARTIFACT", "receipts.observations[1].sha256", lambda r: r["observations"][1].__setitem__("sha256", "a" * 64)),
            ("PACKAGE", "receipts.observations[0].package", lambda r: r["observations"][0].__setitem__("package", "invalid.example.other")),
            ("SIGNER", "receipts.observations[2].signer_sha256", lambda r: r["observations"][2].__setitem__("signer_sha256", "b" * 64)),
            ("CHAIN", "receipts.observations[0].previous_sha256", lambda r: r["observations"][0].__setitem__("previous_sha256", "c" * 64)),
            ("CHAIN", "receipts.observations[2].previous_sha256", lambda r: r["observations"][2].__setitem__("previous_sha256", None)),
            ("CHAIN", "receipts.observations[2].previous_sha256", lambda r: r["observations"][2].__setitem__("previous_sha256", "d" * 64)),
        ]
        for expected_code, expected_at, mutator in cases:
            r = copy.deepcopy(self.base_receipts)
            mutator(r)
            write_json_file(self.receipts_path, r)
            code, out = self._run()
            self.assertEqual(code, 2, msg=expected_at)
            self.assertEqual(out, f'{{"status":"HOLD","code":"{expected_code}","at":"{expected_at}"}}\n')

    def test_signature_in_place_and_state_checks(self) -> None:
        seed_sha = hashlib.sha256(b"seed").hexdigest()
        other_sha = hashlib.sha256(b"other").hexdigest()

        for sig in ("fail", "untested"):
            r = copy.deepcopy(self.base_receipts)
            r["observations"][1]["signature_report"] = sig
            write_json_file(self.receipts_path, r)
            self.assertEqual(self._run(), (2, '{"status":"HOLD","code":"SIGNATURE","at":"receipts.observations[1].signature_report"}\n'))

        r = copy.deepcopy(self.base_receipts)
        r["observations"][1]["in_place"] = False
        write_json_file(self.receipts_path, r)
        self.assertEqual(self._run(), (2, '{"status":"HOLD","code":"IN_PLACE","at":"receipts.observations[1].in_place"}\n'))

        # Baseline reopened mismatch
        r = copy.deepcopy(self.base_receipts)
        r["observations"][0]["reopened_sha256"] = other_sha
        write_json_file(self.receipts_path, r)
        self.assertEqual(self._run(), (2, '{"status":"HOLD","code":"STATE","at":"receipts.observations[0].reopened_sha256"}\n'))

        # Update inconsistent restore
        r = copy.deepcopy(self.base_receipts)
        r["observations"][1]["restored_sha256"] = other_sha
        write_json_file(self.receipts_path, r)
        self.assertEqual(self._run(), (2, '{"status":"HOLD","code":"STATE","at":"receipts.observations[1].restored_sha256"}\n'))

        # Rescue with all three data digests consistently stale (all equal to seed instead of edited)
        r = copy.deepcopy(self.base_receipts)
        r["observations"][2]["before_sha256"] = seed_sha
        r["observations"][2]["restored_sha256"] = seed_sha
        r["observations"][2]["reopened_sha256"] = seed_sha
        write_json_file(self.receipts_path, r)
        self.assertEqual(self._run(), (2, '{"status":"HOLD","code":"STATE","at":"receipts.observations[2].before_sha256"}\n'))

    def test_temporal_rules_and_exact_boundaries(self) -> None:
        # Impossible calendar date in observation
        r = copy.deepcopy(self.base_receipts)
        r["observations"][0]["observed_at"] = "2030-02-29T10:00:00Z"
        write_json_file(self.receipts_path, r)
        self.assertEqual(self._run(), (2, '{"status":"HOLD","code":"TIME","at":"receipts.observations[0].observed_at"}\n'))

        # Equal observation timestamps -> ORDER
        r = copy.deepcopy(self.base_receipts)
        r["observations"][1]["observed_at"] = r["observations"][0]["observed_at"]
        write_json_file(self.receipts_path, r)
        self.assertEqual(self._run(), (2, '{"status":"HOLD","code":"ORDER","at":"receipts.observations[1].observed_at"}\n'))

        # Reversed observation timestamps -> ORDER
        r = copy.deepcopy(self.base_receipts)
        r["observations"][2]["observed_at"] = "2030-01-01T10:05:00Z"
        write_json_file(self.receipts_path, r)
        self.assertEqual(self._run(), (2, '{"status":"HOLD","code":"ORDER","at":"receipts.observations[2].observed_at"}\n'))

        # Future observation boundary: exact as_of passes, +1s holds with FUTURE
        write_json_file(self.receipts_path, self.base_receipts)
        self.assertEqual(
            self._run(as_of="2030-01-01T10:20:00Z"),
            (0, '{"status":"PASS","metadata":"consistent","files":"unchecked","signature":"reported","recovery":"reported"}\n'),
        )
        self.assertEqual(
            self._run(as_of="2030-01-01T10:19:59Z"),
            (2, '{"status":"HOLD","code":"FUTURE","at":"receipts.observations[2].observed_at"}\n'),
        )

        # Stale boundary: 3600s passes, 3601s holds with STALE
        self.assertEqual(
            self._run(as_of="2030-01-01T11:00:00Z"),
            (0, '{"status":"PASS","metadata":"consistent","files":"unchecked","signature":"reported","recovery":"reported"}\n'),
        )
        self.assertEqual(
            self._run(as_of="2030-01-01T11:00:01Z"),
            (2, '{"status":"HOLD","code":"STALE","at":"receipts.observations[0].observed_at"}\n'),
        )

    def test_simultaneous_failures_stable_precedence_even_with_shuffled_keys(self) -> None:
        # 1. Invalid --as-of beats broken plan & receipts
        self.plan_path.unlink()
        self.assertEqual(
            self._run(as_of="invalid"),
            (2, '{"status":"HOLD","code":"TIME","at":"as_of"}\n'),
        )

        # Restore plan, break both plan semantics and receipts schema -> plan wins
        p = copy.deepcopy(self.base_plan)
        p["expected"][1]["version_code"] = 50
        write_json_file(self.plan_path, shuffle_dict_keys(p))
        r = copy.deepcopy(self.base_receipts)
        r["schema"] = 99
        write_json_file(self.receipts_path, shuffle_dict_keys(r))
        self.assertEqual(
            self._run(),
            (2, '{"status":"HOLD","code":"VERSION","at":"plan.expected[1].version_code"}\n'),
        )

        # 2. Within receipts: structure beats stage sequence beats semantics
        write_json_file(self.plan_path, self.base_plan)
        r = copy.deepcopy(self.base_receipts)
        r["run"] = "wrong-run"
        r["observations"][1]["stage"] = "rescue"
        r["observations"][2]["reopened_sha256"] = "not-hex"
        write_json_file(self.receipts_path, shuffle_dict_keys(r))
        self.assertEqual(
            self._run(),
            (2, '{"status":"HOLD","code":"SCHEMA","at":"receipts.observations[2].reopened_sha256"}\n'),
        )

        # 3. Within receipts semantics: index 0 beats index 1, and example field order holds regardless of key order
        r = copy.deepcopy(self.base_receipts)
        r["observations"][1]["reopened_sha256"] = "0" * 64
        r["observations"][0]["observed_at"] = "2030-02-30T10:00:00Z"
        r["observations"][0]["revision"] = "0" * 40
        r["observations"][0]["signature_report"] = "fail"
        write_json_file(self.receipts_path, shuffle_dict_keys(r))
        self.assertEqual(
            self._run(),
            (2, '{"status":"HOLD","code":"REVISION","at":"receipts.observations[0].revision"}\n'),
        )


if __name__ == "__main__":
    unittest.main()
