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

## 2. Built Artifacts & Checksums

| Artifact | Module / Variant | `applicationId` | `versionCode` / `versionName` | Size (bytes) | APK SHA-256 |
| --- | --- | --- | --- | --- | --- |
| `app/build/outputs/apk/debug/app-debug.apk` | `:app` (`debug`, Demo Drawer included) | `com.aistudio.hearthcatalog.k7m2px` | `1` / `1.0.0` | `57,116,818` | `64c42a3767cd151e369db5fbf56b32966c461ffed86d5f53786ebd5154f34adc` |
| `pantry-cards/build/outputs/apk/v10/debug/pantry-cards-v10-debug.apk` | `:pantry-cards` (`v10Debug` Baseline) | `com.aistudio.pantrycards.m4v9qw` | `10` / `1.0.10` | `56,174,274` | `43b07f05fcbf3fd84b08c29d01b1f144dc5e22a68486821617b74e110d060925` |
| `pantry-cards/build/outputs/apk/v11/debug/pantry-cards-v11-debug.apk` | `:pantry-cards` (`v11Debug` Regression) | `com.aistudio.pantrycards.m4v9qw` | `11` / `1.1.11` | `56,174,274` | `e8842c17f0ae289444c6f6daa995a746bc175095a603ce58cd08e08cfa0dd255` |
| `pantry-cards/build/outputs/apk/v12/debug/pantry-cards-v12-debug.apk` | `:pantry-cards` (`v12Debug` Rescue) | `com.aistudio.pantrycards.m4v9qw` | `12` / `1.2.12-rescue` | `56,174,286` | `ec787918837eed76ad408e66b66616f3e44fb5c0fff17632f55728f739e27f67` |

- **Shared disposable signing certificate (`debug.keystore`)** verified via `apksigner verify --print-certs` across `app-debug.apk`, `pantry-cards-v10-debug.apk`, `pantry-cards-v11-debug.apk`, and `pantry-cards-v12-debug.apk`:
  - `Signer #1 certificate SHA-256 digest: aa83b3c86b1b4ad9161ee0cc70002f472f30e41ce142eca7331a7d07b187b8d4`
- **Release APK packaging note (`:app:assembleRelease`)**:
  - `:app:compileReleaseKotlin`, `:app:dexBuilderRelease`, `:app:mergeDexRelease`, and `:app:lintVitalRelease` all ran and succeeded.
  - `:app:packageRelease` requires an upload keystore at `KEYSTORE_PATH` (default `${rootDir}/my-upload-key.jks`) with `STORE_PASSWORD` and `KEY_PASSWORD` supplied by the CI/publishing environment; therefore the signed `app-release.apk` is not packaged inside this workspace.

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

## 5. Automated Test & Lint Matrix

| Check / Task | Scope | Outcome | Details |
| --- | --- | --- | --- |
| `./gradlew :app:testDebugUnitTest` | `:app` policy engine + Robolectric Compose UI | **PASS (11/11)** | `ExampleUnitTest` (1), `ExampleRobolectricTest` (1), `CatalogPolicyEngineTest` (7 — boundary `59,999`/`60,000`/`60,001 ms`, dual Pantry Cards, `(deviceId, packageId)` job isolation, mid-transfer & pre-install rechecks, stale cache & persona switch, all fault injections, offline checks), `CatalogUiRobolectricTest` (2 — compact phone drawer/reset/3-gate UI + expanded tablet `200%` fontScale split-pane/help/rail navigation) |
| `./gradlew :pantry-cards:testV10DebugUnitTest` | `:pantry-cards` v10 store & rescue tests | **PASS (4/4)** | `AtomicPantryStore` + `v10 -> v11 -> v12` schema/aisleNote/deletion/corrupt-file tests |
| `./gradlew :pantry-cards:testV11DebugUnitTest` | `:pantry-cards` v11 store & rescue tests | **PASS (4/4)** | Same suite executed under `v11` build variant |
| `./gradlew :pantry-cards:testV12DebugUnitTest` | `:pantry-cards` v12 store & rescue tests | **PASS (4/4)** | Same suite executed under `v12` build variant |
| `./gradlew :app:lintDebug :pantry-cards:lintV12Debug` | Android Lint (both modules) | **PASS** | Zero lint errors (`lint-results-debug.html`, `lint-results-v12Debug.html`) |
| `./gradlew :app:mergeDexRelease` | Release compilation + DEX packaging | **PASS** | `FakeCatalogPolicyEngine` / `DebugRehearsalDrawer` / `SyntheticSeedFixtures` verified absent from release DEX |
| Live emulator `adb install -r` rehearsal | `:pantry-cards` on-device upgrade | **UNVERIFIED (Manual)** | No ADB or Android emulator exists in the cloud build container; run `scripts/rehearse_pantry_upgrade.sh` on a local emulator/device |

---

## 6. Reproducible Device Testing Procedure (Manual Outside Container)

> **Important:** Because the cloud build environment has no ADB or live Android emulator, on-device `adb install -r` execution is **unverified here** and must be executed locally with a connected device/emulator using the helper script:

```bash
chmod +x scripts/rehearse_pantry_upgrade.sh
./scripts/rehearse_pantry_upgrade.sh
```

Or run the `adb` steps manually after building:
1. Build all 4 APKs:
   `./gradlew :app:assembleDebug :pantry-cards:assembleV10Debug :pantry-cards:assembleV11Debug :pantry-cards:assembleV12Debug`
2. Install `pantry-cards-v10-debug.apk` (`versionCode = 10`). Open **Pantry Cards**, edit a card, delete one card, toggle compact/sort preferences, and confirm values persist across cold restart (`am force-stop`).
3. Upgrade without uninstalling via `adb install -r pantry-cards/build/outputs/apk/v11/debug/pantry-cards-v11-debug.apk` (`versionCode = 11`). Verify v10 edits, deletions, and preferences survived, inspect the simulated v11 layout/sort regression, and edit/save a card with an `aisleNote`.
4. Forward-rollback rescue without uninstalling via `adb install -r pantry-cards/build/outputs/apk/v12/debug/pantry-cards-v12-debug.apk` (`versionCode = 12`). Confirm v10 calm two-column cards and alphabetical sorting are restored, deleted items remain deleted, and editing/saving the v11 card preserves its `aisleNote` in `pantry_cards_store.json`.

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

### Post-Edit Build / Verification Status Notice
- Regression tests added on disk: `CatalogPolicyEngineTest.kt` (+2 `CatalogViewModel` tests), `CatalogRefinementRegressionTest.kt` (`BackHandler`, IME search, `ActivityScenario.recreate()`, offline notice), and `PantryStoreAndRescueTest.kt` (`w360dp-h640dp`, `fontScale = 2.0f` dialog test).
- **Important Container Outage Notice**: After saving the surgical fixes above on disk, both `run_command` and `compile_applet` failed with cloud container `504 Gateway Time-out` / `URL_UNREACHABLE`. Consequently, **post-edit APK rebuild, second-pass APK SHA-256 hashes, and post-edit full test/lint rerun are unverified in this session** and must be executed in a local Android SDK checkout before distributing updated APKs:

```bash
./gradlew --offline :app:testDebugUnitTest :pantry-cards:testV10DebugUnitTest :pantry-cards:testV11DebugUnitTest :pantry-cards:testV12DebugUnitTest --console=plain
./gradlew :app:assembleDebug :app:mergeDexRelease :pantry-cards:assembleV10Debug :pantry-cards:assembleV11Debug :pantry-cards:assembleV12Debug :app:lintDebug :pantry-cards:lintV12Debug --console=plain
```

