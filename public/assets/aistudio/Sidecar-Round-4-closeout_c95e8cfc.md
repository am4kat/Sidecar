# Sidecar · Round 4 closeout

Please own the corrections, regression automation, available Android rehearsals and evidence collection for this pass. Start from `am4kat/Sidecar` revision `a94b0b841cda6253eb7312d2f239fac82c875acf`. Record any divergence before editing. Keep Sidecar enrollment, downloads and installation simulated. Use fictional data throughout.

## Corrections and regression tests

1. **Bind Retry and Cancel to the displayed transfer.** In CatalogShell, pass the rendered device/package key, attempt ID and scenario generation through the ViewModel to the engine. Reject stale actions before cancelling a runner, clearing a prompt or replacing a job. Validate the exact attempt and eligible stage atomically in the engine. Keep current Retry and Cancel working.
2. **Prove replacement safety.** Retain A’s actual UI callbacks, start B for the same device and package, then replay A’s Retry and Cancel while B is progressing and again while its prompt is visible. B must keep its identity, progress, runner and prompt and finish exactly once. Repeat across reset with automatic advancement enabled and no scheduler drain between reset and replacement.
3. **Correct the rehearsal evidence.** Reconcile the reported 20 passes with the 21 scenarios identified in the fake-ADB harness. Inject a version mismatch specifically on the second v11 inspection immediately before v12, independently of the post-v11 check. Prove the script stops before installing v12. Return the named case results and execution log.
4. **Separate installation from data verification.** At the end of the rehearsal, record whether a new v12 edit survived restart, the aisle note and expected sorting persisted, and deleted cards stayed absent. If the operator skips verification, report it as pending.

## Reproduce and verify

Run the new regressions against the unchanged baseline and the corrected candidate. Record the specific failing assertion before each fix and the result afterward. Include current-action positive controls alongside stale-action rejection. Make timing deterministic with a controlled clock or scheduler. Return the event trace with generation, attempt, stage, progress, prompt ownership and completion count.

Run the Sidecar and three Pantry debug unit suites, debug assemblies and lint using your existing authorized toolchain. Check merged manifests and, where available, inspect unsigned release outputs for debug-only controls, test hooks and unintended permissions. Identify any isolation failure by variant and file. Fix in-scope failures and rerun affected checks. No production integration, new signing setup, release signing, publishing or external services.

## Android rehearsal

Use only an already authorized disposable emulator or test device with explicit operator confirmation. Select one target, verify its identity and starting package state, and stop on ambiguity, existing unrelated data, failed queries or mismatched evidence. Never uninstall, clear data, bypass a check or use a personal device. Keep negative installation tests in fake ADB.

- Before installation, compare actual APK bytes, package, version and signer against an independently retained expected manifest. Verify Sidecar separately. Require Pantry package `com.aistudio.pantrycards.m4v9qw`, codes 10 → 11 → 12 and a common expected disposable certificate. Recheck the installed package, code and signer at every transition. Stop on mismatch. Preserve failed-state evidence.
- On Sidecar, exercise replacement, reset, Retry, Cancel and prompt ownership with automatic advancement. Rotate or recreate the screen during a prompt. Verify no obsolete action affects the replacement and no duplicate completion occurs.
- On Pantry, seed identifiable fictional cards in v10. Edit one and delete another in v11. Upgrade in place to v12 and compare every surviving field, deletion, aisle note and sort order against a written expected table. Make a new v12 edit and verify after a cold restart. Check unsaved text across rotation, background process recreation and Cancel separately. Record the expected lifecycle behavior and distinguish actual process death from activity recreation.
- At 360 × 640 dp and 200% font size with the keyboard open, exercise each variant’s fields, Save and Cancel. Check scrolling, focus, TalkBack labels and reachable actions. Return matched screenshots or a short sanitized trace for each failure and fix.

If a target or prerequisite is unavailable, complete all unaffected work. Supply runnable instrumentation or UI tests, fixture setup, fake-ADB scenarios and a replay guide with exact commands, expected assertions, stop conditions and manual checks. Keep installation opt-in and the default path non-mutating. Mark each unexecuted Android check **untested** with its blocker. Never count simulated checks as device passes.

## Return for independent review

1. Provide the baseline and candidate commit and tree IDs, changed paths, editable fixes, tests and a concise replay order. Identify toolchain versions, cache prerequisites and any steps requiring network access. Use the existing owner-approved handback route only.
2. Include a machine-readable results table with unique case names, revision, variant, environment, command, exit code, expected and observed behavior, outcome and evidence path. Reconcile totals with test XML and logs. Distinguish simulated, emulator and physical-device runs. Keep failed and skipped cases visible.
3. For each available Sidecar and Pantry APK, record filename, byte size, SHA-256, application ID, version name and code, signer certificate SHA-256 and verification output. Distinguish supplied artifacts from rebuilds. List missing binaries or certificates explicitly. Include a SHA-256 inventory of returned files. Exclude keys, credentials, real identifiers and personal paths.
4. List unresolved defects, reproduction steps and the smallest remaining independent checks. App Development retains independent verification and acceptance. This brief grants no distribution, production or release approval.
