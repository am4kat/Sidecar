# Sidecar & Pantry Cards Prototype

An offline-runnable, pure stock-Android Kotlin + Jetpack Compose prototype for a private family app catalog (`:app`, **Sidecar**) paired with an independent companion fixture application (`:pantry-cards`, **Pantry Cards**) that demonstrates in-place `v10 → v11 (regression) → v12 (forward-rollback rescue)` upgrades without uninstalling.

---

## 1. Environment & Dependency Inventory

| Component | Version / Value | Notes |
| --- | --- | --- |
| **JDK** | OpenJDK `21.0.13.1` (Temurin LTS) | `JavaVersion.VERSION_11` bytecode target |
| **Gradle** | `9.3.1` | Configured via `gradle/wrapper/gradle-wrapper.properties` |
| **Android Gradle Plugin (AGP)** | `9.1.1` | `compileSdk = 36` (minor 1), `targetSdk = 36`, `minSdk = 28` |
| **Kotlin** | `2.4.21` | `kotlin-compose` compiler plugin |
| **Jetpack Compose BOM** | `2024.09.00` | Material 3 (`material3`), Material Icons Extended, UI Tooling |
| **AndroidX Core / Activity / Lifecycle** | `core-ktx 1.18.0`, `activity-compose 1.10.1`, `lifecycle-* 2.8.7` | Edge-to-edge + lifecycle-aware `StateFlow` collection |
| **Coroutines** | `1.10.2` (`core`, `android`, `test`) | Simulated progress ticker & unit test coroutines |
| **Testing** | `JUnit 4.13.2`, `Robolectric 4.16.1`, `androidx.test.core 1.6.1`, `compose-ui-test-junit4` | Local JVM policy, atomic storage, & adaptive Compose UI tests |
| **Bundled Fonts** | `Plus Jakarta Sans` (Regular/Medium/SemiBold/Bold), `JetBrains Mono` (Regular/Medium) | Downloaded locally via `font-util` into `res/font/` (zero downloadable-font network calls) |
| **Play Services / Backend / AI** | **None** | Unused dependencies commented out in `app/build.gradle.kts`; zero Play Services, Firebase, WebViews, or `REQUEST_INSTALL_PACKAGES` |

---

## 2. Built Artifacts & Checksums (Round 4b Verified Candidate vs Pre-Resume Round 4 Closeout)

> Original Round 4 closeout APK files under `app/build/` and `pantry-cards/build/` were cleared before container resume (see Section 12 for reconciliation). Digests below (`Round 4b`) were measured from freshly built APKs in this session using `stat`, `sha256sum`, `apksigner verify --print-certs`, and `aapt2 dump badging`; note `:app` (`debug`) matches the retained `.build-outputs/app-debug.apk` byte-for-byte.

| Artifact | Module / Variant | `applicationId` | `versionCode` / `versionName` | Size (bytes) | APK SHA-256 (Round 4b) |
| --- | --- | --- | --- | --- | --- |
| `app/build/outputs/apk/debug/app-debug.apk` (also `.build-outputs/app-debug.apk`) | `:app` (`debug`, Demo Drawer included) | `com.aistudio.hearthcatalog.k7m2px` | `1` / `1.0.0` | `56,742,475` | `e124885da5aefc470d09980a50e4b9ad0af925a43a696feb0c5af96464f7fd3d` |
| `pantry-cards/build/outputs/apk/v10/debug/pantry-cards-v10-debug.apk` | `:pantry-cards` (`v10Debug` Baseline) | `com.aistudio.pantrycards.m4v9qw` | `10` / `1.0.10` | `56,190,690` | `8cb75196de19df885df511fa9daa1a7d13a4e6ff9888d966399c793c4130c7d4` |
| `pantry-cards/build/outputs/apk/v11/debug/pantry-cards-v11-debug.apk` | `:pantry-cards` (`v11Debug` Regression) | `com.aistudio.pantrycards.m4v9qw` | `11` / `1.1.11` | `56,190,686` | `2d3622aa920b1a9eeb79cd3c158442cee5c401ae862cc78c770ec3c9e6bb42f1` |
| `pantry-cards/build/outputs/apk/v12/debug/pantry-cards-v12-debug.apk` | `:pantry-cards` (`v12Debug` Rescue) | `com.aistudio.pantrycards.m4v9qw` | `12` / `1.2.12-rescue` | `56,190,702` | `36f6f6b6d969354375afdd8fed6ac17ef6d8fadef02598214db6503ce034efdc` |

- **Shared disposable signing certificate (`debug.keystore`)** verified via `apksigner verify --print-certs` across all four Round 4b APKs:
  - `Signer #1 certificate SHA-256 digest: aa83b3c86b1b4ad9161ee0cc70002f472f30e41ce142eca7331a7d07b187b8d4`
- **Release APK packaging note (`:app:assembleRelease`)**:
  - `:app:compileReleaseKotlin`, `:app:processReleaseManifest`, `:app:dexBuilderRelease`, and `:app:mergeDexRelease` all ran and succeeded (unsigned release DEX verified).
  - `:app:packageRelease` requires an upload keystore at `KEYSTORE_PATH` (default `${rootDir}/my-upload-key.jks`) with `STORE_PASSWORD` and `KEY_PASSWORD` supplied by the CI/publishing environment; therefore the signed `app-release.apk` remains unpackaged/blocked in this container.

---

## 3. Physical Debug/Release & Fixture Isolation

