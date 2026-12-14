#!/usr/bin/env bash
set -euo pipefail

# Offline negative/positive harness verifying scripts/rehearse_pantry_upgrade.sh safety gates:
# - Retains all 7 Round 3 checks
# - Adds inherited-only ANDROID_SERIAL, ambiguous target, offline target, failed query,
#   unreadable query response, occupied Sidecar, wrong Sidecar bytes, unexpected signer,
#   malformed manifest, Pantry-only vs --include-sidecar dry runs, and upgrade version mismatch abort.
# - Asserts ZERO device mutations (no install, uninstall, pm clear, force-stop, monkey) on every refusal & dry-run.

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
offline-7777	offline
ambig-8888	device
ambig-8888	device
DEVS
  exit 0
fi
if [[ "${1:-}" == "-s" ]]; then
  shift 2
fi
if [[ "${1:-}" == "shell" && "${2:-}" == "pm" && "${3:-}" == "list" ]]; then
  PKG_ARG="${5:-}"
  if [[ "${FAKE_PM_FAIL:-0}" == "1" ]]; then
    echo "cmd: Failure calling service package: Broken pipe"
    exit 1
  fi
  if [[ "${FAKE_PM_UNREADABLE:-0}" == "1" ]]; then
    echo "Error: Unknown package state from binder"
    exit 0
  fi
  if [[ "${FAKE_OCCUPIED_PANTRY:-0}" == "1" && "$PKG_ARG" == "com.aistudio.pantrycards.m4v9qw" ]]; then
    echo "package:com.aistudio.pantrycards.m4v9qw"
  fi
  if [[ "${FAKE_OCCUPIED_SIDECAR:-0}" == "1" && "$PKG_ARG" == "com.aistudio.hearthcatalog.k7m2px" ]]; then
    echo "package:com.aistudio.hearthcatalog.k7m2px"
  fi
  exit 0
fi
if [[ "${1:-}" == "install" ]]; then
  STATE_FILE="${FAKE_INSTALLED_CODE_FILE:-}"
  if [[ -n "$STATE_FILE" ]]; then
    APK_ARG="${2:-}"
    if [[ "$APK_ARG" == "-r" ]]; then
      APK_ARG="${3:-}"
    fi
    case "$APK_ARG" in
      *v10*) echo "10 1.0.10" > "$STATE_FILE" ;;
      *v11*) echo "11 1.1.11" > "$STATE_FILE" ;;
      *v12*) echo "12 1.2.12-rescue" > "$STATE_FILE" ;;
    esac
  fi
  exit 0
fi
if [[ "${1:-}" == "shell" && "${2:-}" == "dumpsys" && "${3:-}" == "package" ]]; then
  if [[ -n "${FAKE_FORCE_DUMPSYS_BEFORE_V12:-}" && -f "${FAKE_INSTALLED_CODE_FILE:-}" ]]; then
    read -r cur_c _ < "${FAKE_INSTALLED_CODE_FILE}"
    if [[ "$cur_c" == "11" && "${FAKE_PRE_V12_MISMATCH_ONCE:-0}" == "1" ]]; then
      # Simulate tampered/wrong versionCode on target right before v12 upgrade check.
      echo "    versionCode=10 minSdk=28 targetSdk=36"
      echo "    versionName=1.0.10"
      exit 0
    fi
  fi
  if [[ -n "${FAKE_INSTALLED_CODE_FILE:-}" && -f "${FAKE_INSTALLED_CODE_FILE}" ]]; then
    read -r code vname < "${FAKE_INSTALLED_CODE_FILE}"
    echo "    versionCode=$code minSdk=28 targetSdk=36"
    echo "    versionName=$vname"
    exit 0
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

assert_zero_mutations() {
  local label="$1"
  if grep -qE "ADB_CALL: .* (install|uninstall|shell pm clear|shell am force-stop|shell monkey)" "$LOG_FILE"; then
    echo "FAIL [$label]: Mutating adb command was executed!"
    cat "$LOG_FILE"
    exit 1
  fi
}

expect_fail() {
  local expected_rc="$1"
  local label="$2"
  shift 2
  : > "$LOG_FILE"
  set +e
  "$@" >"$TMP_DIR/out.log" 2>&1
  local rc=$?
  set -e
  if [[ "$rc" -ne "$expected_rc" ]]; then
    echo "FAIL [$label]: Expected exit=$expected_rc, got exit=$rc"
    cat "$TMP_DIR/out.log"
    exit 1
  fi
  assert_zero_mutations "$label"
  echo "PASS [$label]: Rejected cleanly (exit=$rc, zero mutations) -> $(tail -n1 "$TMP_DIR/out.log")"
}

