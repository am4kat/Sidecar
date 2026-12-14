package com.aistudio.pantrycards.fixture

import android.content.Context
import android.os.Bundle
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.isFocusable
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.aistudio.pantrycards.fixture.data.AtomicPantryStore
import com.aistudio.pantrycards.fixture.data.StoreLoadResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h640dp", fontScale = 2.0f)
class PantryEditorRestorationTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private lateinit var filesDir: File

    @Before
    fun setUp() {
        filesDir = ApplicationProvider.getApplicationContext<Context>().filesDir
        File(filesDir, "pantry_cards_store.json").delete()
        File(filesDir, "pantry_cards_store.json.tmp").delete()
        File(filesDir, "pantry_cards_store.json.corrupt").delete()
    }

    @Test
    fun `new card draft stays isolated from store and survives rotation recreate before save`() {
        ActivityScenario.launch(PantryMainActivity::class.java).use { scenario ->
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("pantry_add_fab").performClick()
            composeRule.waitForIdle()

            composeRule.onNodeWithTag("editor_title_input").performScrollTo().performTextInput("Cardamom Pods")
            composeRule.onNodeWithTag("editor_quantity_input").performScrollTo().performTextInput("2 jars")
            composeRule.onNodeWithTag("editor_category_input").performScrollTo().performTextClearance()
            composeRule.onNodeWithTag("editor_category_input").performScrollTo().performTextInput("Spices")
            if (BuildConfig.VARIANT_CODE == 11) {
                composeRule.onNodeWithTag("editor_aisle_note_input").performScrollTo().performTextInput("Spice rack")
            }
            composeRule.waitForIdle()

            // Unsaved draft MUST NOT leak into committed store before Save
            val beforeRecreate = (AtomicPantryStore(filesDir).loadOrInitialize() as StoreLoadResult.Ready).data
            assertTrue(beforeRecreate.cards.none { it.title == "Cardamom Pods" })

            // Simulate configuration change / rotation recreation
            scenario.recreate()
            composeRule.waitForIdle()

            composeRule.onNodeWithTag("pantry_editor_dialog").assertIsDisplayed()
            composeRule.onNodeWithTag("editor_title_input").performScrollTo().assertTextContains("Cardamom Pods")
            composeRule.onNodeWithTag("editor_quantity_input").performScrollTo().assertTextContains("2 jars")
            composeRule.onNodeWithTag("editor_category_input").performScrollTo().assertTextContains("Spices")
            if (BuildConfig.VARIANT_CODE == 11) {
                composeRule.onNodeWithTag("editor_aisle_note_input").performScrollTo().assertTextContains("Spice rack")
            }

            composeRule.onNodeWithTag("editor_save_button").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Cardamom Pods").assertIsDisplayed()
        }

        // Cold restart after Save preserves committed record
        Robolectric.buildActivity(PantryMainActivity::class.java).setup().also { controller ->
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Cardamom Pods").assertIsDisplayed()
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun `existing card draft survives background process death bundle restoration without mutating store until save`() {
        val savedBundle = Bundle()
        val c1 = Robolectric.buildActivity(PantryMainActivity::class.java).setup()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("pantry_edit_card-1").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("editor_title_input").performScrollTo().performTextClearance()
        composeRule.onNodeWithTag("editor_title_input").performScrollTo().performTextInput("Steel-Cut Oats")
        composeRule.onNodeWithTag("editor_quantity_input").performScrollTo().performTextClearance()
        composeRule.onNodeWithTag("editor_quantity_input").performScrollTo().performTextInput("4 canisters")
        if (BuildConfig.VARIANT_CODE == 11) {
            composeRule.onNodeWithTag("editor_aisle_note_input").performScrollTo().performTextInput("Bulk bin 3")
        }
        composeRule.waitForIdle()

        // Committed store still holds original "Rolled Oats" before Save
        val beforeDeath = (AtomicPantryStore(filesDir).loadOrInitialize() as StoreLoadResult.Ready).data
        assertEquals("Rolled Oats", beforeDeath.cards.first { it.id == "card-1" }.title)

        // Simulate background process death: save instance state Bundle & destroy Activity instance
        c1.pause().stop().saveInstanceState(savedBundle).destroy()

        // Re-create fresh Activity from saved Bundle
        val c2 = Robolectric.buildActivity(PantryMainActivity::class.java).setup(savedBundle)
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("pantry_editor_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("editor_title_input").performScrollTo().assertTextContains("Steel-Cut Oats")
        composeRule.onNodeWithTag("editor_quantity_input").performScrollTo().assertTextContains("4 canisters")
        if (BuildConfig.VARIANT_CODE == 11) {
            composeRule.onNodeWithTag("editor_aisle_note_input").performScrollTo().assertTextContains("Bulk bin 3")
        }

        // Still isolated from disk until Save
        val afterRestoreBeforeSave = (AtomicPantryStore(filesDir).loadOrInitialize() as StoreLoadResult.Ready).data
        assertEquals("Rolled Oats", afterRestoreBeforeSave.cards.first { it.id == "card-1" }.title)

        // Tap Save -> updates exact card-1 in place without creating a duplicate
        composeRule.onNodeWithTag("editor_save_button").performClick()
        composeRule.waitForIdle()

        val afterSave = (AtomicPantryStore(filesDir).loadOrInitialize() as StoreLoadResult.Ready).data
        assertEquals(3, afterSave.cards.size)
        val updatedCard1 = afterSave.cards.first { it.id == "card-1" }
        assertEquals("Steel-Cut Oats", updatedCard1.title)
        assertEquals("4 canisters", updatedCard1.quantity)
        c2.pause().stop().destroy()
    }

    @Test
    fun `cancelled draft stays discarded across subsequent process recreation`() {
        val bundleAfterCancel = Bundle()
        val c1 = Robolectric.buildActivity(PantryMainActivity::class.java).setup()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("pantry_edit_card-1").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("editor_title_input").performScrollTo().performTextClearance()
        composeRule.onNodeWithTag("editor_title_input").performScrollTo().performTextInput("Abandoned Draft")
        composeRule.onNodeWithTag("editor_cancel_button").performClick()
        composeRule.waitForIdle()

        assertTrue(composeRule.onAllNodesWithTag("pantry_editor_dialog").fetchSemanticsNodes().isEmpty())
        c1.pause().stop().saveInstanceState(bundleAfterCancel).destroy()

        val c2 = Robolectric.buildActivity(PantryMainActivity::class.java).setup(bundleAfterCancel)
        composeRule.waitForIdle()
        assertTrue(composeRule.onAllNodesWithTag("pantry_editor_dialog").fetchSemanticsNodes().isEmpty())

        // Reopening card-1 must load committed "Rolled Oats", never "Abandoned Draft"
        composeRule.onNodeWithTag("pantry_edit_card-1").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("editor_title_input").performScrollTo().assertTextContains("Rolled Oats")
        val afterRestart = (AtomicPantryStore(filesDir).loadOrInitialize() as StoreLoadResult.Ready).data
        assertEquals("Rolled Oats", afterRestart.cards.first { it.id == "card-1" }.title)
        c2.pause().stop().destroy()
    }

    @Test
    fun `preserved v11 aisle note stays visible and survives bundle restoration when editing in v12`() {
        val store = AtomicPantryStore(filesDir)
        val v11 = PantryController(store, variantCode = 11)
        v11.upsertCard("card-1", "Rolled Oats", "2 jars", "Dry Goods", "Aisle 4 top shelf", 100L)

        val savedBundle = Bundle()
        val c1 = Robolectric.buildActivity(PantryMainActivity::class.java).setup()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("pantry_edit_card-1").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("editor_quantity_input").performScrollTo().performTextClearance()
        composeRule.onNodeWithTag("editor_quantity_input").performScrollTo().performTextInput("3 jars")
        if (BuildConfig.VARIANT_CODE != 11) {
            composeRule.onNodeWithTag("editor_preserved_aisle_note").performScrollTo().assertIsDisplayed()
        }

        c1.pause().stop().saveInstanceState(savedBundle).destroy()

        val c2 = Robolectric.buildActivity(PantryMainActivity::class.java).setup(savedBundle)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("pantry_editor_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("editor_quantity_input").performScrollTo().assertTextContains("3 jars")
        if (BuildConfig.VARIANT_CODE != 11) {
            composeRule.onNodeWithTag("editor_preserved_aisle_note").performScrollTo().assertIsDisplayed()
        }

        composeRule.onNodeWithTag("editor_save_button").performClick()
        composeRule.waitForIdle()

        val afterSave = (AtomicPantryStore(filesDir).loadOrInitialize() as StoreLoadResult.Ready).data
        val card1 = afterSave.cards.first { it.id == "card-1" }
        assertEquals("3 jars", card1.quantity)
        assertEquals("Aisle 4 top shelf", card1.aisleNote)
        c2.pause().stop().destroy()
    }

    @Test
    @Config(sdk = [36], qualifiers = "w360dp-h360dp", fontScale = 2.0f)
    fun `ime viewport 360x360dp at 200 percent font scale keeps fields focus scrolling talkback and 48dp save cancel reachable`() {
        ActivityScenario.launch(PantryMainActivity::class.java).use {
            composeRule.waitForIdle()

            // Verify TopBar & list TalkBack labels and >=48dp touch targets
            composeRule.onNodeWithContentDescription("Toggle sort order")
                .assertHeightIsAtLeast(48.dp)
                .assertWidthIsAtLeast(48.dp)
                .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.StateDescription))
            composeRule.onNodeWithContentDescription("Add pantry card")
                .assertHeightIsAtLeast(48.dp)
                .assertWidthIsAtLeast(48.dp)
            composeRule.onNodeWithContentDescription("Edit Rolled Oats")
                .performScrollTo()
                .assertHeightIsAtLeast(48.dp)
                .assertWidthIsAtLeast(48.dp)
            composeRule.onNodeWithContentDescription("Delete Rolled Oats")
                .performScrollTo()
                .assertHeightIsAtLeast(48.dp)
                .assertWidthIsAtLeast(48.dp)

            // Open editor and test Cancel flow with keyboard-open viewport + 200% font scale
            composeRule.onNodeWithTag("pantry_add_fab").performClick()
            composeRule.waitForIdle()

            composeRule.onNodeWithTag("pantry_editor_dialog")
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, "Add pantry card"))
            composeRule.onNodeWithText("Add pantry card")
                .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))

            composeRule.onNodeWithTag("editor_title_input").performScrollTo().assert(isFocusable())
            composeRule.onNodeWithTag("editor_title_input").performTextInput("Miso Paste")
            composeRule.onNodeWithTag("editor_title_input").assertIsFocused()

            composeRule.onNodeWithTag("editor_cancel_button")
                .assertIsDisplayed()
                .assertHeightIsAtLeast(48.dp)
                .assertWidthIsAtLeast(48.dp)
                .performClick()
            composeRule.waitForIdle()
            assertTrue(composeRule.onAllNodesWithTag("pantry_editor_dialog").fetchSemanticsNodes().isEmpty())

            // Reopen, exercise every variant field + scrolling + Save >=48dp + cold restart persistence
            composeRule.onNodeWithTag("pantry_add_fab").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("editor_title_input").performScrollTo().performTextInput("Red Lentils")
            composeRule.onNodeWithTag("editor_quantity_input").performScrollTo().performTextInput("2 bags")
            composeRule.onNodeWithTag("editor_category_input").performScrollTo().performTextClearance()
            composeRule.onNodeWithTag("editor_category_input").performScrollTo().performTextInput("Legumes")
            if (BuildConfig.VARIANT_CODE == 11) {
                composeRule.onNodeWithTag("editor_aisle_note_input").performScrollTo().assert(isFocusable())
                composeRule.onNodeWithTag("editor_aisle_note_input").performScrollTo().performTextInput("Lower pantry bin")
            }

            composeRule.onNodeWithTag("editor_save_button")
                .assertIsDisplayed()
                .assertHeightIsAtLeast(48.dp)
                .assertWidthIsAtLeast(48.dp)
                .performClick()
            composeRule.waitForIdle()
        }

        val saved = (AtomicPantryStore(filesDir).loadOrInitialize() as StoreLoadResult.Ready).data
        assertTrue(saved.cards.none { it.title == "Miso Paste" })
        val lentils = saved.cards.first { it.title == "Red Lentils" }
        assertEquals("2 bags", lentils.quantity)
        assertEquals("Legumes", lentils.category)
        if (BuildConfig.VARIANT_CODE == 11) {
            assertEquals("Lower pantry bin", lentils.aisleNote)
        }
    }
}
