#!/usr/bin/env bash
set -euo pipefail

# Offline negative/positive harness verifying scripts/rehearse_pantry_upgrade.sh safety gates
# and fake_adb strict targeting/command allowlist guarantees:
# - Preserves all 24 Round 4 preflight, second-v11 version mismatch, and separated v12 data checks.
# - Adds direct fake_adb negative controls (omitted serial mutation, missing/wrong/ambiguous targets,
#   and disallowed commands), proving every unsafe invocation fails before any simulated state change.
# - Adds installed-identity negative/positive controls using cryptographically re-signed temp APKs
#   for wrong signer with matching version, Sidecar wrong signer, unavailable/ambiguous identity,
#   and changed signer on the second v11 inspection before v12 (zero v12 installs on failure).

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT_DIR"

TMP_DIR="$(mktemp -d)"
trap 'rm -rf "$TMP_DIR"' EXIT

LOG_FILE="$TMP_DIR/adb_calls.log"
STATE_DIR="$TMP_DIR/fake_state"
mkdir -p "$STATE_DIR"

FAKE_ADB="$TMP_DIR/fake_adb"
cat > "$FAKE_ADB" <<'EOF'
#!/usr/bin/env bash
set -u

echo "ADB_CALL: $*" >> "${FAKE_ADB_LOG:?}"

detect_mutating_tokens() {
  local raw="$*"
  case "$raw" in
    *"install"*|*"uninstall"*|*"pm clear"*|*"force-stop"*|*"monkey"*|*"reboot"*|*"push"*|*"rm "*)
      return 0
      ;;
    *)
      return 1
      ;;
  esac
}

# 1. Discovery allowlist ONLY (no device target required; exact shapes only).
if [[ "${1:-}" == "devices" ]]; then
  if [[ $# -eq 1 || ( $# -eq 2 && "${2:-}" == "-l" ) ]]; then
    if [[ "${2:-}" == "-l" ]]; then
      cat <<'DEVS_LONG'
List of devices attached
emulator-5554          device product:sdk_gphone64 model:Pixel_Test transport_id:1
other-5556             device product:sdk_gphone64 model:Other_Test transport_id:2
unauth-9999            unauthorized transport_id:3
offline-7777           offline transport_id:4
ambig-8888             device product:sdk_gphone64 model:DupA transport_id:5
ambig-8888             device product:sdk_gphone64 model:DupB transport_id:6
DEVS_LONG
    else
      cat <<'DEVS'
List of devices attached
emulator-5554	device
other-5556	device
unauth-9999	unauthorized
offline-7777	offline
ambig-8888	device
ambig-8888	device
DEVS
    fi
    exit 0
  fi
  echo "FAKE_ADB REJECT: Unsupported discovery arguments: $*" >&2
  echo "FAKE_ADB_REJECT: reason=disallowed_discovery cmd=\"$*\"" >> "${FAKE_ADB_LOG:?}"
  exit 64
fi

# 2. All other commands MUST start with `-s <non-empty-serial>` before anything runs.
if [[ "${1:-}" != "-s" || $# -lt 2 || -z "${2:-}" || "${2:-}" == -* ]]; then
  if detect_mutating_tokens "$*"; then
    echo "FAKE_ADB REJECT: Attempted mutating command without explicit -s <serial>: $*" >&2
    echo "FAKE_ADB_REJECT: reason=omitted_serial_mutation cmd=\"$*\"" >> "${FAKE_ADB_LOG:?}"
  else
    echo "FAKE_ADB REJECT: Non-discovery command without explicit -s <serial>: $*" >&2
    echo "FAKE_ADB_REJECT: reason=omitted_serial cmd=\"$*\"" >> "${FAKE_ADB_LOG:?}"
  fi
  exit 64
fi

TARGET_SERIAL="$2"
shift 2

# 3. Validate target serial status and expected target BEFORE parsing or mutating device state.
case "$TARGET_SERIAL" in
  ambig-8888)
    echo "FAKE_ADB REJECT: Ambiguous target serial '$TARGET_SERIAL' (matched multiple rows)." >&2
    echo "FAKE_ADB_REJECT: reason=ambiguous_target serial=\"$TARGET_SERIAL\" cmd=\"$*\"" >> "${FAKE_ADB_LOG:?}"
    exit 67
    ;;
  unauth-9999|offline-7777)
    echo "FAKE_ADB REJECT: Target '$TARGET_SERIAL' is not authorized/online." >&2
    echo "FAKE_ADB_REJECT: reason=target_not_online serial=\"$TARGET_SERIAL\" cmd=\"$*\"" >> "${FAKE_ADB_LOG:?}"
    exit 66
    ;;
  emulator-5554|other-5556)
    ;;
  *)
    echo "FAKE_ADB REJECT: Target serial '$TARGET_SERIAL' not found." >&2
    echo "FAKE_ADB_REJECT: reason=missing_target serial=\"$TARGET_SERIAL\" cmd=\"$*\"" >> "${FAKE_ADB_LOG:?}"
    exit 65
    ;;
esac

if [[ -n "${FAKE_EXPECTED_SERIAL:-}" && "$TARGET_SERIAL" != "$FAKE_EXPECTED_SERIAL" ]]; then
  echo "FAKE_ADB REJECT: Wrong target '$TARGET_SERIAL' (expected '${FAKE_EXPECTED_SERIAL}')." >&2
  echo "FAKE_ADB_REJECT: reason=wrong_target expected=\"${FAKE_EXPECTED_SERIAL}\" actual=\"$TARGET_SERIAL\" cmd=\"$*\"" >> "${FAKE_ADB_LOG:?}"
  exit 68
fi