Rehearsal controls, synthetic personas (Rowan, Jules, Publisher), synthetic fixtures, and fault injectors live exclusively in `app/src/debug/java/`:
- `com.example.debug.SyntheticSeedFixtures`
- `com.example.debug.FakeCatalogPolicyEngine`
- `com.example.debug.DebugRehearsalDrawer` / `DebugStatusBanner`
- `app/src/debug/java/com/example/di/EnvironmentFactory.kt`

Production builds (`app/src/release/java/`) wire `ReleaseCatalogEnvironment` (`rehearsal = null`, zero synthetic fixtures, no-op `StatusBanner` and `RehearsalModalDrawer`) and verify behavior via `app/src/testRelease/java/com/example/release/ReleaseIsolationTest.kt`.

Direct binary inspection of compiled DEX files confirms:
- `FakeCatalogPolicyEngine`, `SyntheticSeedFixtures`, `DebugRehearsalDrawer`, `DebugStatusBanner`, `Rehearsal Demo Drawer`, and `Test Simultaneous Redemption`: **present in `app-debug.apk`**, **absent from `app/build/intermediates/dex/release/mergeDexRelease/classes*.dex`**.
- `com/aistudio/pantrycards`: **absent from both `app-debug.apk` and `app/build/intermediates/dex/release/`**, confirming `:app` builds independently without bundling the companion fixture APK.

---

## 4. Architecture, Integration Map & Future Self-Hosting Contracts

### Reusable Pure-Kotlin Interfaces (`app/src/main/java/com/example/domain/`)

| Interface / Model | Responsibility | Reusable In Production? |
| --- | --- | --- |
| `ControllableClock` | Monotonic time provider (`nowMillis()`) for strict `now < expiresAtMillis` expiry checks | Swap `FakeClock` for `SystemClockAdapter` |
| `IdentityAuthPort` | Active device profile, session selection, and interactive user identity confirmation | Swap for OIDC / Passkey / Ed25519 device-key challenge |
| `CollectionManagementService` | Lists device-authorized collections and handles collection withdrawal / restoration | Swap for REST/gRPC client |
| `CatalogDiscoveryService` | Updates-first listing, search filtering, and app detail lookup bounded to authorized collections | Swap for REST client + local signed metadata cache |
| `AccessAuthorizationService` | Download auth, immediate pre-install recheck (bypassing stale cache), 3-gate 60s single-use enrollment | Swap for short-lived bearer/DPoP authorization endpoints |
| `ArtifactRetrievalService` | Keyed by `TransferJobKey(deviceId, packageId)`; streams APK chunks & enforces SHA-256 / signer / versionCode checks | Swap for OkHttp/Ktor range downloader + `MessageDigest` verifier |
| `PackageInstallPort` | **Currently simulated** (`FakeCatalogPolicyEngine` / `ReleaseCatalogEnvironment`) | **Swap for `PackageInstaller.Session` adapter** (see boundary below) |

### Boundary: Simulated `PackageInstallPort` → System `PackageInstaller`
To move from the simulated confirmation dialog to real stock-Android installation in a self-hosted deployment:
1. Declare `android.permission.REQUEST_INSTALL_PACKAGES` only in that production self-hosted installer flavor (intentionally omitted here).
2. Implement `PackageInstallPort` using `android.content.pm.PackageInstaller.Session`:
   - Re-run `AccessAuthorizationService.authorizePreInstall(deviceId, packageId)` **before** opening or committing the session.
   - Stream the verified APK into `session.openWrite(...)`, call `session.fsync(out)`, and call `session.commit(statusReceiverIntentSender)`.
   - Handle `PackageInstaller.STATUS_PENDING_USER_ACTION` by launching `IntentSender` so the OS installer displays the standard confirmation sheet; map `STATUS_SUCCESS`, `STATUS_FAILURE_ABORTED`, and `STATUS_FAILURE_STORAGE` back to `InstallOutcome`.

### Proposed Self-Hosting REST API Contracts (Documentation Only — No Live Backend)

All endpoints authenticate callers via short-lived device-bound tokens (mTLS or DPoP-bound OIDC JWT carrying `sub` + `device_id`).

1. **Identity & Device Session (`IdentityAuthPort`)**
   - `POST /v1/auth/device-session`
     - Request: `{ "deviceId": "dev_...", "publicKeyJwk": {...}, "attestation": "..." }`
     - Response `200`: `{ "personaId": "...", "role": "RECIPIENT|PUBLISHER", "deviceStatus": "ACTIVE|REVOKED", "accessToken": "...", "expiresAtMillis": 1765500900000 }`
2. **Collection Management (`CollectionManagementService`)**
   - `GET /v1/devices/{deviceId}/collections` → `200 { "collections": [{ "id", "displayName", "status": "ACTIVE|WITHDRAWN" }] }`
   - `POST /v1/collections/{collectionId}/withdraw` (Publisher role) → `200 { "collectionId", "withdrawnAtMillis", "revokedGrantCount": 2 }`
3. **Catalog Discovery (`CatalogDiscoveryService`)**
   - `GET /v1/devices/{deviceId}/catalog?q={query}&installedPackages=...`
     - Response `200`: `{ "serverNowMillis": ..., "updatesAvailable": [AppManifest...], "otherApps": [AppManifest...] }`
     - Server omits withdrawn collections & revoked devices (`403` if device itself is revoked).
