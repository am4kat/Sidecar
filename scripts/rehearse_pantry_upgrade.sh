#!/usr/bin/env bash
set -euo pipefail

# Safe, non-destructive v10 -> v11 -> v12 in-place upgrade & rescue rehearsal.
# - NEVER runs `adb uninstall` or `pm clear` or downgrade `-d`.
# - Ignores inherited ANDROID_SERIAL; requires explicit `--serial <id>`.
# - Defaults to Pantry Cards only (`--include-sidecar` opts in Sidecar to all preflight & install steps).
# - Verifies package, version, SHA-256, signature, and certificate against an expected manifest.
# - Separates package query errors / unreadable output from empty results.
# - Rechecks installed package, versionCode, versionName, and APK signing certificate SHA-256
#   after installation and before every upgrade step (covering Sidecar when included).

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT_DIR"

WORK_TMP_DIR="$(mktemp -d)"
trap 'rm -rf "$WORK_TMP_DIR"' EXIT

# Ignore any inherited target selection from caller environment.
unset ANDROID_SERIAL || true
SERIAL=""
MANIFEST_PATH="scripts/pantry_expected_manifest.json"
DRY_RUN=0
SKIP_BUILD=0
CONFIRM_DISPOSABLE=0
INCLUDE_SIDECAR=0
SKIP_DATA_VERIFICATION=0

usage() {
  cat <<'EOF'
Usage: scripts/rehearse_pantry_upgrade.sh --serial <device-serial> [options]

Options:
  --serial <id>             Explicitly target an authorized disposable emulator or test device (required; ANDROID_SERIAL ignored).
  --manifest <path>         Expected APK manifest JSON (default: scripts/pantry_expected_manifest.json).
  --include-sidecar         Also preflight-check and install Sidecar debug APK alongside Pantry Cards.
  --no-sidecar              Keep default Pantry-only scope (explicit alias).
  --skip-build              Verify existing APKs instead of running Gradle assemble tasks.
  --dry-run                 Run all verifier/manifest/signature/read-only target preflights and exit 0 without mutations.
  --confirm-disposable      Non-interactive positive confirmation that target profile is disposable.
  --skip-data-verification  Skip interactive post-install v12 data checks and report data verification as PENDING.
  -h, --help                Show this help text.
EOF
}

require_arg() {
  local flag="$1"
  local val="${2:-}"
  if [[ -z "$val" || "$val" == -* ]]; then
    echo "PREFLIGHT ABORT: Option '$flag' requires a non-empty value." >&2
    exit 2
  fi
}

while [[ $# -gt 0 ]]; do
  case "$1" in
    --serial)
      require_arg "--serial" "${2:-}"
      SERIAL="$2"
      shift 2
      ;;
    --manifest)
      require_arg "--manifest" "${2:-}"
      MANIFEST_PATH="$2"
      shift 2
      ;;
    --include-sidecar)
      INCLUDE_SIDECAR=1
      shift
      ;;
    --no-sidecar)
      INCLUDE_SIDECAR=0
      shift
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
    --skip-data-verification)
      SKIP_DATA_VERIFICATION=1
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

echo "[1/8] Checking required verification tools..."
require_tool "python3" "$PYTHON_BIN"
require_tool "sha256sum" "$SHA256_BIN"
require_tool "apksigner" "$APKSIGNER_BIN"
require_tool "aapt2" "$AAPT2_BIN"
require_tool "adb" "$ADB_BIN"

if [[ -z "$SERIAL" ]]; then
  echo "PREFLIGHT ABORT: Explicit --serial <disposable-emulator-or-device> is required (ANDROID_SERIAL is ignored)." >&2
  exit 11
fi

if [[ ! -f "$MANIFEST_PATH" ]]; then
  echo "PREFLIGHT ABORT: Expected manifest not found: $MANIFEST_PATH" >&2
  exit 12
fi

set +e
MANIFEST_ENV="$("$PYTHON_BIN" - "$MANIFEST_PATH" "$INCLUDE_SIDECAR" <<'PYEOF'
import json, re, shlex, sys

path = sys.argv[1]
include_sidecar = sys.argv[2] == "1"
hex64 = re.compile(r"^[0-9a-fA-F]{64}$")

