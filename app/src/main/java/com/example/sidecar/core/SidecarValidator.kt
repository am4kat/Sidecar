package com.example.sidecar.core

import java.security.MessageDigest

/**
 * Reusable pure-Kotlin validator implementing the Project Sidecar Version 1 contract.
 * Enforces identical precedence, error codes, field paths, and UTC bounds as validate.py,
 * with zero Android framework, network, or filesystem-mutation dependencies.
 */
object SidecarValidator {
  private val STAGES = listOf("baseline", "update", "rescue")
  private val STAGES_SET = STAGES.toSet()
  private val SIG_REPORTS = setOf("pass", "fail", "untested")

  private val RUN_RE = Regex("^[a-z0-9][a-z0-9-]{0,63}$")
  private val PACKAGE_RE = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+$")
  private val SHA256_RE = Regex("^[0-9a-f]{64}$")
  private val REVISION_RE = Regex("^[0-9a-f]{40}$")
  private val UTC_RE = Regex("^(\\d{4})-(\\d{2})-(\\d{2})T(\\d{2}):(\\d{2}):(\\d{2})Z$")

  private const val MAX_VERSION_CODE = 2_100_000_000L
  private const val CHUNK_SIZE = 65_536

  private val PLAN_TOP_KEYS =
    setOf("schema", "synthetic", "run", "package", "signer_sha256", "max_age_seconds", "expected")
  private val PLAN_STAGE_KEYS =
    setOf("stage", "revision", "version_code", "bytes", "sha256", "state_sha256")
  private val RECEIPTS_TOP_KEYS = setOf("schema", "synthetic", "run", "observations")
  private val RECEIPTS_OBS_KEYS = setOf(
    "stage",
    "revision",
    "version_code",
    "bytes",
    "sha256",
    "package",
    "signer_sha256",
    "observed_at",
    "previous_sha256",
    "signature_report",
    "in_place",
    "before_sha256",
    "restored_sha256",
    "reopened_sha256",
  )

  fun validate(
    planBytes: ByteArray?,
    receiptsBytes: ByteArray?,
    asOfUtc: String,
    artifactReader: ArtifactReader? = null,
  ): ValidationOutcome {
    var summaries: List<StageSummary> = emptyList()
    return try {
      val asOfEpoch = parseUtcEpochSeconds(asOfUtc, "as_of")

      if (planBytes == null) throw HoldException("INPUT", "plan")
      val planRoot = StrictJsonParser.parseBytes(planBytes, "plan")
      val plan = validatePlanStructure(planRoot)
      validatePlanSemantics(plan)

      summaries = buildPlanSummaries(plan)

      if (receiptsBytes == null) throw HoldException("INPUT", "receipts")
      val receiptsRoot = StrictJsonParser.parseBytes(receiptsBytes, "receipts")
      val receipts = validateReceiptsStructure(receiptsRoot)
      validateReceiptsSemantics(plan, receipts, asOfEpoch)

      summaries = mergeObservationSummaries(plan, receipts)

      if (artifactReader != null) {
        summaries = verifyArtifacts(plan, summaries, artifactReader)
      }

      ValidationOutcome.Pass(
        files = if (artifactReader != null) "matched" else "unchecked",
        stages = summaries,
      )
    } catch (e: HoldException) {
      ValidationOutcome.Hold(
        code = e.code,
        at = e.at,
        remedy = remedyFor(e.code),
        stages = summaries,
      )
    }
  }

  private fun parseUtcEpochSeconds(raw: String, at: String): Long {
    val m = UTC_RE.matchEntire(raw) ?: throw HoldException("TIME", at)
    val year = m.groupValues[1].toInt()
    val month = m.groupValues[2].toInt()
    val day = m.groupValues[3].toInt()
    val hour = m.groupValues[4].toInt()
    val minute = m.groupValues[5].toInt()
    val second = m.groupValues[6].toInt()

    if (year < 1 || month !in 1..12 || hour !in 0..23 || minute !in 0..59 || second !in 0..59) {
      throw HoldException("TIME", at)
    }
    val leap = (year % 4 == 0 && year % 100 != 0) || (year % 400 == 0)
    val maxDay = when (month) {
      1, 3, 5, 7, 8, 10, 12 -> 31
      4, 6, 9, 11 -> 30
      2 -> if (leap) 29 else 28
      else -> 0
    }
    if (day !in 1..maxDay) {
      throw HoldException("TIME", at)
    }
    val days = daysFromCivil(year.toLong(), month.toLong(), day.toLong())
    return days * 86_400L + hour * 3600L + minute * 60L + second
  }

