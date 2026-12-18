# Project Sidecar · Second Pass Android Refinement & Handback

Refine the Android project on top of the intact first-pass Python CLI by establishing a clean baseline build and merged-manifest audit, eliminating unjustified template permissions and unused network/Firebase dependencies, implementing an offline Jetpack Compose evidence-reviewer companion with full accessibility and lifecycle resilience, and delivering a verified Robolectric QA harness and handback report.

## User Review & Critical Decisions

> [!IMPORTANT]
> All Phase 1 scoping choices are confirmed below and will govern execution once approved.

- **Preserve First-Pass Python CLI & Package Identity (Confirmed)**: Keep the existing Python 3.12-compatible CLI, schemas, golden/alternate fixtures, and 29-test `unittest` suite completely untouched, while preserving the Android `applicationId` and `namespace` (`com.example`) and capturing the unchanged initial debug APK SHA-256 and merged manifest before applying Android refinements.
- **Clean Merged Manifest via Dependency Hygiene (Confirmed)**: Comment out unused networking, Firebase, Room, and serialization dependencies in the Gradle build script so the merged manifest contains zero unjustified permissions (`INTERNET`, `ACCESS_NETWORK_STATE`) and zero extra components, rather than masking them with manifest removal markers.
- **Dedicated Handback Documentation Folder (Confirmed)**: Store all second-pass audit artifacts—build environment report, before/after merged manifest snapshots, initial and refined debug APK SHA-256 hashes, regression matrix, known defects, and integration guide—inside `docs/handoff_v2/`.

---

## 1. Overview & Core Concept

- **What It Does**:
  - **Baseline Capture & Audit**: Builds the unchanged first-pass Android project from a clean state, records exact toolchain versions (JDK, Gradle, AGP, Kotlin, SDK), warnings, offline (`--offline`) prewarmed build behavior, initial debug APK SHA-256, and initial merged manifest, and reproduces the baseline defects (unused network/Firebase manifest bloat and a non-functional placeholder UI lacking offline validation or state persistence).
  - **Minimal Offline Android Refinement**: Replaces the placeholder screen with an offline-only Jetpack Compose **Sidecar Evidence Reviewer** powered by a pure-Kotlin Version 1 validator that evaluates bundled golden and alternate fixtures (or reviewer-edited UTC timestamps and receipt JSON) without network, user data persistence, telemetry, or signing secrets.
  - **Black-Box & Regression QA**: Adds a Robolectric + JUnit test suite verifying the Version 1 validation contract, manifest hygiene, system Back, rotation, process recreation, keyboard insets, large text (`2.0x`), TalkBack semantics, wide-screen resizing, offline launch, and interrupted edits.
- **Target Audience / Persona**: Release reviewers and Android engineers evaluating build reproducibility, manifest least-privilege posture, offline verification ergonomics, and lifecycle/accessibility compliance.
- **Key Value**: Produces an auditable before/after delta with identical fixtures and package IDs, zero unjustified permissions, repeatable Robolectric regression tests, and clear separation between reusable core logic, platform glue, and fictional fixtures.

---

## 2. User Experience & Visual Design

- **Key User Flows**:
  - **Primary Frequent Journey (2 taps)**: Launch offline into the Evidence Reviewer with the golden fixture preselected (`PASS` summary card for metadata mode), tap to include local bundled artifact verification (`files: matched`), or switch to an alternate/failure scenario (`Stale +1s`, `Modified update.bin`, `Lost rescue edit`) and inspect per-stage evidence.
  - **Stage Inspection & Custom Input**: Tap any stage card (`baseline`, `update`, `rescue`) to view pinned revision, version code, byte size, SHA-256, and state chain details; or open the custom evaluation sheet to adjust `--as-of` UTC timestamp or simulate a truncated/interrupted receipt payload, with system `Back` cleanly dismissing the active detail view or sheet.
- **Visual Identity & Theme**:
  - *Aesthetic Direction*: Crisp, utilitarian audit-console aesthetic—high-contrast light and dark Material 3 surfaces with structured monospace digest badges and clear status pills.
  - *Color Palette & Mood*: Deep slate-navy primary (`#1B365D`), muted steel-blue secondary (`#4A6572`), warm neutral surfaces (`#F6F7F9` light / `#111418` dark), emerald accent (`#146C43`) for `PASS`, and high-contrast amber-crimson (`#B3261E`) for `HOLD` codes.
  - *Typography & Hierarchy*: Distinct Material 3 display/title/label hierarchy using scalable `sp` units, tabular/monospace alignment for SHA-256 prefixes and timestamps, and zero clipping at `2.0x` font scale.
  - *Component Styling & Layout*: Adaptive `BoxWithConstraints` layout switching between a single-column scrollable list (with `BackHandler` detail/sheet navigation) on compact screens and a two-pane list-detail layout on medium/expanded screens, paired with a custom adaptive launcher icon.
- **Interactive Feedback & Accessibility**:
  - `48.dp` minimum touch targets on all buttons, chips, and stage rows; meaningful `contentDescription` and merged semantics for TalkBack; `imePadding()` and `navigationBarsPadding()` around input sheets; and `SavedStateHandle`-backed preservation across rotation and process death.

