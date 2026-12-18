# Project Sidecar · Second Pass Android Refinement & Handback Report

## 1. Fresh-Checkout Build & Toolchain Audit

- **JDK**: Eclipse Adoptium OpenJDK `21.0.13.1+2-LTS` (`/usr/lib/jvm/temurin-21-jdk-amd64`)
- **Gradle**: `9.3.1` (build time `2026-01-29 14:15:01 UTC`, revision `44f4e8d3122ee6e7cbf5a248d7e20b4ca666bda3`)
- **Android Gradle Plugin (AGP)**: `9.1.1`
- **Kotlin**: Catalog `2.4.21` / Gradle embedded Kotlin `2.2.21`
- **Android SDK Levels**: `compileSdk = 36` (minor 1), `targetSdk = 36`, `minSdk = 24`
- **Package / Application Identity (Preserved)**: `namespace = "com.example"`, `applicationId = "com.example"`
- **Python CLI (Untouched First-Pass Source)**: Verified `29/29` tests passing via `python3 -B -m unittest discover -s tests -v` on `Python 3.11.2`.

### Exact Build Commands & Warnings Observed

1. **Initial First-Pass Baseline Build (Before Pass 2 Edits)**:
   - Command: `./gradlew :app:assembleDebug :app:testDebugUnitTest --warning-mode all` -> `BUILD SUCCESSFUL in 29s` (49 actionable tasks).
   - Offline baseline check: `./gradlew :app:assembleDebug --offline --rerun-tasks --console=plain` -> `BUILD SUCCESSFUL in 33s` (39 executed).
   - Warnings observed on initial baseline:
     - `File google-services.json is missing. The Google Services Plugin cannot function without it.` (`googleServices.missing.passthrough=true`)
     - `Unable to strip the following libraries, packaging them as they are: libandroidx.graphics.path.so, libdatastore_shared_counter.so.`
   - Dependency audit: `./gradlew :app:dependencies --configuration debugRuntimeClasspath --offline` -> `NO_UNRESOLVED_DEPENDENCIES`.

2. **Prewarmed Offline Build Behavior After Dependency Cleanup**:
   - After commenting out unused `firebase-bom`, `firebase-ai`, `firebase-appcheck-*`, `retrofit`, `okhttp`, `moshi`, `room`, and `ksp` processors, an immediate `--offline` build initially reported uncached older transitive versions (`kotlinx-coroutines-android:1.9.0` and `androidx.collection:collection:1.4.0`) that had previously been bumped in the Gradle cache by the removed libraries.
   - Keeping `kotlinx-coroutines-android` / `kotlinx-coroutines-core` (`1.10.2`, zero permissions) and warming the reduced dependency graph once online (`./gradlew :app:assembleDebug :app:testDebugUnitTest --warning-mode all`) resolved `androidx.collection:collection:1.4.0`.
   - Subsequent prewarmed offline build & test run (`./gradlew :app:assembleDebug :app:testDebugUnitTest --offline --warning-mode all`) completed cleanly: **`BUILD SUCCESSFUL in 19s`**, `NO_UNRESOLVED_DEPENDENCIES`.

---

## 2. Merged Manifest Audit (Before vs. After)

Snapshots saved at `docs/handoff_v2/merged_manifest_initial.xml` and `docs/handoff_v2/merged_manifest_refined.xml`.

