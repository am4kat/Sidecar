# Project Sidecar Offline CLI

A standalone, zero-dependency offline Python command-line validator that verifies whether an Android release handoff (`receipts`) matches an independently retained release plan (`plan`)—including update/rescue ordering, reported signature and state-recovery integrity, evaluation-time freshness, and optional byte-for-byte local artifact verification.

## User Review & Critical Decisions

> [!IMPORTANT]
> All Phase 1 structural choices are confirmed below. Please review the Python runtime observation before proceeding to execution.

- **Workspace Organization (Confirmed)**: Place the standalone Python CLI project directly at the workspace root without adding an Android UI wrapper, while keeping platform metadata aligned.
- **Module Architecture (Confirmed)**: Use a thin, editable root entry point backed by a local supporting Python package for parsing, schema checks, semantic validation, and safe artifact hashing.
- **Alternate Fixtures (Confirmed)**: Store the second valid fictional package, version sequence, and binary fixtures in a dedicated alternate directory alongside the golden fixtures for direct reviewer replay.
- **Runtime Environment Note**: The execution container currently provides Python 3.11.2 rather than Python 3.12. All code will be written using standard-library features compatible with both Python 3.11 and Python 3.12, and the plain-text run record will transparently document the observed container runtime alongside the replay results.

---

## 1. Overview & Core Concept

- **What It Does**: Evaluates release evidence offline against a fixed Version 1 contract. In metadata mode, it proves internal consistency between the retained plan and submitted receipts as of an explicit UTC evaluation timestamp. In artifact mode, it also streams `baseline.bin`, `update.bin`, and `rescue.bin` from a supplied local directory to confirm exact byte lengths and SHA-256 digests without trusting paths from receipts.
- **Target Audience / Persona**: Release reviewers and auditors performing repeatable, air-gapped verification from a fresh shell without an Android SDK, device, network access, or hosted workspace.
- **Key Value**: Deterministic, single-line JSON output and strict failure precedence allow reviewers to isolate the exact offending field or artifact immediately, preserve prior evidence on `HOLD`, and replay checks identically across fresh processes.

---

## 2. CLI Experience & Output Contract

- **Invocation & Help**:
  - Supports `--help` (exits `0`) with clear usage, option descriptions, trust boundaries, and exit code summary.
  - Requires `--plan`, `--receipts`, and `--as-of`; `--artifacts` is optional. Any missing, duplicate, or unknown option returns a `HOLD` JSON line with `USAGE` and exits `2`.
- **Output Discipline**:
  - Emits exactly one compact JSON object on `stdout` terminated by a single LF (`\n`), preserving exact field order:
    - `PASS`: `{"status":"PASS","metadata":"consistent","files":"unchecked"|"matched","signature":"reported","recovery":"reported"}`
    - `HOLD`: `{"status":"HOLD","code":"<CODE>","at":"<LOCATION>"}`
  - Keeps `stderr` completely empty on normal runs and `HOLD` errors, never leaking raw tracebacks, absolute filesystem paths, raw input payloads, or local machine timestamps.
  - Exit status is strictly `0` for `PASS`/`--help` and `2` for `HOLD`.
- **Reviewer Documentation & Manual Fallback**:
  - Includes a concise reviewer guide detailing trust boundaries, cross-file and temporal rules, remedies for every failure code, and step-by-step manual fallback commands (`sha256sum`/`wc -c` and `Get-FileHash`/`Get-Item`).

---

## 3. Key Product Decisions & Trade-Offs

- **Standard-Library Strict Parser vs. Third-Party Validators**:
  - *Chosen Approach*: Implement custom recursive validation and strict JSON parsing using Python's `json`, `re`, `datetime`, `hashlib`, `os`, and `stat` modules, while shipping two Draft 2020-12 JSON Schema documents for reviewers and external tooling.
  - *Why*: Eliminates external package installation (`jsonschema`) and guarantees strict enforcement of duplicate-key rejection, nonfinite number rejection, boolean-vs-integer distinction, and deterministic precedence order.
  - *Alternatives Considered*: Relying solely on external schema libraries would violate the zero-dependency offline constraint and fail to enforce cross-file and deterministic field-order error reporting.
- **Low-Level Safe File Descriptor Reads for Artifacts**:
  - *Chosen Approach*: Derive only fixed stage filenames (`baseline.bin`, `update.bin`, `rescue.bin`), reject symbolic links and directory traversal via `O_NOFOLLOW` (where supported) plus `lstat`/`realpath` containment and `fstat` invariance checks, and stream SHA-256 hashes in bounded chunks.
  - *Why*: Prevents symlink escapes, non-regular file hangs (FIFOs/devices), unbounded memory allocation, and TOCTOU file mutations mid-hash; holds unreadable, missing, or changing files cleanly with `FILE_ACCESS`.
  - *Alternatives Considered*: Standard `open()` with `read()` would follow symlinks silently and risk memory spikes or inconsistent reads on changing files.