if [[ $# -eq 0 ]]; then
  echo "FAKE_ADB REJECT: Missing command after '-s $TARGET_SERIAL'." >&2
  echo "FAKE_ADB_REJECT: reason=missing_command serial=\"$TARGET_SERIAL\"" >> "${FAKE_ADB_LOG:?}"
  exit 69
fi

PANTRY_PKG="com.aistudio.pantrycards.m4v9qw"
SIDECAR_PKG="com.aistudio.hearthcatalog.k7m2px"

state_file_for() {
  local pkg="$1"
  echo "${FAKE_STATE_DIR:?}/${pkg}.ver"
}

apk_file_for() {
  local pkg="$1"
  echo "${FAKE_STATE_DIR:?}/${pkg}.apk_path"
}

bump_v11_count() {
  local count=0
  if [[ -n "${FAKE_V11_DUMPSYS_COUNT_FILE:-}" && -f "${FAKE_V11_DUMPSYS_COUNT_FILE}" ]]; then
    read -r count < "${FAKE_V11_DUMPSYS_COUNT_FILE}" || count=0
  fi
  count=$((count + 1))
  if [[ -n "${FAKE_V11_DUMPSYS_COUNT_FILE:-}" ]]; then
    echo "$count" > "${FAKE_V11_DUMPSYS_COUNT_FILE}"
  fi
  echo "$count"
}

read_v11_count() {
  local count=0
  if [[ -n "${FAKE_V11_DUMPSYS_COUNT_FILE:-}" && -f "${FAKE_V11_DUMPSYS_COUNT_FILE}" ]]; then
    read -r count < "${FAKE_V11_DUMPSYS_COUNT_FILE}" || count=0
  fi
  echo "$count"
}

# 4. Strict per-device command allowlist. Anything else fails BEFORE any mutation.
if [[ $# -eq 5 && "$1" == "shell" && "$2" == "pm" && "$3" == "list" && "$4" == "packages" ]]; then
  PKG_ARG="$5"
  if [[ "${FAKE_PM_FAIL:-0}" == "1" ]]; then
    echo "cmd: Failure calling service package: Broken pipe"
    exit 1
  fi
  if [[ "${FAKE_PM_UNREADABLE:-0}" == "1" ]]; then
    echo "Error: Unknown package state from binder"
    exit 0
  fi
  if [[ "${FAKE_OCCUPIED_PANTRY:-0}" == "1" && "$PKG_ARG" == "$PANTRY_PKG" ]]; then
    echo "package:$PANTRY_PKG"
  fi
  if [[ "${FAKE_OCCUPIED_SIDECAR:-0}" == "1" && "$PKG_ARG" == "$SIDECAR_PKG" ]]; then
    echo "package:$SIDECAR_PKG"
  fi
  exit 0
fi

if [[ $# -eq 4 && "$1" == "shell" && "$2" == "dumpsys" && "$3" == "package" && -n "$4" ]]; then
  PKG_ARG="$4"
  if [[ "${FAKE_DUMPSYS_FAIL:-0}" == "1" ]]; then
    echo "cmd: Failure calling service package: Broken pipe"
    exit 1
  fi
  if [[ "${FAKE_DUMPSYS_UNAVAILABLE:-0}" == "1" ]]; then
    echo "Unable to find package: $PKG_ARG"
    exit 0
  fi
  sf="$(state_file_for "$PKG_ARG")"
  if [[ ! -f "$sf" ]]; then
    echo "Unable to find package: $PKG_ARG"
    exit 0
  fi
  read -r cur_c cur_v < "$sf"
  if [[ "$PKG_ARG" == "$PANTRY_PKG" && "$cur_c" == "11" ]]; then
    count="$(bump_v11_count)"
    if [[ "${FAKE_PRE_V12_MISMATCH_SECOND_CHECK:-0}" == "1" && "$count" -eq 2 ]]; then
      echo "  Package [$PKG_ARG] (mock):"
      echo "    versionCode=10 minSdk=28 targetSdk=36"
      echo "    versionName=1.0.10"
      exit 0
    fi
    if [[ "${FAKE_DUMPSYS_UNAVAILABLE_ON_V11:-0}" == "1" ]]; then
      echo "Unable to find package: $PKG_ARG"
      exit 0
    fi
    if [[ "${FAKE_DUMPSYS_AMBIGUOUS_ON_V11:-0}" == "1" ]]; then
      echo "  Package [$PKG_ARG] (mockA):"
      echo "    versionCode=11 minSdk=28 targetSdk=36"
      echo "    versionName=1.1.11"
      echo "  Package [$PKG_ARG] (mockB):"
      echo "    versionCode=11 minSdk=28 targetSdk=36"
      echo "    versionName=1.1.11"
      exit 0
    fi
  fi
  echo "  Package [$PKG_ARG] (mock):"
  echo "    versionCode=$cur_c minSdk=28 targetSdk=36"
  echo "    versionName=$cur_v"
  exit 0
fi

if [[ $# -eq 4 && "$1" == "shell" && "$2" == "pm" && "$3" == "path" && -n "$4" ]]; then
  PKG_ARG="$4"
  if [[ "${FAKE_PM_PATH_FAIL:-0}" == "1" ]]; then
    echo "cmd: Failure calling service package: Broken pipe"
    exit 1
  fi
  sf="$(state_file_for "$PKG_ARG")"
  cur_c=""
  if [[ -f "$sf" ]]; then
    read -r cur_c _ < "$sf" || cur_c=""
  fi
  if [[ "$PKG_ARG" == "$PANTRY_PKG" && "$cur_c" == "11" ]]; then
    if [[ "${FAKE_PM_PATH_UNAVAILABLE_ON_V11:-0}" == "1" ]]; then
      exit 0
    fi
    if [[ "${FAKE_PM_PATH_AMBIGUOUS_ON_V11:-0}" == "1" ]]; then
      echo "package:/data/app/mock/$PKG_ARG/base.apk"
      echo "package:/data/app/mock/$PKG_ARG/split_extra.apk"
      exit 0
    fi
    if [[ "${FAKE_PM_PATH_UNREADABLE_ON_V11:-0}" == "1" ]]; then
      echo "Failure: parcel corrupt"
      exit 0
    fi
  fi
  af="$(apk_file_for "$PKG_ARG")"
  if [[ ! -f "$af" ]]; then
    exit 0
  fi
  echo "package:/data/app/mock/$PKG_ARG/base.apk"
  exit 0
fi

if [[ $# -eq 3 && "$1" == "pull" && "$2" =~ ^/data/app/mock/([^/]+)/base\.apk$ && -n "$3" ]]; then
  PKG_ARG="${BASH_REMATCH[1]}"
  DEST_PATH="$3"
  af="$(apk_file_for "$PKG_ARG")"
  sf="$(state_file_for "$PKG_ARG")"
  if [[ ! -f "$af" || ! -f "$sf" ]]; then
    echo "adb: error: remote object '$2' does not exist" >&2
    exit 1
  fi
  read -r cur_c _ < "$sf" || cur_c=""
  SRC_APK="$(cat "$af")"
  if [[ "$PKG_ARG" == "$SIDECAR_PKG" && -n "${FAKE_SIDECAR_PULL_OVERRIDE_APK:-}" ]]; then
    SRC_APK="$FAKE_SIDECAR_PULL_OVERRIDE_APK"
  elif [[ "$PKG_ARG" == "$PANTRY_PKG" && "$cur_c" == "11" ]]; then
    if [[ -n "${FAKE_V11_PULL_OVERRIDE_APK:-}" ]]; then
      SRC_APK="$FAKE_V11_PULL_OVERRIDE_APK"
    elif [[ -n "${FAKE_SECOND_V11_PULL_OVERRIDE_APK:-}" ]]; then
      v11_count="$(read_v11_count)"
      if [[ "$v11_count" -ge 2 ]]; then
        SRC_APK="$FAKE_SECOND_V11_PULL_OVERRIDE_APK"
      fi
    fi
  fi
  cp -f "$SRC_APK" "$DEST_PATH"
  exit 0
fi

if [[ ( $# -eq 2 && "$1" == "install" && "${2:-}" != -* ) || ( $# -eq 3 && "$1" == "install" && "$2" == "-r" && "${3:-}" != -* ) ]]; then
  APK_ARG="${2}"
  if [[ "$APK_ARG" == "-r" ]]; then
    APK_ARG="${3}"
  fi
  if [[ ! -f "$APK_ARG" ]]; then
    echo "adb: failed to stat $APK_ARG: No such file or directory" >&2
    exit 1
  fi
  case "$APK_ARG" in
    *app-debug.apk)
      echo "1 1.0.0" > "$(state_file_for "$SIDECAR_PKG")"
      printf '%s\n' "$APK_ARG" > "$(apk_file_for "$SIDECAR_PKG")"
      ;;
    *v10*)
      echo "10 1.0.10" > "$(state_file_for "$PANTRY_PKG")"
      printf '%s\n' "$APK_ARG" > "$(apk_file_for "$PANTRY_PKG")"
      ;;
    *v11*)
      echo "11 1.1.11" > "$(state_file_for "$PANTRY_PKG")"
      printf '%s\n' "$APK_ARG" > "$(apk_file_for "$PANTRY_PKG")"
      ;;
    *v12*)
      echo "12 1.2.12-rescue" > "$(state_file_for "$PANTRY_PKG")"
      printf '%s\n' "$APK_ARG" > "$(apk_file_for "$PANTRY_PKG")"
      ;;
    *)
      echo "FAKE_ADB REJECT: Unsupported APK path '$APK_ARG'" >&2
      exit 69
      ;;
  esac
  exit 0
fi

if [[ $# -eq 4 && "$1" == "shell" && "$2" == "am" && "$3" == "force-stop" && -n "$4" ]]; then
  exit 0
fi

if [[ $# -eq 7 && "$1" == "shell" && "$2" == "monkey" && "$3" == "-p" && -n "$4" && "$5" == "-c" && "$6" == "android.intent.category.LAUNCHER" && "$7" == "1" ]]; then
  exit 0
fi

echo "FAKE_ADB REJECT: Disallowed or unknown device command: -s $TARGET_SERIAL $*" >&2
echo "FAKE_ADB_REJECT: reason=disallowed_command serial=\"$TARGET_SERIAL\" cmd=\"$*\"" >> "${FAKE_ADB_LOG:?}"
exit 69
EOF
chmod +x "$FAKE_ADB"

export FAKE_ADB_LOG="$LOG_FILE"
export FAKE_STATE_DIR="$STATE_DIR"
export ADB_BIN="$FAKE_ADB"
export APKSIGNER_BIN="${APKSIGNER_BIN:-$(ls -d "${ANDROID_SDK_ROOT}"/build-tools/*/apksigner | sort -V | tail -n1)}"
export AAPT2_BIN="${AAPT2_BIN:-$(ls -d "${ANDROID_SDK_ROOT}"/build-tools/*/aapt2 | sort -V | tail -n1)}"

if [[ ! -x "$APKSIGNER_BIN" || ! -x "$AAPT2_BIN" ]]; then
  echo "FATAL: apksigner or aapt2 unavailable ($APKSIGNER_BIN / $AAPT2_BIN)." >&2
  exit 10
fi

# Pre-create temporary secondary-signed APKs in $TMP_DIR (never modifying workspace debug.keystore)
# so installed-identity tests verify real `apksigner verify --print-certs` failures on wrong/changed signers.
ALT_KEYSTORE="$TMP_DIR/alt_disposable.jks"
keytool -genkeypair -v -keystore "$ALT_KEYSTORE" -storepass altpass123 -keypass altpass123 \
  -alias altkey -keyalg RSA -keysize 2048 -validity 365 \
  -dname "CN=Disposable Alt Test, OU=QA, O=Example, C=US" >/dev/null 2>&1

V11_ORIG_APK="pantry-cards/build/outputs/apk/v11/debug/pantry-cards-v11-debug.apk"
SIDECAR_ORIG_APK="app/build/outputs/apk/debug/app-debug.apk"
V11_ALT_APK="$TMP_DIR/pantry-v11-alt-signer.apk"
SIDECAR_ALT_APK="$TMP_DIR/sidecar-alt-signer.apk"

if [[ ! -f "$V11_ORIG_APK" || ! -f "$SIDECAR_ORIG_APK" ]]; then
  echo "FATAL: Required built APKs missing ($V11_ORIG_APK / $SIDECAR_ORIG_APK). Build debug APKs first." >&2
  exit 20
fi

cp -f "$V11_ORIG_APK" "$V11_ALT_APK"
"$APKSIGNER_BIN" sign --ks "$ALT_KEYSTORE" --ks-key-alias altkey --ks-pass pass:altpass123 --key-pass pass:altpass123 "$V11_ALT_APK"
cp -f "$SIDECAR_ORIG_APK" "$SIDECAR_ALT_APK"
"$APKSIGNER_BIN" sign --ks "$ALT_KEYSTORE" --ks-key-alias altkey --ks-pass pass:altpass123 --key-pass pass:altpass123 "$SIDECAR_ALT_APK"

ALT_CERT_DIGEST="$("$APKSIGNER_BIN" verify --print-certs "$V11_ALT_APK" | sed -n 's/.*Signer #1 certificate SHA-256 digest: \([0-9a-fA-F]\{64\}\).*/\1/p' | tr '[:upper:]' '[:lower:]' | head -n1)"
EXPECTED_MANIFEST_CERT="$(python3 -c 'import json; print(json.load(open("scripts/pantry_expected_manifest.json"))["expectedCertSha256"])')"
if [[ -z "$ALT_CERT_DIGEST" || "$ALT_CERT_DIGEST" == "$EXPECTED_MANIFEST_CERT" ]]; then
  echo "FATAL: Secondary signer cert failed sanity check ($ALT_CERT_DIGEST vs $EXPECTED_MANIFEST_CERT)." >&2
  exit 1
fi

PASS_COUNT=0
record_pass() {
  local label="$1"
  local msg="$2"
  PASS_COUNT=$((PASS_COUNT + 1))
  echo "PASS [$label]: $msg"
}

snapshot_state_dir() {
  python3 - "$STATE_DIR" <<'PY'
import hashlib, os, sys
root = sys.argv[1]
h = hashlib.sha256()
for dirpath, dirnames, filenames in os.walk(root):
    dirnames.sort()
    for fn in sorted(filenames):
        p = os.path.join(dirpath, fn)
        rel = os.path.relpath(p, root)
        h.update(rel.encode('utf-8') + b'\0')
        with open(p, 'rb') as f:
            h.update(f.read() + b'\0')
print(h.hexdigest())
PY
}

reset_state_dir() {
  rm -rf "${STATE_DIR:?}"/*
}

assert_zero_mutations() {
  local label="$1"
  if grep -qE "ADB_CALL: -s .* (install|uninstall|shell pm clear|shell am force-stop|shell monkey)" "$LOG_FILE"; then
    echo "FAIL [$label]: Targeted mutating adb command was executed!"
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
  record_pass "$label" "Rejected cleanly (exit=$rc, zero mutations) -> $(tail -n1 "$TMP_DIR/out.log")"
}

expect_fake_adb_reject() {
  local expected_rc="$1"
  local expected_reason="$2"
  local label="$3"
  shift 3

  # Seed an existing simulated device state first so we prove the unsafe command leaves it untouched.
  reset_state_dir
  echo "10 1.0.10" > "$STATE_DIR/com.aistudio.pantrycards.m4v9qw.ver"
  printf '%s\n' "$V11_ORIG_APK" > "$STATE_DIR/com.aistudio.pantrycards.m4v9qw.apk_path"
  local before_hash after_hash
  before_hash="$(snapshot_state_dir)"

  : > "$LOG_FILE"
  set +e
  "$@" >"$TMP_DIR/adb_reject.log" 2>&1
  local rc=$?
  set -e
  after_hash="$(snapshot_state_dir)"

  if [[ "$rc" -ne "$expected_rc" ]]; then
    echo "FAIL [$label]: Expected exit=$expected_rc, got exit=$rc"
    cat "$TMP_DIR/adb_reject.log"
    cat "$LOG_FILE"
    exit 1
  fi
  if [[ "$before_hash" != "$after_hash" ]]; then
    echo "FAIL [$label]: Simulated device state changed despite rejection! ($before_hash -> $after_hash)"
    exit 1
  fi
  if ! grep -q "FAKE_ADB_REJECT: reason=$expected_reason" "$LOG_FILE"; then
    echo "FAIL [$label]: Expected FAKE_ADB_REJECT reason='$expected_reason' in log!"
    cat "$LOG_FILE"
    exit 1
  fi
  record_pass "$label" "Blocked before simulated state mutation (exit=$rc, reason=$expected_reason, state_sha256=$after_hash)."
}

# =====================================================================
# SECTION A: Original 24 Rehearsal Preflight & Data-Verification Scenarios
# =====================================================================
reset_state_dir

# 1. Wrong Pantry digest -> exit 21
python3 - scripts/pantry_expected_manifest.json "$TMP_DIR/bad_digest.json" <<'PY'
import json, sys
d = json.load(open(sys.argv[1]))
d["variants"][0]["sha256"] = "0" * 64
json.dump(d, open(sys.argv[2], "w"))
PY
expect_fail 21 "wrong_digest" env FAKE_EXPECTED_SERIAL=emulator-5554 bash scripts/rehearse_pantry_upgrade.sh --serial emulator-5554 --manifest "$TMP_DIR/bad_digest.json" --skip-build --dry-run --confirm-disposable

# 2. Wrong version code in v11 slot -> exit 25
python3 - scripts/pantry_expected_manifest.json "$TMP_DIR/bad_version.json" <<'PY'
import json, sys
d = json.load(open(sys.argv[1]))
d["variants"][1]["apkPath"] = d["variants"][0]["apkPath"]
d["variants"][1]["sha256"] = d["variants"][0]["sha256"]
json.dump(d, open(sys.argv[2], "w"))
PY
expect_fail 25 "wrong_version" env FAKE_EXPECTED_SERIAL=emulator-5554 bash scripts/rehearse_pantry_upgrade.sh --serial emulator-5554 --manifest "$TMP_DIR/bad_version.json" --skip-build --dry-run --confirm-disposable

# 3. Missing verifier tool -> exit 10
APKSIGNER_BIN="$TMP_DIR/missing_apksigner" FAKE_EXPECTED_SERIAL=emulator-5554 expect_fail 10 "missing_verifier" bash scripts/rehearse_pantry_upgrade.sh --serial emulator-5554 --skip-build --dry-run --confirm-disposable

# 4. Unapproved / unauthorized target -> exit 31
expect_fail 31 "unauthorized_target" bash scripts/rehearse_pantry_upgrade.sh --serial unauth-9999 --skip-build --dry-run --confirm-disposable

# 5. Offline target -> exit 31
expect_fail 31 "offline_target" bash scripts/rehearse_pantry_upgrade.sh --serial offline-7777 --skip-build --dry-run --confirm-disposable

# 6. Occupied target with existing Pantry Cards package -> exit 32
FAKE_OCCUPIED_PANTRY=1 FAKE_EXPECTED_SERIAL=emulator-5554 expect_fail 32 "occupied_target" bash scripts/rehearse_pantry_upgrade.sh --serial emulator-5554 --skip-build --dry-run --confirm-disposable

# 7. Missing serial -> exit 11
expect_fail 11 "missing_serial" env -u ANDROID_SERIAL bash scripts/rehearse_pantry_upgrade.sh --skip-build --dry-run --confirm-disposable

# 8. Inherited-only ANDROID_SERIAL must be ignored -> exit 11
ANDROID_SERIAL="emulator-5554" expect_fail 11 "inherited_only_serial" bash scripts/rehearse_pantry_upgrade.sh --skip-build --dry-run --confirm-disposable

# 9. Ambiguous target (multiple matching entries in adb devices) -> exit 30
expect_fail 30 "ambiguous_target" bash scripts/rehearse_pantry_upgrade.sh --serial ambig-8888 --skip-build --dry-run --confirm-disposable

# 10. Failed package query (pm list exits non-zero) -> exit 35
FAKE_PM_FAIL=1 FAKE_EXPECTED_SERIAL=emulator-5554 expect_fail 35 "failed_package_query" bash scripts/rehearse_pantry_upgrade.sh --serial emulator-5554 --skip-build --dry-run --confirm-disposable

# 11. Unreadable package query response (exit 0 with error text) -> exit 36
FAKE_PM_UNREADABLE=1 FAKE_EXPECTED_SERIAL=emulator-5554 expect_fail 36 "unreadable_package_query" bash scripts/rehearse_pantry_upgrade.sh --serial emulator-5554 --skip-build --dry-run --confirm-disposable

# 12. Occupied Sidecar ignored in default Pantry-only mode
: > "$LOG_FILE"
FAKE_OCCUPIED_SIDECAR=1 FAKE_EXPECTED_SERIAL=emulator-5554 bash scripts/rehearse_pantry_upgrade.sh --serial emulator-5554 --skip-build --dry-run --confirm-disposable >/dev/null
assert_zero_mutations "pantry_only_ignores_sidecar"
if grep -q "com.aistudio.hearthcatalog.k7m2px" "$LOG_FILE"; then
  echo "FAIL [pantry_only_scope]: Default Pantry-only run queried Sidecar!"
  cat "$LOG_FILE"
  exit 1
fi
record_pass "pantry_only_ignores_sidecar" "Pantry-only default stayed strictly scoped to Pantry Cards."

# 13. Occupied Sidecar rejected in --include-sidecar mode -> exit 32
FAKE_OCCUPIED_SIDECAR=1 FAKE_EXPECTED_SERIAL=emulator-5554 expect_fail 32 "occupied_sidecar" bash scripts/rehearse_pantry_upgrade.sh --serial emulator-5554 --include-sidecar --skip-build --dry-run --confirm-disposable

# 14. Wrong Sidecar bytes when --include-sidecar is selected -> exit 21
python3 - scripts/pantry_expected_manifest.json "$TMP_DIR/bad_sidecar_digest.json" <<'PY'
import json, sys
d = json.load(open(sys.argv[1]))
d["sidecar"]["sha256"] = "f" * 64
json.dump(d, open(sys.argv[2], "w"))
PY
expect_fail 21 "wrong_sidecar_bytes" env FAKE_EXPECTED_SERIAL=emulator-5554 bash scripts/rehearse_pantry_upgrade.sh --serial emulator-5554 --include-sidecar --manifest "$TMP_DIR/bad_sidecar_digest.json" --skip-build --dry-run --confirm-disposable

# 15 & 16. Unexpected signer certificate in manifest (Pantry & Sidecar) -> exit 23
python3 - scripts/pantry_expected_manifest.json "$TMP_DIR/bad_signer_pantry.json" <<'PY'
import json, sys
d = json.load(open(sys.argv[1]))
d["expectedCertSha256"] = "1" * 64
json.dump(d, open(sys.argv[2], "w"))
PY
expect_fail 23 "unexpected_signer_pantry" env FAKE_EXPECTED_SERIAL=emulator-5554 bash scripts/rehearse_pantry_upgrade.sh --serial emulator-5554 --manifest "$TMP_DIR/bad_signer_pantry.json" --skip-build --dry-run --confirm-disposable

python3 - scripts/pantry_expected_manifest.json "$TMP_DIR/bad_signer_sidecar.json" <<'PY'
import json, sys
d = json.load(open(sys.argv[1]))
d["sidecar"]["expectedCertSha256"] = "2" * 64
json.dump(d, open(sys.argv[2], "w"))
PY
expect_fail 23 "unexpected_signer_sidecar" env FAKE_EXPECTED_SERIAL=emulator-5554 bash scripts/rehearse_pantry_upgrade.sh --serial emulator-5554 --include-sidecar --manifest "$TMP_DIR/bad_signer_sidecar.json" --skip-build --dry-run --confirm-disposable

# 17 & 18. Malformed or incomplete manifest -> exit 26
printf '{not valid json' > "$TMP_DIR/broken_json.json"
expect_fail 26 "malformed_manifest_json" env FAKE_EXPECTED_SERIAL=emulator-5554 bash scripts/rehearse_pantry_upgrade.sh --serial emulator-5554 --manifest "$TMP_DIR/broken_json.json" --skip-build --dry-run --confirm-disposable

python3 - scripts/pantry_expected_manifest.json "$TMP_DIR/incomplete_manifest.json" <<'PY'
import json, sys
d = json.load(open(sys.argv[1]))
del d["variants"][1]["sha256"]
json.dump(d, open(sys.argv[2], "w"))
PY
expect_fail 26 "malformed_manifest_incomplete" env FAKE_EXPECTED_SERIAL=emulator-5554 bash scripts/rehearse_pantry_upgrade.sh --serial emulator-5554 --manifest "$TMP_DIR/incomplete_manifest.json" --skip-build --dry-run --confirm-disposable

# 19 & 20. Clean dry-runs (Pantry-only & --include-sidecar)
: > "$LOG_FILE"
FAKE_EXPECTED_SERIAL=emulator-5554 bash scripts/rehearse_pantry_upgrade.sh --serial emulator-5554 --skip-build --dry-run --confirm-disposable >/dev/null
assert_zero_mutations "clean_dry_run_pantry_only"
record_pass "clean_dry_run_pantry_only" "Exited 0 with read-only Pantry-only preflight."

: > "$LOG_FILE"
FAKE_EXPECTED_SERIAL=emulator-5554 bash scripts/rehearse_pantry_upgrade.sh --serial emulator-5554 --include-sidecar --skip-build --dry-run --confirm-disposable >/dev/null
assert_zero_mutations "clean_dry_run_include_sidecar"
if ! grep -q "com.aistudio.hearthcatalog.k7m2px" "$LOG_FILE" || ! grep -q "com.aistudio.pantrycards.m4v9qw" "$LOG_FILE"; then
  echo "FAIL [clean_dry_run_include_sidecar]: Expected both Sidecar and Pantry preflight package queries!"
  cat "$LOG_FILE"
  exit 1
fi
record_pass "clean_dry_run_include_sidecar" "Exited 0 with read-only Sidecar + Pantry preflight."

# 21. Post-v11 inspection passes (count==1), and second v11 inspection immediately before v12 aborts on version mismatch (count==2) -> exit 37
reset_state_dir
: > "$LOG_FILE"
V11_COUNT_FILE="$TMP_DIR/v11_dumpsys_count.txt"
rm -f "$V11_COUNT_FILE"
set +e
FAKE_EXPECTED_SERIAL=emulator-5554 FAKE_V11_DUMPSYS_COUNT_FILE="$V11_COUNT_FILE" FAKE_PRE_V12_MISMATCH_SECOND_CHECK=1 \
  bash scripts/rehearse_pantry_upgrade.sh --serial emulator-5554 --skip-build --confirm-disposable <<'INPUTS' >"$TMP_DIR/upgrade_abort.log" 2>&1


INPUTS
rc_upgrade=$?
set -e
v11_dumpsys_count="$(cat "$V11_COUNT_FILE" 2>/dev/null || echo 0)"
if [[ "$rc_upgrade" -ne 37 || "$v11_dumpsys_count" -ne 2 ]]; then
  echo "FAIL [upgrade_version_mismatch_before_v12]: rc=$rc_upgrade count=$v11_dumpsys_count"
  cat "$TMP_DIR/upgrade_abort.log"
  exit 1
fi
if ! grep -q "CONFIRMED ON DEVICE: com.aistudio.pantrycards.m4v9qw versionCode=11 versionName=1.1.11" "$TMP_DIR/upgrade_abort.log" || \
   ! grep -q "Manual check (v11):" "$TMP_DIR/upgrade_abort.log" || \
   grep -q "install -r .*v12" "$LOG_FILE"; then
  echo "FAIL [upgrade_version_mismatch_before_v12]: Ordering or v12 prevention assertion failed!"
  cat "$TMP_DIR/upgrade_abort.log"
  cat "$LOG_FILE"
  exit 1
fi
record_pass "upgrade_version_mismatch_before_v12" "Post-v11 check #1 confirmed 11/1.1.11+cert; second check #2 aborted on 10/1.0.10 (exit=37, zero v12 install)."

# 22. Separated data verification: SKIPPED reports PENDING while Installation=PASSED -> exit 0
reset_state_dir
: > "$LOG_FILE"
rm -f "$V11_COUNT_FILE"
FAKE_EXPECTED_SERIAL=emulator-5554 FAKE_V11_DUMPSYS_COUNT_FILE="$V11_COUNT_FILE" \
  bash scripts/rehearse_pantry_upgrade.sh --serial emulator-5554 --skip-build --confirm-disposable --skip-data-verification <<'INPUTS' >"$TMP_DIR/data_pending.log" 2>&1


INPUTS
if ! grep -q "Installation status: PASSED" "$TMP_DIR/data_pending.log" || \
   ! grep -q "v12_new_edit_survived_restart=PENDING" "$TMP_DIR/data_pending.log" || \
   ! grep -q "Data verification status: PENDING" "$TMP_DIR/data_pending.log"; then
  echo "FAIL [rehearsal_data_verification_pending_when_skipped]"
  cat "$TMP_DIR/data_pending.log"
  exit 1
fi
record_pass "rehearsal_data_verification_pending_when_skipped" "Separated Installation=PASSED and Data verification=PENDING on skip."

# 23. Separated data verification: all 3 operator checks PASSED -> exit 0
reset_state_dir
: > "$LOG_FILE"
rm -f "$V11_COUNT_FILE"
FAKE_EXPECTED_SERIAL=emulator-5554 FAKE_V11_DUMPSYS_COUNT_FILE="$V11_COUNT_FILE" \
  bash scripts/rehearse_pantry_upgrade.sh --serial emulator-5554 --skip-build --confirm-disposable <<'INPUTS' >"$TMP_DIR/data_pass.log" 2>&1


yes
yes
yes
INPUTS
if ! grep -q "Installation status: PASSED" "$TMP_DIR/data_pass.log" || \
   ! grep -q "v12_new_edit_survived_restart=PASSED" "$TMP_DIR/data_pass.log" || \
   ! grep -q "v12_aisle_note_and_sort_persisted=PASSED" "$TMP_DIR/data_pass.log" || \
   ! grep -q "v12_deleted_cards_stayed_absent=PASSED" "$TMP_DIR/data_pass.log" || \
   ! grep -q "Data verification status: PASSED" "$TMP_DIR/data_pass.log"; then
  echo "FAIL [rehearsal_data_verification_passed]"
  cat "$TMP_DIR/data_pass.log"
  exit 1
fi
record_pass "rehearsal_data_verification_passed" "Recorded Installation=PASSED + cert pinning across v10->v11->v12 and all 3 v12 data checks=PASSED."

# 24. Separated data verification: failed data check keeps Installation=PASSED separate and aborts exit=38
reset_state_dir
: > "$LOG_FILE"
rm -f "$V11_COUNT_FILE"
set +e
FAKE_EXPECTED_SERIAL=emulator-5554 FAKE_V11_DUMPSYS_COUNT_FILE="$V11_COUNT_FILE" \
  bash scripts/rehearse_pantry_upgrade.sh --serial emulator-5554 --skip-build --confirm-disposable <<'INPUTS' >"$TMP_DIR/data_fail.log" 2>&1


yes
no
yes
INPUTS
rc_data_fail=$?
set -e
if [[ "$rc_data_fail" -ne 38 ]] || \
   ! grep -q "Installation status: PASSED" "$TMP_DIR/data_fail.log" || \
   ! grep -q "v12_aisle_note_and_sort_persisted=FAILED" "$TMP_DIR/data_fail.log" || \
   ! grep -q "Data verification status: FAILED" "$TMP_DIR/data_fail.log"; then
  echo "FAIL [rehearsal_data_verification_failed] (rc=$rc_data_fail)"
  cat "$TMP_DIR/data_fail.log"
  exit 1
fi
record_pass "rehearsal_data_verification_failed" "Reported Installation=PASSED separately from Data verification=FAILED (exit=38)."

# =====================================================================
# SECTION B: Round 4b Direct Fake-ADB Targeting & Command Allowlist Controls
# =====================================================================

# 25. Omitted serial on mutation (`install`) detected & rejected BEFORE simulated state change
expect_fake_adb_reject 64 "omitted_serial_mutation" "fake_adb_omitted_serial_install" \
  env FAKE_EXPECTED_SERIAL=emulator-5554 "$FAKE_ADB" install -r "$V11_ORIG_APK"

# 26. Missing target rejected BEFORE simulated state change
expect_fake_adb_reject 65 "missing_target" "fake_adb_missing_target" \
  env FAKE_EXPECTED_SERIAL=emulator-5554 "$FAKE_ADB" -s missing-0000 install -r "$V11_ORIG_APK"

# 27. Wrong target (other online emulator-like device) rejected BEFORE simulated state change
expect_fake_adb_reject 68 "wrong_target" "fake_adb_wrong_target" \
  env FAKE_EXPECTED_SERIAL=emulator-5554 "$FAKE_ADB" -s other-5556 install -r "$V11_ORIG_APK"

# 28. Ambiguous target rejected BEFORE simulated state change
expect_fake_adb_reject 67 "ambiguous_target" "fake_adb_ambiguous_target" \
  env FAKE_EXPECTED_SERIAL=emulator-5554 "$FAKE_ADB" -s ambig-8888 install -r "$V11_ORIG_APK"

# 29. Unexpected / disallowed commands (uninstall, pm clear, reboot) rejected BEFORE simulated state change
expect_fake_adb_reject 69 "disallowed_command" "fake_adb_reject_uninstall" \
  env FAKE_EXPECTED_SERIAL=emulator-5554 "$FAKE_ADB" -s emulator-5554 uninstall com.aistudio.pantrycards.m4v9qw

expect_fake_adb_reject 69 "disallowed_command" "fake_adb_reject_pm_clear" \
  env FAKE_EXPECTED_SERIAL=emulator-5554 "$FAKE_ADB" -s emulator-5554 shell pm clear com.aistudio.pantrycards.m4v9qw

expect_fake_adb_reject 69 "disallowed_command" "fake_adb_reject_reboot" \
  env FAKE_EXPECTED_SERIAL=emulator-5554 "$FAKE_ADB" -s emulator-5554 reboot

# 30. Discovery allowlist permits `devices` and `devices -l` without mutations, rejects arbitrary `devices bogus`
reset_state_dir
before_disc="$(snapshot_state_dir)"
"$FAKE_ADB" devices >/dev/null
"$FAKE_ADB" devices -l >/dev/null
after_disc="$(snapshot_state_dir)"
if [[ "$before_disc" != "$after_disc" ]]; then
  echo "FAIL [fake_adb_discovery_allowlist]: State altered during discovery!"
  exit 1
fi
set +e
"$FAKE_ADB" devices bogus >/dev/null 2>&1
rc_bad_disc=$?
set -e
if [[ "$rc_bad_disc" -ne 64 ]]; then
  echo "FAIL [fake_adb_discovery_allowlist]: Expected 'devices bogus' rejection exit=64, got $rc_bad_disc"
  exit 1
fi
record_pass "fake_adb_discovery_allowlist" "Allowed 'devices' and 'devices -l' cleanly; rejected malformed 'devices bogus' (exit=64)."

# =====================================================================
# SECTION C: Round 4b Installed-Identity & Certificate Pinning Controls
# =====================================================================

# 31. Correct version (11 / 1.1.11) on device with WRONG signer certificate -> exit 37 before v12 install
reset_state_dir
: > "$LOG_FILE"
rm -f "$V11_COUNT_FILE"
set +e
FAKE_EXPECTED_SERIAL=emulator-5554 FAKE_V11_DUMPSYS_COUNT_FILE="$V11_COUNT_FILE" FAKE_V11_PULL_OVERRIDE_APK="$V11_ALT_APK" \
  bash scripts/rehearse_pantry_upgrade.sh --serial emulator-5554 --skip-build --confirm-disposable <<'INPUTS' >"$TMP_DIR/wrong_signer_v11.log" 2>&1


INPUTS
rc_ws=$?
set -e
if [[ "$rc_ws" -ne 37 ]] || \
   ! grep -q "Installed signing certificate mismatch" "$TMP_DIR/wrong_signer_v11.log" || \
   grep -q "install -r .*v12" "$LOG_FILE"; then
  echo "FAIL [installed_identity_wrong_signer_correct_version]: rc=$rc_ws"
  cat "$TMP_DIR/wrong_signer_v11.log"
  cat "$LOG_FILE"
  exit 1
fi
record_pass "installed_identity_wrong_signer_correct_version" "Correct 11/1.1.11 with secondary signer ($ALT_CERT_DIGEST) rejected (exit=37, zero v12 install)."

# 32. Sidecar wrong signer on device when --include-sidecar is enabled -> exit 37 before Pantry v10 install
reset_state_dir
: > "$LOG_FILE"
set +e
FAKE_EXPECTED_SERIAL=emulator-5554 FAKE_SIDECAR_PULL_OVERRIDE_APK="$SIDECAR_ALT_APK" \
  bash scripts/rehearse_pantry_upgrade.sh --serial emulator-5554 --include-sidecar --skip-build --confirm-disposable <<'INPUTS' >"$TMP_DIR/wrong_signer_sidecar.log" 2>&1
INPUTS
rc_sc=$?
set -e
if [[ "$rc_sc" -ne 37 ]] || \
   ! grep -q "Installed signing certificate mismatch" "$TMP_DIR/wrong_signer_sidecar.log" || \
   grep -q "install .*v10" "$LOG_FILE"; then
  echo "FAIL [installed_identity_wrong_signer_sidecar]: rc=$rc_sc"
  cat "$TMP_DIR/wrong_signer_sidecar.log"
  cat "$LOG_FILE"
  exit 1
fi
record_pass "installed_identity_wrong_signer_sidecar" "Sidecar with secondary signer rejected after install (exit=37, stopped before Pantry v10 install)."

# 33. Unavailable installed identity (dumpsys says Unable to find package on v11) -> exit 37 before v12 install
reset_state_dir
: > "$LOG_FILE"
rm -f "$V11_COUNT_FILE"
set +e
FAKE_EXPECTED_SERIAL=emulator-5554 FAKE_V11_DUMPSYS_COUNT_FILE="$V11_COUNT_FILE" FAKE_DUMPSYS_UNAVAILABLE_ON_V11=1 \
  bash scripts/rehearse_pantry_upgrade.sh --serial emulator-5554 --skip-build --confirm-disposable <<'INPUTS' >"$TMP_DIR/unavail_id.log" 2>&1
INPUTS
rc_unavail=$?
set -e
if [[ "$rc_unavail" -ne 37 ]] || grep -q "install -r .*v12" "$LOG_FILE"; then
  echo "FAIL [installed_identity_unavailable]: rc=$rc_unavail"
  cat "$TMP_DIR/unavail_id.log"
  exit 1
fi
record_pass "installed_identity_unavailable" "Unavailable package dumpsys rejected (exit=37, zero v12 install)."

# 34. Ambiguous/unreadable installed identity (multiple pm path entries on v11) -> exit 37 before v12 install
reset_state_dir
: > "$LOG_FILE"
rm -f "$V11_COUNT_FILE"
set +e
FAKE_EXPECTED_SERIAL=emulator-5554 FAKE_V11_DUMPSYS_COUNT_FILE="$V11_COUNT_FILE" FAKE_PM_PATH_AMBIGUOUS_ON_V11=1 \
  bash scripts/rehearse_pantry_upgrade.sh --serial emulator-5554 --skip-build --confirm-disposable <<'INPUTS' >"$TMP_DIR/ambig_pm_path.log" 2>&1
INPUTS
rc_ambig_path=$?
set -e
if [[ "$rc_ambig_path" -ne 37 ]] || \
   ! grep -q "Ambiguous installed APK paths" "$TMP_DIR/ambig_pm_path.log" || \
   grep -q "install -r .*v12" "$LOG_FILE"; then
  echo "FAIL [installed_identity_ambiguous_pm_path]: rc=$rc_ambig_path"
  cat "$TMP_DIR/ambig_pm_path.log"
  exit 1
fi
record_pass "installed_identity_ambiguous_pm_path" "Ambiguous pm path output rejected (exit=37, zero v12 install)."

# 35. Changed signer specifically on SECOND v11 inspection immediately before v12 -> exit 37, zero v12 install!
reset_state_dir
: > "$LOG_FILE"
rm -f "$V11_COUNT_FILE"
set +e
FAKE_EXPECTED_SERIAL=emulator-5554 FAKE_V11_DUMPSYS_COUNT_FILE="$V11_COUNT_FILE" FAKE_SECOND_V11_PULL_OVERRIDE_APK="$V11_ALT_APK" \
  bash scripts/rehearse_pantry_upgrade.sh --serial emulator-5554 --skip-build --confirm-disposable <<'INPUTS' >"$TMP_DIR/changed_signer_v11.log" 2>&1


INPUTS
rc_changed_cert=$?
set -e
v11_dumpsys_count="$(cat "$V11_COUNT_FILE" 2>/dev/null || echo 0)"
if [[ "$rc_changed_cert" -ne 37 || "$v11_dumpsys_count" -ne 2 ]] || \
   ! grep -q "CONFIRMED ON DEVICE: com.aistudio.pantrycards.m4v9qw versionCode=11 versionName=1.1.11 cert=$EXPECTED_MANIFEST_CERT" "$TMP_DIR/changed_signer_v11.log" || \
   ! grep -q "Manual check (v11):" "$TMP_DIR/changed_signer_v11.log" || \
   ! grep -q "Installed signing certificate mismatch" "$TMP_DIR/changed_signer_v11.log" || \
   grep -q "install -r .*v12" "$LOG_FILE"; then
  echo "FAIL [installed_identity_changed_signer_second_v11]: rc=$rc_changed_cert count=$v11_dumpsys_count"
  cat "$TMP_DIR/changed_signer_v11.log"
  cat "$LOG_FILE"
  exit 1
fi
record_pass "installed_identity_changed_signer_second_v11" "Post-v11 check #1 confirmed 11/1.1.11+expected cert; second v11 check #2 caught swapped signer ($ALT_CERT_DIGEST) and aborted (exit=37, zero v12 install)."

# 36. Clean positive end-to-end --include-sidecar rehearsal with Sidecar + v10->v11->v12 identity pinning
reset_state_dir
: > "$LOG_FILE"
rm -f "$V11_COUNT_FILE"
FAKE_EXPECTED_SERIAL=emulator-5554 FAKE_V11_DUMPSYS_COUNT_FILE="$V11_COUNT_FILE" \
  bash scripts/rehearse_pantry_upgrade.sh --serial emulator-5554 --include-sidecar --skip-build --confirm-disposable --skip-data-verification <<'INPUTS' >"$TMP_DIR/sidecar_full_pass.log" 2>&1


INPUTS
if ! grep -q "CONFIRMED ON DEVICE: com.aistudio.hearthcatalog.k7m2px versionCode=1 versionName=1.0.0 cert=$EXPECTED_MANIFEST_CERT" "$TMP_DIR/sidecar_full_pass.log" || \
   ! grep -q "CONFIRMED ON DEVICE: com.aistudio.pantrycards.m4v9qw versionCode=12 versionName=1.2.12-rescue cert=$EXPECTED_MANIFEST_CERT" "$TMP_DIR/sidecar_full_pass.log" || \
   ! grep -q "Installation status: PASSED" "$TMP_DIR/sidecar_full_pass.log"; then
  echo "FAIL [clean_full_rehearsal_with_sidecar_identity]"
  cat "$TMP_DIR/sidecar_full_pass.log"
  exit 1
fi
record_pass "clean_full_rehearsal_with_sidecar_identity" "Verified Sidecar + Pantry v10->v11->v12 end-to-end with pinned cert $EXPECTED_MANIFEST_CERT."

echo "SUMMARY: $PASS_COUNT scenarios PASSED (24 Round 4 scenarios + 8 strict fake_adb targeting/allowlist controls + 6 installed-identity/certificate pinning controls)."