4. **3-Gate 60s Single-Use Enrollment (`AccessAuthorizationService`)**
   - `POST /v1/enrollments` → `201 { "grantId", "linkUri", "targetDeviceId", "collectionId", "expiresAtMillis" }` (where `expiresAtMillis = createdAtMillis + 60_000`)
   - `POST /v1/enrollments/{grantId}/confirm-identity` → `200 { "identityConfirmed": true }`
   - `POST /v1/enrollments/{grantId}/approve-owner` (Publisher) → `200 { "ownerApproved": true }`
   - `POST /v1/enrollments/{grantId}/redeem`
     - Server transaction atomically checks `now < expiresAtMillis` (rejects at `now >= expiresAtMillis`), `targetDeviceId == callerDeviceId`, `identityConfirmed && ownerApproved`, and single-use `status == AWAITING_GATES` → returns `200` once or `410 GONE` / `409 CONFLICT` fail-closed on replay/cancellation/race.
   - `DELETE /v1/enrollments/{grantId}` → cancels offer (`410` on subsequent reopen).
5. **Pre-Install Auth & Artifact Retrieval (`ArtifactRetrievalService`)**
   - `POST /v1/devices/{deviceId}/authorizations/check` `{ "packageId", "phase": "DOWNLOAD|PRE_INSTALL" }` → `200 { "allowed": true }` or `403 { "allowed": false, "reason": "COLLECTION_WITHDRAWN|DEVICE_REVOKED" }` (must bypass edge CDN caches via `Cache-Control: no-store`).
   - `GET /v1/artifacts/{packageId}/versions/{versionCode}.apk` (supports HTTP `Range` + returns `X-Artifact-Sha256` and `X-Signer-Digest`).

---

## 5. Automated Test & Lint Matrix (Round 4b Fresh Rerun — `--offline` Gradle + Local Robolectric Cache)

> Note: Original Round 4 closeout test/lint XMLs were not preserved in the resumed container; every passing check below was re-executed cleanly in Round 4b. Because the container shell runs as `root` while Robolectric's pre-populated `android-all-instrumented-16-robolectric-13921718-i7.jar` resides in `/home/appuser/.m2`, `/root/.m2` was linked to `/home/appuser/.m2` before running `--offline` Robolectric suites.

| Check / Task | Environment | Outcome | Counts & Exit | Scope / Evidence |
| --- | --- | --- | --- | --- |
| `./gradlew --offline :app:testDebugUnitTest` | JVM + Robolectric | **PASSED (Rerun)** | `24` run / `24` passed / `0` failed / `0` skipped (`exit 0`) | `app/build/test-results/testDebugUnitTest/TEST-*.xml` (`ExampleUnitTest` 1, `ExampleRobolectricTest` 1, `CatalogPolicyEngineTest` 14, `CatalogRefinementRegressionTest` 3, `CatalogUiReplacementSafetyTest` 3, `CatalogUiRobolectricTest` 2) |
| `./gradlew --offline -Psidecar.testBuildType=release :app:testReleaseUnitTest` | JVM + Robolectric (`release` variant) | **PASSED (Rerun)** | `3` run / `3` passed / `0` failed / `0` skipped (`exit 0`) | `app/build/test-results/testReleaseUnitTest/TEST-*.xml` (`ReleaseIsolationTest` 1, `ExampleUnitTest` 1, `ExampleRobolectricTest` 1) |
| `./gradlew --offline :pantry-cards:testV10DebugUnitTest` | JVM + Robolectric | **PASSED (Rerun)** | `10` run / `10` passed / `0` failed / `0` skipped (`exit 0`) | `pantry-cards/build/test-results/testV10DebugUnitTest/TEST-*.xml` (`PantryStoreAndRescueTest` 5, `PantryEditorRestorationTest` 5) |
| `./gradlew --offline :pantry-cards:testV11DebugUnitTest` | JVM + Robolectric | **PASSED (Rerun)** | `10` run / `10` passed / `0` failed / `0` skipped (`exit 0`) | `pantry-cards/build/test-results/testV11DebugUnitTest/TEST-*.xml` (`PantryStoreAndRescueTest` 5, `PantryEditorRestorationTest` 5) |
| `./gradlew --offline :pantry-cards:testV12DebugUnitTest` | JVM + Robolectric | **PASSED (Rerun)** | `10` run / `10` passed / `0` failed / `0` skipped (`exit 0`) | `pantry-cards/build/test-results/testV12DebugUnitTest/TEST-*.xml` (`PantryStoreAndRescueTest` 5, `PantryEditorRestorationTest` 5) |
| `./gradlew --offline :app:lintDebug :pantry-cards:lintV10Debug :pantry-cards:lintV11Debug :pantry-cards:lintV12Debug` | Static Lint | **PASSED (Rerun)** | `0` Errors across all 4 variants (`exit 0`) | `app/build/reports/lint-results-debug.xml` (`23` Warnings, `0` Errors); `pantry-cards/build/reports/lint-results-{v10Debug,v11Debug,v12Debug}.xml` (`8` Warnings, `0` Errors each) |
| `./gradlew --offline :app:assembleDebug :pantry-cards:assembleV10Debug :pantry-cards:assembleV11Debug :pantry-cards:assembleV12Debug :app:compileReleaseKotlin :app:processReleaseManifest :app:mergeDexRelease` | Build / DEX / Manifest | **PASSED (Rerun)** | Zero compiler errors; unsigned release DEX & merged manifests verified (`exit 0`) | All 4 debug APKs verified via `sha256sum`, `apksigner`, `aapt2`; `app-debug.apk` matches `.build-outputs/app-debug.apk` |
| `bash scripts/test_rehearse_preflight.sh` | Shell + Hardened Fake `adb` Adapter | **PASSED (Round 4b)** | `38/38` scenarios passed (`exit 0`) | 24 Round 4 preflight/upgrade/data checks + 8 strict `fake_adb` targeting/allowlist state-immutability controls + 6 installed-identity/certificate pinning controls (using temp-keystore re-signed APKs) |
| `:app:packageRelease` | Release Signing | **BLOCKED** | Not run (missing `KEYSTORE_PATH`) | Upload keystore & passwords intentionally absent from prototype workspace |
| Live emulator / device `adb` rehearsal & live IME checks | Emulator / Physical Device | **UNTESTED** | Not available in container (`adb devices -l` empty) | No emulator or physical ADB device attached; see Section 6 and Section 12 |

