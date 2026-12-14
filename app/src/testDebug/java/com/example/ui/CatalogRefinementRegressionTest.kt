package com.example.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextClearance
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

        // Both same-name Pantry Cards entries are distinguished by collection, publisher, and package
        composeTestRule.onNodeWithTag("catalog_browse_lazy_column")
            .performScrollToNode(hasTestTag("app_card_org.sidecar.home.pantrycards"))
        composeTestRule.onNodeWithTag("app_card_org.sidecar.home.pantrycards")
            .assertIsDisplayed()
            .assertTextContains("Home · Sidecar Kitchen Press", substring = true)
            .assertTextContains("org.sidecar.home.pantrycards", substring = true)
        composeTestRule.onNodeWithTag("catalog_browse_lazy_column")
            .performScrollToNode(hasTestTag("app_card_org.cedarshed.garden.pantrycards"))
        composeTestRule.onNodeWithTag("app_card_org.cedarshed.garden.pantrycards")
            .assertIsDisplayed()
            .assertTextContains("Garden · Cedar Shed Tools", substring = true)
            .assertTextContains("org.cedarshed.garden.pantrycards", substring = true)
        composeTestRule.onNodeWithTag("catalog_browse_lazy_column")
            .performScrollToNode(hasTestTag("app_card_org.sidecar.home.pantrycards"))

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

        // Clear search cleanly
        composeTestRule.onNodeWithTag("catalog_search_input").performTextClearance()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("app_card_org.sidecar.home.pantrycards").assertIsDisplayed()

        // Trigger update -> advance main looper across coroutine stepper delays -> verify accessible device/publisher summary -> cancel -> verify recovery CTA
        composeTestRule.onNodeWithTag("action_update_org.sidecar.home.pantrycards").performClick()
        repeat(6) {
            org.robolectric.shadows.ShadowLooper.idleMainLooper(500L, java.util.concurrent.TimeUnit.MILLISECONDS)
            composeTestRule.waitForIdle()
        }
        composeTestRule.onNodeWithText("Simulated System Installer").assertIsDisplayed()
        composeTestRule.onNodeWithTag("install_prompt_device_publisher_summary")
            .assertIsDisplayed()
            .assertTextContains("Target device: Rowan · Phone", substring = true)
            .assertTextContains("Publisher: Sidecar Kitchen Press", substring = true)
        composeTestRule.onNodeWithTag("simulated_installer_cancel").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("catalog_browse_lazy_column")
            .performScrollToNode(hasTestTag("retry_transfer_org.sidecar.home.pantrycards"))
        composeTestRule.onNodeWithTag("retry_transfer_org.sidecar.home.pantrycards").assertIsDisplayed()
        composeTestRule.onNodeWithTag("recovery_inspect_org.sidecar.home.pantrycards").assertIsDisplayed()

        // Navigate to Transfers tab and verify state survives Activity recreation
        composeTestRule.onNodeWithTag("nav_tab_transfers").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Device-scoped transfer queue").assertIsDisplayed()

        composeTestRule.activityRule.scenario.recreate()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Device-scoped transfer queue").assertIsDisplayed()

        // Switch to Catalog, verify solid-surface nav toggle & read-only rehearsal summary + offline notice
        composeTestRule.onNodeWithTag("nav_tab_catalog").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("toggle_glass_nav_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("bottom_nav_surface").assertIsDisplayed()

        composeTestRule.onNodeWithTag("rehearsal_status_banner").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("rehearsal_progression_summary").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("offline_mode_switch").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNode(hasContentDescription("Close Demo Drawer")).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("offline_notice_card").assertIsDisplayed()
    }

    @Test
    @Config(sdk = [36], qualifiers = "w844dp-h390dp")
    fun `landscape rail layout supports navigation toggle and withdrawn detail cleanup`() {
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("rail_nav_surface").assertIsDisplayed()
        composeTestRule.onNodeWithTag("toggle_glass_nav_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("rail_nav_surface").assertIsDisplayed()

        // Open Garden Pantry detail in split pane, then withdraw Garden -> detail clears cleanly
        composeTestRule.onNodeWithTag("catalog_browse_lazy_column")
            .performScrollToNode(hasTestTag("app_card_org.cedarshed.garden.pantrycards"))
        composeTestRule.onNodeWithTag("app_card_org.cedarshed.garden.pantrycards").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("detail_app_title").assertTextContains("Pantry Cards")

        composeTestRule.onNodeWithTag("open_demo_drawer_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("withdraw_garden_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNode(hasContentDescription("Close Demo Drawer")).performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Select an authorized app").assertIsDisplayed()
    }

    @Test
    @Config(sdk = [36], qualifiers = "w390dp-h844dp")
    fun `simulated install prompt survives activity recreation and completes without duplication`() {
        composeTestRule.waitForIdle()
        val pkg = "org.sidecar.home.pantrycards"

        // Trigger transfer and advance to Simulated System Installer prompt
        composeTestRule.onNodeWithTag("catalog_browse_lazy_column")
            .performScrollToNode(hasTestTag("action_update_$pkg"))
        composeTestRule.onNodeWithTag("action_update_$pkg").performClick()
        repeat(6) {
            org.robolectric.shadows.ShadowLooper.idleMainLooper(500L, java.util.concurrent.TimeUnit.MILLISECONDS)
            composeTestRule.waitForIdle()
        }
        composeTestRule.onNodeWithText("Simulated System Installer").assertIsDisplayed()
        composeTestRule.onNodeWithTag("install_prompt_device_publisher_summary")
            .assertIsDisplayed()
            .assertTextContains("Target device: Rowan · Phone", substring = true)

        // Recreate Activity (simulating rotation / config change while prompt is displayed)
        composeTestRule.activityRule.scenario.recreate()
        composeTestRule.waitForIdle()

        // Same prompt remains owned and displayed after recreation
        composeTestRule.onNodeWithText("Simulated System Installer").assertIsDisplayed()
        composeTestRule.onNodeWithTag("install_prompt_device_publisher_summary")
            .assertIsDisplayed()
            .assertTextContains("Target device: Rowan · Phone", substring = true)
            .assertTextContains("Publisher: Sidecar Kitchen Press", substring = true)

        // Confirm once -> prompt closes, app upgrades to v12 cleanly once, no duplicate prompt
        composeTestRule.onNodeWithTag("simulated_installer_confirm").performClick()
        repeat(4) {
            org.robolectric.shadows.ShadowLooper.idleMainLooper(500L, java.util.concurrent.TimeUnit.MILLISECONDS)
            composeTestRule.waitForIdle()
        }
        assertTrue(
            composeTestRule.onAllNodesWithText("Simulated System Installer")
                .fetchSemanticsNodes()
                .isEmpty()
        )
        composeTestRule.onNodeWithTag("catalog_browse_lazy_column")
            .performScrollToNode(hasTestTag("app_card_$pkg"))
        composeTestRule.onNodeWithTag("app_card_$pkg")
            .assertIsDisplayed()
            .assertTextContains("Installed v12", substring = true)
        composeTestRule.onNodeWithTag("nav_tab_transfers").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("INSTALLED").assertIsDisplayed()
        composeTestRule.onNodeWithText("Pantry Cards (1.2.12)").assertIsDisplayed()
    }
}
