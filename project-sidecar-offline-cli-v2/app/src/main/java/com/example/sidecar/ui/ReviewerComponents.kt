package com.example.sidecar.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.sidecar.core.StageSummary
import com.example.sidecar.core.ValidationOutcome
import com.example.ui.theme.HoldRed
import com.example.ui.theme.HoldRedContainerDark
import com.example.ui.theme.HoldRedContainerLight
import com.example.ui.theme.HoldRedOnDark
import com.example.ui.theme.PassGreen
import com.example.ui.theme.PassGreenContainerDark
import com.example.ui.theme.PassGreenContainerLight
import com.example.ui.theme.PassGreenOnDark

@Composable
fun VerdictSummaryCard(outcome: ValidationOutcome, modifier: Modifier = Modifier) {
  val dark = isSystemInDarkTheme()
  val isPass = outcome is ValidationOutcome.Pass
  val container =
    when {
      isPass && dark -> PassGreenContainerDark
      isPass -> PassGreenContainerLight
      dark -> HoldRedContainerDark
      else -> HoldRedContainerLight
    }
  val accent =
    when {
      isPass && dark -> PassGreenOnDark
      isPass -> PassGreen
      dark -> HoldRedOnDark
      else -> HoldRed
    }

  Card(
    modifier =
      modifier
        .fillMaxWidth()
        .testTag("verdict_card")
        .semantics(mergeDescendants = true) {},
    colors = CardDefaults.cardColors(containerColor = container),
    border = BorderStroke(1.dp, accent.copy(alpha = 0.4f)),
  ) {
    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Icon(
          imageVector = if (isPass) Icons.Filled.CheckCircle else Icons.Filled.Warning,
          contentDescription =
            stringResource(if (isPass) R.string.pass_icon_desc else R.string.hold_icon_desc),
          tint = accent,
          modifier = Modifier.size(24.dp),
        )
        Text(
          text =
            when (outcome) {
              is ValidationOutcome.Pass -> "PASS · files=${outcome.files}"
              is ValidationOutcome.Hold -> "HOLD · ${outcome.code} at ${outcome.at}"
            },
          style = MaterialTheme.typography.titleMedium,
          color = accent,
          modifier = Modifier.weight(1f).testTag("verdict_status_text"),
        )
      }

      if (outcome is ValidationOutcome.Hold) {
        Text(
          text = outcome.remedy,
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurface,
          modifier = Modifier.testTag("hold_remedy_text"),
        )
      }

      Surface(
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
        shape = MaterialTheme.shapes.small,
      ) {
        Text(
          text = outcome.compactJson,
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.onSurface,
          modifier = Modifier.fillMaxWidth().padding(10.dp).testTag("verdict_json_text"),
        )
      }
    }
  }
}

@Composable
fun StageRowCard(
  index: Int,
  stage: StageSummary,
  selected: Boolean,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Card(
    modifier =
      modifier
        .fillMaxWidth()
        .defaultMinSize(minHeight = 56.dp)
        .testTag("stage_card_${stage.stage}")
        .semantics(mergeDescendants = true) {
          contentDescription =
            "Stage ${index + 1} ${stage.stage}, version ${stage.versionCode}, ${stage.expectedBytes} bytes"
        }
        .clickable(onClick = onClick),
    colors =
      CardDefaults.cardColors(
        containerColor =
          if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
          else MaterialTheme.colorScheme.surfaceVariant,
      ),
    border =
      if (selected) BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
      else null,
  ) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
          text = "${index + 1}. ${stage.stage.uppercase()} · v${stage.versionCode}",
          style = MaterialTheme.typography.titleMedium,
        )
        Text(
          text =
            "plan=${stage.expectedBytes}B · sha=${stage.expectedSha256.take(12)}…",
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (stage.measuredBytes != null) {
          Text(
            text = "file=${stage.measuredBytes}B · sig=${stage.signatureReport ?: "-"}",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
          )
        }
      }
      Spacer(modifier = Modifier.width(8.dp))
      Icon(
        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
        contentDescription = stringResource(R.string.stage_icon_desc),
        modifier = Modifier.size(24.dp),
      )
    }
  }
}