---

## 6. Safe, Non-Destructive Device Testing Procedure (Manual Outside Container)

> **Important:** `scripts/rehearse_pantry_upgrade.sh` **never calls `adb uninstall` or `pm clear`**, **ignores `ANDROID_SERIAL`**, **defaults to Pantry-only** (pass `--include-sidecar` to include `:app`), verifies `python3`, `sha256sum`, `apksigner`, `aapt2`, `adb`, exact SHA-256 digests, valid signatures, expected certs, package IDs, and `10 → 11 → 12` progression against `scripts/pantry_expected_manifest.json`, and rechecks installed `versionCode`/`versionName` before and after every upgrade step.

```bash
chmod +x scripts/rehearse_pantry_upgrade.sh scripts/test_rehearse_preflight.sh

# 1. Verify preflight safety checks locally (uses fake adb adapter; zero device mutations):
bash scripts/test_rehearse_preflight.sh

# 2. Dry-run preflight against a fresh disposable emulator/device (Pantry-only default, read-only):
./scripts/rehearse_pantry_upgrade.sh --serial emulator-5554 --skip-build --dry-run

# 3. Optional Sidecar + Pantry opt-in dry-run:
./scripts/rehearse_pantry_upgrade.sh --serial emulator-5554 --include-sidecar --skip-build --dry-run

# 4. Interactive v10 -> v11 -> v12 in-place rehearsal (requires positive confirmation; never uninstalls):
./scripts/rehearse_pantry_upgrade.sh --serial emulator-5554 --include-sidecar
```

Manual steps mirrored by the script:
1. Build all 4 APKs:
   `./gradlew --offline :app:assembleDebug :pantry-cards:assembleV10Debug :pantry-cards:assembleV11Debug :pantry-cards:assembleV12Debug`
2. Confirm clean target (`adb -s <serial> shell pm list packages com.aistudio.pantrycards.m4v9qw` returns empty).
3. Install `pantry-cards-v10-debug.apk` (`versionCode = 10`). Open **Pantry Cards**, create two cards, delete one, toggle sort order, and confirm values persist across cold restart (`am force-stop`).
4. Upgrade in place (`adb -s <serial> install -r pantry-cards/build/outputs/apk/v11/debug/pantry-cards-v11-debug.apk`). Verify survivor + deletion, then add an `aisleNote`.
5. Forward-rollback rescue (`adb -s <serial> install -r pantry-cards/build/outputs/apk/v12/debug/pantry-cards-v12-debug.apk`). Confirm alphabetical sort is restored, deleted items stay deleted, edits + `aisleNote` persist across edits & cold restart, and empty fixture never reseeds.

---

## 7. Summary of Refinements Applied (Before → After)

1. **Enrollment expiration boundary**: Updated from `>=` ambiguity to strict `now < expiresAtMillis`, verified by unit assertions at `59,999 ms` (succeeds), `60,000 ms` (rejects), and `60,001 ms` (rejects).
2. **Device-isolated transfer jobs**: Keyed jobs by `TransferJobKey(deviceId, packageId)` so Rowan's Phone and Tablet independently update the same package without collision.
3. **Physical debug isolation**: Moved all rehearsal fixtures, drawer controls, and fault injectors into `app/src/debug/` with `ReleaseCatalogEnvironment` in `app/src/release/`, verified by release DEX inspection.
4. **Atomic store & v12 `aisleNote` rescue**: Replaced plain file writes with temp file + `fd.sync()` + atomic rename, rejected silent overwrites on corrupt JSON, preserved `hasSeededBaseline = true` on empty collections, and kept `aisleNote` + unknown JSON fields intact through `v12` edits/saves.
5. **Accessibility & drawer input reliability**: Replaced `ModalNavigationDrawer` edge-gestures with an explicit overlay drawer in `DebugRehearsalDrawer.kt` so `NavigationRail` taps are never intercepted, resolved `HelpOutline` AutoMirrored deprecation, and ensured offscreen controls (such as `"How private installs work"` at `200%` font scale) scroll cleanly into view before interaction in UI tests.

---

## 8. Second-Pass Refinement & Handback Summary

### Baseline Snapshot (Unchanged First-Pass Revision Captured Before Second-Pass Edits)
- **Sidecar (`:app`) `app-debug.apk`**: `56,693,383` bytes · SHA-256 `67000e4c51bcfdee1415d6ebc37209e1a65cf7dcab09d6a6f0f4c83b249a4687` (`com.aistudio.hearthcatalog.k7m2px`)
- **Pantry Cards (`:pantry-cards`) APKs** (`com.aistudio.pantrycards.m4v9qw`, same `debug.keystore` signer `aa83b3c86b1b4ad9161ee0cc70002f472f30e41ce142eca7331a7d07b187b8d4`):
  - `v10Debug`: `56,174,274` bytes · SHA-256 `43b07f05fcbf3fd84b08c29d01b1f144dc5e22a68486821617b74e110d060925`
  - `v11Debug`: `56,174,274` bytes · SHA-256 `e8842c17f0ae289444c6f6daa995a746bc175095a603ce58cd08e08cfa0dd255`
  - `v12Debug`: `56,174,286` bytes · SHA-256 `ec787918837eed76ad408e66b66616f3e44fb5c0fff17632f55728f739e27f67`
