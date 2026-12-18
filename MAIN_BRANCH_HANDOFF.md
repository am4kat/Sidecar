# Main-Branch Sidecar Integration Handoff

This archive contains two self-contained, verified deliverables built for **Project Sidecar**:

1. **Offline Release Evidence CLI (Python 3.11 / 3.12 stdlib)** — independent CI/reviewer validator (`validate.py`, `sidecar_validator/`, JSON Schemas, golden & alternate fixtures, `tests/`).
2. **Android Pure-Kotlin Validator, Adaptive Reviewer UI & QA Harness** — zero-network Kotlin implementation of the exact Version 1 contract (`com.example.sidecar.*`), least-privilege manifest/dependency setup, and Robolectric + JUnit regression tests.

Detailed Pass 2 build logs, before/after merged manifests, debug APK SHA-256 hashes, and verification records live in `docs/handoff_v2/HANDOFF_REPORT.md` and `docs/handoff_v2/SHA256_MANIFEST.txt`. Pass 1 CLI replay evidence is in `README.md` and `RUN_RECORD.txt`.

---

## 1. Quick Inventory: What to Copy vs. Adapt vs. Exclude

### A. Copy Verbatim (Reusable Core & CLI)

| Archive Path | Role | Notes for `main` Integration |
| --- | --- | --- |
| `validate.py`, `sidecar_validator/*.py` | Python Offline CLI | Zero third-party dependencies. Place in e.g. `tools/sidecar-offline-cli/` and run in CI or fresh shells with `python3 -B validate.py ...`. |
| `plan.schema.json`, `receipts.schema.json` | Draft 2020-12 JSON Schemas | Structural contract for reviewers and external schema tooling. |
| `examples/`, `tests/` | Golden + alternate fixtures & 29 `unittest` tests | Keep as CI regression suite (`python3 -B -m unittest discover -s tests -v`). |
| `app/src/main/java/com/example/sidecar/core/SidecarModels.kt` | Pure-Kotlin contract models & `ArtifactReader` | Zero Android SDK, network, or persistence deps. Change `package` to match `main`. |
| `app/src/main/java/com/example/sidecar/core/StrictJsonParser.kt` | Strict RFC 8259 parser (<= 1 MiB, UTF-8, no BOM, unique keys, no `NaN`/`Infinity`, exact int vs decimal) | Pure Kotlin; safe from `minSdk = 24` up. |
| `app/src/main/java/com/example/sidecar/core/SidecarValidator.kt` | Version 1 validator matching `validate.py` precedence & outputs | Uses pure integer calendar math (no `java.time` desugaring required on API 24–25). |

### B. Adapt & Wire Into the Main Sidecar App

| Archive Path | Role | Integration Notes |
| --- | --- | --- |
| `app/src/main/java/com/example/sidecar/fixtures/OfflineAssetFixtureSource.kt` (`FixtureDataSource`) | Input adapter interface | Keep the `FixtureDataSource` / `ArtifactReader` boundary, and add a production implementation backed by Android SAF (`OpenDocument` / `ContentResolver.openInputStream`) or verified local files (`O_NOFOLLOW` / canonical-path check). |
| `app/src/main/java/com/example/sidecar/ui/ReviewerViewModel.kt` | `SavedStateHandle` state holder | Move `SidecarValidator.validate(...)` onto a background dispatcher (`Dispatchers.Default` / `IO`) when hashing real multi-megabyte APKs in production. |
| `app/src/main/java/com/example/sidecar/ui/SidecarReviewerScreen.kt`, `ReviewerComponents.kt` | Adaptive Compose UI (`BoxWithConstraints`, `BackHandler`, `imePadding`, `48.dp` targets, TalkBack semantics) | Wire into a diagnostics / release-QA route or internal debug flavor. |
| `app/src/main/res/values/strings.xml`, `app/src/main/java/com/example/ui/theme/*` | Copy strings & M3 slate/emerald/crimson status colors | Merge string IDs and status color tokens into `main` theme rather than overwriting `main` branding. |
| `app/src/test/java/com/example/SidecarValidatorContractTest.kt` | Pure JVM contract tests | Copy into `main` unit tests; adjust package name. |
| `app/src/test/java/com/example/SidecarManifestAndBuildAuditTest.kt` | Robolectric `@Config(sdk = [36])` manifest & permission audit | Update expected `packageName` from `"com.example"` to `main`'s `applicationId`, and tune allowed permissions for `main`. |
| `app/src/test/java/com/example/SidecarUiRegressionTest.kt` | Robolectric Compose UI regression suite (Back, rotation, `recreate()`, `2.0x` text, TalkBack, tablet `w840dp`) | Point at the activity/route hosting `SidecarReviewerScreen` in `main`. |

