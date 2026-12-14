package com.example.ui

import androidx.compose.runtime.getValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.debug.FakeCatalogPolicyEngine
import com.example.debug.SyntheticSeedFixtures
import com.example.domain.InstallOutcome
import com.example.domain.TransferJobKey
import com.example.domain.TransferStage
import com.example.ui.theme.SidecarTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w390dp-h844dp")
class CatalogUiReplacementSafetyTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var scheduler: TestCoroutineScheduler

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun recordTrace(
        trace: MutableList<String>,
        label: String,
        engine: FakeCatalogPolicyEngine,
        vm: CatalogViewModel,
        key: TransferJobKey,
        completions: Int,
    ) {
        val snap = engine.state.value
        val job = snap.transferJobs[key]
        val prompt = vm.uiState.value.pendingInstallPrompt
        trace += "$label | gen=${snap.scenarioGeneration} attempt=${job?.attemptId ?: "none"} " +
            "stage=${job?.stage ?: "NONE"} progress=${job?.progress ?: 0f} " +
            "promptOwner=${prompt?.let { "${it.key.deviceId}/${it.attemptId}@g${it.scenarioGeneration}" } ?: "none"} " +
            "completions=$completions"
    }

    @Test
    fun `retained A UI Retry and Cancel callbacks leave replacement B intact during progress and prompt`() {
        scheduler = TestCoroutineScheduler()
        val dispatcher = StandardTestDispatcher(scheduler)
        Dispatchers.setMain(dispatcher)

        val engine = FakeCatalogPolicyEngine()
        val vm = CatalogViewModel(SavedStateHandle(), engine)
        val pkg = SyntheticSeedFixtures.PKG_HOME_PANTRY
        val key = TransferJobKey(SyntheticSeedFixtures.DEVICE_ROWAN_PHONE, pkg)
        val trace = mutableListOf<String>()
        var completions = 0

        composeRule.setContent {
            val uiState by vm.uiState.collectAsStateWithLifecycle()
            SidecarTheme(darkTheme = false) {
                CatalogAppRoot(viewModel = vm, uiState = uiState, isDarkTheme = false)
            }
        }
        scheduler.runCurrent()
        composeRule.waitForIdle()

        // 1. Start A via UI Update button and advance 1 deterministic step -> DOWNLOADING (0.45f)
        composeRule.onNodeWithTag("action_update_$pkg").performClick()
        scheduler.runCurrent()
        scheduler.advanceTimeBy(450L)
        scheduler.runCurrent()
        composeRule.waitForIdle()

        val attemptA = engine.state.value.transferJobs[key]!!
        assertEquals(TransferStage.DOWNLOADING, attemptA.stage)
        assertEquals(0.45f, attemptA.progress, 0.001f)
        recordTrace(trace, "A_progressing", engine, vm, key, completions)

        // Retain A's ACTUAL UI Cancel callback from the rendered Cancel button
        composeRule.onNodeWithTag("catalog_browse_lazy_column").performScrollToIndex(2)
        composeRule.waitForIdle()
        val cancelActionA = composeRule.onNodeWithText("Cancel")
            .performScrollTo()
            .fetchSemanticsNode()
            .config[SemanticsActions.OnClick]
            .action!!

        // 2. Positive control: click current UI Cancel -> A becomes CANCELLED, Retry/Resume appears
        composeRule.onNodeWithText("Cancel").performScrollTo().performClick()
        scheduler.runCurrent()
        composeRule.waitForIdle()
        assertEquals(TransferStage.CANCELLED, engine.state.value.transferJobs[key]?.stage)
        recordTrace(trace, "A_cancelled_via_current_UI", engine, vm, key, completions)

        // Retain A's ACTUAL UI Retry/Resume callback from the rendered Resume button
        composeRule.onNodeWithTag("catalog_browse_lazy_column").performScrollToIndex(2)
        composeRule.waitForIdle()
        val retryActionA = composeRule.onNodeWithTag("retry_transfer_$pkg")
            .fetchSemanticsNode()
            .config[SemanticsActions.OnClick]
            .action!!

        // 3. Positive control: click current Resume -> starts replacement B (attemptId > A.attemptId)
        composeRule.onNodeWithTag("retry_transfer_$pkg").performClick()
        scheduler.runCurrent()
        scheduler.advanceTimeBy(450L)
        scheduler.runCurrent()
        composeRule.waitForIdle()

        val attemptB = engine.state.value.transferJobs[key]!!
        assertTrue("Replacement B must have newer attemptId than A", attemptB.attemptId > attemptA.attemptId)
        assertEquals(TransferStage.DOWNLOADING, attemptB.stage)
        assertEquals(0.45f, attemptB.progress, 0.001f)
        recordTrace(trace, "B_progressing", engine, vm, key, completions)

        // 4. Replay A's retained UI Retry AND Cancel callbacks while B is progressing!
        composeRule.runOnUiThread {
            retryActionA.invoke()
            cancelActionA.invoke()
        }
        scheduler.runCurrent()
        composeRule.waitForIdle()

        val bAfterStaleWhileProgressing = engine.state.value.transferJobs[key]!!
        assertEquals(
            "Stale Retry/Cancel from A replaced or altered B's attemptId while B was progressing!",
            attemptB.attemptId,
            bAfterStaleWhileProgressing.attemptId,
        )
        assertEquals(TransferStage.DOWNLOADING, bAfterStaleWhileProgressing.stage)
        assertEquals(0.45f, bAfterStaleWhileProgressing.progress, 0.001f)
        recordTrace(trace, "B_after_stale_A_callbacks_while_progressing", engine, vm, key, completions)

        // 5. Advance B's runner to AWAITING_INSTALL_CONFIRM so B's prompt is visible
        repeat(2) {
            scheduler.advanceTimeBy(450L)
            scheduler.runCurrent()
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Simulated System Installer").assertIsDisplayed()
        assertEquals(TransferStage.AWAITING_INSTALL_CONFIRM, engine.state.value.transferJobs[key]?.stage)
        assertEquals(attemptB.attemptId, vm.uiState.value.pendingInstallPrompt?.attemptId)
        recordTrace(trace, "B_prompt_visible", engine, vm, key, completions)

        // 6. Replay A's retained UI Retry AND Cancel callbacks AGAIN while B's prompt is visible!
        composeRule.runOnUiThread {
            retryActionA.invoke()
            cancelActionA.invoke()
        }
        scheduler.runCurrent()
        composeRule.waitForIdle()

        val bAfterStaleAtPrompt = engine.state.value.transferJobs[key]!!
        assertEquals(
            "Stale Retry/Cancel from A mutated B while B's prompt was visible!",
            attemptB.attemptId,
            bAfterStaleAtPrompt.attemptId,
        )
        assertEquals(TransferStage.AWAITING_INSTALL_CONFIRM, bAfterStaleAtPrompt.stage)
        assertEquals(1.0f, bAfterStaleAtPrompt.progress, 0.001f)
        assertEquals(attemptB.attemptId, vm.uiState.value.pendingInstallPrompt?.attemptId)
        composeRule.onNodeWithTag("simulated_installer_confirm").assertIsDisplayed()
        assertEquals(10, engine.findApp(SyntheticSeedFixtures.DEVICE_ROWAN_PHONE, pkg)?.installedVersionCode)
        recordTrace(trace, "B_prompt_still_owned_after_stale_A", engine, vm, key, completions)

        // 7. Complete B cleanly via current Install button -> finishes exactly once
        composeRule.onNodeWithTag("simulated_installer_confirm").performClick()
        scheduler.runCurrent()
        composeRule.waitForIdle()
        completions++

        assertNull(vm.uiState.value.pendingInstallPrompt)
        assertEquals(TransferStage.INSTALLED, engine.state.value.transferJobs[key]?.stage)
        assertEquals(12, engine.findApp(SyntheticSeedFixtures.DEVICE_ROWAN_PHONE, pkg)?.installedVersionCode)
        assertTrue(
            engine.confirmSystemInstall(
                key,
                attemptB.attemptId,
                expectedGeneration = attemptB.scenarioGeneration,
            ) is InstallOutcome.Rejected,
        )
        recordTrace(trace, "B_installed_once", engine, vm, key, completions)
        println("TRACE[same_gen_ui]:\n" + trace.joinToString("\n"))
    }

    @Test
    fun `reset with autoAdvance and no scheduler drain preserves B runner and rejects A UI callbacks`() {
        scheduler = TestCoroutineScheduler()
        val dispatcher = StandardTestDispatcher(scheduler)
        Dispatchers.setMain(dispatcher)

        val engine = FakeCatalogPolicyEngine()
        val vm = CatalogViewModel(SavedStateHandle(), engine)
        val pkg = SyntheticSeedFixtures.PKG_HOME_PANTRY
        val key = TransferJobKey(SyntheticSeedFixtures.DEVICE_ROWAN_PHONE, pkg)
        val trace = mutableListOf<String>()
        var completions = 0

        composeRule.setContent {
            val uiState by vm.uiState.collectAsStateWithLifecycle()
            SidecarTheme(darkTheme = false) {
                CatalogAppRoot(viewModel = vm, uiState = uiState, isDarkTheme = false)
            }
        }
        scheduler.runCurrent()
        composeRule.waitForIdle()

        // Stage cancelled A1 to capture actual UI Retry callback, then Resume into progressing A2 to capture actual UI Cancel callback.
        composeRule.onNodeWithTag("action_update_$pkg").performScrollTo().performClick()
        scheduler.runCurrent()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Cancel").performScrollTo().performClick()
        scheduler.runCurrent()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("catalog_browse_lazy_column").performScrollToIndex(2)
        composeRule.waitForIdle()
        val retryActionA1 = composeRule.onNodeWithTag("retry_transfer_$pkg")
            .fetchSemanticsNode()
            .config[SemanticsActions.OnClick]
            .action!!

        composeRule.onNodeWithTag("retry_transfer_$pkg").performClick()
        scheduler.runCurrent()
        scheduler.advanceTimeBy(450L)
        scheduler.runCurrent()
        composeRule.waitForIdle()

        val attemptA2 = engine.state.value.transferJobs[key]!!
        assertEquals(TransferStage.DOWNLOADING, attemptA2.stage)
        assertEquals(0.45f, attemptA2.progress, 0.001f)
        val cancelActionA2 = composeRule.onNodeWithText("Cancel")
            .performScrollTo()
            .fetchSemanticsNode()
            .config[SemanticsActions.OnClick]
            .action!!
        recordTrace(trace, "A2_progressing_before_reset", engine, vm, key, completions)

        // Reset scenario AND immediately start replacement B with autoAdvance = true WITHOUT draining scheduler in between!
        engine.resetScenario()
        vm.startTransfer(pkg, autoAdvance = true)
        val initialB = engine.state.value.transferJobs[key]!!
        assertTrue(initialB.scenarioGeneration > attemptA2.scenarioGeneration)
        assertTrue(initialB.attemptId > attemptA2.attemptId)
        assertEquals(0.10f, initialB.progress, 0.001f)
        recordTrace(trace, "B_started_no_drain_after_reset", engine, vm, key, completions)

        // Drain queued collectors (including state.collect reset observer) + advance ONE step (450ms)
        scheduler.runCurrent()
        scheduler.advanceTimeBy(450L)
        scheduler.runCurrent()
        composeRule.waitForIdle()

        val progressingB = engine.state.value.transferJobs[key]!!
        assertEquals(initialB.attemptId, progressingB.attemptId)
        assertEquals(initialB.scenarioGeneration, progressingB.scenarioGeneration)
        assertEquals(TransferStage.DOWNLOADING, progressingB.stage)
        assertEquals(
            "Replacement B's autoAdvance runner was killed by delayed reset observer!",
            0.45f,
            progressingB.progress,
            0.001f,
        )
        recordTrace(trace, "B_runner_survived_reset_drain", engine, vm, key, completions)

        // Replay retained pre-reset UI Retry & Cancel callbacks while B is progressing
        composeRule.runOnUiThread {
            retryActionA1.invoke()
            cancelActionA2.invoke()
        }
        scheduler.runCurrent()
        composeRule.waitForIdle()

        val afterStaleProgress = engine.state.value.transferJobs[key]!!
        assertEquals(initialB.attemptId, afterStaleProgress.attemptId)
        assertEquals(TransferStage.DOWNLOADING, afterStaleProgress.stage)
        assertEquals(0.45f, afterStaleProgress.progress, 0.001f)
        recordTrace(trace, "B_intact_after_stale_UI_progress", engine, vm, key, completions)

        // Advance B to AWAITING_INSTALL_CONFIRM with prompt visible
        repeat(2) {
            scheduler.advanceTimeBy(450L)
            scheduler.runCurrent()
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Simulated System Installer").assertIsDisplayed()
        assertEquals(TransferStage.AWAITING_INSTALL_CONFIRM, engine.state.value.transferJobs[key]?.stage)
        recordTrace(trace, "B_prompt_visible", engine, vm, key, completions)

        // Replay retained pre-reset UI Retry & Cancel callbacks AGAIN while B's prompt is visible
        composeRule.runOnUiThread {
            retryActionA1.invoke()
            cancelActionA2.invoke()
        }
        scheduler.runCurrent()
        composeRule.waitForIdle()

        val afterStalePrompt = engine.state.value.transferJobs[key]!!
        assertEquals(initialB.attemptId, afterStalePrompt.attemptId)
        assertEquals(initialB.scenarioGeneration, afterStalePrompt.scenarioGeneration)
        assertEquals(TransferStage.AWAITING_INSTALL_CONFIRM, afterStalePrompt.stage)
        assertNotNull(vm.uiState.value.pendingInstallPrompt)
        assertEquals(initialB.attemptId, vm.uiState.value.pendingInstallPrompt?.attemptId)
        composeRule.onNodeWithTag("simulated_installer_confirm").assertIsDisplayed()
        recordTrace(trace, "B_prompt_owned_after_stale_UI", engine, vm, key, completions)

        // Finish B cleanly once
        composeRule.onNodeWithTag("simulated_installer_confirm").performClick()
        scheduler.runCurrent()
        composeRule.waitForIdle()
        completions++

        assertNull(vm.uiState.value.pendingInstallPrompt)
        assertEquals(TransferStage.INSTALLED, engine.state.value.transferJobs[key]?.stage)
        assertEquals(12, engine.findApp(SyntheticSeedFixtures.DEVICE_ROWAN_PHONE, pkg)?.installedVersionCode)
        recordTrace(trace, "B_installed_once", engine, vm, key, completions)
        println("TRACE[reset_no_drain_ui]:\n" + trace.joinToString("\n"))
    }

    @Test
    fun `detail pane and transfers queue UI callbacks bind to displayed attempt and reject stale terminal actions`() {
        scheduler = TestCoroutineScheduler()
        val dispatcher = StandardTestDispatcher(scheduler)
        Dispatchers.setMain(dispatcher)

        val engine = FakeCatalogPolicyEngine()
        val vm = CatalogViewModel(SavedStateHandle(), engine)
        val pkg = SyntheticSeedFixtures.PKG_HOME_PANTRY
        val key = TransferJobKey(SyntheticSeedFixtures.DEVICE_ROWAN_PHONE, pkg)

        composeRule.setContent {
            val uiState by vm.uiState.collectAsStateWithLifecycle()
            SidecarTheme(darkTheme = false) {
                CatalogAppRoot(viewModel = vm, uiState = uiState, isDarkTheme = false)
            }
        }
        scheduler.runCurrent()
        composeRule.waitForIdle()

        // Navigate into Detail pane -> start transfer -> capture Detail UI Cancel, cancel, capture Detail UI Retry
        composeRule.onNodeWithTag("app_card_$pkg").performClick()
        scheduler.runCurrent()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("detail_primary_action").performScrollTo().performClick()
        scheduler.runCurrent()
        scheduler.advanceTimeBy(450L)
        scheduler.runCurrent()
        composeRule.waitForIdle()

        val attemptA = engine.state.value.transferJobs[key]!!
        val detailCancelA = composeRule.onNodeWithTag("cancel_transfer_$pkg")
            .performScrollTo()
            .fetchSemanticsNode()
            .config[SemanticsActions.OnClick]
            .action!!
        composeRule.onNodeWithTag("cancel_transfer_$pkg").performScrollTo().performClick()
        scheduler.runCurrent()
        composeRule.waitForIdle()

        val detailRetryA = composeRule.onNodeWithTag("retry_transfer_$pkg")
            .performScrollTo()
            .fetchSemanticsNode()
            .config[SemanticsActions.OnClick]
            .action!!

        // Switch to Transfers tab -> click current Resume (positive control) -> starts attempt B
        composeRule.onNodeWithTag("nav_tab_transfers").performClick()
        scheduler.runCurrent()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("retry_transfer_$pkg").performClick()
        scheduler.runCurrent()
        scheduler.advanceTimeBy(450L)
        scheduler.runCurrent()
        composeRule.waitForIdle()

        val attemptB = engine.state.value.transferJobs[key]!!
        assertTrue(attemptB.attemptId > attemptA.attemptId)
        val transfersCancelB = composeRule.onNodeWithTag("cancel_transfer_$pkg")
            .fetchSemanticsNode()
            .config[SemanticsActions.OnClick]
            .action!!

        // Replay Detail pane's stale A callbacks while Transfers tab displays progressing B -> B unaffected
        composeRule.runOnUiThread {
            detailRetryA.invoke()
            detailCancelA.invoke()
        }
        scheduler.runCurrent()
        composeRule.waitForIdle()
        assertEquals(attemptB.attemptId, engine.state.value.transferJobs[key]?.attemptId)
        assertEquals(TransferStage.DOWNLOADING, engine.state.value.transferJobs[key]?.stage)

        // Advance B to prompt, capture Transfers tab's Cancel B works? First verify stale Detail A rejected at prompt
        repeat(2) {
            scheduler.advanceTimeBy(450L)
            scheduler.runCurrent()
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Simulated System Installer").assertIsDisplayed()
        composeRule.runOnUiThread {
            detailRetryA.invoke()
            detailCancelA.invoke()
        }
        scheduler.runCurrent()
        composeRule.waitForIdle()
        assertEquals(attemptB.attemptId, vm.uiState.value.pendingInstallPrompt?.attemptId)

        // Confirm once completes cleanly
        composeRule.onNodeWithTag("simulated_installer_confirm").performClick()
        scheduler.runCurrent()
        composeRule.waitForIdle()
        assertEquals(TransferStage.INSTALLED, engine.state.value.transferJobs[key]?.stage)
        assertEquals(12, engine.findApp(SyntheticSeedFixtures.DEVICE_ROWAN_PHONE, pkg)?.installedVersionCode)

        // Old B cancel button from DOWNLOADING cannot mutate INSTALLED B
        composeRule.runOnUiThread { transfersCancelB.invoke() }
        scheduler.runCurrent()
        assertEquals(TransferStage.INSTALLED, engine.state.value.transferJobs[key]?.stage)
    }
}