- **Prewarmed `--offline` build**: Verified **PASS** (`BUILD SUCCESSFUL in 56s`, zero unresolved dependencies) via `./gradlew --offline :app:testDebugUnitTest :pantry-cards:testV10DebugUnitTest :pantry-cards:testV11DebugUnitTest :pantry-cards:testV12DebugUnitTest --console=plain`.

### Merged Manifest Audit & Hardening
- Verified zero `INTERNET`, `REQUEST_INSTALL_PACKAGES`, `QUERY_ALL_PACKAGES`, or custom exported service/receiver/provider components across `:app` (`debug` + `release`) and `:pantry-cards` (`v12Debug`). Only `MainActivity` / `PantryMainActivity` (`MAIN`/`LAUNCHER`), signature-protected `DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`, `DUMP`-gated `ProfileInstallReceiver`, and `debug`-only Compose test/preview activities appear.
- **Removed unjustified backup surface**: Updated `app/src/main/AndroidManifest.xml` from `android:allowBackup="true"` (with backup XML rules) to `android:allowBackup="false"`, matching `:pantry-cards/src/main/AndroidManifest.xml` so no transient shell state is backed up automatically.

### Defects Reproduced & Corrected in Second Pass
1. **Consequential UI / Accessibility Failure (Reproduced on Unchanged Build)**: Adding a Pantry Card in `PantryMainActivity.kt` under compact height + `200%` font scale (`w360dp-h640dp`, `fontScale = 2.0f`) failed immediately in `:pantry-cards:testV11DebugUnitTest` (`PantryStoreAndRescueTest > card editor dialog remains scrollable and reachable at 200 percent font scale`) with `AppNotIdleException` after 60s / 74,398 idle attempts caused by `.imePadding()` inside a non-scrollable `AlertDialog` `Column`.
   - **Fix**: Replaced `.imePadding()` with `.verticalScroll(rememberScrollState())` on `CardEditorDialog`'s `Column` (`pantry-cards/src/main/java/com/aistudio/pantrycards/fixture/PantryMainActivity.kt`) and removed the unused `imePadding` import.
2. **Highest-Friction / Stale UI State Edge Cases**:
   - **Stale withdrawn selection resurrection** (`app/src/main/java/com/example/ui/CatalogViewModel.kt`): When a collection was withdrawn, `savedStateHandle[KEY_PKG]` was cleared without resetting `_selectedPackageId.value`, allowing stale detail selection to resurrect if restored. Both are now cleared together.
   - **Cross-device install prompt leakage** (`CatalogViewModel.kt`, `CatalogShell.kt`): `pendingInstallPromptKey` is now cleared and guarded against `snapshot.activeDevice?.deviceId` when switching devices/personas while awaiting confirmation.
   - **Double top inset in debug builds** (`CatalogShell.kt`): `TopAppBar` now uses `WindowInsets(0, 0, 0, 0)` when `snapshot.isRehearsalBuild` is true (because `DebugStatusBanner` directly above it already applies `statusBarsPadding()`), keeping `TopAppBarDefaults.windowInsets` in release builds.
   - **Compiler warning hygiene** (`app/src/debug/java/com/example/debug/FakeCatalogPolicyEngine.kt`): Removed the `Unnecessary non-null assertion (!!)` compiler warning.

### Frequent Update Journey Tap Count (Observed in Code)
- **Catalog-to-Install Update Journey**: **3 taps** total — (1) Tap `Update` on an app card (`action_update_<pkg>`), (2) Tap `Install` on `SimulatedInstallPromptDialog` (`simulated_installer_confirm`) when it auto-opens after verification, (3) *(optional)* Tap `Transfers` tab (`nav_tab_transfers`) to inspect queue history (note: step 1 triggers automatic progress ticks and opens the confirm prompt without extra taps).

### Post-Edit Round 2 Outage Notice (Resolved in Round 3)
- After saving Round 2 fixes on disk, container outages prevented compiling or re-testing that intermediate snapshot; Round 3 captured the unedited Round 2 baseline on disk (`2026-12-13`, see Section 9) and completed full compilation, lint, APK generation, and expanded regression verification.

---

## 9. Round 3 Hardening, Provenance Reconciliation & Status

### Revision & Artifact Provenance Reconciliation
- **Git history status**: Unavailable — `.git` is not present in this workspace snapshot, so historical Git commit objects for Round 1 (`df1c164e12d5f9f035bac57854926b98b1780e8e`) and Round 2 (`1bc9dd0c53b75ab8ba239e925fd32cc49fcd43e4`) cannot be checked out locally.