### C. Do Not Merge Into `main` Production Code

- `app/src/main/java/com/example/sidecar/fixtures/OfflineFixtureScenario.kt` and `app/src/main/assets/examples/` — synthetic `orchard-01` and `meadow-02` fixtures; keep only in `test` / `debug` source sets if desired, never in production release assets.
- `app/build.gradle.kts`, `settings.gradle.kts`, `metadata.json`, `app/src/main/AndroidManifest.xml`, `app/src/main/java/com/example/MainActivity.kt`, `debug.keystore.base64`, `.env.example` — template wrapper files for this standalone handoff (`com.example`). Apply the manifest/dependency hardening patterns (listed below) selectively to `main` instead of overwriting `main`'s project files.
- `docs/handoff_v2/app-debug-initial.apk` and `docs/handoff_v2/app-debug-refined.apk` — debug-signed reference builds captured for SHA-256 verification; omit binary APKs from `main` git history.

---

## 2. Step-by-Step Merge Checklist for Main Sidecar

1. **Import Pure-Kotlin Core**:
   Copy `SidecarModels.kt`, `StrictJsonParser.kt`, and `SidecarValidator.kt` into `main` (e.g., `:core:sidecar-validator` or `app/src/main/java/<main_pkg>/sidecar/core/`). Only `java.security.MessageDigest` and `java.io.InputStream` are used from the JDK—no extra Gradle dependencies are required.
2. **Implement Production `ArtifactReader` & Off-Main-Thread Execution**:
   - Stream `baseline.bin` / `update.bin` / `rescue.bin` (or real APKs) through `ArtifactReader` without directory scanning or following symlinks.
   - Note: This sandbox runs `SidecarValidator.validate(...)` synchronously on small test assets; for real Android APKs (tens of MB), dispatch `validate(...)` on `Dispatchers.IO` / `Default` and show a non-blocking progress indicator before emitting the `PASS`/`HOLD` verdict.
3. **Apply Manifest & Dependency Hygiene to `main`**:
   - Keep `android:allowBackup="false"` unless `main` explicitly requires encrypted user-data backup.
   - Audit `merged_manifest` in `main` (compare with `docs/handoff_v2/merged_manifest_refined.xml`): avoid unused Firebase/Play/OkHttp/Room transitive dependencies if the target build/flavor is offline-only, as those inject `INTERNET`, `ACCESS_NETWORK_STATE`, `READ_GSERVICES`, and background providers/services.
   - Keep `android:windowSoftInputMode="adjustResize"` on any activity hosting the custom UTC/receipt editor (`imePadding()`).
4. **Integrate QA Suites into `main` CI**:
   - Add `python3 -B -m unittest discover -s tests -v` to CI if the Python CLI is shipped alongside the Android repo.
   - Include `SidecarValidatorContractTest`, `SidecarManifestAndBuildAuditTest`, and `SidecarUiRegressionTest` in `./gradlew :app:testDebugUnitTest` (requires `testImplementation(libs.robolectric)` and `androidx.compose.ui:ui-test-junit4`, pinned to `@Config(sdk = [36])` with Robolectric 4.16.1).

---

## 3. Verified State of This Download ZIP

- **Python CLI Suite**: `29/29` passing (`python3 -B -m unittest discover -s tests -v`, `Python 3.11.2`, 27 real + 2 `[MOCKED]` I/O tests; Python 3.12 unrun in container).
- **Android Build & QA Suite**: `15/15` passing (`./gradlew :app:assembleDebug :app:testDebugUnitTest --offline`, JDK `21.0.13.1`, Gradle `9.3.1`, AGP `9.1.1`, `compileSdk = 36`, `targetSdk = 36`, `minSdk = 24`).
- **On-Device / Emulator Status**: Physical device, streaming emulator, TalkBack audio traversal, and startup/frame timings were **not run** in this container and should be run once merged into `main`.
- **Integrity Verification**: After unzipping, verify file hashes against `RUN_RECORD.txt` (28 Python CLI deliverables) and `docs/handoff_v2/SHA256_MANIFEST.txt` (Android sources, merged manifests, and debug reference APKs).
