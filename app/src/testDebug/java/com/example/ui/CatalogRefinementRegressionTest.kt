package com.example.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.example.MainActivity
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CatalogRefinementRegressionTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<MainActivity>()

    @Test
    @Config(sdk = [36], qualifiers = "w390dp-h844dp")
    fun `back closes detail and demo drawer and rotation or recreation preserves tab`() {
        composeTestRule.waitForIdle()

        // Tap card -> detail pane -> Back returns to catalog list
        composeTestRule.onNodeWithTag("app_card_org.sidecar.home.pantrycards").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("detail_app_title").assertIsDisplayed()
        composeTestRule.runOnUiThread {
            composeTestRule.activity.onBackPressedDispatcher.onBackPressed()
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("catalog_search_input").assertIsDisplayed()

        // Open Demo Drawer -> Back dismisses drawer
        composeTestRule.onNodeWithTag("rehearsal_status_banner").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("demo_drawer_sheet").assertIsDisplayed()
        composeTestRule.runOnUiThread {
            composeTestRule.activity.onBackPressedDispatcher.onBackPressed()
        }
        composeTestRule.waitForIdle()
        assertTrue(
            composeTestRule.onAllNodesWithText("Rehearsal Demo Drawer")
                .fetchSemanticsNodes()
                .isEmpty()
        )

        // Search input supports IME safely & filters cards
        composeTestRule.onNodeWithTag("catalog_search_input").performTextInput("Frost")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("app_card_org.cedarshed.garden.frostwatch").assertIsDisplayed()

        // Navigate to Transfers tab and verify state survives Activity recreation
        composeTestRule.onNodeWithTag("nav_tab_transfers").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Device-scoped transfer queue").assertIsDisplayed()

        composeTestRule.activityRule.scenario.recreate()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Device-scoped transfer queue").assertIsDisplayed()

        // Switch to Catalog, toggle Offline via Demo Drawer, verify offline banner renders honestly
        composeTestRule.onNodeWithTag("nav_tab_catalog").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("rehearsal_status_banner").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("offline_mode_switch").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNode(hasContentDescription("Close Demo Drawer")).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("offline_notice_card").assertIsDisplayed()
    }
}
