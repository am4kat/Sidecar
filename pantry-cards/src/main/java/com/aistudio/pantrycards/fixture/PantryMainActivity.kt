package com.aistudio.pantrycards.fixture

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.SortByAlpha
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.aistudio.pantrycards.fixture.data.AtomicPantryStore
import com.aistudio.pantrycards.fixture.data.PantryCard
import com.aistudio.pantrycards.fixture.data.PantryPreferences
import com.aistudio.pantrycards.fixture.data.PantryStoreData
import com.aistudio.pantrycards.fixture.data.StoreLoadResult
import com.aistudio.pantrycards.fixture.ui.PantryCardsTheme
import com.aistudio.pantrycards.fixture.ui.PantryMono
import java.util.UUID

class PantryMainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val store = AtomicPantryStore(filesDir)
        setContent {
            PantryCardsTheme {
                PantryCardsScreen(
                    store = store,
                    variantCode = BuildConfig.VARIANT_CODE,
                    variantLabel = BuildConfig.VARIANT_LABEL,
                )
            }
        }
    }
}

/**
 * Shared stateful controller logic extracted cleanly so both the live Activity
 * and Robolectric upgrade tests can verify v10 -> v11 -> v12 transitions deterministically.
 */
class PantryController(
    private val store: AtomicPantryStore,
    val variantCode: Int,
) {
    var loadResult: StoreLoadResult by mutableStateOf(store.loadOrInitialize())
        private set

    fun visibleCards(data: PantryStoreData): List<PantryCard> {
        // v11 introduces a simulated regression: scrambled reverse-length order ignoring sortAscending.
        return if (variantCode == 11) {
            data.cards.sortedByDescending { it.title.length }
        } else {
            if (data.preferences.sortAscending) {
                data.cards.sortedBy { it.title.lowercase() }
            } else {
                data.cards.sortedByDescending { it.title.lowercase() }
            }
        }
    }

    fun upsertCard(
        existingId: String?,
        title: String,
        quantity: String,
        category: String,
        aisleNoteInput: String?,
        nowMillis: Long = System.currentTimeMillis(),
    ) {
        val current = (loadResult as? StoreLoadResult.Ready)?.data ?: return
        val existing = existingId?.let { id -> current.cards.firstOrNull { it.id == id } }
        val updatedCard = if (existing != null) {
            // Preserve unknown extraFields AND preserve v11 aisleNote during v12 edits!
            existing.copy(
                title = title.trim(),
                quantity = quantity.trim(),
                category = category.trim(),
                updatedAtMillis = nowMillis,
                aisleNote = if (variantCode == 11) {
                    aisleNoteInput?.trim()?.ifEmpty { null }
                } else {
                    existing.aisleNote
                },
            )
        } else {
            PantryCard(
                id = "card-${UUID.randomUUID().toString().take(8)}",
                title = title.trim(),
                quantity = quantity.trim(),
                category = category.trim(),
                updatedAtMillis = nowMillis,
                aisleNote = if (variantCode == 11) aisleNoteInput?.trim()?.ifEmpty { null } else null,
            )
        }
        val nextCards = if (existing != null) {
            current.cards.map { if (it.id == existing.id) updatedCard else it }
        } else {
            current.cards + updatedCard
        }
        val nextData = current.copy(cards = nextCards)
        store.saveAtomically(nextData)
        loadResult = StoreLoadResult.Ready(nextData)
    }

    fun deleteCard(cardId: String) {
        val current = (loadResult as? StoreLoadResult.Ready)?.data ?: return
        val nextData = current.copy(cards = current.cards.filterNot { it.id == cardId })
        store.saveAtomically(nextData)
        loadResult = StoreLoadResult.Ready(nextData)
    }

    fun toggleSortOrder() {
        val current = (loadResult as? StoreLoadResult.Ready)?.data ?: return
        val nextPrefs = current.preferences.copy(sortAscending = !current.preferences.sortAscending)
        val nextData = current.copy(preferences = nextPrefs)
        store.saveAtomically(nextData)
        loadResult = StoreLoadResult.Ready(nextData)
    }

    fun archiveCorruptAndReset() {
        val fresh = store.archiveCorruptAndReset()
        loadResult = StoreLoadResult.Ready(fresh)
    }
}

private data class EditorDraft(
    val isOpen: Boolean = false,
    val editingCardId: String? = null,
    val title: String = "",
    val quantity: String = "",
    val category: String = "Dry Goods",
    val aisleNote: String = "",
    val preservedAisleNote: String? = null,
)