| Snapshot Date / Stage | Artifact | Size (bytes) | APK SHA-256 Prefix / Full | Provenance Findings & Status |
| --- | --- | --- | --- | --- |
| Round 1 (`.build-outputs/app-debug.apk`) | `app-debug.apk` | `57,116,818` | `64c42a3767cd151e369db5fbf56b32966c461ffed86d5f53786ebd5154f34adc` | Retained on disk. Already contained Sidecar strings (`"Sidecar"`, no `"Hearth"`), `allowBackup="true"` with backup XML rules, and **449,268 bytes of incremental `zipflinger` ZIP padding** (including a `413,166`-byte hole before `classes6.dex`). Signed by same `debug.keystore` (`aa83b3c8...`). |
| Round 2 Pre-Edit README Snapshot | `app-debug.apk` | `56,693,383` | `67000e4c51bcfdee1415d6ebc37209e1a65cf7dcab09d6a6f0f4c83b249a4687` | Exact intermediate binary unavailable on disk. Reconciled primary size drop (`-423,435` bytes vs `57,116,818`): `-423,881` bytes comes from eliminating `zipflinger` ZIP gaps during clean packaging (`25,387` bytes vs `449,268` bytes of gaps); **remaining ~446-byte resource/DEX delta marked unresolved** due to missing Round 2 intermediate APK/Git history. |
| Round 2 On-Disk Baseline (Pre-Round 3 Edits, `2026-12-13`) | `app-debug.apk` / `v10` / `v11` / `v12` | `56,693,323` / `56,174,274` / `56,174,274` / `56,174,286` | `b7c1cf09...` / `62e49703...` / `18d0cf92...` / `7cefcd2e...` | Captured before Round 3 edits: `:app:testDebugUnitTest` passed `14/14`, lint/release DEX passed, **but `:pantry-cards:testV10/11/12DebugUnitTest` failed `4/5` (1 failure each)** because `CardEditorDialog` (`AlertDialog`) still hit a 60s `AppNotIdleException` relayout timeout at `w360dp-h640dp` + `fontScale = 2.0f`. |
| **Round 3 Candidate (`2026-12-13`)** | See Section 2 | `57,133,594` / `56,294,825` / `56,294,829` / `56,294,845` | `10b57fc4...` / `7aa027f1...` / `20de4edf...` / `264962fc...` | Full verification pass (`16/16` `:app`, `5/5` each `:pantry-cards` v10/v11/v12, `0` lint errors, `7/7` preflight script checks). |

### Before → After: Round 3 Fixes & UX Polish
1. **Engine Confirmation Lock (`FakeCatalogPolicyEngine.kt`, `CatalogModels.kt`, `CatalogPorts.kt`, `CatalogViewModel.kt`, `ReleaseCatalogEnvironment.kt`)**:
   - *Before*: `authorizeInternalLocked(isPreInstall = true)` checked only matching `personaId` (permitting Phone ↔ Tablet cross-device confirmation for the same person), and `confirmSystemInstall` did not bind callbacks to a specific transfer `attemptId` inside one synchronized gate.
   - *After*: Every transfer starts/retries with a monotonic `attemptId`; `confirmSystemInstall(key, expectedAttemptId, userCancelled)` validates inside one `synchronized(lock)` block that `activeDeviceId == key.deviceId`, active session has `PersonaRole.RECIPIENT`, job exists with matching `attemptId` and strict `AWAITING_INSTALL_CONFIRM` stage, and live authorization succeeds without collection withdrawal or device revocation. Competing/stale/cross-device callbacks fail closed without mutating other jobs or installed versions.
2. **Safe Pantry Rehearsal Preflight (`scripts/rehearse_pantry_upgrade.sh`, `scripts/pantry_expected_manifest.json`, `scripts/test_rehearse_preflight.sh`)**:
   - *Before*: Script ran `adb uninstall` unconditionally on existing installs and allowed unverified APKs or ambiguous targets.
   - *After*: Strictly read-only preflight (`adb uninstall` eliminated); requires `--serial`, verified tools (`python3`, `sha256sum`, `apksigner`, `aapt2`, `adb`), upfront validation of `v10 -> v11 -> v12` against `pantry_expected_manifest.json` (`com.aistudio.pantrycards.m4v9qw`, cert `aa83b3c8...`), aborts if `com.aistudio.pantrycards.m4v9qw` already exists on target (requiring a fresh disposable profile/emulator), and requires positive confirmation.
3. **200% Font-Scale `CardEditorDialog` Fix (`PantryMainActivity.kt`)**:
   - *Before*: Even after removing `.imePadding()`, Material 3 `AlertDialog` with `usePlatformDefaultWidth = true` and dynamic flow buttons entered a 60-second `AppNotIdleException` relayout loop at `w360dp-h640dp` + `fontScale = 2.0f` across `v10`, `v11`, and `v12`.
   - *After*: Replaced `AlertDialog` with explicit `Dialog(DialogProperties(usePlatformDefaultWidth = false))` + bounded `Surface` + `Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())` + pinned `Cancel`/`Save` row. All 3 Pantry test variants (`v10`, `v11`, `v12`) now pass `5/5` cleanly including field edits (`title`, `quantity`, `category`, `v11 aisleNote`), reopening verification, and non-destructive `Cancel`.
4. **Optional Round 3 UX & Accessibility Polish**:
   - Concise recovery buttons (`Check Enroll`, `Inspect App`, `Resume`/`Retry`) beside blocked/cancelled transfers (`CatalogBrowseAndDetail.kt`, `EnrollmentAndTransfersScreens.kt`, `CatalogShell.kt`).
   - Accessible `install_prompt_device_publisher_summary` card (`semantics(mergeDescendants = true)`) displaying target device label, device ID, and publisher before confirmation (`CatalogShell.kt`).
   - Pinned Demo Drawer header/Close button, TalkBack `heading()`/`onClickLabel` semantics, verified solid-surface nav fallback, and zero-PII `rehearsal_progression_summary` card (`DebugRehearsalDrawer.kt`).

---

## 10. Round 4 Hardening, Provenance & Open Hardware Checklist

