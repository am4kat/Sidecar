package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.sidecar.ui.ReviewerViewModel
import com.example.sidecar.ui.SidecarReviewerScreen
import com.example.ui.theme.MyApplicationTheme

class MainActivity : ComponentActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    setContent {
      MyApplicationTheme {
        val reviewerViewModel: ReviewerViewModel = viewModel(factory = ReviewerViewModel.factory())
        val uiState by reviewerViewModel.uiState.collectAsStateWithLifecycle()
        SidecarReviewerScreen(
          uiState = uiState,
          onSelectScenario = reviewerViewModel::selectScenario,
          onToggleArtifacts = reviewerViewModel::setCheckArtifacts,
          onSelectStage = reviewerViewModel::selectStage,
          onOpenEditor = reviewerViewModel::setEditorOpen,
          onAsOfChange = reviewerViewModel::updateAsOf,
          onReceiptsChange = reviewerViewModel::updateCustomReceipts,
          onSimulateInterrupted = reviewerViewModel::simulateInterruptedReceipts,
          onRestoreReceipts = reviewerViewModel::restoreScenarioReceipts,
        )
      }
    }
  }
}