def fail(msg):
    sys.stderr.write(f"PREFLIGHT ABORT: Malformed or incomplete manifest ({msg}).\n")
    sys.exit(26)

def req_str(obj, key, ctx):
    val = obj.get(key)
    if not isinstance(val, str) or not val.strip():
        fail(f"{ctx}.{key} must be a non-empty string")
    return val

def req_int(obj, key, ctx):
    val = obj.get(key)
    if isinstance(val, bool) or not isinstance(val, int) or val <= 0:
        fail(f"{ctx}.{key} must be a positive integer")
    return val

def req_sha256(obj, key, ctx):
    val = req_str(obj, key, ctx)
    if not hex64.match(val):
        fail(f"{ctx}.{key} must be 64 hex characters")
    return val.lower()

try:
    with open(path, "r", encoding="utf-8") as f:
        m = json.load(f)
except Exception as exc:
    fail(f"invalid JSON: {exc}")

if not isinstance(m, dict):
    fail("root must be a JSON object")

pkg_id = req_str(m, "packageId", "root")
cert_sha = req_sha256(m, "expectedCertSha256", "root")

variants = m.get("variants")
if not isinstance(variants, list) or len(variants) != 3:
    fail("root.variants must be a 3-element array for v10, v11, v12")

codes = []
out = [
    f"EXPECTED_PKG={shlex.quote(pkg_id)}",
    f"EXPECTED_CERT={shlex.quote(cert_sha)}",
]
expected_names = ["v10", "v11", "v12"]
for idx, v in enumerate(variants):
    ctx = f"variants[{idx}]"
    if not isinstance(v, dict):
        fail(f"{ctx} must be an object")
    vname_key = req_str(v, "name", ctx)
    if vname_key != expected_names[idx]:
        fail(f"{ctx}.name must be '{expected_names[idx]}'")
    vcode = req_int(v, "versionCode", ctx)
    codes.append(vcode)
    vname = req_str(v, "versionName", ctx)
    vpath = req_str(v, "apkPath", ctx)
    vsha = req_sha256(v, "sha256", ctx)
    out.extend([
        f"V{idx}_NAME={shlex.quote(vname_key)}",
        f"V{idx}_CODE={shlex.quote(str(vcode))}",
        f"V{idx}_VNAME={shlex.quote(vname)}",
        f"V{idx}_PATH={shlex.quote(vpath)}",
        f"V{idx}_SHA={shlex.quote(vsha)}",
    ])

if codes != [10, 11, 12]:
    fail(f"variants versionCodes must strictly be [10, 11, 12], got {codes}")

if include_sidecar or "sidecar" in m:
    sc = m.get("sidecar")
    if not isinstance(sc, dict):
        fail("root.sidecar must be an object when present or --include-sidecar is requested")
    sc_pkg = req_str(sc, "packageId", "sidecar")
    sc_code = req_int(sc, "versionCode", "sidecar")
    sc_vname = req_str(sc, "versionName", "sidecar")
    sc_path = req_str(sc, "apkPath", "sidecar")
    sc_sha = req_sha256(sc, "sha256", "sidecar")
    sc_cert = req_sha256(sc, "expectedCertSha256", "sidecar")
    out.extend([
        f"SIDECAR_PKG={shlex.quote(sc_pkg)}",
        f"SIDECAR_CODE={shlex.quote(str(sc_code))}",
        f"SIDECAR_VNAME={shlex.quote(sc_vname)}",
        f"SIDECAR_PATH={shlex.quote(sc_path)}",
        f"SIDECAR_SHA={shlex.quote(sc_sha)}",
        f"SIDECAR_CERT={shlex.quote(sc_cert)}",
    ])

print("\n".join(out))
PYEOF
)"
MANIFEST_RC=$?
set -e
if [[ "$MANIFEST_RC" -ne 0 ]]; then
  if [[ -n "$MANIFEST_ENV" ]]; then
    printf '%s\n' "$MANIFEST_ENV" >&2
  fi
  exit "$MANIFEST_RC"
fi
eval "$MANIFEST_ENV"

