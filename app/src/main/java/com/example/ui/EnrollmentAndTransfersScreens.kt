package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.LinkOff
import androidx.compose.material.icons.outlined.LockClock
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.example.domain.EnrollmentGrant
import com.example.domain.EnrollmentStatus
import com.example.domain.TransferJobKey
import com.example.ui.theme.LocalSidecarSemantics
import com.example.ui.theme.MonoCodeStyle

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EnrollScreen(
    uiState: CatalogUiState,
    onCreateOffer: (targetDeviceId: String, collectionId: String) -> Unit,
    onConfirmIdentity: (String) -> Unit,
    onApproveByOwner: (String) -> Unit,
    onRedeemGrant: (grantId: String, deviceId: String) -> Unit,
    onCancelGrant: (String) -> Unit,
    onReopenStaleLink: (grantId: String, deviceId: String) -> Unit,
    onCopyLinkFeedback: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val snapshot = uiState.policySnapshot
    val activeDevice = snapshot.activeDevice
    val grant = snapshot.activeGrant
    val clipboard = LocalClipboardManager.current
    val semanticsColors = LocalSidecarSemantics.current

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("enroll_lazy_column"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            QrIllustrationCard(
                grantLabel = grant?.grantId ?: "Private Family Invite",
            )
        }

        if (!snapshot.isRehearsalBuild && activeDevice == null) {
            item {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "Device enrollment requires a configured catalog host",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            text = "This production build ships with zero synthetic identities or test grants. Pair with a self-hosted family catalog server implementing the documented Enrollment API.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            return@LazyColumn
        }

        if (grant == null) {
            item {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp)
                            .widthIn(max = 640.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text("Start a single-use 60s enrollment", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "Create a device-bound enrollment link for ${activeDevice?.label ?: "a device"}. It stays inert until identity confirmation and publisher approval are both completed within 60 seconds.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (activeDevice != null) {
                                Button(
                                    onClick = { onCreateOffer(activeDevice.deviceId, "garden") },
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("create_enrollment_button"),
                                ) {
                                    Text("Create Garden offer (${activeDevice.label})")
                                }
                                OutlinedButton(
                                    onClick = { onCreateOffer(activeDevice.deviceId, "home") },
                                    modifier = Modifier.minimumInteractiveComponentSize(),
                                ) {
                                    Text("Create Home offer")
                                }
                            }
                        }
                    }
                }
            }
        } else {
            item {
                ActiveGrantCard(
                    grant = grant,
                    nowMillis = snapshot.nowMillis,
                    activeDeviceId = activeDevice?.deviceId.orEmpty(),
                    warningBg = semanticsColors.warningContainer,
                    warningFg = semanticsColors.onWarningContainer,
                    onCopyLink = {
                        clipboard.setText(AnnotatedString(grant.linkUri))
                        onCopyLinkFeedback("Copied link (${grant.grantId}). Copied link alone grants nothing.")
                    },
                    onConfirmIdentity = { onConfirmIdentity(grant.grantId) },
                    onApproveByOwner = { onApproveByOwner(grant.grantId) },
                    onRedeem = {
                        onRedeemGrant(grant.grantId, activeDevice?.deviceId ?: grant.targetDeviceId)
                    },
                    onCancel = { onCancelGrant(grant.grantId) },
                    onReopen = {
                        onReopenStaleLink(grant.grantId, activeDevice?.deviceId ?: grant.targetDeviceId)
                    },
                    onCreateNew = {
                        if (activeDevice != null) {
                            onCreateOffer(activeDevice.deviceId, grant.collectionId)
                        }
                    },
                )
            }
        }

        if (snapshot.staleGrantIds.isNotEmpty()) {
            item {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "Closed links (reopening must fail closed)",
                            style = MaterialTheme.typography.titleSmall,
                        )
                        snapshot.staleGrantIds.take(5).forEach { oldId ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(oldId, style = MonoCodeStyle)
                                OutlinedButton(
                                    onClick = {
                                        onReopenStaleLink(oldId, activeDevice?.deviceId.orEmpty())
                                    },
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("reopen_old_link_$oldId"),
                                ) {
                                    Icon(Icons.Outlined.LinkOff, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.size(6.dp))
                                    Text("Reopen old link")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ActiveGrantCard(
    grant: EnrollmentGrant,
    nowMillis: Long,
    activeDeviceId: String,
    warningBg: androidx.compose.ui.graphics.Color,
    warningFg: androidx.compose.ui.graphics.Color,
    onCopyLink: () -> Unit,
    onConfirmIdentity: () -> Unit,
    onApproveByOwner: () -> Unit,
    onRedeem: () -> Unit,
    onCancel: () -> Unit,
    onReopen: () -> Unit,
    onCreateNew: () -> Unit,
) {
    val remaining = grant.remainingSeconds(nowMillis)
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("active_grant_card"),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${grant.collectionName} · ${grant.targetDeviceLabel}",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = grant.linkUri,
                        style = MonoCodeStyle,
                        color = MaterialTheme.colorScheme.secondary,
                    )
                }
                OutlinedButton(
                    onClick = onCopyLink,
                    modifier = Modifier.minimumInteractiveComponentSize(),
                ) {
                    Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.size(4.dp))
                    Text("Copy")
                }
            }

            Surface(
                shape = MaterialTheme.shapes.small,
                color = if (grant.status == EnrollmentStatus.AWAITING_GATES) warningBg else MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        Icons.Outlined.LockClock,
                        contentDescription = null,
                        tint = if (grant.status == EnrollmentStatus.AWAITING_GATES) warningFg else MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = when (grant.status) {
                            EnrollmentStatus.AWAITING_GATES ->
                                "Single-use device-bound · ${remaining}s left (strict: now < expiresAt)"
                            EnrollmentStatus.REDEEMED -> "Redeemed (single-use complete)"
                            EnrollmentStatus.EXPIRED -> "Expired (60s window elapsed)"
                            EnrollmentStatus.CANCELLED -> "Cancelled"
                            EnrollmentStatus.REVOKED -> "Revoked"
                        },
                        style = MaterialTheme.typography.labelLarge,
                        color = if (grant.status == EnrollmentStatus.AWAITING_GATES) warningFg else MaterialTheme.colorScheme.onSurface,
                    )
                }
            }

            if (grant.failureReason != null) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.errorContainer,
                ) {
                    Text(
                        text = grant.failureReason,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp)
                            .testTag("grant_failure_reason"),
                    )
                }
            }

            HorizontalDivider()

            GateStepRow(
                stepNumber = "1",
                title = "Identity confirmation",
                done = grant.identityConfirmed,
                actionLabel = "Confirm identity",
                enabled = grant.status == EnrollmentStatus.AWAITING_GATES && !grant.identityConfirmed,
                testTag = "gate_confirm_identity",
                onAction = onConfirmIdentity,
            )
            GateStepRow(
                stepNumber = "2",
                title = "Publisher owner approval",
                done = grant.ownerApproved,
                actionLabel = "Approve as owner",
                enabled = grant.status == EnrollmentStatus.AWAITING_GATES && !grant.ownerApproved,
                testTag = "gate_owner_approval",
                onAction = onApproveByOwner,
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = onRedeem,
                    enabled = grant.status == EnrollmentStatus.AWAITING_GATES,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("gate_redeem_grant"),
                ) {
                    Icon(Icons.Outlined.VerifiedUser, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(6.dp))
                    Text("Redeem on ${if (activeDeviceId == grant.targetDeviceId) "this device" else "current device"}")
                }
                if (grant.status == EnrollmentStatus.AWAITING_GATES) {
                    OutlinedButton(
                        onClick = onCancel,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("gate_cancel_grant"),
                    ) {
                        Text("Cancel offer")
                    }
                } else {
                    OutlinedButton(
                        onClick = onReopen,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("gate_reopen_grant"),
                    ) {
                        Text("Test reopen old link")
                    }
                    OutlinedButton(
                        onClick = onCreateNew,
                        modifier = Modifier.minimumInteractiveComponentSize(),
                    ) {
                        Text("New offer")
                    }
                }
            }
        }
    }
}

