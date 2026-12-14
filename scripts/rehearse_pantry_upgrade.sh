#!/usr/bin/env bash
set -euo pipefail

# Safe, non-destructive v10 -> v11 -> v12 in-place upgrade & rescue rehearsal.
# - NEVER runs `adb uninstall`.
# - Requires an explicit `--serial <id>` disposable emulator/device, authorized adb state,
#   positive operator confirmation, and read-only preflight verification of all tools and APKs.

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT_DIR"

MANIFEST_PATH="scripts/pantry_expected_manifest.json"
SERIAL="${ANDROID_SERIAL:-}"
DRY_RUN=0
SKIP_BUILD=0
CONFIRM_DISPOSABLE=0
INSTALL_SIDECAR=1

usage() {
  cat <<'EOF'
Usage: scripts/rehearse_pantry_upgrade.sh --serial <device-serial> [options]

Options:
  --serial <id>           Explicitly target an authorized disposable emulator or test device.
  --manifest <path>       Expected APK manifest JSON (default: scripts/pantry_expected_manifest.json).
  --skip-build            Verify existing APKs instead of running Gradle assemble tasks.
  --dry-run               Run all verifier/manifest/signature/read-only target preflights and exit 0 without installing.
  --confirm-disposable    Non-interactive positive confirmation that target profile is disposable.
  --no-sidecar            Skip installing Sidecar catalog debug APK alongside Pantry Cards.
  -h, --help              Show this help text.
EOF
}

while [[ $# -gt 0 ]]; do
  case "$1" in
    --serial)
      SERIAL="${2:-}"
      shift 2
      ;;
    --manifest)
      MANIFEST_PATH="${2:-}"
      shift 2
      ;;
    --skip-build)
      SKIP_BUILD=1
      shift
      ;;
    --dry-run)
      DRY_RUN=1
      shift
      ;;
    --confirm-disposable)
      CONFIRM_DISPOSABLE=1
      shift
      ;;
    --no-sidecar)
      INSTALL_SIDECAR=0
      shift
      ;;
    -h|--help)
      usage
      exit 0
      ;;
    *)
      echo "ERROR: Unknown option '$1'" >&2
      usage >&2
      exit 2
      ;;
  esac
done

ADB_BIN="${ADB_BIN:-$(command -v adb || true)}"
SHA256_BIN="${SHA256_BIN:-$(command -v sha256sum || true)}"
PYTHON_BIN="${PYTHON_BIN:-$(command -v python3 || true)}"

if [[ -z "${APKSIGNER_BIN:-}" ]]; then
  if [[ -n "${ANDROID_SDK_ROOT:-}" ]]; then
    APKSIGNER_BIN="$(ls -d "${ANDROID_SDK_ROOT}"/build-tools/*/apksigner 2>/dev/null | sort -V | tail -n1 || true)"
  else
    APKSIGNER_BIN="$(command -v apksigner || true)"
  fi
fi

if [[ -z "${AAPT2_BIN:-}" ]]; then
  if [[ -n "${ANDROID_SDK_ROOT:-}" ]]; then
    AAPT2_BIN="$(ls -d "${ANDROID_SDK_ROOT}"/build-tools/*/aapt2 2>/dev/null | sort -V | tail -n1 || true)"
  else
    AAPT2_BIN="$(command -v aapt2 || true)"
  fi
fi

require_tool() {
  local label="$1"
  local bin_path="$2"
  if [[ -z "$bin_path" || ! -x "$bin_path" ]]; then
    echo "PREFLIGHT ABORT: Required verification tool missing or not executable: $label ($bin_path)" >&2
    exit 10
  fi
}

echo "[1/7] Checking required verification tools..."
require_tool "python3" "$PYTHON_BIN"
require_tool "sha256sum" "$SHA256_BIN"
require_tool "apksigner" "$APKSIGNER_BIN"
require_tool "aapt2" "$AAPT2_BIN"
require_tool "adb" "$ADB_BIN"

if [[ -z "$SERIAL" ]]; then
  echo "PREFLIGHT ABORT: Target device is ambiguous/unspecified. Pass --serial <disposable-emulator-or-device>." >&2
  exit 11
fi

if [[ ! -f "$MANIFEST_PATH" ]]; then
  echo "PREFLIGHT ABORT: Expected manifest not found: $MANIFEST_PATH" >&2
  exit 12
fi

if [[ "$SKIP_BUILD" -eq 0 ]]; then
  echo "[2/7] Building Sidecar (debug) and Pantry Cards v10, v11, v12 APKs..."
  ./gradlew --offline :app:assembleDebug \
    :pantry-cards:assembleV10Debug \
    :pantry-cards:assembleV11Debug \
    :pantry-cards:assembleV12Debug --console=plain
else
  echo "[2/7] Skipping Gradle build (--skip-build); validating retained APKs against manifest..."
fi