if [[ "$SKIP_BUILD" -eq 0 ]]; then
  if [[ "$INCLUDE_SIDECAR" -eq 1 ]]; then
    echo "[2/8] Building Sidecar (debug) and Pantry Cards v10, v11, v12 APKs..."
    ./gradlew --offline :app:assembleDebug \
      :pantry-cards:assembleV10Debug \
      :pantry-cards:assembleV11Debug \
      :pantry-cards:assembleV12Debug --console=plain
  else
    echo "[2/8] Building Pantry Cards v10, v11, v12 APKs (Pantry-only scope)..."
    ./gradlew --offline \
      :pantry-cards:assembleV10Debug \
      :pantry-cards:assembleV11Debug \
      :pantry-cards:assembleV12Debug --console=plain
  fi
else
  echo "[2/8] Skipping Gradle build (--skip-build); validating retained APKs against manifest..."
fi

echo "[3/8] Verifying selected APKs (package, versions, SHA-256 digests, signatures & expected certificates)..."

verify_apk() {
  local label="$1"
  local expected_pkg="$2"
  local expected_code="$3"
  local expected_vname="$4"
  local apk_path="$5"
  local expected_sha="$6"
  local expected_cert="$7"

  if [[ ! -f "$apk_path" ]]; then
    echo "PREFLIGHT ABORT: Missing expected APK artifact: $apk_path" >&2
    exit 20
  fi

  local actual_sha
  actual_sha="$("$SHA256_BIN" "$apk_path" | awk '{print tolower($1)}')"
  if [[ "$actual_sha" != "$expected_sha" ]]; then
    echo "PREFLIGHT ABORT: Digest mismatch for $label ($apk_path)." >&2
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
  if [[ -z "$actual_cert" || "$actual_cert" != "$expected_cert" ]]; then
    echo "PREFLIGHT ABORT: Unexpected signing certificate for $apk_path." >&2
    echo "  Expected cert SHA-256: $expected_cert" >&2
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

  if [[ "$actual_pkg" != "$expected_pkg" || "$actual_code" != "$expected_code" || "$actual_vname" != "$expected_vname" ]]; then
    echo "PREFLIGHT ABORT: Package/version mismatch for $apk_path." >&2
    echo "  Expected: pkg=$expected_pkg code=$expected_code vname=$expected_vname" >&2
    echo "  Actual:   pkg=$actual_pkg code=$actual_code vname=$actual_vname" >&2
    exit 25
  fi

  echo "  VERIFIED $label: pkg=$actual_pkg code=$actual_code ($actual_vname) sha256=$actual_sha cert=$actual_cert"
}

verify_apk "$V0_NAME" "$EXPECTED_PKG" "$V0_CODE" "$V0_VNAME" "$V0_PATH" "$V0_SHA" "$EXPECTED_CERT"
verify_apk "$V1_NAME" "$EXPECTED_PKG" "$V1_CODE" "$V1_VNAME" "$V1_PATH" "$V1_SHA" "$EXPECTED_CERT"
verify_apk "$V2_NAME" "$EXPECTED_PKG" "$V2_CODE" "$V2_VNAME" "$V2_PATH" "$V2_SHA" "$EXPECTED_CERT"

if [[ "$INCLUDE_SIDECAR" -eq 1 ]]; then
  verify_apk "sidecar" "$SIDECAR_PKG" "$SIDECAR_CODE" "$SIDECAR_VNAME" "$SIDECAR_PATH" "$SIDECAR_SHA" "$SIDECAR_CERT"
fi

echo "[4/8] Running read-only target preflight on serial '$SERIAL'..."
set +e
DEVICES_OUT="$("$ADB_BIN" devices 2>&1)"
DEVICES_RC=$?
set -e
if [[ "$DEVICES_RC" -ne 0 ]]; then
  echo "PREFLIGHT ABORT: 'adb devices' query failed (rc=$DEVICES_RC): $DEVICES_OUT" >&2
  exit 35
fi

# Strip header/blank/daemon startup lines; require exact 1 row matching SERIAL in 'device' state.
PARSED_DEVICES="$(printf '%s\n' "$DEVICES_OUT" | tr -d '\r' | grep -vE '^(List of devices attached|\* |$)' || true)"
TARGET_STATES="$(printf '%s\n' "$PARSED_DEVICES" | awk -v s="$SERIAL" '$1 == s {print $2}')"
MATCH_COUNT="$(printf '%s\n' "$TARGET_STATES" | sed '/^$/d' | wc -l | tr -d ' ')"

