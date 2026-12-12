package com.example.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import com.example.MainActivity
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CatalogUiRobolectricTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<MainActivity>()

    @Test
    @Config(sdk = [36], qualifiers = "w390dp-h844dp")
    fun `compact phone layout renders updates first demo drawer reset dialog and enrollment gates`() {
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Sidecar").assertIsDisplayed()
        assert(
            composeTestRule.onAllNodesWithText("Hearth", substring = true, ignoreCase = true)
                .fetchSemanticsNodes()
                .isEmpty()
        )
        composeTestRule.onNodeWithText("Updates available").assertIsDisplayed()
        composeTestRule.onNodeWithTag("rehearsal_status_banner").assertIsDisplayed()

        // Open Demo Drawer by tapping the discreet status banner
        composeTestRule.onNodeWithTag("rehearsal_status_banner").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("demo_drawer_sheet").assertIsDisplayed()

        // Switch persona to Jules (Home only -> Cedar Shed Tools disappears)
        composeTestRule.onNodeWithTag("persona_chip_jules_phone").performClick()
        composeTestRule.waitForIdle()
        assert(
            composeTestRule.onAllNodesWithText("Garden · Cedar Shed Tools")
                .fetchSemanticsNodes()
                .isEmpty()
        )

        // Trigger Reset All confirmation dialog and confirm reset restores Rowan & Garden
        composeTestRule.onNodeWithTag("reset_all_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Reset All Rehearsal State?").assertIsDisplayed()
        composeTestRule.onNodeWithTag("confirm_reset_dialog_button").performClick()
        composeTestRule.waitForIdle()

        // Close drawer via close icon button
        composeTestRule.onNode(hasContentDescription("Close Demo Drawer")).performClick()
        composeTestRule.waitForIdle()

        // Navigate to Enroll tab and walk 3-gate enrollment
        composeTestRule.onNodeWithTag("nav_tab_enroll").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("enroll_lazy_column")
            .performScrollToNode(hasTestTag("create_enrollment_button"))
        composeTestRule.onNodeWithTag("create_enrollment_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("gate_confirm_identity").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("gate_owner_approval").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("gate_redeem_grant").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Redeemed (single-use complete)").assertIsDisplayed()
    }

    @Test
    @Config(sdk = [36], qualifiers = "w1000dp-h800dp", fontScale = 2.0f)
    fun `expanded tablet layout with 200 percent font scale renders split pane and detail help`() {
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("rail_tab_catalog").assertIsDisplayed()
        composeTestRule.onNodeWithTag("app_card_org.sidecar.home.pantrycards").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("detail_app_title").assertIsDisplayed()

        // Scroll progressive disclosure help into view at 200% font scale and expand it
        composeTestRule.onNodeWithTag("progressive_help_toggle").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNode(hasContentDescription("Collapse help")).assertIsDisplayed()

        composeTestRule.onNodeWithTag("rail_tab_enroll").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("enroll_lazy_column")
            .performScrollToNode(hasTestTag("create_enrollment_button"))
        composeTestRule.onNodeWithTag("create_enrollment_button").assertIsDisplayed()
    }
}
