package com.example

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Simulated UI & lifecycle regression suite (Robolectric JVM) covering:
 * - Offline launch & frequent reviewer journey
 * - System Back navigation from stage detail & editor
 * - Process recreation (SavedStateHandle preservation)
 * - Interrupted receipt simulation & recovery
 * - Large text (fontScale = 2.0f), TalkBack semantics, and 48.dp touch targets
 * - Expanded-width two-pane device resizing
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SidecarUiRegressionTest {
  @get:Rule val composeTestRule = createAndroidComposeRule<MainActivity>()

  @Test
  fun `offline launch passes metadata and one tap checks local artifacts`() {
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("verdict_card").assertIsDisplayed()
    composeTestRule.onNodeWithTag("verdict_status_text", useUnmergedTree = true).assertIsDisplayed()
    composeTestRule
      .onNodeWithText("PASS · files=unchecked", substring = true)
      .assertIsDisplayed()

    // Tap 1: verify bundled artifact files
    composeTestRule.onNodeWithTag("verify_artifacts_row").performScrollTo().performClick()
    composeTestRule.waitForIdle()
    composeTestRule
      .onNodeWithText("PASS · files=matched", substring = true)
      .assertIsDisplayed()

    // Tap 2: switch to tampered update.bin scenario
    composeTestRule.onNodeWithTag("scenario_golden_tampered_file").performScrollTo().performClick()
    composeTestRule.waitForIdle()
    composeTestRule
      .onNodeWithText("HOLD · FILE_DIGEST at files.update", substring = true)
      .assertIsDisplayed()
  }

  @Test
  fun `stage detail opens and system back returns to overview`() {
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("stage_card_rescue").performScrollTo().performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("stage_detail_title").assertIsDisplayed()

    composeTestRule.activityRule.scenario.onActivity { activity ->
      activity.onBackPressedDispatcher.onBackPressed()
    }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("verdict_card").assertIsDisplayed()
  }

  @Test
  fun `interrupted receipt simulation holds then recovers and back closes editor`() {
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("open_editor_button").performScrollTo().performClick()
    composeTestRule.waitForIdle()

    // Edit UTC clock to invalid format via keyboard input and then restore
    composeTestRule.onNodeWithTag("as_of_input").performTextReplacement("2030-02-29T10:00:00Z")
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("as_of_input").performTextReplacement("2030-01-01T11:00:00Z")

    // Simulate interrupted truncated JSON receipt
    composeTestRule.onNodeWithTag("simulate_interrupted_button").performScrollTo().performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("close_editor_button").performScrollTo().performClick()
    composeTestRule.waitForIdle()
    composeTestRule
      .onNodeWithText("HOLD · JSON at receipts", substring = true)
      .assertIsDisplayed()

    // Reopen, restore complete receipt, and verify system Back returns cleanly
    composeTestRule.onNodeWithTag("open_editor_button").performScrollTo().performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("restore_receipts_button").performScrollTo().performClick()
    composeTestRule.waitForIdle()
    composeTestRule.activityRule.scenario.onActivity { activity ->
      activity.onBackPressedDispatcher.onBackPressed()
    }
    composeTestRule.waitForIdle()
    composeTestRule
      .onNodeWithText("PASS · files=unchecked", substring = true)
      .assertIsDisplayed()
  }

  @Test
  fun `state survives process recreation via SavedStateHandle`() {
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("scenario_alternate_meadow").performScrollTo().performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("stage_card_update").performScrollTo().performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Stage Detail · UPDATE").assertIsDisplayed()

    composeTestRule.activityRule.scenario.recreate()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Stage Detail · UPDATE").assertIsDisplayed()
  }

  @Test
  fun `large text font scale 2x and accessibility targets remain valid`() {
    RuntimeEnvironment.setFontScale(2.0f)
    composeTestRule.activityRule.scenario.recreate()
    composeTestRule.waitForIdle()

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
  fun `expanded tablet viewport displays two-pane layout simultaneously`() {
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("verdict_card").assertIsDisplayed()
    composeTestRule.onNodeWithTag("stage_detail_title").assertIsDisplayed()
  }

  @Test
  @Config(qualifiers = "land")
  fun `landscape orientation preserves verdict and scrollable stage cards`() {
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("verdict_card").assertIsDisplayed()
    composeTestRule.onNodeWithTag("stage_card_rescue").performScrollTo().performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("stage_detail_title").assertIsDisplayed()
  }
}
