package com.example.sidecar.ui

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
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
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.sidecar.core.ValidationOutcome
import com.example.sidecar.fixtures.OfflineFixtureScenario

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SidecarReviewerScreen(
  uiState: ReviewerUiState,
  onSelectScenario: (OfflineFixtureScenario) -> Unit,
  onToggleArtifacts: (Boolean) -> Unit,
  onSelectStage: (Int?) -> Unit,
  onOpenEditor: (Boolean) -> Unit,
  onAsOfChange: (String) -> Unit,
  onReceiptsChange: (String) -> Unit,
  onSimulateInterrupted: () -> Unit,
  onRestoreReceipts: () -> Unit,
  modifier: Modifier = Modifier,
) {
  BackHandler(enabled = uiState.isEditorOpen || uiState.selectedStage != null) {
    if (uiState.isEditorOpen) {
      onOpenEditor(false)
    } else if (uiState.selectedStage != null) {
      onSelectStage(null)
    }
  }

  Scaffold(
    modifier = modifier.fillMaxSize(),
    contentWindowInsets = WindowInsets.safeDrawing,
    topBar = {
      TopAppBar(
        colors =
          TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.surface,
            titleContentColor = MaterialTheme.colorScheme.onSurface,
          ),
        navigationIcon = {
          Icon(
            imageVector = Icons.Filled.Shield,
            contentDescription = stringResource(R.string.offline_badge_label),
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 16.dp, end = 4.dp),
          )
        },
        title = {
          Column {
            Text(
              text = stringResource(R.string.reviewer_title),
              style = MaterialTheme.typography.titleMedium,
            )
            Text(
              text = stringResource(R.string.offline_badge_label),
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        },
        actions = {
          IconButton(
            onClick = { onOpenEditor(!uiState.isEditorOpen) },
            modifier = Modifier.testTag("top_edit_button"),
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
    BoxWithConstraints(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
      val isWide = maxWidth >= 700.dp
      val stages =
        when (val o = uiState.outcome) {
          is ValidationOutcome.Pass -> o.stages
          is ValidationOutcome.Hold -> o.stages
        }

      if (isWide) {
        Row(modifier = Modifier.fillMaxSize()) {
          OverviewPane(
            uiState = uiState,
            stages = stages,
            onSelectScenario = onSelectScenario,
            onToggleArtifacts = onToggleArtifacts,
            onSelectStage = onSelectStage,
            onOpenEditor = { onOpenEditor(true) },
            modifier = Modifier.weight(1f),
          )
          Box(modifier = Modifier.weight(1f).fillMaxSize()) {
            when {
              uiState.isEditorOpen -> {
                CustomInputEditorPanel(
                  asOfInput = uiState.asOfInput,
                  customReceiptsText =
                    uiState.customReceiptsOverride ?: uiState.baselineReceiptsPreview,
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
              else -> {
                EmptyDetailNotice()
              }
            }
          }
        }
      } else {
        when {
          uiState.isEditorOpen -> {
            CustomInputEditorPanel(
              asOfInput = uiState.asOfInput,
              customReceiptsText =
                uiState.customReceiptsOverride ?: uiState.baselineReceiptsPreview,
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
              onSelectScenario = onSelectScenario,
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
  stages: List<com.example.sidecar.core.StageSummary>,
  onSelectScenario: (OfflineFixtureScenario) -> Unit,
  onToggleArtifacts: (Boolean) -> Unit,
  onSelectStage: (Int?) -> Unit,
  onOpenEditor: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Column(
    modifier = modifier.verticalScroll(rememberScrollState()).padding(16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    VerdictSummaryCard(outcome = uiState.outcome)

    Text(
      text = "Fictional Scenarios",
      style = MaterialTheme.typography.titleMedium,
      modifier = Modifier.semantics { heading() },
    )

    FlowRow(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      for (scenario in OfflineFixtureScenario.entries) {
        FilterChip(
          selected = uiState.scenario == scenario,
          onClick = { onSelectScenario(scenario) },
          label = { Text(scenario.title) },
          modifier =
            Modifier.defaultMinSize(minHeight = 48.dp).testTag("scenario_${scenario.id}"),
        )
      }
    }

    Surface(
      color = MaterialTheme.colorScheme.surfaceVariant,
      shape = MaterialTheme.shapes.medium,
      modifier =
        Modifier.fillMaxWidth()
          .defaultMinSize(minHeight = 52.dp)
          .clickable(role = Role.Switch) { onToggleArtifacts(!uiState.checkArtifacts) }
          .testTag("verify_artifacts_row"),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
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
      modifier =
        Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).testTag("open_editor_button"),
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
    modifier = Modifier.fillMaxSize().padding(24.dp),
    contentAlignment = Alignment.Center,
  ) {
    Text(
      text = "Fix structural HOLD errors in the receipt draft to inspect stage details.",
      style = MaterialTheme.typography.bodyLarge,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
  }
}
