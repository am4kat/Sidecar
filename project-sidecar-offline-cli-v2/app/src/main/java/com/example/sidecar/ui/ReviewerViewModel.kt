package com.example.sidecar.ui

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.sidecar.core.SidecarValidator
import com.example.sidecar.core.StageSummary
import com.example.sidecar.core.ValidationOutcome
import com.example.sidecar.fixtures.FixtureDataSource
import com.example.sidecar.fixtures.OfflineAssetFixtureSource
import com.example.sidecar.fixtures.OfflineFixtureScenario
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class ReviewerUiState(
  val scenario: OfflineFixtureScenario,
  val checkArtifacts: Boolean,
  val asOfInput: String,
  val customReceiptsOverride: String?,
  val selectedStageIndex: Int?,
  val isEditorOpen: Boolean,
  val outcome: ValidationOutcome,
  val baselineReceiptsPreview: String,
) {
  val selectedStage: StageSummary?
    get() = selectedStageIndex?.let { idx ->
      val list = when (outcome) {
        is ValidationOutcome.Pass -> outcome.stages
        is ValidationOutcome.Hold -> outcome.stages
      }
      list.getOrNull(idx)
    }
}

/**
 * ViewModel preserving reviewer state across rotation and process recreation via SavedStateHandle.
 */
class ReviewerViewModel(
  private val savedStateHandle: SavedStateHandle,
  private val fixtureSource: FixtureDataSource,
) : ViewModel() {

  private val _uiState = MutableStateFlow(evaluateFromSavedState())
  val uiState: StateFlow<ReviewerUiState> = _uiState.asStateFlow()

  fun selectScenario(scenario: OfflineFixtureScenario) {
    savedStateHandle[KEY_SCENARIO] = scenario.id
    savedStateHandle[KEY_CHECK_FILES] = scenario.defaultCheckFiles
    savedStateHandle[KEY_AS_OF] = scenario.defaultAsOfUtc
    savedStateHandle[KEY_CUSTOM_RECEIPTS] = null
    savedStateHandle[KEY_STAGE_INDEX] = null
    savedStateHandle[KEY_EDITOR_OPEN] = false
    recompute()
  }

  fun setCheckArtifacts(enabled: Boolean) {
    savedStateHandle[KEY_CHECK_FILES] = enabled
    recompute()
  }

  fun updateAsOf(value: String) {
    savedStateHandle[KEY_AS_OF] = value
    recompute()
  }

  fun updateCustomReceipts(value: String?) {
    savedStateHandle[KEY_CUSTOM_RECEIPTS] = value?.takeIf { it.isNotEmpty() }
    recompute()
  }

  fun simulateInterruptedReceipts() {
    val scenario = OfflineFixtureScenario.byId(savedStateHandle[KEY_SCENARIO])
    val fullText = fixtureSource.readReceiptsBytes(scenario).toString(Charsets.UTF_8)
    val truncated = fullText.substring(0, (fullText.length / 2).coerceAtLeast(16))
    savedStateHandle[KEY_CUSTOM_RECEIPTS] = truncated
    recompute()
  }

  fun restoreScenarioReceipts() {
    savedStateHandle[KEY_CUSTOM_RECEIPTS] = null
    recompute()
  }

  fun selectStage(index: Int?) {
    savedStateHandle[KEY_STAGE_INDEX] = index
    recompute()
  }

  fun setEditorOpen(open: Boolean) {
    savedStateHandle[KEY_EDITOR_OPEN] = open
    recompute()
  }

  private fun recompute() {
    _uiState.value = evaluateFromSavedState()
  }

  private fun evaluateFromSavedState(): ReviewerUiState {
    val scenario = OfflineFixtureScenario.byId(savedStateHandle[KEY_SCENARIO])
    val checkFiles = savedStateHandle.get<Boolean>(KEY_CHECK_FILES) ?: scenario.defaultCheckFiles
    val asOf = savedStateHandle.get<String>(KEY_AS_OF) ?: scenario.defaultAsOfUtc
    val customReceipts = savedStateHandle.get<String>(KEY_CUSTOM_RECEIPTS)
    val selectedStageIndex = savedStateHandle.get<Int>(KEY_STAGE_INDEX)
    val isEditorOpen = savedStateHandle.get<Boolean>(KEY_EDITOR_OPEN) ?: false

    val planBytes = fixtureSource.readPlanBytes(scenario)
    val defaultReceiptsBytes = fixtureSource.readReceiptsBytes(scenario)
    val activeReceiptsBytes = customReceipts?.toByteArray(Charsets.UTF_8) ?: defaultReceiptsBytes
    val reader = if (checkFiles) fixtureSource.artifactReader(scenario) else null

    val outcome = SidecarValidator.validate(
      planBytes = planBytes,
      receiptsBytes = activeReceiptsBytes,
      asOfUtc = asOf,
      artifactReader = reader,
    )

    return ReviewerUiState(
      scenario = scenario,
      checkArtifacts = checkFiles,
      asOfInput = asOf,
      customReceiptsOverride = customReceipts,
      selectedStageIndex = selectedStageIndex,
      isEditorOpen = isEditorOpen,
      outcome = outcome,
      baselineReceiptsPreview = defaultReceiptsBytes.toString(Charsets.UTF_8),
    )
  }

  companion object {
    private const val KEY_SCENARIO = "scenario_id"
    private const val KEY_CHECK_FILES = "check_files"
    private const val KEY_AS_OF = "as_of_utc"
    private const val KEY_CUSTOM_RECEIPTS = "custom_receipts"
    private const val KEY_STAGE_INDEX = "stage_index"
    private const val KEY_EDITOR_OPEN = "editor_open"

    fun factory(fixtureSourceOverride: FixtureDataSource? = null): ViewModelProvider.Factory =
      viewModelFactory {
        initializer {
          val app =
            this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY]
              ?: error("Application missing")
          val source = fixtureSourceOverride ?: OfflineAssetFixtureSource(app.applicationContext)
          ReviewerViewModel(createSavedStateHandle(), source)
        }
      }
  }
}