private val EditorDraftSaver = listSaver<EditorDraft, Any?>(
    save = { draft ->
        listOf(
            draft.isOpen,
            draft.editingCardId,
            draft.title,
            draft.quantity,
            draft.category,
            draft.aisleNote,
            draft.preservedAisleNote,
        )
    },
    restore = { raw ->
        EditorDraft(
            isOpen = raw[0] as Boolean,
            editingCardId = raw[1] as String?,
            title = raw[2] as String,
            quantity = raw[3] as String,
            category = raw[4] as String,
            aisleNote = raw[5] as String,
            preservedAisleNote = raw[6] as String?,
        )
    },
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PantryCardsScreen(
    store: AtomicPantryStore,
    variantCode: Int,
    variantLabel: String,
) {
    val controller = remember(store, variantCode) { PantryController(store, variantCode) }
    var editorDraft by rememberSaveable(stateSaver = EditorDraftSaver) { mutableStateOf(EditorDraft()) }

    val state = controller.loadResult

    if (editorDraft.isOpen) {
        CardEditorDialog(
            draft = editorDraft,
            showAisleNoteField = variantCode == 11,
            onDraftChange = { editorDraft = it },
            onDismiss = { editorDraft = EditorDraft() },
            onSave = {
                controller.upsertCard(
                    existingId = editorDraft.editingCardId,
                    title = editorDraft.title,
                    quantity = editorDraft.quantity,
                    category = editorDraft.category,
                    aisleNoteInput = editorDraft.aisleNote,
                )
                editorDraft = EditorDraft()
            },
        )
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Pantry Cards", style = MaterialTheme.typography.titleLarge)
                        Text(
                            text = "code=$variantCode · $variantLabel",
                            style = androidx.compose.ui.text.TextStyle(
                                fontFamily = PantryMono,
                                fontSize = MaterialTheme.typography.bodySmall.fontSize,
                            ),
                            color = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.testTag("pantry_version_label"),
                        )
                    }
                },
                actions = {
                    if (state is StoreLoadResult.Ready) {
                        val sortStateText = if (variantCode == 11) {
                            "v11 regression sort active"
                        } else if (state.data.preferences.sortAscending) {
                            "Sorted A to Z"
                        } else {
                            "Sorted Z to A"
                        }
                        IconButton(
                            onClick = controller::toggleSortOrder,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                                .semantics { stateDescription = sortStateText }
                                .testTag("pantry_sort_button"),
                        ) {
                            Icon(Icons.Outlined.SortByAlpha, contentDescription = "Toggle sort order")
                        }
                    }
                },
            )
        },
        floatingActionButton = {
            if (state is StoreLoadResult.Ready) {
                FloatingActionButton(
                    onClick = {
                        editorDraft = EditorDraft(
                            isOpen = true,
                            editingCardId = null,
                            title = "",
                            quantity = "",
                            category = "Dry Goods",
                            aisleNote = "",
                            preservedAisleNote = null,
                        )
                    },
                    modifier = Modifier.testTag("pantry_add_fab"),
                ) {
                    Icon(Icons.Outlined.Add, contentDescription = "Add pantry card")
                }
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
        ) {
            VariantBanner(variantCode = variantCode)

            when (state) {
                is StoreLoadResult.Corrupted -> {
                    CorruptedStoreBanner(
                        reason = state.reason,
                        rawPreview = state.rawPreview,
                        onArchiveAndReset = controller::archiveCorruptAndReset,
                    )
                }
                is StoreLoadResult.Ready -> {
                    val cards = controller.visibleCards(state.data)
                    if (cards.isEmpty()) {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 16.dp)
                                .testTag("pantry_empty_state"),
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        ) {
                            Column(
                                modifier = Modifier.padding(20.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text("Your pantry list is empty", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    text = "All cards were removed by you. Empty lists are never silently reseeded.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(if (variantCode == 11) 6.dp else 12.dp),
                        ) {
                            items(cards, key = { it.id }) { card ->
                                PantryCardItem(
                                    card = card,
                                    crampedRegression = variantCode == 11,
                                    onEdit = {
                                        editorDraft = EditorDraft(
                                            isOpen = true,
                                            editingCardId = card.id,
                                            title = card.title,
                                            quantity = card.quantity,
                                            category = card.category,
                                            aisleNote = card.aisleNote ?: "",
                                            preservedAisleNote = card.aisleNote,
                                        )
                                    },
                                    onDelete = { controller.deleteCard(card.id) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VariantBanner(variantCode: Int) {
    val (bg, fg, text) = when (variantCode) {
        11 -> Triple(
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.onErrorContainer,
            "v11 Regression Active: scrambled card order & cramped layout (aisleNote persisted).",
        )
        12 -> Triple(
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.onPrimaryContainer,
            "v12 Forward-Rollback Rescue: v10 layout & sort restored; v11 records, edits, deletions, and aisleNote preserved.",
        )
        else -> Triple(
            MaterialTheme.colorScheme.surfaceContainerLow,
            MaterialTheme.colorScheme.onSurfaceVariant,
            "v10 Known-Good Baseline: deterministic alphabetical sort & atomic storage.",
        )
    }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .testTag("pantry_variant_banner"),
        shape = MaterialTheme.shapes.small,
        color = bg,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = fg,
            modifier = Modifier.padding(12.dp),
        )
    }
}

@Composable
private fun CorruptedStoreBanner(
    reason: String,
    rawPreview: String,
    onArchiveAndReset: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 16.dp)
            .testTag("pantry_corruption_banner"),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.errorContainer,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Outlined.WarningAmber,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onErrorContainer,
                )
                Text(
                    text = "Saved data needs recovery",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
            }
            Text(
                text = "Corrupt JSON detected ($reason). Your existing file was NOT overwritten.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
            if (rawPreview.isNotEmpty()) {
                Text(
                    text = rawPreview,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
            }
            Button(
                onClick = onArchiveAndReset,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("pantry_archive_reset_button"),
            ) {
                Text("Archive Corrupt Copy & Reset")
            }
        }
    }
}

@Composable
private fun PantryCardItem(
    card: PantryCard,
    crampedRegression: Boolean,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("pantry_card_${card.id}"),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(if (crampedRegression) 8.dp else 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = card.title,
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    text = "${card.quantity} · ${card.category}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (!card.aisleNote.isNullOrBlank()) {
                    Text(
                        text = "Aisle note: ${card.aisleNote}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            Row {
                IconButton(
                    onClick = onEdit,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                        .testTag("pantry_edit_${card.id}"),
                ) {
                    Icon(Icons.Outlined.Edit, contentDescription = "Edit ${card.title}")
                }
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                        .testTag("pantry_delete_${card.id}"),
                ) {
                    Icon(Icons.Outlined.Delete, contentDescription = "Delete ${card.title}")
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CardEditorDialog(
    draft: EditorDraft,
    showAisleNoteField: Boolean,
    onDraftChange: (EditorDraft) -> Unit,
    onDismiss: () -> Unit,
    onSave: () -> Unit,
) {
    val dialogTitle = if (draft.editingCardId == null) "Add pantry card" else "Edit pantry card"
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp)
                .widthIn(max = 440.dp)
                .heightIn(max = 560.dp)
                .imePadding()
                .semantics { paneTitle = dialogTitle }
                .testTag("pantry_editor_dialog"),
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 6.dp,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = dialogTitle,
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.semantics { heading() },
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                        .testTag("pantry_editor_scroll_container"),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedTextField(
                        value = draft.title,
                        onValueChange = { onDraftChange(draft.copy(title = it)) },
                        label = { Text("Item title") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("editor_title_input"),
                    )
                    OutlinedTextField(
                        value = draft.quantity,
                        onValueChange = { onDraftChange(draft.copy(quantity = it)) },
                        label = { Text("Quantity") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("editor_quantity_input"),
                    )
                    OutlinedTextField(
                        value = draft.category,
                        onValueChange = { onDraftChange(draft.copy(category = it)) },
                        label = { Text("Category") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("editor_category_input"),
                    )
                    if (showAisleNoteField) {
                        OutlinedTextField(
                            value = draft.aisleNote,
                            onValueChange = { onDraftChange(draft.copy(aisleNote = it)) },
                            label = { Text("Aisle note (v11)") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("editor_aisle_note_input"),
                        )
                    } else if (!draft.preservedAisleNote.isNullOrBlank()) {
                        Text(
                            text = "Preserved v11 aisle note: ${draft.preservedAisleNote}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.testTag("editor_preserved_aisle_note"),
                        )
                    }
                }
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .heightIn(min = 48.dp)
                            .testTag("editor_cancel_button"),
                    ) {
                        Text("Cancel", maxLines = 1)
                    }
                    Button(
                        onClick = onSave,
                        enabled = draft.title.isNotBlank() && draft.quantity.isNotBlank(),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .heightIn(min = 48.dp)
                            .testTag("editor_save_button"),
                    ) {
                        Text("Save", maxLines = 1)
                    }
                }
            }
        }
    }
}
