package com.example

import com.example.sidecar.core.ArtifactReadResult
import com.example.sidecar.core.ArtifactReader
import com.example.sidecar.core.SidecarValidator
import com.example.sidecar.core.ValidationOutcome
import java.io.ByteArrayInputStream
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure JVM contract tests verifying SidecarValidator matches the Python Version 1 contract
 * in tools/sidecar-offline-cli.
 */
class SidecarValidatorContractTest {
    private fun repoFile(relative: String): File {
        val candidates = listOf(
            File("tools/sidecar-offline-cli/$relative"),
            File("../tools/sidecar-offline-cli/$relative"),
        )
        return candidates.firstOrNull { it.exists() }
            ?: error("Cannot locate CLI fixture file: $relative")
    }

    private fun goldenPlan(): ByteArray = repoFile("examples/plan.json").readBytes()
    private fun goldenReceipts(): ByteArray = repoFile("examples/receipts.json").readBytes()

    private fun goldenArtifacts(overrideStage: String? = null, overrideBytes: ByteArray? = null) =
        ArtifactReader { stage ->
            val bytes = if (overrideStage == stage && overrideBytes != null) {
                overrideBytes
            } else {
                repoFile("examples/files/$stage.bin").readBytes()
            }
            ArtifactReadResult.Available { ByteArrayInputStream(bytes) }
        }

    @Test
    fun `golden metadata and artifacts pass with exact compact json`() {
        val meta = SidecarValidator.validate(goldenPlan(), goldenReceipts(), "2030-01-01T11:00:00Z")
        assertTrue(meta is ValidationOutcome.Pass)
        assertEquals(
            """{"status":"PASS","metadata":"consistent","files":"unchecked","signature":"reported","recovery":"reported"}""",
            meta.compactJson,
        )

        val withFiles = SidecarValidator.validate(
            goldenPlan(),
            goldenReceipts(),
            "2030-01-01T11:00:00Z",
            goldenArtifacts(),
        )
        assertTrue(withFiles is ValidationOutcome.Pass)
        assertEquals(
            """{"status":"PASS","metadata":"consistent","files":"matched","signature":"reported","recovery":"reported"}""",
            withFiles.compactJson,
        )
    }

    @Test
    fun `golden hold cases match exact codes and locations`() {
        val stale = SidecarValidator.validate(goldenPlan(), goldenReceipts(), "2030-01-01T11:00:01Z")
        assertEquals(
            """{"status":"HOLD","code":"STALE","at":"receipts.observations[0].observed_at"}""",
            stale.compactJson,
        )

        val badDigest = SidecarValidator.validate(
            goldenPlan(),
            goldenReceipts(),
            "2030-01-01T11:00:00Z",
            goldenArtifacts("update", "UPDATE".toByteArray(Charsets.US_ASCII)),
        )
        assertEquals(
            """{"status":"HOLD","code":"FILE_DIGEST","at":"files.update"}""",
            badDigest.compactJson,
        )

        val seedDigest = "19b25856e1c150ca834cffc8b59b23adbd0ec0389e58eb22b3b64768098d002b"
        val editedDigest = "1fb9f4097256db2d7b1e13aff79cee44339891a31c556b9cf6093885773b3618"
        val text = goldenReceipts().toString(Charsets.UTF_8)
        val lastIdx = text.lastIndexOf(editedDigest)
        val lostEdit = (text.substring(0, lastIdx) + seedDigest + text.substring(lastIdx + editedDigest.length))
            .toByteArray(Charsets.UTF_8)
        val stateHold = SidecarValidator.validate(goldenPlan(), lostEdit, "2030-01-01T11:00:00Z", goldenArtifacts())
        assertEquals(
            """{"status":"HOLD","code":"STATE","at":"receipts.observations[2].reopened_sha256"}""",
            stateHold.compactJson,
        )
    }

    @Test
    fun `alternate valid fixture passes`() {
        val plan = repoFile("examples/alternate/plan.json").readBytes()
        val receipts = repoFile("examples/alternate/receipts.json").readBytes()
        val reader = ArtifactReader { stage ->
            ArtifactReadResult.Available {
                ByteArrayInputStream(repoFile("examples/alternate/files/$stage.bin").readBytes())
            }
        }
        val res = SidecarValidator.validate(plan, receipts, "2031-06-15T08:30:00Z", reader)
        assertEquals(
            """{"status":"PASS","metadata":"consistent","files":"matched","signature":"reported","recovery":"reported"}""",
            res.compactJson,
        )
    }

    @Test
    fun `strict json and temporal and precedence rules enforced`() {
        val timeVsMissingPlan = SidecarValidator.validate(null, goldenReceipts(), "2030-02-29T10:00:00Z")
        assertEquals("""{"status":"HOLD","code":"TIME","at":"as_of"}""", timeVsMissingPlan.compactJson)

        val dupPlan = """{"schema":1,"schema":1}""".toByteArray(Charsets.UTF_8)
        val dupRes = SidecarValidator.validate(dupPlan, goldenReceipts(), "2030-01-01T11:00:00Z")
        assertEquals("""{"status":"HOLD","code":"DUPLICATE_KEY","at":"plan"}""", dupRes.compactJson)

        val nanPlan = """{"schema":NaN}""".toByteArray(Charsets.UTF_8)
        val nanRes = SidecarValidator.validate(nanPlan, goldenReceipts(), "2030-01-01T11:00:00Z")
        assertEquals("""{"status":"HOLD","code":"JSON","at":"plan"}""", nanRes.compactJson)

        val fracPlan = goldenPlan()
            .toString(Charsets.UTF_8)
            .replace("\"version_code\": 100", "\"version_code\": 100.5")
            .toByteArray(Charsets.UTF_8)
        val fracRes = SidecarValidator.validate(fracPlan, goldenReceipts(), "2030-01-01T11:00:00Z")
        assertEquals(
            """{"status":"HOLD","code":"SCHEMA","at":"plan.expected[0].version_code"}""",
            fracRes.compactJson,
        )
    }
}