if [[ "$MATCH_COUNT" -ne 1 ]]; then
  echo "PREFLIGHT ABORT: Ambiguous or missing adb target '$SERIAL' (matched $MATCH_COUNT rows)." >&2
  exit 30
fi

TARGET_STATE="$(printf '%s\n' "$TARGET_STATES" | head -n1)"
if [[ "$TARGET_STATE" != "device" ]]; then
  echo "PREFLIGHT ABORT: Target '$SERIAL' is not authorized/online (state='$TARGET_STATE')." >&2
  exit 31
fi

check_package_absent() {
  local pkg="$1"
  local pm_out pm_rc
  set +e
  pm_out="$("$ADB_BIN" -s "$SERIAL" shell pm list packages "$pkg" 2>&1)"
  pm_rc=$?
  set -e

  if [[ "$pm_rc" -ne 0 ]]; then
    echo "PREFLIGHT ABORT: Package query failed for '$pkg' on '$SERIAL' (rc=$pm_rc): $pm_out" >&2
    exit 35
  fi

  local clean_lines line
  clean_lines="$(printf '%s\n' "$pm_out" | tr -d '\r' | sed '/^[[:space:]]*$/d')"
  if [[ -z "$clean_lines" ]]; then
    return 0
  fi

  while IFS= read -r line; do
    if [[ ! "$line" =~ ^package:[A-Za-z0-9._]+$ ]]; then
      echo "PREFLIGHT ABORT: Unreadable package query response for '$pkg' on '$SERIAL': $line" >&2
      exit 36
    fi
    if [[ "$line" == "package:$pkg" ]]; then
      echo "PREFLIGHT ABORT: '$pkg' is already installed on target '$SERIAL'." >&2
      echo "Automatic uninstall and pm clear are forbidden. Switch to a fresh disposable emulator/profile and retry." >&2
      exit 32
    fi
  done <<< "$clean_lines"
}

check_package_absent "$EXPECTED_PKG"
if [[ "$INCLUDE_SIDECAR" -eq 1 ]]; then
  check_package_absent "$SIDECAR_PKG"
fi

if [[ "$CONFIRM_DISPOSABLE" -ne 1 ]]; then
  if [[ ! -t 0 ]]; then
    echo "PREFLIGHT ABORT: Positive operator confirmation required (pass --confirm-disposable or confirm interactively)." >&2
    exit 33
  fi
  echo "Target '$SERIAL' passed read-only preflight."
  read -r -p "Confirm '$SERIAL' is a disposable test/emulator target (type YES to proceed): " ANSWER
  if [[ "$ANSWER" != "YES" ]]; then
    echo "PREFLIGHT ABORT: Operator declined confirmation." >&2
    exit 34
  fi
fi

if [[ "$DRY_RUN" -eq 1 ]]; then
  if [[ "$INCLUDE_SIDECAR" -eq 1 ]]; then
    echo "DRY-RUN PASS (Sidecar + Pantry): All 4 APKs verified against manifest and target '$SERIAL' passed read-only preflight with zero mutations."
  else
    echo "DRY-RUN PASS (Pantry-only): All 3 Pantry APKs verified against manifest and target '$SERIAL' passed read-only preflight with zero mutations."
  fi
  exit 0
fi