@Composable
private fun GateStepRow(
    stepNumber: String,
    title: String,
    done: Boolean,
    actionLabel: String,
    enabled: Boolean,
    testTag: String,
    onAction: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f),
        ) {
            if (done) {
                Icon(
                    Icons.Outlined.CheckCircle,
                    contentDescription = "$title completed",
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
            Text(
                text = "Step $stepNumber · $title",
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        if (!done) {
            OutlinedButton(
                onClick = onAction,
                enabled = enabled,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag(testTag),
            ) {
                Text(actionLabel)
            }
        } else {
            Text(
                text = "Confirmed",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
fun TransfersScreen(
    uiState: CatalogUiState,
    onCancelTransfer: (TransferJobKey, Long, Long) -> Unit,
    onRetryTransfer: (TransferJobKey, Long, Long) -> Unit,
    onOpenInstallPrompt: (TransferJobKey, Long, Long) -> Unit,
    onOpenEnroll: () -> Unit = {},
    onInspectApp: (String) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val jobs = uiState.policySnapshot.transferJobs.values.toList().reversed()
    val events = uiState.policySnapshot.eventLog

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = "Device-scoped transfer queue",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.semantics { heading() },
                    )
                    Text(
                        text = "Jobs are keyed by (deviceId, packageId) so Phone and Tablet update independently. Authorization, artifact verification, and simulated system installer outcomes are reported separately.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        if (jobs.isEmpty()) {
            item {
                Text(
                    text = "No transfers started yet. Select an app in Catalog to start a download or update.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
            }
        } else {
            items(jobs, key = { "${it.key.deviceId}_${it.key.packageId}" }) { job ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = "${job.appName} (${job.targetVersionName})",
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            text = "Device: ${job.key.deviceId} · Package: ${job.key.packageId}",
                            style = MonoCodeStyle,
                            color = MaterialTheme.colorScheme.secondary,
                        )
                        androidx.compose.runtime.key(job.key, job.attemptId, job.scenarioGeneration) {
                            TransferProgressInline(
                                job = job,
                                onCancel = { onCancelTransfer(job.key, job.attemptId, job.scenarioGeneration) },
                                onRetry = { onRetryTransfer(job.key, job.attemptId, job.scenarioGeneration) },
                                onConfirmInstall = { onOpenInstallPrompt(job.key, job.attemptId, job.scenarioGeneration) },
                                onOpenEnroll = onOpenEnroll,
                                onInspectApp = { onInspectApp(job.key.packageId) },
                            )
                        }
                    }
                }
            }
        }

        if (events.isNotEmpty()) {
            item {
                Spacer(Modifier.height(6.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Outlined.History, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text("Policy & verification log", style = MaterialTheme.typography.titleSmall)
                }
            }
            items(events.take(12)) { entry ->
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = entry.category,
                            style = MonoCodeStyle,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = entry.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        }
    }
}