| Attribute / Component | Initial First-Pass Build | Refined Second-Pass Build | Status |
| --- | --- | --- | --- |
| `INTERNET`, `ACCESS_NETWORK_STATE`, `READ_GSERVICES` | Present (from `firebase-ai`, `appcheck`, `okhttp`, `retrofit`) | **Removed** (0 network/GMS permissions) | Fixed |
| `com.example.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` | Present (AndroidX `signature`-level internal permission) | Present (AndroidX `core` internal) | Retained (safe) |
| `android:allowBackup` & backup/extraction XML rules | `true` (`@xml/backup_rules`, `@xml/data_extraction_rules`) | **`false`** (rules removed; zero user data backup) | Fixed |
| Firebase & GMS components (`ComponentDiscoveryService`, `FirebaseInitProvider`, `GoogleApiActivity`, `PlayCoreDialogWrapperActivity`) | Present (6 Firebase registrars + GMS metadata) | **Removed** | Fixed |
| `androidx.room.MultiInstanceInvalidationService` | Present | **Removed** | Fixed |
| `com.example.MainActivity` (`exported="true"`) | `MAIN`/`LAUNCHER` | `MAIN`/`LAUNCHER` + `adjustResize` | Required launcher |
| `PreviewActivity`, `ComponentActivity` (`exported="true"`) | Present (`debugImplementation` only) | Present in **debug** build only (`ui-tooling` / `ui-test-manifest`) | Debug-only tooling |
| `androidx.profileinstaller.ProfileInstallReceiver` (`exported="true"`) | Present (guarded by `android.permission.DUMP`) | Present (guarded by `android.permission.DUMP`) | System-dump only |

---

## 3. Baseline Defects Reproduced & Minimal Corrections Applied

1. **Most Consequential Failed Case**:
   - *Reproduced on Unchanged First Build*: The initial build merged `INTERNET`, `ACCESS_NETWORK_STATE`, `READ_GSERVICES`, `allowBackup="true"`, and 6 Firebase/GMS/Play Core/Room services (`22,431,258` bytes APK) despite an explicit offline, zero-network, zero-user-data requirement; additionally, the Android app had no offline Version 1 release evidence validator (`MainActivity` rendered `"Hello Android!"`).
   - *Correction*: Commented out unused network/Firebase/Room/Moshi dependencies in `app/build.gradle.kts`, set `allowBackup="false"` in `AndroidManifest.xml`, implemented pure-Kotlin `SidecarValidator` + `StrictJsonParser`, and added `SidecarManifestAndBuildAuditTest` + `SidecarValidatorContractTest`.
2. **Highest-Friction Interaction**:
   - *Reproduced on Unchanged First Build*: A reviewer had zero interactive ability to inspect golden/alternate release evidence, toggle local artifact hashing, simulate interrupted receipts, navigate stage details with system `Back`, or preserve inspection state across rotation/process death.
   - *Correction*: Built an adaptive Jetpack Compose `SidecarReviewerScreen` backed by `SavedStateHandle` in `ReviewerViewModel`, custom adaptive launcher icon, `48.dp+` touch targets, TalkBack semantics, `imePadding()` + `verticalScroll` for soft keyboard & `2.0x` large text, and `BackHandler` navigation.
3. **Additional QA Refinement Note**:
   - During initial Robolectric UI testing, `onNodeWithTag("verdict_status_text")` failed inside the merged `verdict_card` semantic node; updated `SidecarUiRegressionTest` to query `useUnmergedTree = true` alongside the merged `verdict_card` assertion.

---

## 4. Verification Matrix & Execution Environment Separation

| Check / Suite | Environment | Pass / Fail / Skip | Notes |
| --- | --- | --- | --- |
| `python3 -B -m unittest discover -s tests -v` | Real Local Python 3.11.2 CLI | **29 Pass / 0 Fail / 0 Skip** | 27 real-filesystem/subprocess + 2 mocked I/O tests (`[MOCKED]`); Python 3.12 unrun in container |
| `SidecarValidatorContractTest` (4 tests) | Real Local JVM | **4 Pass / 0 Fail / 0 Skip** | Tests identical golden & alternate fixtures (`examples/`) |
| `SidecarManifestAndBuildAuditTest` (2 tests) | Simulated (Robolectric SDK 36) | **2 Pass / 0 Fail / 0 Skip** | Verifies `allowBackup=false`, zero forbidden permissions, and exact asset SHA-256s |
| `SidecarUiRegressionTest` (7 tests) | Simulated (Robolectric SDK 36 + Compose) | **7 Pass / 0 Fail / 0 Skip** | Covers offline launch, 1–2 tap journey, Back, `land` rotation, `recreate()` process death, `imePadding` text input, interrupted JSON recovery, `fontScale=2.0f`, TalkBack semantics, `w840dp-h600dp` tablet resize |
| Template `ExampleUnitTest` + `ExampleRobolectricTest` | JVM + Robolectric SDK 36 | **2 Pass / 0 Fail / 0 Skip** | Existing template smoke checks |
| Physical Device & Streaming Emulator Interactive QA | Physical Device / Emulator | **Unrun (0 executed)** | No Android Emulator or ADB available in container; TalkBack audio traversal, real IME window resize, cold startup, and JankStats frame timings are unmeasured |