  private fun daysFromCivil(y0: Long, m0: Long, d: Long): Long {
    val y = y0 - if (m0 <= 2) 1L else 0L
    val era = (if (y >= 0) y else y - 399L) / 400L
    val yoe = y - era * 400L
    val doy = (153L * (m0 + if (m0 > 2) -3L else 9L) + 2L) / 5L + d - 1L
    val doe = yoe * 365L + yoe / 4L - yoe / 100L + doy
    return era * 146_097L + doe - 719_468L
  }

  private data class ParsedPlanEntry(
    val stage: String,
    val revision: String,
    val versionCode: Long,
    val bytes: Long,
    val sha256: String,
    val stateSha256: String,
  )

  private data class ParsedPlan(
    val run: String,
    val pkg: String,
    val signerSha256: String,
    val maxAgeSeconds: Long,
    val expected: List<ParsedPlanEntry>,
  )

  private data class ParsedObservation(
    val stage: String,
    val revision: String,
    val versionCode: Long,
    val bytes: Long,
    val sha256: String,
    val pkg: String,
    val signerSha256: String,
    val observedAt: String,
    val previousSha256: String?,
    val signatureReport: String,
    val inPlace: Boolean?,
    val beforeSha256: String?,
    val restoredSha256: String?,
    val reopenedSha256: String,
  )

  private data class ParsedReceipts(val run: String, val observations: List<ParsedObservation>)

  private fun requireObj(v: StrictJsonValue, at: String): Map<String, StrictJsonValue> =
    (v as? StrictJsonValue.ObjectValue)?.entries ?: throw HoldException("SCHEMA", at)

  private fun requireKey(obj: Map<String, StrictJsonValue>, key: String, at: String): StrictJsonValue =
    obj[key] ?: throw HoldException("SCHEMA", at)

  private fun requireInt(v: StrictJsonValue, at: String): Long =
    (v as? StrictJsonValue.IntValue)?.value ?: throw HoldException("SCHEMA", at)

  private fun requireBool(v: StrictJsonValue, at: String): Boolean =
    (v as? StrictJsonValue.BoolValue)?.value ?: throw HoldException("SCHEMA", at)

  private fun requireStr(v: StrictJsonValue, at: String): String =
    (v as? StrictJsonValue.StringValue)?.value ?: throw HoldException("SCHEMA", at)

  private fun requireRegex(v: StrictJsonValue, regex: Regex, at: String): String {
    val s = requireStr(v, at)
    if (!regex.matches(s)) throw HoldException("SCHEMA", at)
    return s
  }

  private fun checkClosedKeys(obj: Map<String, StrictJsonValue>, allowed: Set<String>, prefix: String) {
    val extra = obj.keys.filter { it !in allowed }.sorted()
    if (extra.isNotEmpty()) {
      throw HoldException("SCHEMA", "$prefix.${extra.first()}")
    }
  }

  private fun validatePlanStructure(root: StrictJsonValue): ParsedPlan {
    val obj = requireObj(root, "plan")
    val schemaVer = requireInt(requireKey(obj, "schema", "plan.schema"), "plan.schema")
    if (schemaVer != 1L) throw HoldException("SCHEMA", "plan.schema")

    val synthetic = requireBool(requireKey(obj, "synthetic", "plan.synthetic"), "plan.synthetic")
    if (!synthetic) throw HoldException("SCHEMA", "plan.synthetic")

    val run = requireRegex(requireKey(obj, "run", "plan.run"), RUN_RE, "plan.run")
    val pkg = requireRegex(requireKey(obj, "package", "plan.package"), PACKAGE_RE, "plan.package")
    val signer =
      requireRegex(requireKey(obj, "signer_sha256", "plan.signer_sha256"), SHA256_RE, "plan.signer_sha256")
    val maxAge = requireInt(requireKey(obj, "max_age_seconds", "plan.max_age_seconds"), "plan.max_age_seconds")
    if (maxAge < 1L) throw HoldException("SCHEMA", "plan.max_age_seconds")

    val expectedArr =
      (requireKey(obj, "expected", "plan.expected") as? StrictJsonValue.ArrayValue)?.items
        ?: throw HoldException("SCHEMA", "plan.expected")

    val entries = expectedArr.mapIndexed { idx, item ->
      val p = "plan.expected[$idx]"
      val eObj = requireObj(item, p)
      val stage = requireStr(requireKey(eObj, "stage", "$p.stage"), "$p.stage")
      if (stage !in STAGES_SET) throw HoldException("SCHEMA", "$p.stage")
      val rev = requireRegex(requireKey(eObj, "revision", "$p.revision"), REVISION_RE, "$p.revision")
      val code = requireInt(requireKey(eObj, "version_code", "$p.version_code"), "$p.version_code")
      if (code !in 1L..MAX_VERSION_CODE) throw HoldException("SCHEMA", "$p.version_code")
      val bytes = requireInt(requireKey(eObj, "bytes", "$p.bytes"), "$p.bytes")
      if (bytes < 1L) throw HoldException("SCHEMA", "$p.bytes")
      val sha = requireRegex(requireKey(eObj, "sha256", "$p.sha256"), SHA256_RE, "$p.sha256")
      val stateSha = requireRegex(requireKey(eObj, "state_sha256", "$p.state_sha256"), SHA256_RE, "$p.state_sha256")
      checkClosedKeys(eObj, PLAN_STAGE_KEYS, p)
      ParsedPlanEntry(stage, rev, code, bytes, sha, stateSha)
    }

    checkClosedKeys(obj, PLAN_TOP_KEYS, "plan")

    if (entries.size != STAGES.size) throw HoldException("STAGES", "plan.expected")
    for (i in STAGES.indices) {
      if (entries[i].stage != STAGES[i]) throw HoldException("STAGES", "plan.expected[$i].stage")
    }
    return ParsedPlan(run, pkg, signer, maxAge, entries)
  }