# 1. Wrong Pantry digest -> exit 21
python3 - scripts/pantry_expected_manifest.json "$TMP_DIR/bad_digest.json" <<'PY'
import json, sys
d = json.load(open(sys.argv[1]))
d["variants"][0]["sha256"] = "0" * 64
json.dump(d, open(sys.argv[2], "w"))
PY
expect_fail 21 "wrong_digest" bash scripts/rehearse_pantry_upgrade.sh --serial emulator-5554 --manifest "$TMP_DIR/bad_digest.json" --skip-build --dry-run --confirm-disposable

# 2. Wrong version code in v11 slot -> exit 25
python3 - scripts/pantry_expected_manifest.json "$TMP_DIR/bad_version.json" <<'PY'
import json, sys
d = json.load(open(sys.argv[1]))
d["variants"][1]["apkPath"] = d["variants"][0]["apkPath"]
d["variants"][1]["sha256"] = d["variants"][0]["sha256"]
json.dump(d, open(sys.argv[2], "w"))
PY
expect_fail 25 "wrong_version" bash scripts/rehearse_pantry_upgrade.sh --serial emulator-5554 --manifest "$TMP_DIR/bad_version.json" --skip-build --dry-run --confirm-disposable

# 3. Missing verifier tool -> exit 10
APKSIGNER_BIN="$TMP_DIR/missing_apksigner" expect_fail 10 "missing_verifier" bash scripts/rehearse_pantry_upgrade.sh --serial emulator-5554 --skip-build --dry-run --confirm-disposable

# 4a. Unapproved / unauthorized target -> exit 31
expect_fail 31 "unauthorized_target" bash scripts/rehearse_pantry_upgrade.sh --serial unauth-9999 --skip-build --dry-run --confirm-disposable

# 4b. Offline target -> exit 31
expect_fail 31 "offline_target" bash scripts/rehearse_pantry_upgrade.sh --serial offline-7777 --skip-build --dry-run --confirm-disposable

# 4c. Occupied target with existing Pantry Cards package -> exit 32
FAKE_OCCUPIED_PANTRY=1 expect_fail 32 "occupied_target" bash scripts/rehearse_pantry_upgrade.sh --serial emulator-5554 --skip-build --dry-run --confirm-disposable

# 4d. Missing serial -> exit 11
expect_fail 11 "missing_serial" env -u ANDROID_SERIAL bash scripts/rehearse_pantry_upgrade.sh --skip-build --dry-run --confirm-disposable

# 5. Inherited-only ANDROID_SERIAL must be ignored -> exit 11
ANDROID_SERIAL="emulator-5554" expect_fail 11 "inherited_only_serial" bash scripts/rehearse_pantry_upgrade.sh --skip-build --dry-run --confirm-disposable

# 6. Ambiguous target (multiple matching entries in adb devices) -> exit 30
expect_fail 30 "ambiguous_target" bash scripts/rehearse_pantry_upgrade.sh --serial ambig-8888 --skip-build --dry-run --confirm-disposable

# 7. Failed package query (pm list exits non-zero) -> exit 35
FAKE_PM_FAIL=1 expect_fail 35 "failed_package_query" bash scripts/rehearse_pantry_upgrade.sh --serial emulator-5554 --skip-build --dry-run --confirm-disposable

# 8. Unreadable package query response (exit 0 with error text) -> exit 36
FAKE_PM_UNREADABLE=1 expect_fail 36 "unreadable_package_query" bash scripts/rehearse_pantry_upgrade.sh --serial emulator-5554 --skip-build --dry-run --confirm-disposable

# 9. Occupied Sidecar is ignored in default Pantry-only mode, but rejected in --include-sidecar mode!
: > "$LOG_FILE"
FAKE_OCCUPIED_SIDECAR=1 bash scripts/rehearse_pantry_upgrade.sh --serial emulator-5554 --skip-build --dry-run --confirm-disposable >/dev/null
assert_zero_mutations "pantry_only_ignores_sidecar"
if grep -q "com.aistudio.hearthcatalog.k7m2px" "$LOG_FILE"; then
  echo "FAIL [pantry_only_scope]: Default Pantry-only run queried Sidecar!"
  cat "$LOG_FILE"
  exit 1
fi
echo "PASS [pantry_only_ignores_sidecar]: Pantry-only default stayed strictly scoped to Pantry Cards."

FAKE_OCCUPIED_SIDECAR=1 expect_fail 32 "occupied_sidecar" bash scripts/rehearse_pantry_upgrade.sh --serial emulator-5554 --include-sidecar --skip-build --dry-run --confirm-disposable

# 10. Wrong Sidecar bytes when --include-sidecar is selected -> exit 21
python3 - scripts/pantry_expected_manifest.json "$TMP_DIR/bad_sidecar_digest.json" <<'PY'
import json, sys
d = json.load(open(sys.argv[1]))
d["sidecar"]["sha256"] = "f" * 64
json.dump(d, open(sys.argv[2], "w"))
PY
expect_fail 21 "wrong_sidecar_bytes" bash scripts/rehearse_pantry_upgrade.sh --serial emulator-5554 --include-sidecar --manifest "$TMP_DIR/bad_sidecar_digest.json" --skip-build --dry-run --confirm-disposable

