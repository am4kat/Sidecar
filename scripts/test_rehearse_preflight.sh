#!/usr/bin/env bash
set -euo pipefail

# Offline negative/positive harness verifying scripts/rehearse_pantry_upgrade.sh preflight rejections:
# 1. Wrong APK digest
# 2. Wrong versionCode / versionName in manifest
# 3. Missing verifier tool (apksigner)
# 4. Unapproved/unauthorized target AND occupied target with unexpected existing package
# 5. Clean authorized target dry-run pass (zero adb install/uninstall calls)

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT_DIR"

TMP_DIR="$(mktemp -d)"
trap 'rm -rf "$TMP_DIR"' EXIT

LOG_FILE="$TMP_DIR/adb_calls.log"
FAKE_ADB="$TMP_DIR/fake_adb"
cat > "$FAKE_ADB" <<'EOF'
#!/usr/bin/env bash
echo "ADB_CALL: $*" >> "${FAKE_ADB_LOG:?}"
if [[ "${1:-}" == "devices" ]]; then
  cat <<'DEVS'
List of devices attached
emulator-5554	device
unauth-9999	unauthorized
DEVS
  exit 0
fi
if [[ "${1:-}" == "-s" ]]; then
  shift 2
fi
if [[ "${1:-}" == "shell" && "${2:-}" == "pm" && "${3:-}" == "list" ]]; then
  if [[ "${FAKE_OCCUPIED:-0}" == "1" ]]; then
    echo "package:com.aistudio.pantrycards.m4v9qw"
  fi
  exit 0
fi
exit 0
EOF
chmod +x "$FAKE_ADB"

export FAKE_ADB_LOG="$LOG_FILE"
export ADB_BIN="$FAKE_ADB"
export APKSIGNER_BIN="${APKSIGNER_BIN:-$(ls -d "${ANDROID_SDK_ROOT}"/build-tools/*/apksigner | sort -V | tail -n1)}"
export AAPT2_BIN="${AAPT2_BIN:-$(ls -d "${ANDROID_SDK_ROOT}"/build-tools/*/aapt2 | sort -V | tail -n1)}"

expect_fail() {
  local expected_rc="$1"
  local label="$2"
  shift 2
  set +e
  "$@" >"$TMP_DIR/out.log" 2>&1
  local rc=$?
  set -e
  if [[ "$rc" -ne "$expected_rc" ]]; then
    echo "FAIL [$label]: Expected exit=$expected_rc, got exit=$rc"
    cat "$TMP_DIR/out.log"
    exit 1
  fi
  echo "PASS [$label]: Rejected cleanly (exit=$rc) -> $(tail -n1 "$TMP_DIR/out.log")"
}

# 1. Wrong digest manifest -> exit 21
python3 - scripts/pantry_expected_manifest.json "$TMP_DIR/bad_digest.json" <<'PY'
import json, sys
d = json.load(open(sys.argv[1]))
d["variants"][0]["sha256"] = "0" * 64
json.dump(d, open(sys.argv[2], "w"))
PY
expect_fail 21 "wrong_digest" bash scripts/rehearse_pantry_upgrade.sh --serial emulator-5554 --manifest "$TMP_DIR/bad_digest.json" --skip-build --dry-run --confirm-disposable

# 2. Wrong version code / wrong APK in v11 slot -> exit 25
python3 - scripts/pantry_expected_manifest.json "$TMP_DIR/bad_version.json" <<'PY'
import json, sys
d = json.load(open(sys.argv[1]))
# Point v11 slot (expects versionCode=11) at v10 APK with v10's digest so sha passes and aapt2 catches version mismatch!
d["variants"][1]["apkPath"] = d["variants"][0]["apkPath"]
d["variants"][1]["sha256"] = d["variants"][0]["sha256"]
json.dump(d, open(sys.argv[2], "w"))
PY
expect_fail 25 "wrong_version" bash scripts/rehearse_pantry_upgrade.sh --serial emulator-5554 --manifest "$TMP_DIR/bad_version.json" --skip-build --dry-run --confirm-disposable

# 3. Missing verifier tool -> exit 10
APKSIGNER_BIN="$TMP_DIR/missing_apksigner" expect_fail 10 "missing_verifier" bash scripts/rehearse_pantry_upgrade.sh --serial emulator-5554 --skip-build --dry-run --confirm-disposable

# 4a. Unapproved / unauthorized target -> exit 31
expect_fail 31 "unauthorized_target" bash scripts/rehearse_pantry_upgrade.sh --serial unauth-9999 --skip-build --dry-run --confirm-disposable

# 4b. Occupied target with existing Pantry Cards package (must NOT uninstall!) -> exit 32
FAKE_OCCUPIED=1 expect_fail 32 "occupied_target" bash scripts/rehearse_pantry_upgrade.sh --serial emulator-5554 --skip-build --dry-run --confirm-disposable

# 4c. Ambiguous / missing serial -> exit 11
expect_fail 11 "missing_serial" bash scripts/rehearse_pantry_upgrade.sh --skip-build --dry-run --confirm-disposable

# 5. Clean authorized dry-run pass
: > "$LOG_FILE"
bash scripts/rehearse_pantry_upgrade.sh --serial emulator-5554 --skip-build --dry-run --confirm-disposable
if grep -qE "install|uninstall" "$LOG_FILE"; then
  echo "FAIL [dry_run_clean]: adb install/uninstall was called during dry run!"
  cat "$LOG_FILE"
  exit 1
fi
echo "PASS [clean_dry_run]: Exited 0 with read-only preflight only."