verify_installed_identity() {
  local pkg="$1"
  local expected_code="$2"
  local expected_vname="$3"
  local expected_cert="$4"
  local dump_out dump_rc path_out path_rc pull_out pull_rc sig_out sig_rc badging_out badging_rc

  set +e
  dump_out="$("$ADB_BIN" -s "$SERIAL" shell dumpsys package "$pkg" 2>&1)"
  dump_rc=$?
  set -e

  if [[ "$dump_rc" -ne 0 || -z "${dump_out//[[:space:]]/}" ]]; then
    echo "UPGRADE ABORT: dumpsys package query failed or returned empty for '$pkg' on '$SERIAL' (rc=$dump_rc)." >&2
    exit 37
  fi

  local dump_err
  set +e
  dump_err="$(printf '%s\n' "$dump_out" | "$PYTHON_BIN" -c '
import re, sys

pkg, exp_code, exp_vname = sys.argv[1], sys.argv[2], sys.argv[3]
lines = [line.rstrip("\r") for line in sys.stdin]
joined = "\n".join(lines).strip()
if not joined:
    print("UPGRADE ABORT: Empty dumpsys output.")
    sys.exit(37)
if "Unable to find package" in joined or "Failure calling service" in joined:
    print(f"UPGRADE ABORT: Package \x27{pkg}\x27 unavailable in dumpsys output.")
    sys.exit(37)

pkg_headers = []
for line in lines:
    m = re.match(r"^\s*Package \[([^\]]+)\]", line)
    if m:
        pkg_headers.append(m.group(1))
if len(pkg_headers) != 1 or pkg_headers[0] != pkg:
    print(f"UPGRADE ABORT: Missing or ambiguous Package header for \x27{pkg}\x27 (headers={pkg_headers}).")
    sys.exit(37)

codes = re.findall(r"\bversionCode=([0-9]+)\b", joined)
vnames = re.findall(r"\bversionName=([^\s]+)", joined)
if len(codes) != 1 or len(vnames) != 1:
    print(f"UPGRADE ABORT: Missing or ambiguous version fields for \x27{pkg}\x27 (codes={codes}, vnames={vnames}).")
    sys.exit(37)
if codes[0] != exp_code or vnames[0] != exp_vname:
    print(f"UPGRADE ABORT: Installed version mismatch for \x27{pkg}\x27: expected={exp_code}/{exp_vname}, actual={codes[0]}/{vnames[0]}.")
    sys.exit(37)
' "$pkg" "$expected_code" "$expected_vname")"
  local parse_rc=$?
  set -e
  if [[ "$parse_rc" -ne 0 ]]; then
    printf '%s\n' "$dump_err" >&2
    exit 37
  fi

  set +e
  path_out="$("$ADB_BIN" -s "$SERIAL" shell pm path "$pkg" 2>&1)"
  path_rc=$?
  set -e
  if [[ "$path_rc" -ne 0 ]]; then
    echo "UPGRADE ABORT: pm path query failed for '$pkg' on '$SERIAL' (rc=$path_rc): $path_out" >&2
    exit 37
  fi

  local device_apk_path
  set +e
  device_apk_path="$(printf '%s\n' "$path_out" | "$PYTHON_BIN" -c '
import re, sys

pkg = sys.argv[1]
lines = [line.rstrip("\r").strip() for line in sys.stdin if line.rstrip("\r").strip()]
if not lines:
    sys.stderr.write(f"UPGRADE ABORT: Installed APK path unavailable for \x27{pkg}\x27 (empty pm path output).\n")
    sys.exit(37)
if len(lines) != 1:
    sys.stderr.write(f"UPGRADE ABORT: Ambiguous installed APK paths for \x27{pkg}\x27: {lines}\n")
    sys.exit(37)
m = re.match(r"^package:(/.+\.apk)$", lines[0])
if not m:
    sys.stderr.write(f"UPGRADE ABORT: Unreadable pm path response for \x27{pkg}\x27: {lines[0]}\n")
    sys.exit(37)
print(m.group(1))
' "$pkg")"
  local path_parse_rc=$?
  set -e
  if [[ "$path_parse_rc" -ne 0 || -z "$device_apk_path" ]]; then
    exit 37
  fi

  local pulled_apk="$WORK_TMP_DIR/pulled_${pkg}.apk"
  rm -f "$pulled_apk"
  set +e
  pull_out="$("$ADB_BIN" -s "$SERIAL" pull "$device_apk_path" "$pulled_apk" 2>&1)"
  pull_rc=$?
  set -e
  if [[ "$pull_rc" -ne 0 || ! -s "$pulled_apk" ]]; then
    echo "UPGRADE ABORT: Failed to pull installed APK '$device_apk_path' for '$pkg' (rc=$pull_rc): $pull_out" >&2
    rm -f "$pulled_apk"
    exit 37
  fi

  set +e
  sig_out="$("$APKSIGNER_BIN" verify --print-certs "$pulled_apk" 2>&1)"
  sig_rc=$?
  set -e
  if [[ "$sig_rc" -ne 0 ]]; then
    echo "UPGRADE ABORT: On-device APK signature verification failed for '$pkg': $sig_out" >&2
    rm -f "$pulled_apk"
    exit 37
  fi

  local certs actual_cert
  certs="$(printf '%s\n' "$sig_out" | sed -n 's/.*Signer #[0-9][0-9]* certificate SHA-256 digest: \([0-9a-fA-F]\{64\}\).*/\1/p' | tr '[:upper:]' '[:lower:]')"
  local cert_count
  cert_count="$(printf '%s\n' "$certs" | sed '/^$/d' | wc -l | tr -d ' ')"
  actual_cert="$(printf '%s\n' "$certs" | head -n1)"
  if [[ "$cert_count" -ne 1 || "$actual_cert" != "$expected_cert" ]]; then
    echo "UPGRADE ABORT: Installed signing certificate mismatch or ambiguity for '$pkg' on '$SERIAL'." >&2
    echo "  Expected cert SHA-256: $expected_cert" >&2
    echo "  Actual cert count=$cert_count first=${actual_cert:-<none>}" >&2
    rm -f "$pulled_apk"
    exit 37
  fi

  set +e
  badging_out="$("$AAPT2_BIN" dump badging "$pulled_apk" 2>&1)"
  badging_rc=$?
  set -e
  rm -f "$pulled_apk"
  if [[ "$badging_rc" -ne 0 ]]; then
    echo "UPGRADE ABORT: aapt2 inspection of pulled APK failed for '$pkg' (rc=$badging_rc)." >&2
    exit 37
  fi

  local pkg_line actual_pkg actual_code actual_vname
  pkg_line="$(printf '%s\n' "$badging_out" | head -n1)"
  actual_pkg="$(printf '%s\n' "$pkg_line" | sed -n "s/^package: name='\([^']*\)'.*/\1/p")"
  actual_code="$(printf '%s\n' "$pkg_line" | sed -n "s/.*versionCode='\([^']*\)'.*/\1/p")"
  actual_vname="$(printf '%s\n' "$pkg_line" | sed -n "s/.*versionName='\([^']*\)'.*/\1/p")"
  if [[ "$actual_pkg" != "$pkg" || "$actual_code" != "$expected_code" || "$actual_vname" != "$expected_vname" ]]; then
    echo "UPGRADE ABORT: Pulled APK package/version mismatch for '$pkg'." >&2
    echo "  Expected: pkg=$pkg code=$expected_code vname=$expected_vname" >&2
    echo "  Actual:   pkg=$actual_pkg code=$actual_code vname=$actual_vname" >&2
    exit 37
  fi

  echo "  CONFIRMED ON DEVICE: $pkg versionCode=$actual_code versionName=$actual_vname cert=$actual_cert"
}