  private fun validatePlanSemantics(plan: ParsedPlan) {
    var prevCode: Long? = null
    val seen = HashSet<String>()
    for ((idx, entry) in plan.expected.withIndex()) {
      if (prevCode != null && entry.versionCode <= prevCode) {
        throw HoldException("VERSION", "plan.expected[$idx].version_code")
      }
      prevCode = entry.versionCode
      if (!seen.add(entry.sha256)) {
        throw HoldException("ARTIFACT", "plan.expected[$idx].sha256")
      }
    }
  }

  private fun validateReceiptsStructure(root: StrictJsonValue): ParsedReceipts {
    val obj = requireObj(root, "receipts")
    val schemaVer = requireInt(requireKey(obj, "schema", "receipts.schema"), "receipts.schema")
    if (schemaVer != 1L) throw HoldException("SCHEMA", "receipts.schema")

    val synthetic = requireBool(requireKey(obj, "synthetic", "receipts.synthetic"), "receipts.synthetic")
    if (!synthetic) throw HoldException("SCHEMA", "receipts.synthetic")

    val run = requireRegex(requireKey(obj, "run", "receipts.run"), RUN_RE, "receipts.run")
    val obsArr =
      (requireKey(obj, "observations", "receipts.observations") as? StrictJsonValue.ArrayValue)?.items
        ?: throw HoldException("SCHEMA", "receipts.observations")

    val observations = obsArr.mapIndexed { idx, item ->
      val p = "receipts.observations[$idx]"
      val oObj = requireObj(item, p)
      val stage = requireStr(requireKey(oObj, "stage", "$p.stage"), "$p.stage")
      if (stage !in STAGES_SET) throw HoldException("SCHEMA", "$p.stage")
      val rev = requireRegex(requireKey(oObj, "revision", "$p.revision"), REVISION_RE, "$p.revision")
      val code = requireInt(requireKey(oObj, "version_code", "$p.version_code"), "$p.version_code")
      if (code !in 1L..MAX_VERSION_CODE) throw HoldException("SCHEMA", "$p.version_code")
      val bytes = requireInt(requireKey(oObj, "bytes", "$p.bytes"), "$p.bytes")
      if (bytes < 1L) throw HoldException("SCHEMA", "$p.bytes")
      val sha = requireRegex(requireKey(oObj, "sha256", "$p.sha256"), SHA256_RE, "$p.sha256")
      val pkg = requireRegex(requireKey(oObj, "package", "$p.package"), PACKAGE_RE, "$p.package")
      val signer =
        requireRegex(requireKey(oObj, "signer_sha256", "$p.signer_sha256"), SHA256_RE, "$p.signer_sha256")
      val observedAt = requireStr(requireKey(oObj, "observed_at", "$p.observed_at"), "$p.observed_at")

      val prevVal = requireKey(oObj, "previous_sha256", "$p.previous_sha256")
      val prevSha =
        if (prevVal is StrictJsonValue.NullValue) null
        else requireRegex(prevVal, SHA256_RE, "$p.previous_sha256")

      val sig = requireStr(requireKey(oObj, "signature_report", "$p.signature_report"), "$p.signature_report")
      if (sig !in SIG_REPORTS) throw HoldException("SCHEMA", "$p.signature_report")

      val inPlaceVal = requireKey(oObj, "in_place", "$p.in_place")
      val beforeVal = requireKey(oObj, "before_sha256", "$p.before_sha256")
      val restoredVal = requireKey(oObj, "restored_sha256", "$p.restored_sha256")

      val inPlace: Boolean?
      val beforeSha: String?
      val restoredSha: String?
      if (stage == "baseline") {
        if (inPlaceVal !is StrictJsonValue.NullValue) throw HoldException("SCHEMA", "$p.in_place")
        if (beforeVal !is StrictJsonValue.NullValue) throw HoldException("SCHEMA", "$p.before_sha256")
        if (restoredVal !is StrictJsonValue.NullValue) throw HoldException("SCHEMA", "$p.restored_sha256")
        inPlace = null
        beforeSha = null
        restoredSha = null
      } else {
        inPlace = requireBool(inPlaceVal, "$p.in_place")
        beforeSha = requireRegex(beforeVal, SHA256_RE, "$p.before_sha256")
        restoredSha = requireRegex(restoredVal, SHA256_RE, "$p.restored_sha256")
      }

      val reopenedSha =
        requireRegex(requireKey(oObj, "reopened_sha256", "$p.reopened_sha256"), SHA256_RE, "$p.reopened_sha256")
      checkClosedKeys(oObj, RECEIPTS_OBS_KEYS, p)

      ParsedObservation(
        stage,
        rev,
        code,
        bytes,
        sha,
        pkg,
        signer,
        observedAt,
        prevSha,
        sig,
        inPlace,
        beforeSha,
        restoredSha,
        reopenedSha,
      )
    }

    checkClosedKeys(obj, RECEIPTS_TOP_KEYS, "receipts")

    if (observations.size != STAGES.size) throw HoldException("STAGES", "receipts.observations")
    for (i in STAGES.indices) {
      if (observations[i].stage != STAGES[i]) {
        throw HoldException("STAGES", "receipts.observations[$i].stage")
      }
    }
    return ParsedReceipts(run, observations)
  }