# 11. Unexpected signer certificate (Pantry & Sidecar) -> exit 23
python3 - scripts/pantry_expected_manifest.json "$TMP_DIR/bad_signer_pantry.json" <<'PY'
import json, sys
d = json.load(open(sys.argv[1]))
d["expectedCertSha256"] = "1" * 64
json.dump(d, open(sys.argv[2], "w"))
PY
expect_fail 23 "unexpected_signer_pantry" bash scripts/rehearse_pantry_upgrade.sh --serial emulator-5554 --manifest "$TMP_DIR/bad_signer_pantry.json" --skip-build --dry-run --confirm-disposable

python3 - scripts/pantry_expected_manifest.json "$TMP_DIR/bad_signer_sidecar.json" <<'PY'
import json, sys
d = json.load(open(sys.argv[1]))
d["sidecar"]["expectedCertSha256"] = "2" * 64
json.dump(d, open(sys.argv[2], "w"))
PY
expect_fail 23 "unexpected_signer_sidecar" bash scripts/rehearse_pantry_upgrade.sh --serial emulator-5554 --include-sidecar --manifest "$TMP_DIR/bad_signer_sidecar.json" --skip-build --dry-run --confirm-disposable

# 12. Malformed or incomplete manifest -> exit 26
printf '{not valid json' > "$TMP_DIR/broken_json.json"
expect_fail 26 "malformed_manifest_json" bash scripts/rehearse_pantry_upgrade.sh --serial emulator-5554 --manifest "$TMP_DIR/broken_json.json" --skip-build --dry-run --confirm-disposable

python3 - scripts/pantry_expected_manifest.json "$TMP_DIR/incomplete_manifest.json" <<'PY'
import json, sys
d = json.load(open(sys.argv[1]))
del d["variants"][1]["sha256"]
json.dump(d, open(sys.argv[2], "w"))
PY
expect_fail 26 "malformed_manifest_incomplete" bash scripts/rehearse_pantry_upgrade.sh --serial emulator-5554 --manifest "$TMP_DIR/incomplete_manifest.json" --skip-build --dry-run --confirm-disposable

# 13. Clean dry-runs for BOTH supported selections (Pantry-only & --include-sidecar)
: > "$LOG_FILE"
bash scripts/rehearse_pantry_upgrade.sh --serial emulator-5554 --skip-build --dry-run --confirm-disposable
assert_zero_mutations "clean_dry_run_pantry_only"
echo "PASS [clean_dry_run_pantry_only]: Exited 0 with read-only Pantry-only preflight."

: > "$LOG_FILE"
bash scripts/rehearse_pantry_upgrade.sh --serial emulator-5554 --include-sidecar --skip-build --dry-run --confirm-disposable
assert_zero_mutations "clean_dry_run_include_sidecar"
if ! grep -q "com.aistudio.hearthcatalog.k7m2px" "$LOG_FILE" || ! grep -q "com.aistudio.pantrycards.m4v9qw" "$LOG_FILE"; then
  echo "FAIL [clean_dry_run_include_sidecar]: Expected both Sidecar and Pantry preflight package queries!"
  cat "$LOG_FILE"
  exit 1
fi
echo "PASS [clean_dry_run_include_sidecar]: Exited 0 with read-only Sidecar + Pantry preflight."

# 14. Upgrade stage version recheck aborts before installing v12 when installed version mismatches -> exit 37
: > "$LOG_FILE"
CODE_FILE="$TMP_DIR/installed_code.txt"
set +e
FAKE_INSTALLED_CODE_FILE="$CODE_FILE" FAKE_FORCE_DUMPSYS_BEFORE_V12=1 FAKE_PRE_V12_MISMATCH_ONCE=1 \
  bash scripts/rehearse_pantry_upgrade.sh --serial emulator-5554 --skip-build --confirm-disposable <<'INPUTS' >"$TMP_DIR/upgrade_abort.log" 2>&1


INPUTS
rc_upgrade=$?
set -e
if [[ "$rc_upgrade" -ne 37 ]]; then
  echo "FAIL [upgrade_version_mismatch_abort]: Expected exit=37, got exit=$rc_upgrade"
  cat "$TMP_DIR/upgrade_abort.log"
  exit 1
fi
if grep -q "install -r .*v12" "$LOG_FILE"; then
  echo "FAIL [upgrade_version_mismatch_abort]: v12 install ran despite version mismatch!"
  cat "$LOG_FILE"
  exit 1
fi
echo "PASS [upgrade_version_mismatch_abort]: Stopped cleanly before v12 install (exit=37) -> $(tail -n1 "$TMP_DIR/upgrade_abort.log")"
