# Sidecar and Pantry Cards · Round 4 Android handoff

Start from `am4kat/Sidecar` commit `d8c02cfe572bde70a2ffc0235f6f0231f610a4ae`. Record any differences before editing. Keep Sidecar offline and simulated. Use fictional data and disposable debug signing. Keep Pantry Cards fixture-only. Defer production services, real enrollment, release credentials and publication.

Round 3 added device and stage checks, transfer attempt IDs, variant-specific editor tests and a rehearsal without automatic uninstall. Preserve those improvements. The following findings come from source review. Capture a failing baseline and passing result for each fix where reproducible.

## 1. Prevent stale actions from changing a new transfer

In `FakeCatalogPolicyEngine.kt` around lines 829–845, reset returns the attempt counter to zero. In `CatalogViewModel.kt` around lines 190–203 and 242–246, delayed work and prompt dismissal can outlive the selected job.

- Keep attempt identity unique across resets, using a monotonic ID or scenario generation. Bind every delayed advance, confirmation, dismissal and cancellation to the exact device, package and attempt. Invalidate outstanding work on reset. Check identity before changing the visible prompt or job.
- Stage A, retain its confirmation, reset, then stage B for the same device and package. Deliver A's callback. Assert that B stays pending and visible, its progress and installed version are unchanged, and B can still complete exactly once.
- Reset during a delayed advance. Run the old callback after replacement and verify no change to B. Repeat with cancellation and retry without resetting. Use controllable time and retain the existing competing-confirmation and access-denial tests.

## 2. Make the rehearsal safe before any device run

Update `scripts/rehearse_pantry_upgrade.sh` and its fake-ADB tests first. Require explicit `--serial` and positive disposable-target confirmation. Ignore inherited target selection. Stop on ambiguous, unauthorized or offline targets, failed package queries, unreadable responses or existing installations in scope. Check query success separately from absence of a match. Never uninstall or clear existing data.

Default to Pantry only. If Sidecar is explicitly requested, include it in every preflight check. Before the first install, verify every selected APK against a separately retained expected manifest for package, version, SHA-256, valid signature and expected certificate. Reject malformed or incomplete entries. Keep dry runs read-only.

Retain the seven existing cases. Add inherited-only serial, ambiguous target, failed package query, occupied Sidecar, wrong Sidecar bytes, unexpected signer and malformed manifest. Assert zero device mutations for every refusal. Include a successful dry run for each supported selection. Recheck installed versions at each upgrade and stop on a mismatch.

## 3. Protect Pantry edits and prove the upgrade

Inspect `PantryMainActivity.kt` around lines 182–183 and 481–484. Preserve the open editor, card identity and unsaved fields across rotation and background process recreation. Keep drafts separate from committed data. Test new and existing cards, Save, Cancel and restart. A cancelled draft must stay discarded.

- On an authorized disposable emulator or device, exercise v10, v11 and v12 at API 36, 360 × 640 dp, 200% font scale with the software keyboard visible. Reach title, quantity, category, applicable aisle note, Save and Cancel. Verify exact reopened values, unchanged data on Cancel, no clipping and no timeout. Record rotation and actual process death separately.
- After preflight passes, install v10, create two distinct cards, edit one, delete the other and change sorting. Upgrade in place to v11, verify prior state and add an aisle note. Upgrade to v12, verify expected alphabetical recovery, retained edits and note, and absence of the deleted card. Make a new v12 edit, restart and verify it persists. Require explicit recorded results before reporting completion.
- Repeat with an empty store. Exercise corruption recovery on a separate disposable fixture. Preserve evidence of the original state and recovery outcome. Label controller simulations separately from Android package upgrades.

## 4. Return evidence for independent review

Run the existing Sidecar and three Pantry debug suites, new regressions, lint, debug assemblies, rehearsal harness, merged-manifest inspection and release isolation test. Inspect the release DEX inventory for debug engine, seed, drawer, banner and Pantry symbols. Report test execution and packaged-code inspection separately. Use an unsigned or test-only verification path where feasible. Document clean dependency setup separately from a warmed offline build.

Return the exact revision, diff, toolchain and reproducible commands, test counts and logs, fake-device assertions, keyboard captures, upgrade receipts and sanitized DEX inventory. Include package, version, bytes, full APK and signer SHA-256 per artifact. Explain conflicting historical Sidecar hashes if original evidence exists. Mark unrecoverable history explicitly.

Label each result passed, failed, blocked or untested with environment and next action. If Android hardware or an emulator is unavailable, return a runnable manual checklist and leave those rows open. Exclude credentials, private paths, device identifiers and keys.