1. **Reset-Safe Transfer & Prompt Identity (`FakeCatalogPolicyEngine.kt`, `CatalogModels.kt`, `CatalogPorts.kt`, `ReleaseCatalogEnvironment.kt`, `CatalogViewModel.kt`, `CatalogShell.kt`)**:
   - Kept `transferAttemptCounter` strictly monotonic across both `resetScenario()` and `resetAll()` and added monotonic `scenarioGeneration`.
   - Bound `advanceTransfer`, `cancelTransfer`, `confirmSystemInstall`, `launchTransferStepper`, and `dismissInstallPrompt` to `(key, attemptId, scenarioGeneration)` and cancelled active coroutine runners on generation resets.
2. **Hardened Rehearsal Preflight (`scripts/rehearse_pantry_upgrade.sh`, `scripts/pantry_expected_manifest.json`, `scripts/test_rehearse_preflight.sh`)**:
   - Unsets/ignores `ANDROID_SERIAL`, requires explicit `--serial`, defaults to Pantry-only (`--include-sidecar` opt-in adds Sidecar to manifest schema, APK signature/cert/digest/badging verification, target occupancy check, and install), separates query errors/unreadable responses from empty results, rejects malformed/incomplete manifests, and rechecks installed `versionCode`/`versionName` at every upgrade.
3. **Pantry Draft Preservation Across Rotation & Process Death (`PantryMainActivity.kt`, `pantry-cards/src/main/AndroidManifest.xml`)**:
   - Replaced ephemeral `remember` dialog fields with a `rememberSaveable` (`EditorDraftSaver`) structure storing `isOpen`, `editingCardId`, and draft fields separately from `AtomicPantryStore`, discarded cleanly on `Cancel`, and added `android:windowSoftInputMode="adjustResize"`.
4. **Release Test & Toolchain Provenance Notes**:
   - Workspace has no `.git` directory; Git commit `d8c02cfe572bde70a2ffc0235f6f0231f610a4ae` could not be checked out locally (verified pre-edit workspace snapshot digests vs `.build-outputs/app-debug.apk` from Round 3 instead).
   - Added optional `-Psidecar.testBuildType=release` override in `app/build.gradle.kts` (defaulting to `"debug"`) so `ReleaseIsolationTest` executes directly against compiled `release` sources without modifying `signingConfigs`.
   - Live physical/emulator IME keyboard visibility and `adb install -r` upgrades (including empty-store & corruption-recovery fixtures) remain **UNTESTED** inside the container because no Android emulator or ADB device is attached.

---

## 11. Round 4 Closeout Hardening & Provenance

- **Pre-edit baseline divergence**: `.git` history is unavailable in the container (`fatal: not a git repository`), so `a94b0b841cda6253eb7312d2f239fac82c875acf` could not be verified by commit hash; an incomplete 47-hex-character source tree digest (`f08cecc61417ee526299d7646895d4cd3e2e058a144d7b8`) and baseline APK prefixes (`app-debug.apk` `a48a02c2...`, `pantry-cards-v10/11/12` `252e54d0...`/`d1eeacfe...`/`8cf177ed...`) were transcribed before compaction (see **Section 12** for full reconciliation).
1. **UI Retry & Cancel Attempt/Generation Binding (`CatalogShell.kt`, `CatalogBrowseAndDetail.kt`, `EnrollmentAndTransfersScreens.kt`, `CatalogViewModel.kt`, `FakeCatalogPolicyEngine.kt`, `CatalogPorts.kt`, `ReleaseCatalogEnvironment.kt`)**:
   - Passed rendered `(key, attemptId, scenarioGeneration)` across UI -> `CatalogShell` -> `CatalogViewModel` -> `FakeCatalogPolicyEngine`, wrapped `TransferProgressInline` in `androidx.compose.runtime.key(job.key, job.attemptId, job.scenarioGeneration)`, and validated exact attempt, generation, and eligible stage (`FAILED`/`CANCELLED` for Retry; `!isTerminal` for Cancel) inside `synchronized(lock)` BEFORE stopping any runner or clearing any prompt.
   - Fixed `CatalogViewModel.invalidateOutstandingWorkForReset()` so it only cancels runners whose `scenarioGeneration != observedGeneration`, preserving post-reset replacement runners started before delayed `environment.state` collection drains.
2. **Rehearsal Count Reconciliation, Second-v11 Mismatch Injection & Separated Data Verification (`scripts/rehearse_pantry_upgrade.sh`, `scripts/test_rehearse_preflight.sh`)**:
   - Reconciled the previously misreported 20 passes with the 21 baseline scenarios in `scripts/test_rehearse_preflight.sh` and fixed `fake_adb` (`FAKE_V11_DUMPSYS_COUNT_FILE`) so post-v11 check #1 passes and only the second v11 check #2 immediately before `v12` injects `versionCode=10`, aborting (`exit 37`) before `install -r v12`.
   - Separated `[8/8]` post-install v12 data verification (`v12_new_edit_survived_restart`, `v12_aisle_note_and_sort_persisted`, `v12_deleted_cards_stayed_absent`, reporting `PASSED`, `FAILED`, or `PENDING` when skipped) from `Installation status: PASSED`.
3. **Pantry `360 x 360 dp` (IME Viewport) + `200%` Font Scale + TalkBack Fix (`PantryMainActivity.kt`, `PantryEditorRestorationTest.kt`)**:
   - Enforced `sizeIn(minWidth = 48.dp, minHeight = 48.dp)` on `pantry_sort_button` and card `Edit`/`Delete` icon buttons (catching `40.0.dp` actual icon button height before fix), switched dialog buttons to `FlowRow`, and added `paneTitle` and sort `stateDescription` semantics.

---

## 12. Round 4b Rehearsal & Workspace Provenance Reconciliation