  private fun validateReceiptsSemantics(plan: ParsedPlan, receipts: ParsedReceipts, asOfEpoch: Long) {
    if (receipts.run != plan.run) {
      throw HoldException("RUN", "receipts.run")
    }
    var prevObservedEpoch: Long? = null
    for (idx in plan.expected.indices) {
      val exp = plan.expected[idx]
      val obs = receipts.observations[idx]
      val p = "receipts.observations[$idx]"

      if (obs.revision != exp.revision) throw HoldException("REVISION", "$p.revision")
      if (obs.versionCode != exp.versionCode) throw HoldException("VERSION", "$p.version_code")
      if (obs.bytes != exp.bytes) throw HoldException("ARTIFACT", "$p.bytes")
      if (obs.sha256 != exp.sha256) throw HoldException("ARTIFACT", "$p.sha256")
      if (obs.pkg != plan.pkg) throw HoldException("PACKAGE", "$p.package")
      if (obs.signerSha256 != plan.signerSha256) throw HoldException("SIGNER", "$p.signer_sha256")

      val obsEpoch = parseUtcEpochSeconds(obs.observedAt, "$p.observed_at")
      if (prevObservedEpoch != null && obsEpoch <= prevObservedEpoch) {
        throw HoldException("ORDER", "$p.observed_at")
      }
      if (obsEpoch > asOfEpoch) {
        throw HoldException("FUTURE", "$p.observed_at")
      }
      val age = asOfEpoch - obsEpoch
      if (age > plan.maxAgeSeconds) {
        throw HoldException("STALE", "$p.observed_at")
      }
      prevObservedEpoch = obsEpoch

      val expectedPrev = if (idx == 0) null else plan.expected[idx - 1].sha256
      if (obs.previousSha256 != expectedPrev) throw HoldException("CHAIN", "$p.previous_sha256")

      if (obs.signatureReport != "pass") throw HoldException("SIGNATURE", "$p.signature_report")

      if (idx > 0) {
        if (obs.inPlace != true) throw HoldException("IN_PLACE", "$p.in_place")
        if (obs.beforeSha256 != exp.stateSha256) throw HoldException("STATE", "$p.before_sha256")
        if (obs.restoredSha256 != exp.stateSha256) throw HoldException("STATE", "$p.restored_sha256")
      }
      if (obs.reopenedSha256 != exp.stateSha256) throw HoldException("STATE", "$p.reopened_sha256")
    }
  }

