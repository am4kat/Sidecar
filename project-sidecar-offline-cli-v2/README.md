# Project Sidecar Offline CLI

Standalone, zero-dependency Python offline validator for Project Sidecar release handoffs. Given an independently retained `plan.json` and submitted `receipts.json`, it checks whether the handoff describes the expected `baseline -> update -> rescue` progression and forward data recovery, and optionally verifies the exact byte lengths and SHA-256 digests of local `baseline.bin`, `update.bin`, and `rescue.bin` artifacts.

## Usage

Run from the project root (substitute `python3` if `python` is not aliased on your machine):

```bash
python -B validate.py --help
python -B validate.py --plan examples/plan.json --receipts examples/receipts.json --as-of 2030-01-01T11:00:00Z
python -B validate.py --plan examples/plan.json --receipts examples/receipts.json --as-of 2030-01-01T11:00:00Z --artifacts examples/files
```

- Exit `0`: `PASS` (or `--help`).
- Exit `2`: `HOLD` (any validation failure, usage error, or unreadable input).
- Normal `stderr` is empty. Treat missing output or any unexpected exit code as `HOLD`.

## Reviewer Workflow

1. **Retain the Plan Independently**: Keep the expected `plan.json` separate from submitted `receipts.json`. Manually compare the plan's `run`, `package`, `signer_sha256`, and stage `revision`/`version_code` pins against your original review record. If the plan itself is untrusted or unavailable, hold the review.
2. **Verify Metadata with Explicit UTC Clock**: Run `validate.py` with a reviewer-chosen `--as-of` UTC instant (`YYYY-MM-DDTHH:MM:SSZ`). Outside the tool, record the exact command, plan and receipt SHA-256 digests, stdout JSON line, and exit code. Treat `signature_report`, `in_place`, and data state digests as reported claims.
3. **Verify Local Artifacts When Available**: Re-run with `--artifacts <dir>`. A requested file check never falls back to metadata-only mode.
4. **Handle `HOLD` Safely**: Retain the last good evidence. Correct the identified input in a separate disposable copy and re-run from a fresh process. Duplicate submissions never append records or mutate inputs. Keep independent validation separate from human release approval.

## Trust Boundary and Limitations

- **Metadata Mode (`files: "unchecked"`)**: Proves structural compliance, cross-file consistency between `plan` and `receipts`, monotonic timestamps within `max_age_seconds` of `--as-of`, and reported signature/recovery fields.
- **Artifact Mode (`files: "matched"`)**: Independently measures byte lengths and SHA-256 digests of `baseline.bin`, `update.bin`, and `rescue.bin` using bounded-chunk reads while rejecting symlinks, non-regular files, and changing files.
- **What Neither Mode Verifies**: APK internals or manifests, cryptographic signature or certificate chain validity, signing key custody, actual device installation or runtime data restoration, source-to-binary provenance, or human authorization to release. A coordinated replacement of both `plan.json` and `receipts.json` (plus matching `.bin` files) can pass; therefore independent retention of `plan.json` and a reviewer-selected `--as-of` clock are mandatory.

## Schemas, Cross-File Rules, and Time Rules

`plan.schema.json` and `receipts.schema.json` (JSON Schema Draft 2020-12) describe the structural contract for reviewers and external tools. `validate.py` implements the full Version 1 contract using the Python standard library only, enforcing additional strict rules:

- **Strict JSON & Bounds**: UTF-8 without BOM, max 1 MiB per JSON file, no duplicate object keys at any depth, no `NaN`/`Infinity`/`-Infinity`, no booleans in integer fields, no fractional numbers in integer fields, and closed objects (`additionalProperties: false`).
- **Plan Semantics**: `version_code` (`1..2100000000`) must strictly increase across `baseline`, `update`, `rescue`; `sha256` must be unique across all three entries.
- **Cross-File Consistency**: `receipts.run` must match `plan.run`. Each observation (`[0..2]`) must match its corresponding plan entry for `stage`, `revision`, `version_code`, `bytes`, `sha256`, `package`, and `signer_sha256`.
- **Chaining & Recovery**: `observations[0].previous_sha256` must be `null`; `observations[1]` and `observations[2]` must chain to the preceding stage's expected `sha256`. All three require `signature_report == "pass"`. `baseline` requires `null` for `in_place`, `before_sha256`, and `restored_sha256`, and `reopened_sha256 == expected[0].state_sha256`. Both `update` and `rescue` require `in_place == true` and all three state digests (`before_sha256`, `restored_sha256`, `reopened_sha256`) equal to that stage's `state_sha256`.
- **UTC Time Rules**: `--as-of` and every `observed_at` must be real UTC calendar instants in `YYYY-MM-DDTHH:MM:SSZ` form. Observations must be strictly increasing, not after `--as-of`, and `0 <= (as_of - observed_at) <= max_age_seconds`.

## Failure Codes and Remedies