echo "[3/7] Verifying package ID, codes 10 -> 11 -> 12, exact SHA-256 digests, valid signatures & identical cert..."
eval "$("$PYTHON_BIN" - "$MANIFEST_PATH" <<'PYEOF'
import json, shlex, sys
with open(sys.argv[1], "r", encoding="utf-8") as f:
    m = json.load(f)
print(f"EXPECTED_PKG={shlex.quote(m['packageId'])}")
print(f"EXPECTED_CERT={shlex.quote(m['expectedCertSha256'].lower())}")
variants = m["variants"]
assert [v["versionCode"] for v in variants] == [10, 11, 12], "Manifest versionCodes must strictly be [10, 11, 12]"
for idx, v in enumerate(variants):
    print(f"V{idx}_NAME={shlex.quote(v['name'])}")
    print(f"V{idx}_CODE={shlex.quote(str(v['versionCode']))}")
    print(f"V{idx}_VNAME={shlex.quote(v['versionName'])}")
    print(f"V{idx}_PATH={shlex.quote(v['apkPath'])}")
    print(f"V{idx}_SHA={shlex.quote(v['sha256'].lower())}")
PYEOF
)"

verify_apk() {
  local expected_name="$1"
  local expected_code="$2"
  local expected_vname="$3"
  local apk_path="$4"
  local expected_sha="$5"

  if [[ ! -f "$apk_path" ]]; then
    echo "PREFLIGHT ABORT: Missing expected APK artifact: $apk_path" >&2
    exit 20
  fi

  local actual_sha
  actual_sha="$("$SHA256_BIN" "$apk_path" | awk '{print tolower($1)}')"
  if [[ "$actual_sha" != "$expected_sha" ]]; then
    echo "PREFLIGHT ABORT: Digest mismatch for $expected_name ($apk_path)." >&2
    echo "  Expected: $expected_sha" >&2
    echo "  Actual:   $actual_sha" >&2
    exit 21
  fi

  local sig_out
  if ! sig_out="$("$APKSIGNER_BIN" verify --print-certs "$apk_path" 2>&1)"; then
    echo "PREFLIGHT ABORT: apksigner verification failed for $apk_path:" >&2
    echo "$sig_out" >&2
    exit 22
  fi

  local actual_cert
  actual_cert="$(printf '%s\n' "$sig_out" | sed -n 's/.*Signer #1 certificate SHA-256 digest: \([0-9a-fA-F]*\).*/\1/p' | tr '[:upper:]' '[:lower:]' | head -n1)"
  if [[ -z "$actual_cert" || "$actual_cert" != "$EXPECTED_CERT" ]]; then
    echo "PREFLIGHT ABORT: Unexpected signing certificate for $apk_path." >&2
    echo "  Expected cert SHA-256: $EXPECTED_CERT" >&2
    echo "  Actual cert SHA-256:   ${actual_cert:-<none>}" >&2
    exit 23
  fi

  local badging
  if ! badging="$("$AAPT2_BIN" dump badging "$apk_path" 2>&1)"; then
    echo "PREFLIGHT ABORT: aapt2 badging inspection failed for $apk_path" >&2
    exit 24
  fi

  local pkg_line actual_pkg actual_code actual_vname
  pkg_line="$(printf '%s\n' "$badging" | head -n1)"
  actual_pkg="$(printf '%s\n' "$pkg_line" | sed -n "s/^package: name='\([^']*\)'.*/\1/p")"
  actual_code="$(printf '%s\n' "$pkg_line" | sed -n "s/.*versionCode='\([^']*\)'.*/\1/p")"
  actual_vname="$(printf '%s\n' "$pkg_line" | sed -n "s/.*versionName='\([^']*\)'.*/\1/p")"

  if [[ "$actual_pkg" != "$EXPECTED_PKG" || "$actual_code" != "$expected_code" || "$actual_vname" != "$expected_vname" ]]; then
    echo "PREFLIGHT ABORT: Package/version mismatch for $apk_path." >&2
    echo "  Expected: pkg=$EXPECTED_PKG code=$expected_code vname=$expected_vname" >&2
    echo "  Actual:   pkg=$actual_pkg code=$actual_code vname=$actual_vname" >&2
    exit 25
  fi

  echo "  VERIFIED $expected_name: pkg=$actual_pkg code=$actual_code ($actual_vname) sha256=$actual_sha cert=$actual_cert"
}

verify_apk "$V0_NAME" "$V0_CODE" "$V0_VNAME" "$V0_PATH" "$V0_SHA"
verify_apk "$V1_NAME" "$V1_CODE" "$V1_VNAME" "$V1_PATH" "$V1_SHA"
verify_apk "$V2_NAME" "$V2_CODE" "$V2_VNAME" "$V2_PATH" "$V2_SHA"

echo "[4/7] Running read-only target preflight on serial '$SERIAL'..."
DEVICES_OUT="$("$ADB_BIN" devices)"
TARGET_LINES="$(printf '%s\n' "$DEVICES_OUT" | awk -v s="$SERIAL" '$1 == s {print $2}')"
MATCH_COUNT="$(printf '%s\n' "$TARGET_LINES" | sed '/^$/d' | wc -l | tr -d ' ')"

