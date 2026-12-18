package com.example.sidecar.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.sidecar.core.StageSummary
import com.example.sidecar.core.ValidationOutcome
import com.example.sidecar.fixtures.EvidenceInputMode
import com.example.sidecar.fixtures.ScenarioPreset

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SidecarReviewerScreen(
    uiState: ReviewerUiState,
    onSelectInputMode: (EvidenceInputMode) -> Unit,
    onSelectPreset: (ScenarioPreset) -> Unit,
    onUpdateExternalPlan: (String) -> Unit,
    onUpdateExternalReceipts: (String) -> Unit,
    onUpdateExternalStageArtifact: (String, String) -> Unit,
    onApplyExternalPaths: (String, String, String) -> Unit,
    onToggleArtifacts: (Boolean) -> Unit,
    onSelectStage: (Int?) -> Unit,
    onOpenEditor: (Boolean) -> Unit,
    onAsOfChange: (String) -> Unit,
    onReceiptsChange: (String) -> Unit,
    onSimulateInterrupted: () -> Unit,
    onRestoreReceipts: () -> Unit,
    onExitReviewer: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    var pendingSafStage by remember { mutableStateOf<String?>(null) }

    val planPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) onUpdateExternalPlan(uri.toString())
    }
    val receiptsPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) onUpdateExternalReceipts(uri.toString())
    }
    val stagePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val stage = pendingSafStage
        pendingSafStage = null
        if (uri != null && stage != null) {
            onUpdateExternalStageArtifact(stage, uri.toString())
        }
    }

    BackHandler(enabled = uiState.isEditorOpen || uiState.selectedStage != null || onExitReviewer != null) {
        when {
            uiState.isEditorOpen -> onOpenEditor(false)
            uiState.selectedStage != null -> onSelectStage(null)
            onExitReviewer != null -> onExitReviewer()
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface,
                ),
                navigationIcon = {
                    if (onExitReviewer != null) {
                        IconButton(
                            onClick = onExitReviewer,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("reviewer_exit_button"),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(R.string.back_nav_desc),
                            )
                        }
                    } else {
                        Icon(
                            imageVector = Icons.Filled.Shield,
                            contentDescription = stringResource(R.string.offline_badge_label),
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(start = 16.dp, end = 4.dp),
                        )
                    }
                },
                title = {
                    Column {
                        Text(
                            text = stringResource(R.string.reviewer_title),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            text = stringResource(R.string.offline_badge_label),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = { onOpenEditor(!uiState.isEditorOpen) },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("top_edit_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Edit,
                            contentDescription = stringResource(R.string.edit_input_label),
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            val isWide = maxWidth >= 700.dp
            val stages = when (val o = uiState.outcome) {
                is ValidationOutcome.Pass -> o.stages
                is ValidationOutcome.Hold -> o.stages
            }

            if (isWide) {
                Row(modifier = Modifier.fillMaxSize()) {
                    OverviewPane(
                        uiState = uiState,
                        stages = stages,
                        onSelectInputMode = onSelectInputMode,
                        onSelectPreset = onSelectPreset,
                        onPickPlanSaf = { planPicker.launch(arrayOf("application/json", "*/*")) },
                        onPickReceiptsSaf = { receiptsPicker.launch(arrayOf("application/json", "*/*")) },
                        onPickStageSaf = { stage ->
                            pendingSafStage = stage
                            stagePicker.launch(arrayOf("application/octet-stream", "*/*"))
                        },
                        onApplyLocalPaths = onApplyExternalPaths,
                        onToggleArtifacts = onToggleArtifacts,
                        onSelectStage = onSelectStage,
                        onOpenEditor = { onOpenEditor(true) },
                        modifier = Modifier.weight(1f),
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxSize(),
                    ) {
                        when {
                            uiState.isEditorOpen -> {
                                CustomInputEditorPanel(
                                    asOfInput = uiState.asOfInput,
                                    customReceiptsText = uiState.customReceiptsOverride ?: uiState.baselineReceiptsPreview,
                                    outcome = uiState.outcome,
                                    onAsOfChange = onAsOfChange,
                                    onReceiptsChange = onReceiptsChange,
                                    onSimulateInterrupted = onSimulateInterrupted,
                                    onRestoreReceipts = onRestoreReceipts,
                                    onClose = { onOpenEditor(false) },
                                )
                            }
                            uiState.selectedStage != null -> {
                                StageDetailPanel(
                                    stage = uiState.selectedStage!!,
                                    showBackButton = false,
                                    onBack = { onSelectStage(null) },
                                )
                            }
                            stages.isNotEmpty() -> {
                                StageDetailPanel(
                                    stage = stages.first(),
                                    showBackButton = false,
                                    onBack = {},
                                )
                            }
                            else -> EmptyDetailNotice()
                        }
                    }
                }
            } else {
                when {
                    uiState.isEditorOpen -> {
                        CustomInputEditorPanel(
                            asOfInput = uiState.asOfInput,
                            customReceiptsText = uiState.customReceiptsOverride ?: uiState.baselineReceiptsPreview,
                            outcome = uiState.outcome,
                            onAsOfChange = onAsOfChange,
                            onReceiptsChange = onReceiptsChange,
                            onSimulateInterrupted = onSimulateInterrupted,
                            onRestoreReceipts = onRestoreReceipts,
                            onClose = { onOpenEditor(false) },
                        )
                    }
                    uiState.selectedStage != null -> {
                        StageDetailPanel(
                            stage = uiState.selectedStage!!,
                            showBackButton = true,
                            onBack = { onSelectStage(null) },
                        )
                    }
                    else -> {
                        OverviewPane(
                            uiState = uiState,
                            stages = stages,
                            onSelectInputMode = onSelectInputMode,
                            onSelectPreset = onSelectPreset,
                            onPickPlanSaf = { planPicker.launch(arrayOf("application/json", "*/*")) },
                            onPickReceiptsSaf = { receiptsPicker.launch(arrayOf("application/json", "*/*")) },
                            onPickStageSaf = { stage ->
                                pendingSafStage = stage
                                stagePicker.launch(arrayOf("application/octet-stream", "*/*"))
                            },
                            onApplyLocalPaths = onApplyExternalPaths,
                            onToggleArtifacts = onToggleArtifacts,
                            onSelectStage = onSelectStage,
                            onOpenEditor = { onOpenEditor(true) },
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OverviewPane(
    uiState: ReviewerUiState,
    stages: List<StageSummary>,
    onSelectInputMode: (EvidenceInputMode) -> Unit,
    onSelectPreset: (ScenarioPreset) -> Unit,
    onPickPlanSaf: () -> Unit,
    onPickReceiptsSaf: () -> Unit,
    onPickStageSaf: (String) -> Unit,
    onApplyLocalPaths: (String, String, String) -> Unit,
    onToggleArtifacts: (Boolean) -> Unit,
    onSelectStage: (Int?) -> Unit,
    onOpenEditor: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        VerdictSummaryCard(
            outcome = uiState.outcome,
            isValidating = uiState.isValidating,
        )

        if (uiState.availablePresets.isNotEmpty()) {
            Text(
                text = "Evidence Source",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() },
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                EvidenceInputMode.entries.forEach { mode ->
                    FilterChip(
                        selected = uiState.inputMode == mode,
                        onClick = { onSelectInputMode(mode) },
                        label = { Text(mode.label) },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("input_mode_${mode.name.lowercase()}"),
                    )
                }
            }
        }

        if (uiState.inputMode == EvidenceInputMode.PRESET && uiState.availablePresets.isNotEmpty()) {
            Text(
                text = "Fictional Scenarios (Debug Only)",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() },
            )
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (preset in uiState.availablePresets) {
                    FilterChip(
                        selected = uiState.selectedPreset?.id == preset.id,
                        onClick = { onSelectPreset(preset) },
                        label = { Text(preset.title) },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("scenario_${preset.id}"),
                    )
                }
            }
        } else {
            ExternalEvidenceCard(
                selection = uiState.externalSelection,
                planLabel = uiState.externalPlanLabel,
                receiptsLabel = uiState.externalReceiptsLabel,
                onPickPlanSaf = onPickPlanSaf,
                onPickReceiptsSaf = onPickReceiptsSaf,
                onPickStageSaf = onPickStageSaf,
                onApplyLocalPaths = onApplyLocalPaths,
            )
        }

        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant,
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier
                .fillMaxWidth()
                .minimumInteractiveComponentSize()
                .defaultMinSize(minHeight = 52.dp)
                .clickable(role = Role.Switch) { onToggleArtifacts(!uiState.checkArtifacts) }
                .testTag("verify_artifacts_row"),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.verify_artifacts_label),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Text(
                        text = "as-of ${uiState.asOfInput}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Switch(
                    checked = uiState.checkArtifacts,
                    onCheckedChange = null,
                    modifier = Modifier.testTag("verify_artifacts_switch"),
                )
            }
        }

        OutlinedButton(
            onClick = onOpenEditor,
            modifier = Modifier
                .fillMaxWidth()
                .minimumInteractiveComponentSize()
                .defaultMinSize(minHeight = 48.dp)
                .testTag("open_editor_button"),
        ) {
            Text("Adjust UTC Clock / Simulate Interrupted Receipt")
        }

        if (stages.isNotEmpty()) {
            Text(
                text = "Release Stages (Tap to Inspect)",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() },
            )
            for ((idx, stage) in stages.withIndex()) {
                StageRowCard(
                    index = idx,
                    stage = stage,
                    selected = uiState.selectedStageIndex == idx,
                    onClick = { onSelectStage(idx) },
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
    }
}

@Composable
private fun EmptyDetailNotice() {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "Fix structural HOLD errors in the receipt draft to inspect stage details.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
