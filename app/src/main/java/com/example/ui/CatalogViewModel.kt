package com.example.ui

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.di.EnvironmentFactory
import com.example.domain.CatalogAppItem
import com.example.domain.CatalogEnvironment
import com.example.domain.CatalogPolicySnapshot
import com.example.domain.DiscoverySnapshot
import com.example.domain.InstallOutcome
import com.example.domain.PendingInstallPrompt
import com.example.domain.RedemptionResult
import com.example.domain.TransferJob
import com.example.domain.TransferJobKey
import com.example.domain.TransferStage
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class CatalogTab(val label: String) {
    CATALOG("Catalog"),
    ENROLL("Enroll"),
    TRANSFERS("Transfers"),
}

data class CatalogUiState(
    val selectedTab: CatalogTab = CatalogTab.CATALOG,
    val searchQuery: String = "",
    val selectedPackageId: String? = null,
    val discovery: DiscoverySnapshot = DiscoverySnapshot(emptyList(), emptyList(), 0, emptyList()),
    val selectedApp: CatalogAppItem? = null,
    val policySnapshot: CatalogPolicySnapshot,
    val helpExpanded: Boolean = false,
    val softGlassNav: Boolean = true,
    val darkThemeOverride: Boolean? = null,
    val feedbackBanner: String? = null,
    val pendingInstallPrompt: PendingInstallPrompt? = null,
)

