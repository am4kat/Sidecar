package com.example.debug

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.domain.CatalogEnvironment
import com.example.domain.CatalogPolicySnapshot
import com.example.domain.FaultType
import com.example.domain.RedemptionResult
import com.example.sidecar.fixtures.OfflineAssetFixtureSource
import com.example.sidecar.ui.ReviewerViewModel
import com.example.sidecar.ui.SidecarReviewerScreen
import com.example.ui.theme.MonoCodeStyle

@Composable
fun DebugStatusBanner(
    snapshot: CatalogPolicySnapshot,
    onOpenDrawer: () -> Unit,
) {
    val device = snapshot.activeDevice
    val offsetSec = (snapshot.nowMillis - SyntheticSeedFixtures.BASE_TIME_MILLIS) / 1000L
    val netLabel = if (device?.isOffline == true) "Offline" else "Online"
    val revokedLabel = if (device?.isRevoked == true) " · Revoked" else ""
    val faultLabel = if (snapshot.activeFault != FaultType.NONE) " · Fault:${snapshot.activeFault.name}" else ""

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .minimumInteractiveComponentSize()
            .clickable(
                onClickLabel = "Open Demo Drawer",
                onClick = onOpenDrawer,
            )
            .testTag("rehearsal_status_banner"),
        color = MaterialTheme.colorScheme.secondaryContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Tune,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = "${device?.label ?: "Demo"} · $netLabel · +${offsetSec}s$revokedLabel$faultLabel",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = "Demo",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DebugRehearsalDrawer(
    isOpen: Boolean,
    onDismiss: () -> Unit,
    environment: CatalogEnvironment,
    snapshot: CatalogPolicySnapshot,
    onMessage: (String) -> Unit,
    content: @Composable () -> Unit,
) {
    var pendingResetKind by remember { mutableStateOf<String?>(null) }
    var showEvidenceReviewer by rememberSaveable { mutableStateOf(false) }
    val rehearsal = environment.rehearsal

    if (pendingResetKind != null && rehearsal != null) {
        val isAll = pendingResetKind == "ALL"
        AlertDialog(
            onDismissRequest = { pendingResetKind = null },
            title = { Text(if (isAll) "Reset All Rehearsal State?" else "Reset Current Scenario?") },
            text = {
                Text(
                    if (isAll) {
                        "Restores Rowan, Jules, Publisher, Home/Garden collections, installed versions, clock offset, and clears all jobs and grants."
                    } else {
                        "Clears active transfer jobs, transient enrollment offers, clock offset, offline flags, and fault injections while keeping collection setup."
                    },
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (isAll) rehearsal.resetAll() else rehearsal.resetScenario()
                        onMessage(if (isAll) "All demo fixtures reset to baseline." else "Scenario reset.")
                        pendingResetKind = null
                    },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("confirm_reset_dialog_button"),
                ) {
                    Text(if (isAll) "Reset All" else "Reset Scenario")
                }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = { pendingResetKind = null },
                    modifier = Modifier.minimumInteractiveComponentSize(),
                ) {
                    Text("Cancel")
                }
            },
        )
    }

    if (isOpen) {
        BackHandler(onBack = onDismiss)
    }

    Box(modifier = Modifier.fillMaxSize()) {
        content()

        AnimatedVisibility(
            visible = isOpen,
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.42f))
                    .semantics { contentDescription = "Dismiss Demo Drawer" }
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss,
                    ),
            )
        }

        AnimatedVisibility(
            visible = isOpen,
            enter = slideInHorizontally(initialOffsetX = { -it }),
            exit = slideOutHorizontally(targetOffsetX = { -it }),
        ) {
            ModalDrawerSheet(
                modifier = Modifier
                    .widthIn(max = 360.dp)
                    .fillMaxHeight()
                    .testTag("demo_drawer_sheet"),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Outlined.BugReport, contentDescription = null)
                            Text("Rehearsal Demo Drawer", style = MaterialTheme.typography.titleMedium)
                        }
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier.minimumInteractiveComponentSize(),
                        ) {
                            Icon(Icons.Outlined.Close, contentDescription = "Close Demo Drawer")
                        }
                    }

                    Text(
                        text = "Debug-only rehearsal controls (excluded from release APKs).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {

                    HorizontalDivider()
                    Text("Act as Persona / Device", style = MaterialTheme.typography.titleSmall)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        snapshot.availableDevices.forEach { dev ->
                            FilterChip(
                                selected = snapshot.activeDevice?.deviceId == dev.deviceId,
                                onClick = {
                                    environment.identityAuth.selectDevice(dev.deviceId)
                                    onMessage("Active device: ${dev.label}")
                                },
                                label = { Text(dev.label) },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("persona_chip_${dev.deviceId}"),
                            )
                        }
                    }

                    val isOffline = snapshot.activeDevice?.isOffline == true
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Offline device mode", style = MaterialTheme.typography.bodyMedium)
                        Switch(
                            checked = isOffline,
                            onCheckedChange = { rehearsal?.setOffline(it) },
                            modifier = Modifier.testTag("offline_mode_switch"),
                        )
                    }

                    HorizontalDivider()
                    val offsetMs = snapshot.nowMillis - SyntheticSeedFixtures.BASE_TIME_MILLIS
                    Text("Controllable Clock (+${offsetMs} ms)", style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = "Now: ${snapshot.nowMillis}",
                        style = MonoCodeStyle,
                        color = MaterialTheme.colorScheme.secondary,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        OutlinedButton(
                            onClick = { rehearsal?.advanceClockMillis(15_000L) },
                            modifier = Modifier.minimumInteractiveComponentSize(),
                        ) { Text("+15s") }
                        OutlinedButton(
                            onClick = { rehearsal?.advanceClockMillis(59_999L) },
                            modifier = Modifier.minimumInteractiveComponentSize(),
                        ) { Text("+59,999ms") }
                        OutlinedButton(
                            onClick = { rehearsal?.advanceClockMillis(60_000L) },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("advance_clock_60s"),
                        ) { Text("+60s (Expire)") }
                        OutlinedButton(
                            onClick = { environment.clock.reset() },
                            modifier = Modifier.minimumInteractiveComponentSize(),
                        ) { Text("Reset Clock") }
                    }

                    HorizontalDivider()
                    Text("Access & Revocation Controls", style = MaterialTheme.typography.titleSmall)
                    val gardenWithdrawn = snapshot.allCollections.firstOrNull { it.id == SyntheticSeedFixtures.COLLECTION_GARDEN }?.isWithdrawn == true
                    val tabletRevoked = snapshot.availableDevices.firstOrNull { it.deviceId == SyntheticSeedFixtures.DEVICE_ROWAN_TABLET }?.isRevoked == true
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Button(
                            onClick = {
                                if (gardenWithdrawn) {
                                    environment.collections.restoreCollection(SyntheticSeedFixtures.COLLECTION_GARDEN)
                                    onMessage("Restored Garden collection.")
                                } else {
                                    environment.collections.withdrawCollection(SyntheticSeedFixtures.COLLECTION_GARDEN)
                                    onMessage("Withdrew Garden across Rowan's devices; preserved Home & Jules.")
                                }
                            },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("withdraw_garden_button"),
                        ) {
                            Text(if (gardenWithdrawn) "Restore Garden" else "Withdraw Garden")
                        }
                        OutlinedButton(
                            onClick = {
                                rehearsal?.setDeviceRevoked(SyntheticSeedFixtures.DEVICE_ROWAN_TABLET, !tabletRevoked)
                                onMessage(if (!tabletRevoked) "Revoked Rowan's Tablet; Phone stays active." else "Restored Rowan's Tablet.")
                            },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("revoke_tablet_button"),
                        ) {
                            Text(if (tabletRevoked) "Restore Tablet" else "Revoke Tablet")
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Simulate stale permission cache", style = MaterialTheme.typography.bodyMedium)
                        Switch(
                            checked = snapshot.staleCacheSimulated,
                            onCheckedChange = { rehearsal?.setStaleCacheSimulated(it) },
                        )
                    }

                    val activeGrant = snapshot.activeGrant
                    if (activeGrant != null) {
                        OutlinedButton(
                            onClick = {
                                val (first, second) = rehearsal?.triggerSimultaneousRedemption(
                                    activeGrant.grantId,
                                    SyntheticSeedFixtures.DEVICE_ROWAN_PHONE,
                                ) ?: return@OutlinedButton
                                val msg = "Race test: 1st=${first is RedemptionResult.Success}, 2nd=${second is RedemptionResult.Success}"
                                onMessage(msg)
                            },
                            modifier = Modifier.minimumInteractiveComponentSize(),
                        ) {
                            Text("Test Simultaneous Redemption")
                        }
                    }

                    HorizontalDivider()
                    Text("Fault Injection (Installer & Artifact)", style = MaterialTheme.typography.titleSmall)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        FaultType.entries.forEach { fault ->
                            FilterChip(
                                selected = snapshot.activeFault == fault,
                                onClick = {
                                    rehearsal?.setInjectedFault(fault)
                                    onMessage("Fault: ${fault.label}")
                                },
                                label = { Text(fault.label) },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("fault_chip_${fault.name.lowercase()}"),
                            )
                        }
                    }

                    HorizontalDivider()
                    Text("Read-Only Rehearsal Summary", style = MaterialTheme.typography.titleSmall)
                    val jobsList = snapshot.transferJobs.values
                    val installedCount = jobsList.count { it.stage == com.example.domain.TransferStage.INSTALLED }
                    val pendingCount = jobsList.count {
                        it.stage == com.example.domain.TransferStage.DOWNLOADING ||
                            it.stage == com.example.domain.TransferStage.AUTHORIZING ||
                            it.stage == com.example.domain.TransferStage.VERIFYING ||
                            it.stage == com.example.domain.TransferStage.AWAITING_INSTALL_CONFIRM
                    }
                    val rejectedOrFailedCount = jobsList.count { it.stage == com.example.domain.TransferStage.FAILED }
                    val cancelledCount = jobsList.count { it.stage == com.example.domain.TransferStage.CANCELLED }
                    val activeColsCount = snapshot.allCollections.count { !it.isWithdrawn }
                    val activeRole = snapshot.activeDevice?.role?.name ?: "NONE"
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("rehearsal_progression_summary"),
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = "Session role: $activeRole · Active collections: $activeColsCount/${snapshot.allCollections.size}",
                                style = MaterialTheme.typography.bodySmall,
                            )
                            Text(
                                text = "Verification outcomes — Installed: $installedCount · Pending: $pendingCount · Rejected: $rejectedOrFailedCount · Cancelled: $cancelledCount",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = "Companion fixture path: Pantry Cards v10 -> v11 -> v12 rescue schema",
                                style = MonoCodeStyle,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }

                    HorizontalDivider()
                    Text("Offline Evidence Reviewer QA", style = MaterialTheme.typography.titleSmall)
                    OutlinedButton(
                        onClick = {
                            onDismiss()
                            showEvidenceReviewer = true
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .minimumInteractiveComponentSize()
                            .testTag("open_evidence_reviewer_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.VerifiedUser,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.size(8.dp))
                        Text("Open Evidence Reviewer")
                    }

                    HorizontalDivider()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedButton(
                            onClick = { pendingResetKind = "SCENARIO" },
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .testTag("reset_scenario_button"),
                        ) {
                            Text("Reset Scenario")
                        }
                        Button(
                            onClick = { pendingResetKind = "ALL" },
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .testTag("reset_all_button"),
                        ) {
                            Text("Reset All")
                        }
                    }
                    Spacer(Modifier.size(8.dp))
                }
            }
        }

        if (showEvidenceReviewer) {
            val context = LocalContext.current
            val reviewerViewModel: ReviewerViewModel = viewModel(
                factory = remember(context) {
                    ReviewerViewModel.factory(
                        fixtureSourceOverride = OfflineAssetFixtureSource(context.applicationContext),
                    )
                },
            )
            val reviewerState by reviewerViewModel.uiState.collectAsStateWithLifecycle()
            Surface(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("evidence_reviewer_overlay"),
                color = MaterialTheme.colorScheme.background,
            ) {
                SidecarReviewerScreen(
                    uiState = reviewerState,
                    onSelectInputMode = reviewerViewModel::selectInputMode,
                    onSelectPreset = reviewerViewModel::selectPreset,
                    onUpdateExternalPlan = reviewerViewModel::updateExternalPlan,
                    onUpdateExternalReceipts = reviewerViewModel::updateExternalReceipts,
                    onUpdateExternalStageArtifact = reviewerViewModel::updateExternalStageArtifact,
                    onApplyExternalPaths = reviewerViewModel::applyExternalPaths,
                    onToggleArtifacts = reviewerViewModel::setCheckArtifacts,
                    onSelectStage = reviewerViewModel::selectStage,
                    onOpenEditor = reviewerViewModel::setEditorOpen,
                    onAsOfChange = reviewerViewModel::updateAsOf,
                    onReceiptsChange = reviewerViewModel::updateCustomReceipts,
                    onSimulateInterrupted = reviewerViewModel::simulateInterruptedReceipts,
                    onRestoreReceipts = reviewerViewModel::restoreScenarioReceipts,
                    onExitReviewer = { showEvidenceReviewer = false },
                )
            }
        }
    }
}
