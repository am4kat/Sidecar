"""Shared helpers for Project Sidecar Offline CLI tests."""

from __future__ import annotations

import copy
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
from typing import Any

REPO_ROOT = Path(__file__).resolve().parent.parent
VALIDATE_SCRIPT = REPO_ROOT / "validate.py"
EXAMPLES_DIR = REPO_ROOT / "examples"
ALTERNATE_DIR = EXAMPLES_DIR / "alternate"


def run_cli_subprocess(args: list[str], cwd: Path | None = None) -> subprocess.CompletedProcess[str]:
    """Run validate.py in a fresh Python process with -B."""
    cmd = [sys.executable, "-B", str(VALIDATE_SCRIPT), *args]
    return subprocess.run(
        cmd,
        cwd=str(cwd or REPO_ROOT),
        capture_output=True,
        text=True,
        encoding="utf-8",
        check=False,
    )


def load_json_file(path: Path) -> dict[str, Any]:
    return json.loads(path.read_text(encoding="utf-8"))


def write_json_file(path: Path, data: Any) -> Path:
    path.write_text(json.dumps(data, indent=2) + "\n", encoding="utf-8")
    return path


def copy_golden_workspace(dest: Path) -> tuple[Path, Path, Path]:
    """Copy golden plan, receipts, and binary files into dest."""
    plan_path = dest / "plan.json"
    receipts_path = dest / "receipts.json"
    files_dir = dest / "files"
    shutil.copyfile(EXAMPLES_DIR / "plan.json", plan_path)
    shutil.copyfile(EXAMPLES_DIR / "receipts.json", receipts_path)
    shutil.copytree(EXAMPLES_DIR / "files", files_dir)
    return plan_path, receipts_path, files_dir


def shuffle_dict_keys(value: Any) -> Any:
    """Recursively reverse key insertion order in every dict."""
    if isinstance(value, dict):
        items = list(value.items())
        items.reverse()
        return {k: shuffle_dict_keys(v) for k, v in items}
    if isinstance(value, list):
        return [shuffle_dict_keys(item) for item in value]
    return copy.deepcopy(value)
