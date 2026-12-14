package com.aistudio.pantrycards.fixture

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import com.aistudio.pantrycards.fixture.data.AtomicPantryStore
import com.aistudio.pantrycards.fixture.data.PantryCard
import com.aistudio.pantrycards.fixture.data.StoreLoadResult
import com.aistudio.pantrycards.fixture.ui.PantryCardsTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.nio.file.Files

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PantryStoreAndRescueTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `v10 seeds 3 cards and never reseeds an intentionally emptied collection`() {
        val dir = Files.createTempDirectory("pantry_empty_test").toFile()
        val store = AtomicPantryStore(dir)
        val c10 = PantryController(store, variantCode = 10)
        val initial = (c10.loadResult as StoreLoadResult.Ready).data
        assertEquals(3, initial.cards.size)

        // Delete all 3 cards
        initial.cards.forEach { c10.deleteCard(it.id) }
        val emptied = (c10.loadResult as StoreLoadResult.Ready).data
        assertTrue(emptied.cards.isEmpty())

        // Reloading on next launch must NOT reseed
        val reloaded = store.loadOrInitialize() as StoreLoadResult.Ready
        assertTrue(reloaded.data.hasSeededBaseline)
        assertTrue(reloaded.data.cards.isEmpty())
    }

    @Test
    fun `interrupted tmp write and malformed json never overwrite existing data`() {
        val dir = Files.createTempDirectory("pantry_corrupt_test").toFile()
        val store = AtomicPantryStore(dir)
        store.loadOrInitialize(1000L)

        // Simulate an interrupted write leaving a truncated .tmp file
        File(dir, "pantry_cards_store.json.tmp").writeText("{broken-tmp")
        val afterTmp = store.loadOrInitialize()
        assertTrue(afterTmp is StoreLoadResult.Ready)
        assertEquals(3, (afterTmp as StoreLoadResult.Ready).data.cards.size)

        // Simulate malformed JSON in primary file -> must NOT silently overwrite
        val primary = File(dir, "pantry_cards_store.json")
        val malformed = "{not valid json!!!"
        primary.writeText(malformed)
        val corruptLoad = store.loadOrInitialize()
        assertTrue(corruptLoad is StoreLoadResult.Corrupted)
        assertEquals(malformed, store.readRawFileText())

        // Explicit archive & reset saves .corrupt backup before restoring defaults
        store.archiveCorruptAndReset(2000L)
        assertTrue(store.corruptBackupExists())
        assertEquals(3, (store.loadOrInitialize() as StoreLoadResult.Ready).data.cards.size)
    }

    @Test
    fun `unknown json fields survive load edit and save`() {
        val dir = Files.createTempDirectory("pantry_unknown_fields").toFile()
        val raw = """
            {
              "schemaVersion": 1,
              "hasSeededBaseline": true,
              "futureRootTag": "sync-v9",
              "cards": [
                {
                  "id": "c-1",
                  "title": "Black Beans",
                  "quantity": "3 cans",
                  "category": "Canned",
                  "updatedAtMillis": 1000,
                  "futureCardBadge": "organic"
                }
              ],
              "preferences": {
                "compactLayout": false,
                "sortAscending": true,
                "futurePrefTheme": "sage"
              }
            }
        """.trimIndent()
        File(dir, "pantry_cards_store.json").writeText(raw)
        val store = AtomicPantryStore(dir)
        val controller = PantryController(store, variantCode = 10)
        controller.upsertCard("c-1", "Black Beans", "4 cans", "Canned", null, 2000L)

        val reloaded = (store.loadOrInitialize() as StoreLoadResult.Ready).data
        assertEquals("sync-v9", reloaded.extraRootFields["futureRootTag"])
        assertEquals("sage", reloaded.preferences.extraPrefs["futurePrefTheme"])
        assertEquals("organic", reloaded.cards.first().extraFields["futureCardBadge"])
        assertEquals("4 cans", reloaded.cards.first().quantity)
    }

    @Test
    fun `v10 to v11 to v12 forward rollback preserves aisleNote after v12 edits and keeps deletions deleted`() {
        val dir = Files.createTempDirectory("pantry_upgrade_seq").toFile()
        val store = AtomicPantryStore(dir)

        // Step 1: Launch v10, create two distinct cards, edit card-1, delete one created card + card-2, flip sort order
        val v10 = PantryController(store, variantCode = 10)
        v10.upsertCard("card-1", "Rolled Oats", "5 jars", "Dry Goods", null, 100L)
        v10.upsertCard(null, "Buckwheat Honey", "1 jar", "Pantry", null, 101L)
        v10.upsertCard(null, "Temporary Ginger", "2 roots", "Produce", null, 102L)
        val createdTempId = (v10.loadResult as StoreLoadResult.Ready).data.cards
            .first { it.title == "Temporary Ginger" }.id
        v10.deleteCard(createdTempId)
        v10.deleteCard("card-2") // San Marzano Tomatoes deleted
        v10.toggleSortOrder() // sortAscending = false
        val afterV10 = (v10.loadResult as StoreLoadResult.Ready).data
        assertEquals(3, afterV10.cards.size)
        assertFalse(afterV10.preferences.sortAscending)

        // Step 2: Upgrade to v11 (regression), edit survivor and add aisleNote on Buckwheat Honey
        val v11 = PantryController(store, variantCode = 11)
        val honeyV11 = (v11.loadResult as StoreLoadResult.Ready).data.cards.first { it.title == "Buckwheat Honey" }
        v11.upsertCard(
            existingId = honeyV11.id,
            title = "Buckwheat Honey",
            quantity = "1 jar",
            category = "Pantry",
            aisleNoteInput = "Aisle 4 top shelf",
            nowMillis = 200L,
        )

        // Step 3: Upgrade to v12 rescue (same storage dir, no uninstall)
        val v12 = PantryController(store, variantCode = 12)
        val loadedV12 = (v12.loadResult as StoreLoadResult.Ready).data
        assertEquals(3, loadedV12.cards.size)
        assertNull(loadedV12.cards.firstOrNull { it.id == "card-2" })
        assertNull(loadedV12.cards.firstOrNull { it.id == createdTempId })
        assertFalse(loadedV12.preferences.sortAscending)
        // v12 restores deterministic sortAscending=false (Z -> A)
        val visibleInV12 = v12.visibleCards(loadedV12)
        assertEquals(listOf("Rolled Oats", "Olive Oil (Cold Press)", "Buckwheat Honey"), visibleInV12.map { it.title })

        // Edit and re-save Buckwheat Honey in v12, then simulate cold restart via fresh PantryController -> edits + aisleNote survive!
        v12.upsertCard(
            existingId = honeyV11.id,
            title = "Buckwheat Honey",
            quantity = "2 jars",
            category = "Pantry",
            aisleNoteInput = null,
            nowMillis = 300L,
        )
        val restartedV12 = PantryController(AtomicPantryStore(dir), variantCode = 12)
        val finalReload = (restartedV12.loadResult as StoreLoadResult.Ready).data
        val finalHoney = finalReload.cards.first { it.id == honeyV11.id }
        assertEquals("2 jars", finalHoney.quantity)
        assertEquals("Aisle 4 top shelf", finalHoney.aisleNote)
        assertNull(finalReload.cards.firstOrNull { it.id == "card-2" })
        assertNull(finalReload.cards.firstOrNull { it.id == createdTempId })

        // Verify v12 Compose UI renders rescue banner and preserved aisleNote
        composeRule.setContent {
            PantryCardsTheme {
                PantryCardsScreen(
                    store = store,
                    variantCode = 12,
                    variantLabel = "v12 Rescue",
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("pantry_variant_banner").assertIsDisplayed()
        composeRule.onNodeWithText("Buckwheat Honey").assertIsDisplayed()
        composeRule.onNodeWithText("Aisle note: Aisle 4 top shelf").assertIsDisplayed()
    }

    @Test
    @Config(sdk = [36], qualifiers = "w360dp-h640dp", fontScale = 2.0f)
    fun `card editor dialog remains scrollable and reachable at 200 percent font scale`() {
        val dir = Files.createTempDirectory("pantry_dialog_scale").toFile()
        val store = AtomicPantryStore(dir)
        val variantCode = BuildConfig.VARIANT_CODE
        val variantLabel = BuildConfig.VARIANT_LABEL

        composeRule.setContent {
            PantryCardsTheme {
                PantryCardsScreen(
                    store = store,
                    variantCode = variantCode,
                    variantLabel = variantLabel,
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("pantry_add_fab").performClick()
        composeRule.waitForIdle()

        // Exercise every field at 360x640dp and 200% font scale without idle timeout
        composeRule.onNodeWithTag("editor_title_input").performScrollTo().performTextInput("Sea Salt")
        composeRule.onNodeWithTag("editor_quantity_input").performScrollTo().performTextInput("1 tin")
        composeRule.onNodeWithTag("editor_category_input").performScrollTo().performTextClearance()
        composeRule.onNodeWithTag("editor_category_input").performScrollTo().performTextInput("Spices")
        if (variantCode == 11) {
            composeRule.onNodeWithTag("editor_aisle_note_input").performScrollTo().performTextInput("Shelf B")
        }
        composeRule.onNodeWithTag("editor_save_button").performClick()
        composeRule.waitForIdle()

        val savedCard = (store.loadOrInitialize() as StoreLoadResult.Ready).data.cards
            .first { it.title == "Sea Salt" }
        composeRule.onNodeWithText("Sea Salt").assertIsDisplayed()
        composeRule.onNodeWithText("1 tin · Spices").assertIsDisplayed()

        // Reopen the newly saved card and verify every saved value matches
        composeRule.onNodeWithTag("pantry_edit_${savedCard.id}").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("editor_title_input").assertTextContains("Sea Salt")
        composeRule.onNodeWithTag("editor_quantity_input").assertTextContains("1 tin")
        composeRule.onNodeWithTag("editor_category_input").assertTextContains("Spices")
        if (variantCode == 11) {
            composeRule.onNodeWithTag("editor_aisle_note_input").assertTextContains("Shelf B")
        }

        // Edit and tap Cancel -> must preserve prior saved values cleanly
        composeRule.onNodeWithTag("editor_title_input").performScrollTo().performTextClearance()
        composeRule.onNodeWithTag("editor_title_input").performScrollTo().performTextInput("Unsaved Change")
        composeRule.onNodeWithTag("editor_cancel_button").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Sea Salt").assertIsDisplayed()
        val afterCancel = (store.loadOrInitialize() as StoreLoadResult.Ready).data.cards
            .first { it.id == savedCard.id }
        assertEquals("Sea Salt", afterCancel.title)
        assertEquals("1 tin", afterCancel.quantity)
        assertEquals("Spices", afterCancel.category)
        if (variantCode == 11) {
            assertEquals("Shelf B", afterCancel.aisleNote)
        }
    }
}