class CatalogViewModel(
    private val savedStateHandle: SavedStateHandle,
    val environment: CatalogEnvironment = EnvironmentFactory.createEnvironment(),
) : ViewModel() {

    private val _selectedTab = MutableStateFlow(
        CatalogTab.entries.getOrElse(savedStateHandle[KEY_TAB] ?: 0) { CatalogTab.CATALOG }
    )
    private val _searchQuery = MutableStateFlow(savedStateHandle[KEY_QUERY] ?: "")
    private val _selectedPackageId = MutableStateFlow<String?>(savedStateHandle[KEY_PKG])
    private val _helpExpanded = MutableStateFlow(false)
    private val _softGlassNav = MutableStateFlow(savedStateHandle[KEY_GLASS] ?: true)
    private val _darkThemeOverride = MutableStateFlow<Boolean?>(null)
    private val _feedbackBanner = MutableStateFlow<String?>(null)
    private val _pendingInstallPrompt = MutableStateFlow<PendingInstallPrompt?>(null)

    private val activeRunners = mutableMapOf<TransferJobKey, Job>()

    val uiState: StateFlow<CatalogUiState> = combine(
        environment.state,
        _selectedTab,
        _searchQuery,
        _selectedPackageId,
        _helpExpanded,
        _softGlassNav,
        _darkThemeOverride,
        _feedbackBanner,
        _pendingInstallPrompt,
    ) { values ->
        val snapshot = values[0] as CatalogPolicySnapshot
        val tab = values[1] as CatalogTab
        val query = values[2] as String
        val pkg = values[3] as String?
        val help = values[4] as Boolean
        val glass = values[5] as Boolean
        val darkOverride = values[6] as Boolean?
        val feedback = values[7] as String?
        val prompt = values[8] as PendingInstallPrompt?

        val deviceId = snapshot.activeDevice?.deviceId.orEmpty()
        val discovery = if (deviceId.isNotEmpty()) {
            environment.discovery.discover(deviceId, query)
        } else {
            DiscoverySnapshot(emptyList(), emptyList(), 0, emptyList())
        }
        val selectedApp = if (deviceId.isNotEmpty() && pkg != null) {
            environment.discovery.findApp(deviceId, pkg)
        } else {
            null
        }
        // Clear stale selection if access was withdrawn or device revoked
        if (pkg != null && selectedApp == null) {
            _selectedPackageId.value = null
            savedStateHandle[KEY_PKG] = null
        }

        val scopedPrompt = prompt?.takeIf { p ->
            val job = snapshot.transferJobs[p.key]
            p.key.deviceId == deviceId &&
                job != null &&
                job.attemptId == p.attemptId &&
                job.stage == TransferStage.AWAITING_INSTALL_CONFIRM
        }
        if (prompt != null && scopedPrompt == null) {
            _pendingInstallPrompt.value = null
        }

        CatalogUiState(
            selectedTab = tab,
            searchQuery = query,
            selectedPackageId = selectedApp?.packageId,
            discovery = discovery,
            selectedApp = selectedApp,
            policySnapshot = snapshot,
            helpExpanded = help,
            softGlassNav = glass,
            darkThemeOverride = darkOverride,
            feedbackBanner = feedback,
            pendingInstallPrompt = scopedPrompt,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = CatalogUiState(policySnapshot = environment.state.value),
    )

    fun selectTab(tab: CatalogTab) {
        _selectedTab.value = tab
        savedStateHandle[KEY_TAB] = tab.ordinal
    }

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
        savedStateHandle[KEY_QUERY] = query
    }

    fun selectApp(packageId: String?) {
        _selectedPackageId.value = packageId
        savedStateHandle[KEY_PKG] = packageId
    }

    fun toggleHelp() {
        _helpExpanded.value = !_helpExpanded.value
    }

    fun toggleSoftGlassNav() {
        val next = !_softGlassNav.value
        _softGlassNav.value = next
        savedStateHandle[KEY_GLASS] = next
    }

    fun toggleDarkTheme(currentIsDark: Boolean) {
        _darkThemeOverride.value = !currentIsDark
    }

    fun postMessage(message: String?) {
        _feedbackBanner.value = message
    }

    fun startTransfer(packageId: String, autoAdvance: Boolean = true) {
        val device = environment.identityAuth.activeDevice() ?: return
        val job = environment.retrieval.startOrResumeTransfer(device.deviceId, packageId)
        if (job.stage == TransferStage.FAILED) {
            _feedbackBanner.value = job.statusMessage
            return
        }
        if (autoAdvance) {
            launchTransferStepper(job.key)
        }
    }

    fun stepTransferOnce(key: TransferJobKey) {
        val updated = environment.retrieval.advanceTransfer(key, stepFraction = 0.45f)
        if (updated?.stage == TransferStage.AWAITING_INSTALL_CONFIRM) {
            _pendingInstallPrompt.value = PendingInstallPrompt(key, updated.attemptId)
        } else if (updated?.stage == TransferStage.FAILED) {
            _feedbackBanner.value = updated.statusMessage
        }
    }

    private fun launchTransferStepper(key: TransferJobKey) {
        if (activeRunners[key]?.isActive == true) return
        activeRunners[key] = viewModelScope.launch {
            var current: TransferJob? = environment.state.value.transferJobs[key]
            while (current != null && !current.isTerminal && current.stage != TransferStage.AWAITING_INSTALL_CONFIRM) {
                delay(450L)
                current = environment.retrieval.advanceTransfer(key, stepFraction = 0.35f)
            }
            if (current?.stage == TransferStage.AWAITING_INSTALL_CONFIRM) {
                _pendingInstallPrompt.value = PendingInstallPrompt(key, current.attemptId)
            } else if (current?.stage == TransferStage.FAILED) {
                _feedbackBanner.value = current.statusMessage
            }
            activeRunners.remove(key)
        }
    }

    fun cancelTransfer(key: TransferJobKey) {
        activeRunners.remove(key)?.cancel()
        if (_pendingInstallPrompt.value?.key == key) {
            _pendingInstallPrompt.value = null
        }
        val cancelled = environment.retrieval.cancelTransfer(key)
        if (cancelled != null) {
            _feedbackBanner.value = cancelled.statusMessage
        }
    }

    fun retryTransfer(key: TransferJobKey, autoAdvance: Boolean = true) {
        activeRunners.remove(key)?.cancel()
        if (_pendingInstallPrompt.value?.key == key) {
            _pendingInstallPrompt.value = null
        }
        val retried = environment.retrieval.retryTransfer(key)
        if (retried != null && retried.stage != TransferStage.FAILED && autoAdvance) {
            launchTransferStepper(key)
        } else if (retried?.stage == TransferStage.FAILED) {
            _feedbackBanner.value = retried.statusMessage
        }
    }

    fun openInstallPrompt(key: TransferJobKey) {
        val job = environment.state.value.transferJobs[key] ?: return
        if (job.stage == TransferStage.AWAITING_INSTALL_CONFIRM) {
            _pendingInstallPrompt.value = PendingInstallPrompt(key, job.attemptId)
        }
    }

    fun dismissInstallPrompt() {
        _pendingInstallPrompt.value = null
    }

    fun resolveInstallPrompt(prompt: PendingInstallPrompt, userCancelled: Boolean) {
        _pendingInstallPrompt.value = null
        val outcome = environment.installer.confirmSystemInstall(
            key = prompt.key,
            expectedAttemptId = prompt.attemptId,
            userCancelled = userCancelled,
        )
        _feedbackBanner.value = when (outcome) {
            is InstallOutcome.Installed -> outcome.message
            is InstallOutcome.Cancelled -> outcome.message
            is InstallOutcome.Rejected -> "${outcome.stage.name}: ${outcome.reason}"
        }
    }

    fun createEnrollmentOffer(targetDeviceId: String, collectionId: String) {
        val grant = environment.authorization.createEnrollmentOffer(targetDeviceId, collectionId)
        _feedbackBanner.value = "Created 60s device-bound offer ${grant.grantId} for ${grant.targetDeviceLabel}."
    }

    fun confirmIdentity(grantId: String) {
        environment.identityAuth.confirmIdentityForGrant(grantId)
        _feedbackBanner.value = "Recipient identity confirmed for $grantId."
    }

    fun approveByOwner(grantId: String) {
        environment.authorization.approveByOwner(grantId)
        _feedbackBanner.value = "Publisher approved $grantId."
    }

    fun redeemGrant(grantId: String, deviceId: String) {
        val result = environment.authorization.redeemGrant(grantId, deviceId)
        _feedbackBanner.value = when (result) {
            is RedemptionResult.Success -> "Enrolled ${result.grant.targetDeviceLabel} in ${result.grant.collectionName}."
            is RedemptionResult.Failure -> result.reason
        }
    }

    fun cancelGrant(grantId: String) {
        environment.authorization.cancelGrant(grantId)
        _feedbackBanner.value = "Cancelled enrollment grant $grantId."
    }

    fun reopenGrantLink(grantId: String, deviceId: String) {
        val result = environment.authorization.reopenGrantLink(grantId, deviceId)
        _feedbackBanner.value = when (result) {
            is RedemptionResult.Success -> "Reopened $grantId."
            is RedemptionResult.Failure -> result.reason
        }
    }

    companion object {
        private const val KEY_TAB = "selected_tab"
        private const val KEY_QUERY = "search_query"
        private const val KEY_PKG = "selected_package_id"
        private const val KEY_GLASS = "soft_glass_nav"

        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                CatalogViewModel(
                    savedStateHandle = createSavedStateHandle(),
                    environment = EnvironmentFactory.createEnvironment(),
                )
            }
        }
    }
}
