package com.example.sidecar.core

/**
 * Reusable pure-Kotlin data models for the Project Sidecar Version 1 contract.
 * No Android framework or network dependencies.
 */
enum class SidecarStage(val wireName: String) {
  BASELINE("baseline"),
  UPDATE("update"),
  RESCUE("rescue"),
}

sealed interface ValidationOutcome {
  val compactJson: String

  data class Pass(
    val metadata: String = "consistent",
    val files: String,
    val signature: String = "reported",
    val recovery: String = "reported",
    val stages: List<StageSummary>,
  ) : ValidationOutcome {
    override val compactJson: String
      get() =
        """{"status":"PASS","metadata":"$metadata","files":"$files","signature":"$signature","recovery":"$recovery"}"""
  }

  data class Hold(
    val code: String,
    val at: String,
    val remedy: String,
    val stages: List<StageSummary> = emptyList(),
  ) : ValidationOutcome {
    override val compactJson: String
      get() = """{"status":"HOLD","code":"${escapeJson(code)}","at":"${escapeJson(at)}"}"""
  }
}

data class StageSummary(
  val stage: String,
  val revision: String,
  val versionCode: Long,
  val expectedBytes: Long,
  val expectedSha256: String,
  val stateSha256: String,
  val observedAt: String?,
  val previousSha256: String?,
  val signatureReport: String?,
  val inPlace: Boolean?,
  val beforeSha256: String?,
  val restoredSha256: String?,
  val reopenedSha256: String?,
  val measuredBytes: Long? = null,
  val measuredSha256: String? = null,
)

sealed interface ArtifactReadResult {
  data class Available(val streamProvider: () -> java.io.InputStream) : ArtifactReadResult

  data object MissingOrUnreadable : ArtifactReadResult
}

fun interface ArtifactReader {
  fun openStageArtifact(stage: String): ArtifactReadResult
}

internal class HoldException(val code: String, val at: String) : RuntimeException(code)

private fun escapeJson(raw: String): String = buildString(raw.length) {
  for (ch in raw) {
    when (ch) {
      '\\' -> append("\\\\")
      '"' -> append("\\\"")
      '\n' -> append("\\n")
      '\r' -> append("\\r")
      '\t' -> append("\\t")
      else -> append(ch)
    }
  }
}
