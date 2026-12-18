package com.example.sidecar.fixtures

import android.content.Context
import com.example.sidecar.core.ArtifactReadResult
import com.example.sidecar.core.ArtifactReader
import java.io.ByteArrayInputStream

/**
 * Platform adapter reading bundled fictional fixtures from Android assets offline.
 * Replace this implementation when integrating external file-picker or CI evidence sources.
 */
interface FixtureDataSource {
  fun readPlanBytes(scenario: OfflineFixtureScenario): ByteArray

  fun readReceiptsBytes(scenario: OfflineFixtureScenario): ByteArray

  fun artifactReader(scenario: OfflineFixtureScenario): ArtifactReader
}

class OfflineAssetFixtureSource(private val context: Context) : FixtureDataSource {
  override fun readPlanBytes(scenario: OfflineFixtureScenario): ByteArray =
    context.assets.open(scenario.planAssetPath).use { it.readBytes() }

  override fun readReceiptsBytes(scenario: OfflineFixtureScenario): ByteArray {
    val raw = context.assets.open(scenario.receiptsAssetPath).use { it.readBytes() }
    if (!scenario.simulatedRescueReopenSeed) return raw
    val text = raw.toString(Charsets.UTF_8)
    val seedDigest = "19b25856e1c150ca834cffc8b59b23adbd0ec0389e58eb22b3b64768098d002b"
    val editedDigest = "1fb9f4097256db2d7b1e13aff79cee44339891a31c556b9cf6093885773b3618"
    val lastIdx = text.lastIndexOf(editedDigest)
    if (lastIdx < 0) return raw
    val mutated = text.substring(0, lastIdx) + seedDigest + text.substring(lastIdx + editedDigest.length)
    return mutated.toByteArray(Charsets.UTF_8)
  }

  override fun artifactReader(scenario: OfflineFixtureScenario): ArtifactReader =
    ArtifactReader { stage ->
      if (scenario.simulatedMutatedStage == stage && scenario.simulatedMutatedBytes != null) {
        ArtifactReadResult.Available { ByteArrayInputStream(scenario.simulatedMutatedBytes) }
      } else {
        try {
          val assetPath = "${scenario.artifactAssetDir}/$stage.bin"
          val bytes = context.assets.open(assetPath).use { it.readBytes() }
          ArtifactReadResult.Available { ByteArrayInputStream(bytes) }
        } catch (_: Exception) {
          ArtifactReadResult.MissingOrUnreadable
        }
      }
    }
}