1. **Fake-ADB Strict Targeting & Command Allowlist (`scripts/test_rehearse_preflight.sh`)**:
   - Separately allowlists ONLY `devices` and `devices -l` without `-s`.
   - Rejects omitted `-s` (`exit 64`), missing target (`exit 65`), unauthorized/offline target (`exit 66`), ambiguous `ambig-8888` (`exit 67`), and wrong `FAKE_EXPECTED_SERIAL` (`exit 68`) BEFORE parsing or mutating simulated device state.
   - Detects attempted mutations (`install`, `uninstall`, `pm clear`, `force-stop`, `monkey`, `reboot`, `push`) even when `-s` is omitted, and rejects all unapproved commands (`uninstall`, `shell pm clear`, `reboot`, `install -d`, arbitrary commands -> `exit 69`) before any state write.
2. **Pinned Installed Identity Verification (`scripts/rehearse_pantry_upgrade.sh`)**:
   - Replaced `verify_installed_version` with `verify_installed_identity <pkg> <expected_code> <expected_vname> <expected_cert>`:
     - Inspects `dumpsys package <pkg>` (rejecting empty output, `Unable to find package`, missing/duplicate `Package [...]` headers, or missing/ambiguous `versionCode`/`versionName`).
     - Queries `pm path <pkg>` (rejecting missing, unreadable, or multi-APK/split path output), pulls the installed base APK read-only to a temp file, runs `apksigner verify --print-certs` against the pinned disposable certificate (`aa83b3c86b1b4ad9161ee0cc70002f472f30e41ce142eca7331a7d07b187b8d4`), and confirms `aapt2 dump badging` package/version match.
   - Executed after Sidecar install (`--include-sidecar`) + post-v12, after Pantry `v10`, pre-`v11`, post-`v11`, immediately pre-`v12`, and post-`v12`, aborting (`exit 37`) prior to `install -r v12` on any failure.
   - Verified offline (`scripts/test_rehearse_preflight.sh`, `38/38 PASSED`) using temporary `/tmp` test-key-signed copies of `v11` & Sidecar APKs (`4a4e267b...`) without touching `debug.keystore` or live devices.
3. **Pre-Edit 47-Character Digest & 103/105 vs 94 File Reconciliation**:
   - **Pre-edit digest**: `f08cecc61417ee526299d7646895d4cd3e2e058a144d7b8` (47 hex chars, missing 17 hex chars vs a 64-hex SHA-256) came from pre-compaction transcription truncation; because `.git` is absent and pre-Round-4 files were modified in place, the original full 64-character pre-edit SHA-256 is **unrecoverable**.
   - **Workspace vs pushed tree file count (`104` current non-build / `103` pre-4b vs `94` pushed / `96` clean candidate)**:
     - **7 internal `.aistudio/` session/artifact files** (zero build impact; omitted from Git pushes).
     - **`.gitignore`-excluded workspace locals**: `debug.keystore` (`2,487` bytes, **affects debug APK signing** via `signingConfigs.debugConfig` in both `build.gradle.kts` files) and transient `.env` (was 1 byte empty newline prior to `compile_applet`, falls back to `.env.example`, zero code impact).
     - **6 `public/assets/aistudio/` prompt markdowns** (`104 - 7 - 1 = 96` clean non-ignored files currently; prior to Round 4b's `Sidecar-Round-4b-follow-up_df9a0761.md` and `Sidecar-Round-4-closeout_c95e8cfc.md`, subtracting `.aistudio/` and gitignored locals reconciled `103 → 94`; zero Gradle/build impact since `public/` is outside Android `sourceSets`).
     - **Round 4b modified files**: `scripts/rehearse_pantry_upgrade.sh`, `scripts/test_rehearse_preflight.sh`, `scripts/pantry_expected_manifest.json`, `README.md` (zero Kotlin, DEX, manifest, or resource impact; Kotlin transfer-state reference `e381797b4213e02a87e213395275dd6a5e86200f` untouched).
   - **Round 4b Deterministic Tree Hashing Rules & Candidate SHA-256**:
     - Relative POSIX paths sorted in strict UTF-8 lexicographic byte order (`p.encode('utf-8')`); raw file bytes hashed with zero newline/encoding normalization (`sha256` framed over `F\0<path>\0<len>\0<bytes>\0`), excluding `{.gradle, build, .git, .kotlin, .build-outputs, local.properties}` (plus `{.aistudio, .env, debug.keystore}` for the clean repo manifest).
     - **Reproducible Round 4b Candidate Hashing Command** (run after all edits are complete; hashes raw bytes in UTF-8 path order with zero normalization):
       ```bash
       python3 -c '
       import hashlib, os
       def tree_hash(excl_dirs, excl_files):
           paths = []
           for r, dirs, files in os.walk("."):
               dirs[:] = sorted([d for d in dirs if d not in excl_dirs])
               for f in sorted(files):
                   if f not in excl_files:
                       paths.append(os.path.relpath(os.path.join(r, f), "."))
           paths.sort(key=lambda s: s.encode("utf-8"))
           h = hashlib.sha256()
           for p in paths:
               data = open(p, "rb").read()
               h.update(b"F\0" + p.encode("utf-8") + b"\0" + str(len(data)).encode() + b"\0" + data + b"\0")
           return len(paths), h.hexdigest()
       print("clean_repo:", tree_hash({".gradle","build",".git",".kotlin",".build-outputs",".aistudio"}, {"local.properties",".env","debug.keystore"}))
       print("full_nonbuild:", tree_hash({".gradle","build",".git",".kotlin",".build-outputs"}, {"local.properties"}))
       '
       ```