if [[ "$INCLUDE_SIDECAR" -eq 1 ]]; then
  echo "[5/8] Installing Sidecar catalog debug shell ($SIDECAR_PATH)..."
  "$ADB_BIN" -s "$SERIAL" install "$SIDECAR_PATH"
  verify_installed_identity "$SIDECAR_PKG" "$SIDECAR_CODE" "$SIDECAR_VNAME" "$SIDECAR_CERT"
  "$ADB_BIN" -s "$SERIAL" shell monkey -p "$SIDECAR_PKG" -c android.intent.category.LAUNCHER 1 >/dev/null
else
  echo "[5/8] Skipping Sidecar install (Pantry-only default; pass --include-sidecar to include Sidecar)."
fi

echo "[6/8] Installing Pantry Cards v10 (versionCode=$V0_CODE) cleanly onto fresh target..."
"$ADB_BIN" -s "$SERIAL" install "$V0_PATH"
verify_installed_identity "$EXPECTED_PKG" "$V0_CODE" "$V0_VNAME" "$EXPECTED_CERT"
"$ADB_BIN" -s "$SERIAL" shell am force-stop "$EXPECTED_PKG"
"$ADB_BIN" -s "$SERIAL" shell monkey -p "$EXPECTED_PKG" -c android.intent.category.LAUNCHER 1 >/dev/null
echo "  Manual check (v10): Create two distinct cards, delete one, toggle sort order."
read -r -p "  Press Enter after verifying v10 edits & deletion..." || true