@Composable
fun StageDetailPanel(
  stage: StageSummary,
  showBackButton: Boolean,
  onBack: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Column(
    modifier = modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    Row(verticalAlignment = Alignment.CenterVertically) {
      if (showBackButton) {
        IconButton(
          onClick = onBack,
          modifier = Modifier.testTag("stage_detail_back_button"),
        ) {
          Icon(
            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
            contentDescription = stringResource(R.string.back_nav_desc),
          )
        }
      }
      Text(
        text = "Stage Detail · ${stage.stage.uppercase()}",
        style = MaterialTheme.typography.headlineSmall,
        modifier = Modifier.weight(1f).semantics { heading() }.testTag("stage_detail_title"),
      )
    }

    HorizontalDivider()

    DetailField("Version code", stage.versionCode.toString())
    DetailField("Revision", stage.revision)
    DetailField("Pinned bytes", stage.expectedBytes.toString())
    DetailField("Pinned SHA-256", stage.expectedSha256)
    DetailField("Expected state SHA-256", stage.stateSha256)
    DetailField("Observed at", stage.observedAt ?: "not evaluated")
    DetailField("Previous SHA-256", stage.previousSha256 ?: "null (initial stage)")
    DetailField("Signature report", stage.signatureReport ?: "not evaluated")
    DetailField("In-place", stage.inPlace?.toString() ?: "null (baseline)")
    DetailField("Before state SHA-256", stage.beforeSha256 ?: "null (baseline)")
    DetailField("Restored state SHA-256", stage.restoredSha256 ?: "null (baseline)")
    DetailField("Reopened state SHA-256", stage.reopenedSha256 ?: "not evaluated")
    if (stage.measuredBytes != null) {
      DetailField("Measured local file bytes", stage.measuredBytes.toString())
      DetailField("Measured local file SHA-256", stage.measuredSha256 ?: "-")
    }
  }
}

@Composable
private fun DetailField(label: String, value: String) {
  Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
    Text(
      text = label,
      style = MaterialTheme.typography.bodyMedium,
      fontWeight = FontWeight.SemiBold,
      color = MaterialTheme.colorScheme.primary,
    )
    Text(
      text = value,
      style = MaterialTheme.typography.labelMedium,
      fontFamily = FontFamily.Monospace,
      color = MaterialTheme.colorScheme.onSurface,
    )
  }
}

@Composable
fun CustomInputEditorPanel(
  asOfInput: String,
  customReceiptsText: String,
  onAsOfChange: (String) -> Unit,
  onReceiptsChange: (String) -> Unit,
  onSimulateInterrupted: () -> Unit,
  onRestoreReceipts: () -> Unit,
  onClose: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Column(
    modifier =
      modifier
        .fillMaxWidth()
        .imePadding()
        .verticalScroll(rememberScrollState())
        .padding(16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    Row(verticalAlignment = Alignment.CenterVertically) {
      IconButton(onClick = onClose, modifier = Modifier.testTag("editor_back_button")) {
        Icon(
          imageVector = Icons.AutoMirrored.Filled.ArrowBack,
          contentDescription = stringResource(R.string.back_nav_desc),
        )
      }
      Text(
        text = "Evaluation Time & Receipt Draft",
        style = MaterialTheme.typography.headlineSmall,
        modifier = Modifier.weight(1f).semantics { heading() },
      )
    }

    OutlinedTextField(
      value = asOfInput,
      onValueChange = onAsOfChange,
      label = { Text("--as-of UTC instant (YYYY-MM-DDTHH:MM:SSZ)") },
      singleLine = true,
      modifier = Modifier.fillMaxWidth().testTag("as_of_input"),
    )

    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      OutlinedButton(
        onClick = onSimulateInterrupted,
        modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp).testTag("simulate_interrupted_button"),
      ) {
        Text("Simulate Truncated")
      }
      Button(
        onClick = onRestoreReceipts,
        modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp).testTag("restore_receipts_button"),
      ) {
        Text("Restore Complete")
      }
    }

    OutlinedTextField(
      value = customReceiptsText,
      onValueChange = onReceiptsChange,
      label = { Text("Receipts JSON payload (ephemeral, <= 1 MiB)") },
      minLines = 6,
      maxLines = 12,
      textStyle = MaterialTheme.typography.labelMedium,
      modifier = Modifier.fillMaxWidth().testTag("receipts_input"),
    )

    Spacer(modifier = Modifier.height(4.dp))
    Button(
      onClick = onClose,
      modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).testTag("close_editor_button"),
    ) {
      Text("Done · Back to Verdict")
    }
  }
}
