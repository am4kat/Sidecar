package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.BlurOn
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.di.EnvironmentFactory
import com.example.domain.TransferJobKey
import com.example.ui.theme.LocalSidecarSemantics
import com.example.ui.theme.MonoCodeStyle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CatalogAppRoot(
    viewModel: CatalogViewModel,
    uiState: CatalogUiState,
    isDarkTheme: Boolean,
) {
    var drawerOpen by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }
    val semanticsColors = LocalSidecarSemantics.current
    val snapshot = uiState.policySnapshot

    LaunchedEffect(uiState.feedbackBanner) {
        val msg = uiState.feedbackBanner
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            viewModel.postMessage(null)
        }
    }

    val pendingPrompt = uiState.pendingInstallPrompt
    val pendingJob = pendingPrompt?.let { snapshot.transferJobs[it.key] }
    if (pendingPrompt != null &&
        pendingJob != null &&
        pendingJob.attemptId == pendingPrompt.attemptId &&
        pendingJob.scenarioGeneration == pendingPrompt.scenarioGeneration &&
        pendingPrompt.scenarioGeneration == snapshot.scenarioGeneration &&
        pendingPrompt.key.deviceId == snapshot.activeDevice?.deviceId
    ) {
        androidx.compose.runtime.key(pendingPrompt.key, pendingPrompt.attemptId, pendingPrompt.scenarioGeneration) {
            SimulatedInstallPromptDialog(
                appName = pendingJob.appName,
                versionName = pendingJob.targetVersionName,
                deviceLabel = snapshot.activeDevice.label,
                deviceId = pendingPrompt.key.deviceId,
                publisher = uiState.discovery.updatesAvailable
                    .plus(uiState.discovery.otherApps)
                    .firstOrNull { it.packageId == pendingPrompt.key.packageId }
                    ?.publisher ?: "Authorized Collection Publisher",
                onConfirmInstall = { viewModel.resolveInstallPrompt(pendingPrompt, userCancelled = false) },
                onCancelInstall = { viewModel.resolveInstallPrompt(pendingPrompt, userCancelled = true) },
                onDismiss = { viewModel.dismissInstallPrompt(pendingPrompt) },
            )
        }
    }

    EnvironmentFactory.RehearsalModalDrawer(
        isOpen = drawerOpen,
        onDismiss = { drawerOpen = false },
        environment = viewModel.environment,
        snapshot = snapshot,
        onMessage = { viewModel.postMessage(it) },
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val isExpanded = maxWidth >= 840.dp
            val navContainerColor = if (uiState.softGlassNav) {
                semanticsColors.softGlassNavigation
            } else {
                semanticsColors.solidNavigation
            }

            Scaffold(
                modifier = Modifier.fillMaxSize(),
                contentWindowInsets = WindowInsets.safeDrawing,
                snackbarHost = { SnackbarHost(snackbarHostState) },
                topBar = {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        EnvironmentFactory.StatusBanner(
                            snapshot = snapshot,
                            onOpenDrawer = { drawerOpen = true },
                        )
                        TopAppBar(
                            title = {
                                Text(
                                    text = stringResource(R.string.app_name),
                                    style = MaterialTheme.typography.titleLarge,
                                )
                            },
                            windowInsets = if (snapshot.isRehearsalBuild) {
                                WindowInsets(0, 0, 0, 0)
                            } else {
                                TopAppBarDefaults.windowInsets
                            },
                            colors = TopAppBarDefaults.topAppBarColors(
                                containerColor = MaterialTheme.colorScheme.background,
                            ),
                            actions = {
                                IconButton(
                                    onClick = viewModel::toggleSoftGlassNav,
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("toggle_glass_nav_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.BlurOn,
                                        contentDescription = if (uiState.softGlassNav) "Switch to solid navigation surface" else "Switch to soft-glass navigation surface",
                                    )
                                }
                                IconButton(
                                    onClick = { viewModel.toggleDarkTheme(isDarkTheme) },
                                    modifier = Modifier.minimumInteractiveComponentSize(),
                                ) {
                                    Icon(
                                        imageVector = if (isDarkTheme) Icons.Outlined.LightMode else Icons.Outlined.DarkMode,
                                        contentDescription = if (isDarkTheme) "Switch to light mode" else "Switch to dark mode",
                                    )
                                }
                                if (snapshot.isRehearsalBuild) {
                                    IconButton(
                                        onClick = { drawerOpen = true },
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .testTag("open_demo_drawer_button"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Tune,
                                            contentDescription = "Open Demo Drawer",
                                        )
                                    }
                                }
                            },
                        )
                    }
                },
                bottomBar = {
                    if (!isExpanded) {
                        Surface(
                            color = navContainerColor,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
                            modifier = Modifier.testTag("bottom_nav_surface"),
                        ) {
                            NavigationBar(
                                containerColor = Color.Transparent,
                                modifier = Modifier.navigationBarsPadding(),
                            ) {
                                CatalogTab.entries.forEach { tab ->
                                    NavigationBarItem(
                                        selected = uiState.selectedTab == tab,
                                        onClick = { viewModel.selectTab(tab) },
                                        icon = { TabIcon(tab) },
                                        label = { Text(tab.label) },
                                        modifier = Modifier.testTag("nav_tab_${tab.name.lowercase()}"),
                                    )
                                }
                            }
                        }
                    }
                },
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                ) {
                    if (isExpanded) {
                        Surface(
                            color = navContainerColor,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
                            modifier = Modifier.testTag("rail_nav_surface"),
                        ) {
                            NavigationRail(
                                containerColor = Color.Transparent,
                                modifier = Modifier.fillMaxHeight(),
                            ) {
                                CatalogTab.entries.forEach { tab ->
                                    NavigationRailItem(
                                        selected = uiState.selectedTab == tab,
                                        onClick = { viewModel.selectTab(tab) },
                                        icon = { TabIcon(tab) },
                                        label = { Text(tab.label) },
                                        modifier = Modifier.testTag("rail_tab_${tab.name.lowercase()}"),
                                    )
                                }
                            }
                        }
                    }

                    val activeDeviceId = snapshot.activeDevice?.deviceId.orEmpty()
                    val isOffline = snapshot.activeDevice?.isOffline == true

                    when (uiState.selectedTab) {
                        CatalogTab.CATALOG -> {
                            if (isExpanded) {
                                Row(modifier = Modifier.fillMaxSize()) {
                                    CatalogBrowsePane(
                                        uiState = uiState,
                                        isExpandedLayout = true,
                                        onSearchChange = viewModel::updateSearchQuery,
                                        onSelectApp = viewModel::selectApp,
                                        onStartTransfer = { viewModel.startTransfer(it) },
                                        onCancelTransfer = { key, attemptId, generation ->
                                            viewModel.cancelTransfer(key, attemptId, generation)
                                        },
                                        onRetryTransfer = { key, attemptId, generation ->
                                            viewModel.retryTransfer(key, attemptId, generation)
                                        },
                                        onOpenInstallPrompt = { key, attemptId, generation ->
                                            viewModel.openInstallPrompt(key, attemptId, generation)
                                        },
                                        onOpenEnroll = { viewModel.selectTab(CatalogTab.ENROLL) },
                                        modifier = Modifier.width(380.dp),
                                    )
                                    VerticalDivider()
                                    val detailApp = uiState.selectedApp
                                    val detailJob = detailApp?.let {
                                        snapshot.transferJobs[TransferJobKey(activeDeviceId, it.packageId)]
                                    }
                                    AppDetailPane(
                                        app = detailApp,
                                        job = detailJob,
                                        isOffline = isOffline,
                                        helpExpanded = uiState.helpExpanded,
                                        showBackButton = false,
                                        onBack = { viewModel.selectApp(null) },
                                        onToggleHelp = viewModel::toggleHelp,
                                        onStartTransfer = { viewModel.startTransfer(it) },
                                        onCancelTransfer = { key, attemptId, generation ->
                                            viewModel.cancelTransfer(key, attemptId, generation)
                                        },
                                        onRetryTransfer = { key, attemptId, generation ->
                                            viewModel.retryTransfer(key, attemptId, generation)
                                        },
                                        onOpenInstallPrompt = { key, attemptId, generation ->
                                            viewModel.openInstallPrompt(key, attemptId, generation)
                                        },
                                        onOpenEnroll = { viewModel.selectTab(CatalogTab.ENROLL) },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            } else {
                                val detailApp = uiState.selectedApp
                                if (detailApp != null) {
                                    val detailJob = snapshot.transferJobs[TransferJobKey(activeDeviceId, detailApp.packageId)]
                                    AppDetailPane(
                                        app = detailApp,
                                        job = detailJob,
                                        isOffline = isOffline,
                                        helpExpanded = uiState.helpExpanded,
                                        showBackButton = true,
                                        onBack = { viewModel.selectApp(null) },
                                        onToggleHelp = viewModel::toggleHelp,
                                        onStartTransfer = { viewModel.startTransfer(it) },
                                        onCancelTransfer = { key, attemptId, generation ->
                                            viewModel.cancelTransfer(key, attemptId, generation)
                                        },
                                        onRetryTransfer = { key, attemptId, generation ->
                                            viewModel.retryTransfer(key, attemptId, generation)
                                        },
                                        onOpenInstallPrompt = { key, attemptId, generation ->
                                            viewModel.openInstallPrompt(key, attemptId, generation)
                                        },
                                        onOpenEnroll = { viewModel.selectTab(CatalogTab.ENROLL) },
                                    )
                                } else {
                                    CatalogBrowsePane(
                                        uiState = uiState,
                                        isExpandedLayout = false,
                                        onSearchChange = viewModel::updateSearchQuery,
                                        onSelectApp = viewModel::selectApp,
                                        onStartTransfer = { viewModel.startTransfer(it) },
                                        onCancelTransfer = { key, attemptId, generation ->
                                            viewModel.cancelTransfer(key, attemptId, generation)
                                        },
                                        onRetryTransfer = { key, attemptId, generation ->
                                            viewModel.retryTransfer(key, attemptId, generation)
                                        },
                                        onOpenInstallPrompt = { key, attemptId, generation ->
                                            viewModel.openInstallPrompt(key, attemptId, generation)
                                        },
                                        onOpenEnroll = { viewModel.selectTab(CatalogTab.ENROLL) },
                                    )
                                }
                            }
                        }
                        CatalogTab.ENROLL -> {
                            EnrollScreen(
                                uiState = uiState,
                                onCreateOffer = viewModel::createEnrollmentOffer,
                                onConfirmIdentity = viewModel::confirmIdentity,
                                onApproveByOwner = viewModel::approveByOwner,
                                onRedeemGrant = viewModel::redeemGrant,
                                onCancelGrant = viewModel::cancelGrant,
                                onReopenStaleLink = viewModel::reopenGrantLink,
                                onCopyLinkFeedback = { viewModel.postMessage(it) },
                            )
                        }
                        CatalogTab.TRANSFERS -> {
                            TransfersScreen(
                                uiState = uiState,
                                onCancelTransfer = { key, attemptId, generation ->
                                    viewModel.cancelTransfer(key, attemptId, generation)
                                },
                                onRetryTransfer = { key, attemptId, generation ->
                                    viewModel.retryTransfer(key, attemptId, generation)
                                },
                                onOpenInstallPrompt = { key, attemptId, generation ->
                                    viewModel.openInstallPrompt(key, attemptId, generation)
                                },
                                onOpenEnroll = { viewModel.selectTab(CatalogTab.ENROLL) },
                                onInspectApp = { pkgId ->
                                    viewModel.selectApp(pkgId)
                                    viewModel.selectTab(CatalogTab.CATALOG)
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TabIcon(tab: CatalogTab) {
    when (tab) {
        CatalogTab.CATALOG -> Icon(Icons.Outlined.Apps, contentDescription = null)
        CatalogTab.ENROLL -> Icon(Icons.Outlined.QrCode2, contentDescription = null)
        CatalogTab.TRANSFERS -> Icon(Icons.Outlined.SwapVert, contentDescription = null)
    }
}

@Composable
private fun SimulatedInstallPromptDialog(
    appName: String,
    versionName: String,
    deviceLabel: String,
    deviceId: String,
    publisher: String,
    onConfirmInstall: () -> Unit,
    onCancelInstall: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Simulated System Installer") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Do you want to install this update to $appName ($versionName)?")
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp)
                            .semantics(mergeDescendants = true) {}
                            .testTag("install_prompt_device_publisher_summary"),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = "Target device: $deviceLabel",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "Device ID: $deviceId",
                            style = MonoCodeStyle,
                            color = MaterialTheme.colorScheme.secondary,
                        )
                        Text(
                            text = "Publisher: $publisher",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                HorizontalDivider()
                Text(
                    text = "Simulated boundary: Confirming runs a fresh pre-install authorization recheck before applying the update. No system package manager privilege is requested.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirmInstall,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("simulated_installer_confirm"),
            ) {
                Text("Install")
            }
        },
        dismissButton = {
            OutlinedButton(
                onClick = onCancelInstall,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("simulated_installer_cancel"),
            ) {
                Text("Cancel")
            }
        },
    )
}
