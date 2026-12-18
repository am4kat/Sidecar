package com.example

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import com.example.sidecar.core.ArtifactReadResult
import com.example.sidecar.core.ArtifactReader
import com.example.sidecar.core.ValidationOutcome
import com.example.sidecar.fixtures.ExternalEvidenceSelection
import com.example.sidecar.fixtures.FixtureDataSource
import com.example.sidecar.fixtures.ScenarioPreset
import com.example.sidecar.ui.ReviewerViewModel
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Simulated UI, async dispatch, and lifecycle regression suite (Robolectric JVM) covering:
 * - Debug drawer QA entry -> SidecarReviewerScreen -> Back return to Catalog
 * - Offline launch & 1-tap local artifact hashing
 * - Canonical local path input + symlink rejection in external mode
 * - System Back navigation from stage detail, editor, and reviewer root
 * - Process recreation (SavedStateHandle + rememberSaveable preservation)
 * - Interrupted JSON receipt simulation & recovery
 * - Large text (fontScale = 2.0f), TalkBack semantics, and 48.dp touch targets
 * - Expanded-width tablet two-pane layout & landscape orientation
 * - Non-blocking background Dispatcher progress state in ReviewerViewModel
 */
@OptIn(ExperimentalTestApi::class, ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SidecarUiRegressionTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<MainActivity>()

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun waitForTag(tag: String) {
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            composeTestRule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun waitForText(text: String) {
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            composeTestRule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun openEvidenceReviewerFromDrawer() {
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("open_demo_drawer_button").performClick()
        waitForTag("open_evidence_reviewer_button")
        composeTestRule.onNodeWithTag("open_evidence_reviewer_button").performScrollTo().performClick()
        waitForTag("verdict_card")
        waitForText("PASS · files=unchecked")
    }

    private fun cliExamplesDir(): File =
        listOf(
            File("tools/sidecar-offline-cli/examples"),
            File("../tools/sidecar-offline-cli/examples"),
        ).firstOrNull { it.exists() } ?: error("Cannot locate tools/sidecar-offline-cli/examples")

    @Test
    fun `drawer qa entry opens reviewer passes offline checks and verifies artifacts`() {
        openEvidenceReviewerFromDrawer()

        composeTestRule.onNodeWithTag("verdict_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("verdict_status_text", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithText("PASS · files=unchecked", substring = true).assertIsDisplayed()

        // Tap 1: verify bundled debug artifact files
        composeTestRule.onNodeWithTag("verify_artifacts_row").performScrollTo().performClick()
        waitForText("PASS · files=matched")
        composeTestRule.onNodeWithText("PASS · files=matched", substring = true).assertIsDisplayed()

        // Tap 2: switch to tampered update.bin scenario
        composeTestRule.onNodeWithTag("scenario_golden_tampered_file").performScrollTo().performClick()
        waitForText("HOLD · FILE_DIGEST at files.update")
        composeTestRule.onNodeWithText("HOLD · FILE_DIGEST at files.update", substring = true).assertIsDisplayed()
    }

    @Test
    fun `external canonical path mode validates real files and rejects symlinks`() {
        val cliExamples = cliExamplesDir()
        val dir = tempFolder.newFolder("external_qa")
        val filesDir = File(dir, "files").apply { mkdirs() }
        val planFile = File(dir, "plan.json").apply {
            writeBytes(File(cliExamples, "plan.json").readBytes())
        }
        val receiptsFile = File(dir, "receipts.json").apply {
            writeBytes(File(cliExamples, "receipts.json").readBytes())
        }
        listOf("baseline.bin", "update.bin", "rescue.bin").forEach { name ->
            File(filesDir, name).writeBytes(File(cliExamples, "files/$name").readBytes())
        }

        openEvidenceReviewerFromDrawer()

        composeTestRule.onNodeWithTag("input_mode_external").performScrollTo().performClick()
        waitForTag("external_evidence_card")

        composeTestRule.onNodeWithTag("external_plan_path_input").performScrollTo()
            .performTextReplacement(planFile.absolutePath)
        composeTestRule.onNodeWithTag("external_receipts_path_input").performScrollTo()
            .performTextReplacement(receiptsFile.absolutePath)
        composeTestRule.onNodeWithTag("external_artifacts_dir_input").performScrollTo()
            .performTextReplacement(filesDir.absolutePath)
        composeTestRule.onNodeWithTag("apply_external_paths_button").performScrollTo().performClick()

        waitForText("PASS · files=unchecked")

        composeTestRule.onNodeWithTag("verify_artifacts_row").performScrollTo().performClick()
        waitForText("PASS · files=matched")

        // Replace update.bin with symlink and revalidate -> HOLD FILE_ACCESS
        val updateFile = File(filesDir, "update.bin")
        val outsideTarget = File(dir, "target.bin").apply { writeBytes(updateFile.readBytes()) }
        updateFile.delete()
        Files.createSymbolicLink(updateFile.toPath(), outsideTarget.toPath())

        composeTestRule.onNodeWithTag("apply_external_paths_button").performScrollTo().performClick()
        waitForText("HOLD · FILE_ACCESS at files.update")
    }

    @Test
    fun `stage detail opens and system back returns to overview then catalog`() {
        openEvidenceReviewerFromDrawer()

        composeTestRule.onNodeWithTag("stage_card_rescue").performScrollTo().performClick()
        waitForTag("stage_detail_title")
        composeTestRule.onNodeWithTag("stage_detail_title").assertIsDisplayed()

        composeTestRule.activityRule.scenario.onActivity { activity ->
            activity.onBackPressedDispatcher.onBackPressed()
        }
        waitForTag("verdict_card")
        composeTestRule.onNodeWithTag("verdict_card").assertIsDisplayed()

        // Back from reviewer root exits cleanly to main Catalog
        composeTestRule.activityRule.scenario.onActivity { activity ->
            activity.onBackPressedDispatcher.onBackPressed()
        }
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            composeTestRule.onAllNodesWithTag("evidence_reviewer_overlay").fetchSemanticsNodes().isEmpty()
        }
        composeTestRule.onNodeWithTag("open_demo_drawer_button").assertIsDisplayed()
    }

    @Test
    fun `interrupted receipt simulation holds then recovers and back closes editor`() {
        openEvidenceReviewerFromDrawer()

        composeTestRule.onNodeWithTag("open_editor_button").performScrollTo().performClick()
        waitForTag("as_of_input")

        composeTestRule.onNodeWithTag("as_of_input").performTextReplacement("2030-02-29T10:00:00Z")
        waitForText("HOLD · TIME at as_of")
        composeTestRule.onNodeWithTag("as_of_input").performTextReplacement("2030-01-01T11:00:00Z")
        waitForText("PASS · files=unchecked")

        composeTestRule.onNodeWithTag("simulate_interrupted_button").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("close_editor_button").performScrollTo().performClick()
        waitForText("HOLD · JSON at receipts")

        composeTestRule.onNodeWithTag("open_editor_button").performScrollTo().performClick()
        waitForTag("restore_receipts_button")
        composeTestRule.onNodeWithTag("restore_receipts_button").performScrollTo().performClick()

        composeTestRule.activityRule.scenario.onActivity { activity ->
            activity.onBackPressedDispatcher.onBackPressed()
        }
        waitForText("PASS · files=unchecked")
    }

    @Test
    fun `state survives process recreation via SavedStateHandle and rememberSaveable`() {
        openEvidenceReviewerFromDrawer()

        composeTestRule.onNodeWithTag("scenario_alternate_meadow").performScrollTo().performClick()
        waitForText("PASS · files=matched")
        composeTestRule.onNodeWithTag("stage_card_update").performScrollTo().performClick()
        waitForText("Stage Detail · UPDATE")

        composeTestRule.activityRule.scenario.recreate()
        waitForText("Stage Detail · UPDATE")
        composeTestRule.onNodeWithText("Stage Detail · UPDATE").assertIsDisplayed()
    }

    @Test
    fun `large text font scale 2x and accessibility targets remain valid`() {
        RuntimeEnvironment.setFontScale(2.0f)
        composeTestRule.activityRule.scenario.recreate()
        openEvidenceReviewerFromDrawer()

        composeTestRule.onNodeWithTag("verdict_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("verify_artifacts_row").assertHeightIsAtLeast(48.dp)
        composeTestRule.onNodeWithTag("open_editor_button").assertHeightIsAtLeast(48.dp)
        composeTestRule.onNodeWithTag("stage_card_baseline").assertHeightIsAtLeast(48.dp)

        val stageNode = composeTestRule.onNodeWithTag("stage_card_baseline").fetchSemanticsNode()
        val descriptions = stageNode.config.getOrElse(SemanticsProperties.ContentDescription) { emptyList() }
        assertTrue("Expected TalkBack contentDescription on stage card", descriptions.isNotEmpty())
    }

    @Test
    @Config(qualifiers = "w840dp-h600dp")
    fun `expanded tablet viewport displays two-pane reviewer layout simultaneously`() {
        openEvidenceReviewerFromDrawer()

        composeTestRule.onNodeWithTag("verdict_card").assertIsDisplayed()
        waitForTag("stage_detail_title")
        composeTestRule.onNodeWithTag("stage_detail_title").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "land")
    fun `landscape orientation preserves verdict and scrollable stage cards`() {
        openEvidenceReviewerFromDrawer()

        composeTestRule.onNodeWithTag("verdict_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("stage_card_rescue").performScrollTo().performClick()
        waitForTag("stage_detail_title")
        composeTestRule.onNodeWithTag("stage_detail_title").assertIsDisplayed()
    }

    @Test
    fun `reviewer viewmodel exposes non-blocking progress while background dispatcher hashes`() = runTest {
        val testDispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(testDispatcher)
        try {
            val cliExamples = cliExamplesDir()
            val preset = ScenarioPreset(
                id = "golden_artifacts",
                title = "Golden",
                subtitle = "Test",
                defaultAsOfUtc = "2030-01-01T11:00:00Z",
                defaultCheckFiles = true,
            )
            val source = object : FixtureDataSource {
                override val presets = listOf(preset)
                override fun readPlanBytes(presetId: String) = File(cliExamples, "plan.json").readBytes()
                override fun readReceiptsBytes(presetId: String) = File(cliExamples, "receipts.json").readBytes()
                override fun artifactReader(presetId: String) = ArtifactReader { stage ->
                    ArtifactReadResult.Available {
                        ByteArrayInputStream(File(cliExamples, "files/$stage.bin").readBytes())
                    }
                }
                override fun readExternalPlanBytes(ref: String): ByteArray? = null
                override fun readExternalReceiptsBytes(ref: String): ByteArray? = null
                override fun externalArtifactReader(selection: ExternalEvidenceSelection) =
                    ArtifactReader { ArtifactReadResult.MissingOrUnreadable }
                override fun resolveDisplayLabel(ref: String) = ref
            }

            val vm = ReviewerViewModel(
                savedStateHandle = SavedStateHandle(),
                fixtureSource = source,
                ioDispatcher = testDispatcher,
            )

            // Before scheduler drains, UI state non-blockingly reflects validation in flight
            assertTrue("Expected isValidating=true while background work is pending", vm.uiState.value.isValidating)

            advanceUntilIdle()

            assertFalse("Expected isValidating=false after background work completes", vm.uiState.value.isValidating)
            assertTrue(vm.uiState.value.outcome is ValidationOutcome.Pass)
            assertEquals(
                """{"status":"PASS","metadata":"consistent","files":"matched","signature":"reported","recovery":"reported"}""",
                vm.uiState.value.outcome.compactJson,
            )
        } finally {
            Dispatchers.resetMain()
        }
    }
}