### Frequent Reviewer Journey Tap Counts (Observed in `SidecarUiRegressionTest`)

- **0 taps**: Offline launch evaluates bundled Golden metadata (`PASS · files=unchecked`).
- **1 tap**: Toggle `"Verify local .bin files"` -> `PASS · files=matched`.
- **1 tap**: Switch to any scenario chip (`Tampered update.bin`, `Lost Edit`, `Stale +1s`, `Alternate meadow-02`) or open any stage detail card (`baseline`, `update`, `rescue`).
- **Frame / Startup Measurements**: Not reported (no real device/emulator surface available in container).

---

## 5. Before / After Deliverables & Hashes (Identical Fixtures)

- **Initial First-Pass Debug APK** (`docs/handoff_v2/app-debug-initial.apk`): `22,431,258` bytes · SHA-256 `56e3f580d7ac2502fc776c7851d1a48d35f3f4a83da8d79fd49d4c6fb71d4318`
- **Refined Second-Pass Debug APK** (`docs/handoff_v2/app-debug-refined.apk`): `22,380,884` bytes · SHA-256 `54112919491704a61937c125b0658e8d215deff9b3420e6b38f20ed72b682c44`
- **Signing Notice**: Debug builds only (`debugConfig` development keystore). Never signed with production keys or published.
- **Known Defects / Notices**:
  1. `ProfileInstallReceiver` (`android.permission.DUMP`) and debug-only Compose tooling (`PreviewActivity`, `ComponentActivity`) remain in the *debug* merged manifest from AndroidX/Compose BOM; `PreviewActivity` and `ComponentActivity` are absent in release builds (`debugImplementation`).
  2. `google.services` and `secrets` Gradle plugins remain declared in `app/build.gradle.kts` (`missingGoogleServicesStrategy = WARN`) per template plugin-version constraints, emitting a harmless missing `google-services.json` notice when `--rerun-tasks` runs without Firebase dependencies.
  3. On-device emulator/TalkBack/cold-startup benchmarks remain unrun pending physical device or emulator access.

---

## 6. Integration Guide (Reusable vs. Replaceable Boundaries)

| Component | Classification | Guidance for Production Integration |
| --- | --- | --- |
| `SidecarModels.kt`, `StrictJsonParser.kt`, `SidecarValidator.kt` | **Reusable Core (Pure Kotlin)** | Drop directly into any JVM/Android module; zero Android SDK, network, or storage assumptions. Supply real `ArtifactReader` streams. |
| `validate.py`, `sidecar_validator/`, `*.schema.json` | **Reusable CLI & Contract** | Unchanged first-pass Python reference validator and Draft 2020-12 schemas. |
| `ReviewerViewModel.kt`, `SidecarReviewerScreen.kt`, `ReviewerComponents.kt` | **Platform UI & State Glue** | Reusable adaptive Compose UI and `SavedStateHandle` state container; replace `FixtureDataSource` injection to source real files via Android SAF (`OpenDocument` / `OpenDocumentTree`). |
| `OfflineFixtureScenario.kt`, `OfflineAssetFixtureSource.kt`, `app/src/main/assets/examples/` | **Fictional Fixtures / Fake (Replace)** | Synthetic golden (`orchard-01`) and alternate (`meadow-02`) scenarios only; replace `OfflineAssetFixtureSource` with a real read-only `ContentResolver` / `ParcelFileDescriptor` provider before release use. |

---

## 7. Build & Replay Instructions

```bash
# 1. Verify untouched Python CLI (fresh shell, offline)
python3 -B -m unittest discover -s tests -v

# 2. Build Android debug APK & run full JVM + Robolectric QA matrix (offline once warmed)
./gradlew :app:assembleDebug :app:testDebugUnitTest --offline --warning-mode all
```