echo "[7/8] Upgrading in-place v10 -> v11 -> v12 (no uninstall; adb install -r)..."
verify_installed_identity "$EXPECTED_PKG" "$V0_CODE" "$V0_VNAME" "$EXPECTED_CERT"
"$ADB_BIN" -s "$SERIAL" install -r "$V1_PATH"
verify_installed_identity "$EXPECTED_PKG" "$V1_CODE" "$V1_VNAME" "$EXPECTED_CERT"
"$ADB_BIN" -s "$SERIAL" shell am force-stop "$EXPECTED_PKG"
"$ADB_BIN" -s "$SERIAL" shell monkey -p "$EXPECTED_PKG" -c android.intent.category.LAUNCHER 1 >/dev/null
echo "  Manual check (v11): Verify survivor & deletion, add an aisle note to survivor card."
read -r -p "  Press Enter after saving v11 aisle note..." || true

verify_installed_identity "$EXPECTED_PKG" "$V1_CODE" "$V1_VNAME" "$EXPECTED_CERT"
"$ADB_BIN" -s "$SERIAL" install -r "$V2_PATH"
verify_installed_identity "$EXPECTED_PKG" "$V2_CODE" "$V2_VNAME" "$EXPECTED_CERT"
if [[ "$INCLUDE_SIDECAR" -eq 1 ]]; then
  verify_installed_identity "$SIDECAR_PKG" "$SIDECAR_CODE" "$SIDECAR_VNAME" "$SIDECAR_CERT"
fi
"$ADB_BIN" -s "$SERIAL" shell am force-stop "$EXPECTED_PKG"
"$ADB_BIN" -s "$SERIAL" shell monkey -p "$EXPECTED_PKG" -c android.intent.category.LAUNCHER 1 >/dev/null

echo "Installation status: PASSED (Pantry Cards v10 -> v11 -> v12 installed cleanly)"
echo "[8/8] Recording post-install v12 data verification (separate from installation status)..."
echo "  Manual check (v12): Compare surviving fields, deletions, aisle note, and alphabetical sort order, make a new v12 edit, and verify across a cold restart."

record_data_check() {
  local prompt_text="$1"
  local reply=""
  if [[ "$SKIP_DATA_VERIFICATION" -eq 1 ]]; then
    echo "PENDING"
    return 0
  fi
  if ! read -r -p "  $prompt_text [yes/no/skip]: " reply; then
    echo "PENDING"
    return 0
  fi
  reply="$(printf '%s' "$reply" | tr '[:upper:]' '[:lower:]' | xargs)"
  case "$reply" in
    y|yes) echo "PASSED" ;;
    n|no) echo "FAILED" ;;
    ""|s|skip) echo "PENDING" ;;
    *)
      echo "PENDING"
      ;;
  esac
}

CHECK_EDIT_RESTART="$(record_data_check "Did a new v12 edit survive a cold restart?")"
CHECK_AISLE_SORT="$(record_data_check "Did the v11 aisle note and expected alphabetical sorting persist?")"
CHECK_DELETIONS_ABSENT="$(record_data_check "Did deleted cards stay absent without reseeding?")"

if [[ "$CHECK_EDIT_RESTART" == "FAILED" || "$CHECK_AISLE_SORT" == "FAILED" || "$CHECK_DELETIONS_ABSENT" == "FAILED" ]]; then
  DATA_VERIFICATION_STATUS="FAILED"
elif [[ "$CHECK_EDIT_RESTART" == "PASSED" && "$CHECK_AISLE_SORT" == "PASSED" && "$CHECK_DELETIONS_ABSENT" == "PASSED" ]]; then
  DATA_VERIFICATION_STATUS="PASSED"
else
  DATA_VERIFICATION_STATUS="PENDING"
fi

echo "  v12_new_edit_survived_restart=$CHECK_EDIT_RESTART"
echo "  v12_aisle_note_and_sort_persisted=$CHECK_AISLE_SORT"
echo "  v12_deleted_cards_stayed_absent=$CHECK_DELETIONS_ABSENT"
echo "Data verification status: $DATA_VERIFICATION_STATUS"

if [[ "$DATA_VERIFICATION_STATUS" == "FAILED" ]]; then
  echo "REHEARSAL ABORT: Installation passed, but post-install v12 data verification FAILED." >&2
  exit 38
fi
echo "Rehearsal script complete (installation=PASSED, data_verification=$DATA_VERIFICATION_STATUS)."