| Code | Typical `at` Location | Meaning and Remedy |
| --- | --- | --- |
| `USAGE` | `cli` | Missing, duplicate, empty, or unknown CLI flag. Fix the invocation per `--help` and retry. |
| `TIME` | `as_of` or `receipts.observations[i].observed_at` | Malformed or impossible UTC calendar instant. Use exact `YYYY-MM-DDTHH:MM:SSZ`. |
| `INPUT` | `plan` or `receipts` | File missing, unreadable, directory, or non-regular file. Supply a readable local regular JSON file. |
| `TOO_LARGE` | `plan` or `receipts` | JSON input exceeds 1 MiB (1,048,576 bytes). Trim or regenerate the file within limit. |
| `JSON` | `plan` or `receipts` | Truncated JSON, invalid UTF-8, UTF-8 BOM, or nonfinite number. Regenerate valid strict UTF-8 JSON. |
| `DUPLICATE_KEY` | `plan` or `receipts` | Repeated object key detected. Remove duplicate keys at all depths in a separate copy. |
| `SCHEMA` | `<doc>.<path>` | Wrong schema version, `synthetic != true`, wrong type, bad hex/package/run format, missing or unexpected field. Fix field to match schema. |
| `STAGES` | `<doc>.expected` / `observations` or `...[i].stage` | Missing, extra, repeated, or out-of-order stage. Supply exactly `baseline`, `update`, `rescue` in order. |
| `VERSION` | `plan.expected[i].version_code` or `receipts.observations[i].version_code` | Non-increasing plan version code or observation mismatch against plan. Correct version pin or re-collect evidence. |
| `ARTIFACT` | `plan.expected[i].sha256` or `receipts.observations[i].bytes`/`sha256` | Duplicate digest in plan or observation size/digest mismatch against plan. Hold and verify build provenance. |
| `RUN` | `receipts.run` | Receipt run ID does not match the independently retained plan. Pair the matching run's receipts. |
| `PACKAGE` | `receipts.observations[i].package` | Observation package does not match plan package. Hold and investigate wrong-package handoff. |
| `REVISION` | `receipts.observations[i].revision` | Observation source revision does not match plan pin. Hold and rebuild/re-verify from pinned revision. |
| `SIGNER` | `receipts.observations[i].signer_sha256` | Observation signer digest does not match plan pin. Hold signer rotation for separate review. |
| `CHAIN` | `receipts.observations[i].previous_sha256` | Baseline prior digest is non-null, or update/rescue prior digest does not match preceding stage artifact SHA-256. Re-verify install sequence. |
| `SIGNATURE` | `receipts.observations[i].signature_report` | Reported signature check is `fail` or `untested`. Hold until a verified `pass` observation is produced. |
| `IN_PLACE` | `receipts.observations[i].in_place` | Update or rescue reported `in_place: false`. Hold and rerun true in-place upgrade/rescue verification. |
| `STATE` | `receipts.observations[i].before_sha256` / `restored_sha256` / `reopened_sha256` | Data digest mismatch (e.g., lost user edit reverting to seed state or inconsistent restore). Hold and fix data migration/backup logic. |
| `ORDER` | `receipts.observations[i].observed_at` | Observation timestamp is equal to or earlier than the preceding stage. Correct clock or re-run stages sequentially. |
| `FUTURE` | `receipts.observations[i].observed_at` | Observation timestamp is later than `--as-of`. Supply current UTC `--as-of` or investigate clock skew. |
| `STALE` | `receipts.observations[i].observed_at` | Observation age exceeds `plan.max_age_seconds`. Re-run release verification or obtain fresh review approval. |
| `FILE_ACCESS` | `files.<stage>` | Artifacts directory or `<stage>.bin` missing, unreadable, symlinked, non-regular, outside directory, or modified while hashing. Supply intact regular files. |
| `FILE_SIZE` | `files.<stage>` | Local `<stage>.bin` byte length does not match plan `bytes`. Hold and verify correct artifact file. |
| `FILE_DIGEST` | `files.<stage>` | Local `<stage>.bin` SHA-256 does not match plan `sha256`. Hold and replace/investigate corrupted or substituted artifact. |

## Manual Fallback

If `validate.py` cannot be run, keep the release decision on **HOLD** until every check below is manually completed and logged:

1. **Metadata Comparison**:
   - Confirm `schema == 1`, `synthetic == true`, and matching `run` in both `plan.json` and `receipts.json`.
   - Row by row (`baseline`, `update`, `rescue`), confirm `stage`, `revision`, `version_code`, `bytes`, `sha256`, `package`, and `signer_sha256` match the independently retained plan.
   - Verify `previous_sha256` is `null` for `baseline`, `expected[0].sha256` for `update`, and `expected[1].sha256` for `rescue`.
   - Verify `signature_report == "pass"` for all three stages, `in_place == true` for `update` and `rescue`, and `reopened_sha256` (plus `before_sha256` and `restored_sha256` for `update` and `rescue`) match each stage's `state_sha256` (confirming post-edit state is preserved on `rescue`).
   - Verify all `observed_at` UTC timestamps are valid calendar dates, strictly increasing, `<=` current UTC evaluation time, and within `max_age_seconds`.
2. **Local Artifact Verification** (normalize displayed hex to lowercase before comparing):
   - **Linux**:
     ```bash
     wc -c examples/files/baseline.bin examples/files/update.bin examples/files/rescue.bin
     sha256sum examples/files/baseline.bin examples/files/update.bin examples/files/rescue.bin
     ```
   - **Windows (PowerShell)**:
     ```powershell
     Get-Item examples\files\baseline.bin, examples\files\update.bin, examples\files\rescue.bin | Select-Object Name, Length
     Get-FileHash -Algorithm SHA256 examples\files\baseline.bin, examples\files\update.bin, examples\files\rescue.bin
     ```
3. Record every discrepancy, unavailable check, and reviewer name, and resume automated validation from intact inputs once the CLI is available.

## Verification & Replay

```bash
python -B -m unittest discover -s tests -v
```