if [[ "$MATCH_COUNT" -ne 1 ]]; then
  echo "PREFLIGHT ABORT: Expected exactly 1 connected adb entry for '$SERIAL', found $MATCH_COUNT." >&2
  exit 30
fi

TARGET_STATE="$(printf '%s\n' "$TARGET_LINES" | head -n1)"
if [[ "$TARGET_STATE" != "device" ]]; then
  echo "PREFLIGHT ABORT: Target '$SERIAL' is not authorized/ready (state='$TARGET_STATE'). Authorize USB debugging or pick a ready disposable emulator." >&2
  exit 31
fi

EXISTING_PKG="$("$ADB_BIN" -s "$SERIAL" shell pm list packages "$EXPECTED_PKG" | tr -d '\r' | grep -x "package:$EXPECTED_PKG" || true)"
if [[ -n "$EXISTING_PKG" ]]; then
  echo "PREFLIGHT ABORT: '$EXPECTED_PKG' is already installed on target '$SERIAL'." >&2
  echo "Automatic uninstall is forbidden to protect user data. Create or switch to a fresh disposable emulator/user profile and retry." >&2
  exit 32
fi

if [[ "$CONFIRM_DISPOSABLE" -ne 1 ]]; then
  if [[ ! -t 0 ]]; then
    echo "PREFLIGHT ABORT: Positive operator confirmation required (pass --confirm-disposable or confirm interactively)." >&2
    exit 33
  fi
  echo "Target '$SERIAL' passed read-only preflight with no pre-existing '$EXPECTED_PKG'."
  read -r -p "Confirm '$SERIAL' is a disposable test/emulator target (type YES to proceed): " ANSWER
  if [[ "$ANSWER" != "YES" ]]; then
    echo "PREFLIGHT ABORT: Operator declined confirmation." >&2
    exit 34
  fi
fi

if [[ "$DRY_RUN" -eq 1 ]]; then
  echo "DRY-RUN PASS: All 3 Pantry APKs verified against manifest and target '$SERIAL' passed read-only preflight with zero mutations."
  exit 0
fi

if [[ "$INSTALL_SIDECAR" -eq 1 ]]; then
  CATALOG_APK="app/build/outputs/apk/debug/app-debug.apk"
  echo "[5/7] Installing Sidecar catalog debug shell ($CATALOG_APK)..."
  "$ADB_BIN" -s "$SERIAL" install "$CATALOG_APK"
  "$ADB_BIN" -s "$SERIAL" shell monkey -p "com.aistudio.hearthcatalog.k7m2px" -c android.intent.category.LAUNCHER 1 >/dev/null
else
  echo "[5/7] Skipping Sidecar install (--no-sidecar)."
fi

echo "[6/7] Installing Pantry Cards v10 (versionCode=10) cleanly onto fresh target..."
"$ADB_BIN" -s "$SERIAL" install "$V0_PATH"
"$ADB_BIN" -s "$SERIAL" shell dumpsys package "$EXPECTED_PKG" | grep -E "versionCode=|versionName="
"$ADB_BIN" -s "$SERIAL" shell am force-stop "$EXPECTED_PKG"
"$ADB_BIN" -s "$SERIAL" shell monkey -p "$EXPECTED_PKG" -c android.intent.category.LAUNCHER 1 >/dev/null
echo "  Manual check (v10): Create two distinct cards, delete one, toggle sort order."
read -r -p "  Press Enter after verifying v10 edits & deletion..."

echo "[7/7] Upgrading in-place v10 -> v11 -> v12 (no uninstall; adb install -r)..."
"$ADB_BIN" -s "$SERIAL" install -r "$V1_PATH"
"$ADB_BIN" -s "$SERIAL" shell dumpsys package "$EXPECTED_PKG" | grep -E "versionCode=|versionName="
"$ADB_BIN" -s "$SERIAL" shell am force-stop "$EXPECTED_PKG"
"$ADB_BIN" -s "$SERIAL" shell monkey -p "$EXPECTED_PKG" -c android.intent.category.LAUNCHER 1 >/dev/null
echo "  Manual check (v11): Verify survivor & deletion, add an aisle note to survivor card."
read -r -p "  Press Enter after saving v11 aisle note..."

"$ADB_BIN" -s "$SERIAL" install -r "$V2_PATH"
"$ADB_BIN" -s "$SERIAL" shell dumpsys package "$EXPECTED_PKG" | grep -E "versionCode=|versionName="
"$ADB_BIN" -s "$SERIAL" shell am force-stop "$EXPECTED_PKG"
"$ADB_BIN" -s "$SERIAL" shell monkey -p "$EXPECTED_PKG" -c android.intent.category.LAUNCHER 1 >/dev/null
echo "  Manual check (v12): Confirm restored alphabetical sort, preserved edits & aisle note, no resurrected deletion, and persistence across restart."
echo "Rehearsal script complete."
