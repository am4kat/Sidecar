# Sidecar and Pantry Cards — Round 3 Android handoff

**Goal:** Make the offline prototype reliable enough for an independent Android rehearsal. Fix the confirmation rules, protect the rehearsal target and provide reproducible evidence for the exact candidate. Keep enrollment, downloads and installation simulated in Sidecar. Use fictional data and disposable debug signing only. Production infrastructure, real accounts, release signing and publication are outside this round.

## Starting point

Use the Sidecar repository. Record the exact starting revision and preserve any intervening changes.

- Round 1 baseline — `df1c164e12d5f9f035bac57854926b98b1780e8e`
- Round 2 review target — `1bc9dd0c53b75ab8ba239e925fd32cc49fcd43e4`

The Round 2 handoff reports a 60-second Pantry editor idle timeout before the fix. A build-environment outage interrupted verification after the edits. Source review confirms a scrolling editor, tighter prompt filtering and disabled app backup. Compilation, lint, regression results and APK hashes for those edits remain open. First capture a clean Round 2 run if available, then repeat the same checks on Round 3. Label any unavailable baseline explicitly.

## Required fixes in priority order

### 1. Enforce confirmation in the debug policy engine

In `app/src/debug/java/com/example/debug/FakeCatalogPolicyEngine.kt`, review `authorizeInternalLocked` and `confirmSystemInstall` around lines 244 and 646. The UI filters prompts, but the engine can accept an existing job without verifying its stage. Its recipient check also permits a different device belonging to the same person.

- Within one synchronized decision, require the exact pending transfer, active recipient device, package and current authorization. Only `AWAITING_INSTALL_CONFIRM` may advance. Bind the prompt to a specific transfer attempt so an old callback cannot confirm a replacement job.
- Reject missing, unfinished, failed, cancelled, completed or superseded attempts. Recheck access after withdrawal or device revocation. A stale callback must leave other jobs and installed data intact.
- Add direct engine tests independent of UI visibility. Switch from Rowan’s phone to Rowan’s tablet, then to Jules and Publisher. Exercise cancellation, replay, a replacement transfer, and two competing confirmations. Exactly one valid confirmation may complete. Every invalid case must produce zero installations.

### 2. Make the Pantry rehearsal safe before running it

The reviewed `scripts/rehearse_pantry_upgrade.sh` uninstalls an existing package and can skip certificate checks. Replace automatic uninstall with a read-only preflight. Require an explicitly selected, authorized disposable emulator or test device and positive operator confirmation. Abort if the target is ambiguous, contains an unexpected installation, or lacks a required verification tool. Use a fresh disposable profile when a clean start is needed.

Before any installation, verify all three APKs against a separately retained expected manifest. Enforce package `com.aistudio.pantrycards.m4v9qw`, codes 10 → 11 → 12, exact SHA-256 values, valid signatures and the same expected disposable certificate. Stop before changes on any mismatch. Demonstrate rejection with a wrong digest, wrong version, missing verifier and unapproved target using a dry run or fake device adapter. Keep Pantry fixture artifacts out of release distribution.

### 3. Reconcile artifact provenance

The original README lists the Sidecar debug APK at 57,116,818 bytes with SHA-256 prefix `64c42a37`. The Round 2 pre-edit snapshot lists 56,693,383 bytes with prefix `67000e4c`. Match each to its actual source revision, build inputs and output where evidence exists. Mark any unexplained difference unresolved. Publish a fresh candidate table in the handoff with full digests. Keep historical entries dated and separate. Preserve Sidecar’s package `com.aistudio.hearthcatalog.k7m2px`.

## Outstanding verification

| Area | Required evidence and pass condition |
| --- | --- |
| Build and lint | Run the app debug unit tests, all three Pantry debug unit suites, app debug lint, Pantry v12 debug lint and all four debug assemblies. Check release Kotlin compilation, merged manifests and release DEX where available. Record actual commands, exit codes, passed, failed and skipped counts. Distinguish a prewarmed offline build from a clean dependency bootstrap. |
| Pantry editor | Extend `PantryStoreAndRescueTest.kt` around line 184. The current test hardcodes v11 and checks only the displayed title after saving. Exercise each actual variant at SDK 36, 360 × 640 dp and 200% font scale. With the keyboard open, reach title, quantity, category, applicable aisle note, Save and Cancel. Confirm every saved value after reopening, cancellation preserves prior values, and no idle timeout occurs. Repeat with a real software keyboard on an authorized disposable Android target. |
| Upgrade and rescue | Install v10, create two distinct cards and delete one. Update in place to v11, edit the survivor and add an aisle note. Update in place to v12, edit and restart. Require restored sorting, preserved edits and aisle note, no resurrected deletion and no reseeding after deliberately emptying the fixture. Exercise corrupt-store recovery separately. |
| Sidecar policy and UI | Retest invitation redemption at 59,999, 60,000 and 60,001 ms. Only the first may succeed. Check copied and reused invitations, offline launch, withdrawal during transfer, device switching, Back, rotation, process recreation and compact-to-expanded resizing. Verify withdrawn details and stale prompts disappear. Distinguish same-name apps by collection, publisher and package. |
| Packaging | Inspect final merged manifests for backup behavior, permissions and exported components. Confirm the release DEX excludes fake policy, seeded catalog, debug controls and Pantry classes. Report unsigned compilation and packaged inspection separately. Leave unavailable signing checks open. |

## Optional improvements after required fixes

Show a short recovery action beside each blocked or cancelled transfer. Add an accessible summary of the selected device and publisher before confirmation. Check TalkBack focus order, large text and solid-surface readability with glass disabled. Offer a read-only rehearsal summary showing version progression and verification outcomes without personal identifiers.

## Return package

Return editable changes, the final commit and changed-file list, a short reproduction guide, toolchain versions, sanitized test reports and the artifact table. Include package, variant, version code and name, byte count, full APK SHA-256 and public certificate SHA-256 per artifact. Include before-and-after evidence for the 200% editor and a stepwise upgrade record. Remove credentials, private paths, device identifiers and signing material.

Mark each check **passed**, **failed**, **blocked** or **untested** with its evidence and next action. Identify simulation, JVM, emulator and physical-device results separately. A blocked check stays open for independent review.
