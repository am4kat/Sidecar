package com.example.sidecar.ui

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.sidecar.core.SidecarValidator
import com.example.sidecar.core.StageSummary
import com.example.sidecar.core.ValidationOutcome
import com.example.sidecar.fixtures.EvidenceInputMode
import com.example.sidecar.fixtures.ExternalEvidenceSelection
import com.example.sidecar.fixtures.FixtureDataSource
import com.example.sidecar.fixtures.SafAndCanonicalFileDataSource
import com.example.sidecar.fixtures.ScenarioPreset
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class ReviewerUiState(
    val inputMode: EvidenceInputMode,
    val availablePresets: List<ScenarioPreset>,
    val selectedPreset: ScenarioPreset?,
    val externalSelection: ExternalEvidenceSelection,
    val externalPlanLabel: String,
    val externalReceiptsLabel: String,
    val checkArtifacts: Boolean,
    val asOfInput: String,
    val customReceiptsOverride: String?,
    val selectedStageIndex: Int?,
    val isEditorOpen: Boolean,
    val isValidating: Boolean,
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
 * ViewModel preserving reviewer state across rotation and process recreation via [SavedStateHandle]
 * while dispatching stream reads and multi-MB SHA-256 hashing onto [ioDispatcher].
 */
class ReviewerViewModel(
    private val savedStateHandle: SavedStateHandle,
    private val fixtureSource: FixtureDataSource,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {

    private var validationJob: Job? = null
    private var latestRequestId: Long = 0L

    private val _uiState = MutableStateFlow(buildInitialSkeletonState())
    val uiState: StateFlow<ReviewerUiState> = _uiState.asStateFlow()

    init {
        scheduleValidation()
    }

    fun selectInputMode(mode: EvidenceInputMode) {
        val targetMode = if (mode == EvidenceInputMode.PRESET && fixtureSource.presets.isEmpty()) {
            EvidenceInputMode.EXTERNAL
        } else {
            mode
        }
        savedStateHandle[KEY_INPUT_MODE] = targetMode.name
        savedStateHandle[KEY_CUSTOM_RECEIPTS] = null
        savedStateHandle[KEY_STAGE_INDEX] = null
        scheduleValidation()
    }

    fun selectPreset(preset: ScenarioPreset) {
        savedStateHandle[KEY_INPUT_MODE] = EvidenceInputMode.PRESET.name
        savedStateHandle[KEY_PRESET_ID] = preset.id
        savedStateHandle[KEY_CHECK_FILES] = preset.defaultCheckFiles
        savedStateHandle[KEY_AS_OF] = preset.defaultAsOfUtc
        savedStateHandle[KEY_CUSTOM_RECEIPTS] = null
        savedStateHandle[KEY_STAGE_INDEX] = null
        savedStateHandle[KEY_EDITOR_OPEN] = false
        scheduleValidation()
    }

    fun updateExternalPlan(ref: String) {
        savedStateHandle[KEY_INPUT_MODE] = EvidenceInputMode.EXTERNAL.name
        savedStateHandle[KEY_EXT_PLAN_REF] = ref.trim()
        savedStateHandle[KEY_STAGE_INDEX] = null
        scheduleValidation()
    }

    fun updateExternalReceipts(ref: String) {
        savedStateHandle[KEY_INPUT_MODE] = EvidenceInputMode.EXTERNAL.name
        savedStateHandle[KEY_EXT_RECEIPTS_REF] = ref.trim()
        savedStateHandle[KEY_CUSTOM_RECEIPTS] = null
        savedStateHandle[KEY_STAGE_INDEX] = null
        scheduleValidation()
    }

    fun updateExternalArtifactsDir(ref: String) {
        savedStateHandle[KEY_INPUT_MODE] = EvidenceInputMode.EXTERNAL.name
        savedStateHandle[KEY_EXT_ARTIFACTS_DIR] = ref.trim()
        scheduleValidation()
    }

    fun updateExternalStageArtifact(stage: String, ref: String) {
        savedStateHandle[KEY_INPUT_MODE] = EvidenceInputMode.EXTERNAL.name
        savedStateHandle[stageSavedKey(stage)] = ref.trim()
        scheduleValidation()
    }

    fun applyExternalPaths(planRef: String, receiptsRef: String, artifactsDirRef: String) {
        savedStateHandle[KEY_INPUT_MODE] = EvidenceInputMode.EXTERNAL.name
        savedStateHandle[KEY_EXT_PLAN_REF] = planRef.trim()
        savedStateHandle[KEY_EXT_RECEIPTS_REF] = receiptsRef.trim()
        savedStateHandle[KEY_EXT_ARTIFACTS_DIR] = artifactsDirRef.trim()
        savedStateHandle[KEY_CUSTOM_RECEIPTS] = null
        savedStateHandle[KEY_STAGE_INDEX] = null
        scheduleValidation()
    }

    fun setCheckArtifacts(enabled: Boolean) {
        savedStateHandle[KEY_CHECK_FILES] = enabled
        scheduleValidation()
    }

    fun updateAsOf(value: String) {
        savedStateHandle[KEY_AS_OF] = value
        scheduleValidation()
    }

    fun updateCustomReceipts(value: String?) {
        savedStateHandle[KEY_CUSTOM_RECEIPTS] = value?.takeIf { it.isNotEmpty() }
        scheduleValidation()
    }

    fun simulateInterruptedReceipts() {
        val params = snapshotInputParams()
        val requestId = ++latestRequestId
        validationJob?.cancel()
        _uiState.update { it.copy(isValidating = true) }
        validationJob = viewModelScope.launch {
            val truncated = withContext(ioDispatcher) {
                val baseBytes = readBaseReceipts(params) ?: ByteArray(0)
                val fullText = baseBytes.toString(Charsets.UTF_8)
                if (fullText.isEmpty()) {
                    "{"
                } else {
                    fullText.substring(0, (fullText.length / 2).coerceAtLeast(16).coerceAtMost(fullText.length))
                }
            }
            if (requestId != latestRequestId) return@launch
            savedStateHandle[KEY_CUSTOM_RECEIPTS] = truncated
            val updatedParams = snapshotInputParams()
            val evaluated = withContext(ioDispatcher) {
                evaluateParams(updatedParams)
            }
            if (requestId == latestRequestId) {
                _uiState.value = evaluated
            }
        }
    }

    fun restoreScenarioReceipts() {
        savedStateHandle[KEY_CUSTOM_RECEIPTS] = null
        scheduleValidation()
    }

    fun selectStage(index: Int?) {
        savedStateHandle[KEY_STAGE_INDEX] = index
        _uiState.update { it.copy(selectedStageIndex = index) }
    }

    fun setEditorOpen(open: Boolean) {
        savedStateHandle[KEY_EDITOR_OPEN] = open
        _uiState.update { it.copy(isEditorOpen = open) }
    }

    fun revalidateNow() {
        scheduleValidation()
    }

    private data class ValidationParams(
        val inputMode: EvidenceInputMode,
        val preset: ScenarioPreset?,
        val externalSelection: ExternalEvidenceSelection,
        val checkFiles: Boolean,
        val asOfUtc: String,
        val customReceipts: String?,
        val selectedStageIndex: Int?,
        val isEditorOpen: Boolean,
    )

    private fun buildInitialSkeletonState(): ReviewerUiState {
        val params = snapshotInputParams()
        return ReviewerUiState(
            inputMode = params.inputMode,
            availablePresets = fixtureSource.presets,
            selectedPreset = params.preset,
            externalSelection = params.externalSelection,
            externalPlanLabel = fixtureSource.resolveDisplayLabel(params.externalSelection.planRef),
            externalReceiptsLabel = fixtureSource.resolveDisplayLabel(params.externalSelection.receiptsRef),
            checkArtifacts = params.checkFiles,
            asOfInput = params.asOfUtc,
            customReceiptsOverride = params.customReceipts,
            selectedStageIndex = params.selectedStageIndex,
            isEditorOpen = params.isEditorOpen,
            isValidating = true,
            outcome = ValidationOutcome.Hold(
                code = "PENDING",
                at = "validator",
                remedy = "Validating evidence and hashing artifacts…",
                stages = emptyList(),
            ),
            baselineReceiptsPreview = "",
        )
    }

    private fun snapshotInputParams(): ValidationParams {
        val rawMode = savedStateHandle.get<String>(KEY_INPUT_MODE)
        val parsedMode = rawMode?.let { runCatching { EvidenceInputMode.valueOf(it) }.getOrNull() }
        val inputMode = when {
            fixtureSource.presets.isEmpty() -> EvidenceInputMode.EXTERNAL
            parsedMode != null -> parsedMode
            else -> EvidenceInputMode.PRESET
        }
        val preset = fixtureSource.presetById(savedStateHandle[KEY_PRESET_ID])
        val externalSelection = ExternalEvidenceSelection(
            planRef = savedStateHandle.get<String>(KEY_EXT_PLAN_REF).orEmpty(),
            receiptsRef = savedStateHandle.get<String>(KEY_EXT_RECEIPTS_REF).orEmpty(),
            artifactsDirRef = savedStateHandle.get<String>(KEY_EXT_ARTIFACTS_DIR).orEmpty(),
            stageRefs = buildMap {
                val b = savedStateHandle.get<String>(KEY_EXT_STAGE_BASELINE).orEmpty()
                val u = savedStateHandle.get<String>(KEY_EXT_STAGE_UPDATE).orEmpty()
                val r = savedStateHandle.get<String>(KEY_EXT_STAGE_RESCUE).orEmpty()
                if (b.isNotBlank()) put("baseline", b)
                if (u.isNotBlank()) put("update", u)
                if (r.isNotBlank()) put("rescue", r)
            },
        )
        val checkFiles = savedStateHandle.get<Boolean>(KEY_CHECK_FILES)
            ?: (if (inputMode == EvidenceInputMode.PRESET) preset?.defaultCheckFiles ?: false else false)
        val asOfUtc = savedStateHandle.get<String>(KEY_AS_OF)
            ?: (preset?.defaultAsOfUtc ?: DEFAULT_EXTERNAL_AS_OF_UTC)
        return ValidationParams(
            inputMode = inputMode,
            preset = preset,
            externalSelection = externalSelection,
            checkFiles = checkFiles,
            asOfUtc = asOfUtc,
            customReceipts = savedStateHandle.get<String>(KEY_CUSTOM_RECEIPTS),
            selectedStageIndex = savedStateHandle.get<Int>(KEY_STAGE_INDEX),
            isEditorOpen = savedStateHandle.get<Boolean>(KEY_EDITOR_OPEN) ?: false,
        )
    }

    private fun scheduleValidation() {
        val params = snapshotInputParams()
        val requestId = ++latestRequestId
        validationJob?.cancel()

        _uiState.update { prev ->
            prev.copy(
                inputMode = params.inputMode,
                availablePresets = fixtureSource.presets,
                selectedPreset = params.preset,
                externalSelection = params.externalSelection,
                externalPlanLabel = fixtureSource.resolveDisplayLabel(params.externalSelection.planRef),
                externalReceiptsLabel = fixtureSource.resolveDisplayLabel(params.externalSelection.receiptsRef),
                checkArtifacts = params.checkFiles,
                asOfInput = params.asOfUtc,
                customReceiptsOverride = params.customReceipts,
                selectedStageIndex = params.selectedStageIndex,
                isEditorOpen = params.isEditorOpen,
                isValidating = true,
            )
        }

        validationJob = viewModelScope.launch {
            val evaluated = withContext(ioDispatcher) {
                evaluateParams(params)
            }
            if (requestId == latestRequestId) {
                _uiState.value = evaluated
            }
        }
    }

    private fun readBasePlan(params: ValidationParams): ByteArray? = when (params.inputMode) {
        EvidenceInputMode.PRESET -> params.preset?.let { fixtureSource.readPlanBytes(it.id) }
        EvidenceInputMode.EXTERNAL -> fixtureSource.readExternalPlanBytes(params.externalSelection.planRef)
    }

    private fun readBaseReceipts(params: ValidationParams): ByteArray? = when (params.inputMode) {
        EvidenceInputMode.PRESET -> params.preset?.let { fixtureSource.readReceiptsBytes(it.id) }
        EvidenceInputMode.EXTERNAL -> fixtureSource.readExternalReceiptsBytes(params.externalSelection.receiptsRef)
    }

    private fun evaluateParams(params: ValidationParams): ReviewerUiState {
        val planBytes = readBasePlan(params)
        val defaultReceiptsBytes = readBaseReceipts(params)
        val activeReceiptsBytes = params.customReceipts?.toByteArray(Charsets.UTF_8) ?: defaultReceiptsBytes
        val reader = if (params.checkFiles) {
            when (params.inputMode) {
                EvidenceInputMode.PRESET -> params.preset?.let { fixtureSource.artifactReader(it.id) }
                EvidenceInputMode.EXTERNAL -> fixtureSource.externalArtifactReader(params.externalSelection)
            }
        } else {
            null
        }
        val outcome = SidecarValidator.validate(
            planBytes = planBytes,
            receiptsBytes = activeReceiptsBytes,
            asOfUtc = params.asOfUtc,
            artifactReader = reader,
        )
        return ReviewerUiState(
            inputMode = params.inputMode,
            availablePresets = fixtureSource.presets,
            selectedPreset = params.preset,
            externalSelection = params.externalSelection,
            externalPlanLabel = fixtureSource.resolveDisplayLabel(params.externalSelection.planRef),
            externalReceiptsLabel = fixtureSource.resolveDisplayLabel(params.externalSelection.receiptsRef),
            checkArtifacts = params.checkFiles,
            asOfInput = params.asOfUtc,
            customReceiptsOverride = params.customReceipts,
            selectedStageIndex = params.selectedStageIndex,
            isEditorOpen = params.isEditorOpen,
            isValidating = false,
            outcome = outcome,
            baselineReceiptsPreview = defaultReceiptsBytes?.toString(Charsets.UTF_8).orEmpty(),
        )
    }

    companion object {
        private const val DEFAULT_EXTERNAL_AS_OF_UTC = "2030-01-01T11:00:00Z"
        private const val KEY_INPUT_MODE = "reviewer_input_mode"
        private const val KEY_PRESET_ID = "reviewer_preset_id"
        private const val KEY_CHECK_FILES = "reviewer_check_files"
        private const val KEY_AS_OF = "reviewer_as_of_utc"
        private const val KEY_CUSTOM_RECEIPTS = "reviewer_custom_receipts"
        private const val KEY_STAGE_INDEX = "reviewer_stage_index"
        private const val KEY_EDITOR_OPEN = "reviewer_editor_open"
        private const val KEY_EXT_PLAN_REF = "reviewer_ext_plan_ref"
        private const val KEY_EXT_RECEIPTS_REF = "reviewer_ext_receipts_ref"
        private const val KEY_EXT_ARTIFACTS_DIR = "reviewer_ext_artifacts_dir"
        private const val KEY_EXT_STAGE_BASELINE = "reviewer_ext_stage_baseline"
        private const val KEY_EXT_STAGE_UPDATE = "reviewer_ext_stage_update"
        private const val KEY_EXT_STAGE_RESCUE = "reviewer_ext_stage_rescue"

        private fun stageSavedKey(stage: String): String = when (stage) {
            "baseline" -> KEY_EXT_STAGE_BASELINE
            "update" -> KEY_EXT_STAGE_UPDATE
            else -> KEY_EXT_STAGE_RESCUE
        }

        fun factory(
            fixtureSourceOverride: FixtureDataSource? = null,
            ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY]
                    ?: error("Application missing")
                val source = fixtureSourceOverride ?: SafAndCanonicalFileDataSource(app.applicationContext)
                ReviewerViewModel(
                    savedStateHandle = createSavedStateHandle(),
                    fixtureSource = source,
                    ioDispatcher = ioDispatcher,
                )
            }
        }
    }
}