  private fun verifyArtifacts(
    plan: ParsedPlan,
    summaries: List<StageSummary>,
    reader: ArtifactReader,
  ): List<StageSummary> {
    val updated = summaries.toMutableList()
    for ((idx, exp) in plan.expected.withIndex()) {
      val at = "files.${exp.stage}"
      val result = reader.openStageArtifact(exp.stage)
      val available = (result as? ArtifactReadResult.Available) ?: throw HoldException("FILE_ACCESS", at)
      val digest = MessageDigest.getInstance("SHA-256")
      val buffer = ByteArray(CHUNK_SIZE)
      var total = 0L
      try {
        available.streamProvider().use { stream ->
          while (true) {
            val read = stream.read(buffer)
            if (read <= 0) break
            total += read
            if (total > exp.bytes) {
              throw HoldException("FILE_SIZE", at)
            }
            digest.update(buffer, 0, read)
          }
        }
      } catch (e: HoldException) {
        throw e
      } catch (_: Exception) {
        throw HoldException("FILE_ACCESS", at)
      }
      if (total != exp.bytes) {
        throw HoldException("FILE_SIZE", at)
      }
      val hex = digest.digest().joinToString("") { "%02x".format(it) }
      if (hex != exp.sha256) {
        throw HoldException("FILE_DIGEST", at)
      }
      updated[idx] = updated[idx].copy(measuredBytes = total, measuredSha256 = hex)
    }
    return updated
  }

  private fun buildPlanSummaries(plan: ParsedPlan): List<StageSummary> =
    plan.expected.map {
      StageSummary(
        stage = it.stage,
        revision = it.revision,
        versionCode = it.versionCode,
        expectedBytes = it.bytes,
        expectedSha256 = it.sha256,
        stateSha256 = it.stateSha256,
        observedAt = null,
        previousSha256 = null,
        signatureReport = null,
        inPlace = null,
        beforeSha256 = null,
        restoredSha256 = null,
        reopenedSha256 = null,
      )
    }

  private fun mergeObservationSummaries(plan: ParsedPlan, receipts: ParsedReceipts): List<StageSummary> =
    plan.expected.mapIndexed { idx, exp ->
      val obs = receipts.observations[idx]
      StageSummary(
        stage = exp.stage,
        revision = exp.revision,
        versionCode = exp.versionCode,
        expectedBytes = exp.bytes,
        expectedSha256 = exp.sha256,
        stateSha256 = exp.stateSha256,
        observedAt = obs.observedAt,
        previousSha256 = obs.previousSha256,
        signatureReport = obs.signatureReport,
        inPlace = obs.inPlace,
        beforeSha256 = obs.beforeSha256,
        restoredSha256 = obs.restoredSha256,
        reopenedSha256 = obs.reopenedSha256,
      )
    }

  fun remedyFor(code: String): String = when (code) {
    "USAGE" -> "Provide valid arguments or fixture selection."
    "TIME" -> "Supply a real UTC calendar instant in YYYY-MM-DDTHH:MM:SSZ form."
    "INPUT" -> "Provide readable UTF-8 plan and receipts JSON inputs."
    "TOO_LARGE" -> "Keep each JSON document at or below 1 MiB."
    "JSON" -> "Repair truncated or malformed UTF-8 JSON without BOM or nonfinite numbers."
    "DUPLICATE_KEY" -> "Remove repeated JSON object keys at every depth."
    "SCHEMA" -> "Ensure schema=1, synthetic=true, exact field types, and closed objects."
    "STAGES" -> "Include baseline, update, and rescue stages in exact order."
    "VERSION" -> "Ensure strictly increasing version codes matching the retained plan."
    "ARTIFACT" -> "Verify unique plan artifact digests and matching observation byte counts/hashes."
    "RUN" -> "Pair receipts with the matching retained plan run identifier."
    "PACKAGE" -> "Confirm the observation package matches the retained plan."
    "REVISION" -> "Confirm the observation source revision matches the retained plan."
    "SIGNER" -> "Hold signer rotation for separate review."
    "CHAIN" -> "Verify baseline previous_sha256 is null and later stages chain to the prior digest."
    "SIGNATURE" -> "Obtain passing signature verification reports for all three stages."
    "IN_PLACE" -> "Confirm true in-place upgrade and rescue behavior."
    "STATE" -> "Ensure user data edits survive rescue instead of reverting to seed state."
    "ORDER" -> "Ensure observation timestamps strictly increase across stages."
    "FUTURE" -> "Supply a current UTC evaluation time at or after all observations."
    "STALE" -> "Observations exceed max_age_seconds; collect fresh release evidence."
    "FILE_ACCESS" -> "Supply readable regular baseline.bin, update.bin, and rescue.bin artifacts."
    "FILE_SIZE" -> "Local artifact byte length does not match the retained plan."
    "FILE_DIGEST" -> "Local artifact SHA-256 does not match the retained plan."
    else -> "Hold release review and inspect input evidence."
  }
}