- **Canonical Field-Order Error Precedence**:
  - *Chosen Approach*: Validate documents by iterating expected fields and array indices in canonical contract order rather than input JSON key order.
  - *Why*: Guarantees byte-identical `HOLD` outputs even when JSON object keys are shuffled across submissions.

---

## 4. Technical Architecture & Data Strategy

### System Architecture

```text
┌─────────────────────────────────────────────────────────────────────────┐
│                         CLI Entry Point & Parser                        │
│   --plan | --receipts | --as-of | --artifacts | --help                  │
└───────────────────────────────┬─────────────────────────────────────────┘
                                │
                                ▼
┌─────────────────────────────────────────────────────────────────────────┐
│                      Ordered Validation Pipeline                        │
│                                                                         │
│  [1] Invocation & UTC Clock  ──► USAGE / TIME                           │
│           │                                                             │
│           ▼                                                             │
│  [2] Strict JSON Loader      ──► INPUT / TOO_LARGE / JSON / DUPLICATE_KEY│
│      (<= 1 MiB, UTF-8, unique keys, no NaN/Infinity)                    │
│           │                                                             │
│           ▼                                                             │
│  [3] Plan Validator          ──► SCHEMA / STAGES / VERSION / ARTIFACT   │
│      (schema=1, synthetic=true, ordered stages, monotonic codes, uniq)  │
│           │                                                             │
│           ▼                                                             │
│  [4] Receipts & Cross-Check  ──► SCHEMA / STAGES / RUN / PACKAGE /      │
│      (3 stages, prior chain,     REVISION / SIGNER / ARTIFACT / VERSION │
│       signature=pass, state,     CHAIN / SIGNATURE / IN_PLACE / STATE / │
│       UTC order & age window)    TIME / ORDER / FUTURE / STALE          │
│           │                                                             │
│           ▼ (when --artifacts is provided)                              │
│  [5] Bounded Artifact Reader ──► FILE_ACCESS / FILE_SIZE / FILE_DIGEST  │
│      (fixed names, no symlinks, chunked SHA-256, stability check)       │
└───────────────────────────────┬─────────────────────────────────────────┘
                                │
                                ▼
┌─────────────────────────────────────────────────────────────────────────┐
│                    Single-Line Compact JSON Emitter                     │
│            stdout + LF (exit 0 PASS / exit 2 HOLD), empty stderr        │
└─────────────────────────────────────────────────────────────────────────┘
```

### Data Model & Validation Precedence

- **Plan Contract**:
  - Top-level closed object: `schema` (`1`), `synthetic` (`true`), `run`, `package`, `signer_sha256`, `max_age_seconds` (`>= 1`), and `expected` (3 ordered stages: `baseline`, `update`, `rescue`).
  - Each stage pins `revision` (40-char lowercase hex), `version_code` (`1..2100000000`, strictly increasing), `bytes` (`>= 1`), unique `sha256` (64-char lowercase hex), and `state_sha256` (64-char lowercase hex).
- **Receipts Contract**:
  - Top-level closed object: `schema` (`1`), `synthetic` (`true`), `run` (matching plan), and `observations` (3 ordered stages).
  - Baseline (`[0]`): `previous_sha256`, `in_place`, `before_sha256`, and `restored_sha256` must be `null`; `reopened_sha256` must match baseline `state_sha256`.
  - Update & Rescue (`[1]`, `[2]`): `previous_sha256` chains to prior stage's expected artifact `sha256`; `signature_report` must be `"pass"`; `in_place` must be `true`; `before_sha256`, `restored_sha256`, and `reopened_sha256` must all match that stage's `state_sha256`.
  - Temporal checks: `observed_at` must be a valid UTC calendar instant (`YYYY-MM-DDTHH:MM:SSZ`), strictly increasing across stages, not after `--as-of`, and within `max_age_seconds` (`0 <= as_of - observed_at <= max_age_seconds`).
- **Schemas, Fixtures & Verification**:
  - Two Draft 2020-12 JSON Schema files document the structural constraints alongside the cross-file/temporal rules.
  - Golden fixtures and an alternate fictional package fixture set provide runnable `PASS` and `HOLD` examples.
  - Automated `unittest` suite covers every challenge condition, boundary timestamps (`3600s` pass vs `3601s` hold), shuffled JSON keys, multi-failure precedence, consistently stale rescue data digests, input immutability on failure, interrupted receipt recovery, fresh-process determinism, and clearly labeled mocked platform I/O errors.
  - Final delivery includes a plain-text run record with environment versions, fresh-directory replay outputs, test summary, and SHA-256 inventory of all submitted files excluding the run record itself.