---

## 3. Key Product Decisions & Trade-Offs

- **Pure Kotlin Validator Module vs. Invoking Python via Subprocess**:
  - *Chosen Approach*: Implement the Version 1 validator as a pure-Kotlin module mirroring the exact Python contract, keeping the Python CLI completely unchanged.
  - *Why*: Android apps cannot ship or invoke Python 3.12 offline without bundling a native runtime, whereas pure Kotlin compiles cleanly, runs in-process without permissions, and is directly reusable in production Android tooling.
  - *Alternatives Considered*: WebView or native C/Python embedding would bloat APK size, complicate Play policy compliance, and violate offline simplicity.
- **Baseline Capture First, Refinement Second**:
  - *Chosen Approach*: Run the initial Gradle build, merged-manifest capture, and baseline reproduction tests *before* editing `app/build.gradle.kts`, `AndroidManifest.xml`, or Kotlin source, preserving exact before/after SHA-256 hashes and manifests.
  - *Why*: Directly proves the before-and-after improvement on manifest permissions, APK footprint, and defect resolution against identical fixtures.
  - *Alternatives Considered*: Auditing only after cleanup would lose empirical proof of the initial template's merged-manifest bloat and placeholder defects.
- **Honest Execution Boundaries (Robolectric vs. Emulator/Device)**:
  - *Chosen Approach*: Execute real Gradle debug builds, offline `--offline` builds, merged-manifest inspections, and Robolectric `@Config(sdk = [36])` + Compose UI tests locally, while explicitly marking physical-device, streaming-emulator, TalkBack audio, and cold-frame profiling checks as unrun in this container.
  - *Why*: No Android emulator or ADB exists in the execution container; transparent separation prevents simulated results from being conflated with on-device telemetry.

---

## 4. Technical Architecture & Data Strategy

### System Architecture

```text
┌──────────────────────────────────────────────────────────────────────────┐
│                 First-Pass Python CLI (Untouched at Root)                │
│     validate.py  ·  schemas  ·  golden/alternate fixtures  ·  tests      │
└──────────────────────────────────────────────────────────────────────────┘

┌──────────────────────────────────────────────────────────────────────────┐
│               Second-Pass Android App (Pure Offline Sandbox)             │
│                                                                          │
│  ┌───────────────────────┐     ┌──────────────────────────────────────┐  │
│  │  Bundled Assets       │────►│  OfflineAssetFixtureSource           │  │
│  │  (golden + alternate) │     │  (read-only fixture & byte loader)   │  │
│  └───────────────────────┘     └──────────────────┬───────────────────┘  │
│                                                   ▼                      │
│  ┌───────────────────────┐     ┌──────────────────────────────────────┐  │
│  │  ReviewerViewModel    │◄───►│  SidecarValidator (Pure Kotlin Core) │  │
│  │  (SavedStateHandle)   │     │  strict JSON · UTC clock · SHA-256   │  │
│  └───────────┬───────────┘     └──────────────────────────────────────┘  │
│              │                                                           │
│              ▼                                                           │
│  ┌────────────────────────────────────────────────────────────────────┐  │
│  │  Compose Adaptive Reviewer UI                                      │  │
│  │  Compact (List + BackHandler Detail) / Expanded (Two-Pane)         │  │
│  │  Custom Inputs Sheet (imePadding) · TalkBack Semantics · 48dp min  │  │
│  └────────────────────────────────────────────────────────────────────┘  │
└──────────────────────────────────────────────────────────────────────────┘
                                      │
                                      ▼
┌──────────────────────────────────────────────────────────────────────────┐
│              Robolectric & JUnit QA Harness + Handback Audit             │
│   Manifest Hygiene Test · Contract Tests · UI/Back/Rotation/Inset Tests  │
│   docs/handoff_v2/ (Audit Report, Manifest Diffs, APK SHA-256 Manifest)  │
└──────────────────────────────────────────────────────────────────────────┘
```

### Data Model & State Mapping

- **SavedStateHandle-Preserved Reviewer State**: Tracks selected scenario (`golden-pass`, `golden-artifacts`, `golden-stale`, `golden-tampered-file`, `golden-lost-edit`, `alternate-pass`), evaluation UTC timestamp override, optional custom receipt JSON draft, artifact-check toggle, active stage detail selection, and modal sheet visibility so rotation, dark-mode toggle, and process recreation restore the exact reviewer context.
- **Zero Persistence / Zero Network Posture**: No `INTERNET`, `ACCESS_NETWORK_STATE`, Room DB, DataStore user records, backup rules (`allowBackup="false"`), analytics, or signing secrets; all inputs come from read-only bundled test assets or ephemeral in-memory/saved-state edits.
- **Reusable vs. Replaceable Boundaries**: Every class in the Android app and handback guide will explicitly distinguish **Reusable Core** (pure-Kotlin `SidecarValidator` & contract models), **Platform Glue** (`OfflineAssetFixtureSource`, `ReviewerViewModel`, Compose screens), and **Fictional Fake/Fixture** (bundled `examples` assets and simulated scenarios to replace in production).
