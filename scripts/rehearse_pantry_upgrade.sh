#!/usr/bin/env bash
set -euo pipefail

# Reproducible v10 -> v11 -> v12 no-uninstall upgrade & rescue test procedure
# NOTE: Requires a connected Android emulator or device with `adb` and Android SDK build-tools (`apksigner`).

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT_DIR"

PANTRY_PKG="com.aistudio.pantrycards.m4v9qw"
CATALOG_PKG="com.aistudio.hearthcatalog.k7m2px"

V10_APK="pantry-cards/build/outputs/apk/v10/debug/pantry-cards-v10-debug.apk"
V11_APK="pantry-cards/build/outputs/apk/v11/debug/pantry-cards-v11-debug.apk"
V12_APK="pantry-cards/build/outputs/apk/v12/debug/pantry-cards-v12-debug.apk"
CATALOG_APK="app/build/outputs/apk/debug/app-debug.apk"

echo "[1/7] Building Sidecar (debug) and Pantry Cards v10, v11, v12 APKs..."
./gradlew :app:assembleDebug \
  :pantry-cards:assembleV10Debug \
  :pantry-cards:assembleV11Debug \
  :pantry-cards:assembleV12Debug

echo "[2/7] Recording APK SHA-256 checksums..."
sha256sum "$CATALOG_APK" "$V10_APK" "$V11_APK" "$V12_APK"

if [[ -n "${ANDROID_SDK_ROOT:-}" ]]; then
  APKSIGNER="$(ls -d "${ANDROID_SDK_ROOT}"/build-tools/*/apksigner | sort -V | tail -n1)"
  echo "[3/7] Verifying identical signing certificate across v10, v11, and v12 ($APKSIGNER)..."
  for apk in "$V10_APK" "$V11_APK" "$V12_APK"; do
    echo "  -> $apk"
    "$APKSIGNER" verify --print-certs "$apk" | grep -E "SHA-256 digest|Subject"
  done
else
  echo "[3/7] Skipping apksigner check (ANDROID_SDK_ROOT not set)."
fi

command -v adb >/dev/null 2>&1 || {
  echo "adb not found in PATH. Connect an emulator/device with adb to execute live steps."
  exit 1
}

adb get-state >/dev/null 2>&1 || {
  echo "No active adb device/emulator found."
  exit 1
}

echo "[4/7] Installing Sidecar ($CATALOG_PKG)..."
adb install -r "$CATALOG_APK"
adb shell monkey -p "$CATALOG_PKG" -c android.intent.category.LAUNCHER 1 >/dev/null

echo "[5/7] Clean-installing Pantry Cards v10 (versionCode=10)..."
adb uninstall "$PANTRY_PKG" >/dev/null 2>&1 || true
adb install "$V10_APK"
adb shell dumpsys package "$PANTRY_PKG" | grep -E "versionCode=|versionName="
adb shell am force-stop "$PANTRY_PKG"
adb shell monkey -p "$PANTRY_PKG" -c android.intent.category.LAUNCHER 1 >/dev/null
echo "  Manual check (v10): Create/edit a card, delete one card, toggle compact/sort preferences."
read -r -p "  Press Enter after verifying v10 edits & deletions..."

echo "[6/7] Upgrading in-place v10 -> v11 (no uninstall; adb install -r)..."
adb install -r "$V11_APK"
adb shell dumpsys package "$PANTRY_PKG" | grep -E "versionCode=|versionName="
adb shell am force-stop "$PANTRY_PKG"
adb shell monkey -p "$PANTRY_PKG" -c android.intent.category.LAUNCHER 1 >/dev/null
echo "  Manual check (v11): Verify v10 edits/deletions/prefs survived, notice regression banner & dense unsorted list, add an aisleNote to a card."
read -r -p "  Press Enter after saving an aisleNote in v11..."

echo "[7/7] Forward-rollback rescue v11 -> v12 (no uninstall; adb install -r)..."
adb install -r "$V12_APK"
adb shell dumpsys package "$PANTRY_PKG" | grep -E "versionCode=|versionName="
adb shell am force-stop "$PANTRY_PKG"
adb shell monkey -p "$PANTRY_PKG" -c android.intent.category.LAUNCHER 1 >/dev/null
echo "  Manual check (v12): Confirm v10 calm layout & sort restored, deleted card stays deleted, and editing/saving the v11 card preserves its aisleNote on disk."
echo "Rehearsal script complete."
