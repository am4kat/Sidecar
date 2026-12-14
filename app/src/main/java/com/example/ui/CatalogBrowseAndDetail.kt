package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.CatalogAppItem
import com.example.domain.TransferJob
import com.example.domain.TransferJobKey
import com.example.domain.TransferStage
import com.example.domain.VerificationBadgeState
import com.example.ui.theme.LocalSidecarSemantics
import com.example.ui.theme.MonoCodeStyle

@Composable
fun CatalogBrowsePane(
    uiState: CatalogUiState,
    isExpandedLayout: Boolean,
    onSearchChange: (String) -> Unit,
    onSelectApp: (String) -> Unit,
    onStartTransfer: (String) -> Unit,
    onCancelTransfer: (TransferJobKey, Long, Long) -> Unit,
    onRetryTransfer: (TransferJobKey, Long, Long) -> Unit,
    onOpenInstallPrompt: (TransferJobKey, Long, Long) -> Unit,
    onOpenEnroll: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val activeDevice = uiState.policySnapshot.activeDevice
    val deviceId = activeDevice?.deviceId.orEmpty()
    val semanticsColors = LocalSidecarSemantics.current

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .imePadding()
            .testTag("catalog_browse_lazy_column"),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            OutlinedTextField(
                value = uiState.searchQuery,
                onValueChange = onSearchChange,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("catalog_search_input"),
                singleLine = true,
                placeholder = { Text(stringResource(R.string.search_apps_hint)) },
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                trailingIcon = {
                    if (uiState.searchQuery.isNotEmpty()) {
                        IconButton(
                            onClick = { onSearchChange("") },
                            modifier = Modifier.minimumInteractiveComponentSize(),
                        ) {
                            Icon(Icons.Outlined.Clear, contentDescription = "Clear search")
                        }
                    }
                },
            )
        }

        if (activeDevice?.isOffline == true) {
            item {
                NoticeBannerCard(
                    icon = Icons.Outlined.CloudOff,
                    title = "Offline device",
                    body = stringResource(R.string.offline_banner_message),
                    containerColor = semanticsColors.warningContainer,
                    contentColor = semanticsColors.onWarningContainer,
                    testTag = "offline_notice_card",
                )
            }
        }

        if (activeDevice?.isRevoked == true) {
            item {
                NoticeBannerCard(
                    icon = Icons.Outlined.WarningAmber,
                    title = "${activeDevice.label} revoked",
                    body = "This device can no longer browse private collections or download updates. ${stringResource(R.string.installed_copies_notice)}",
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    testTag = "revoked_device_card",
                )
            }
        } else if (uiState.policySnapshot.installedCopiesNote != null) {
            item {
                NoticeBannerCard(
                    icon = Icons.Outlined.Info,
                    title = "Access updated",
                    body = uiState.policySnapshot.installedCopiesNote,
                    containerColor = semanticsColors.warningContainer,
                    contentColor = semanticsColors.onWarningContainer,
                    testTag = "installed_copies_remain_card",
                )
            }
        }

        val hasAnyApps = uiState.discovery.updatesAvailable.isNotEmpty() ||
            uiState.discovery.otherApps.isNotEmpty()

        if (!hasAnyApps) {
            item {
                EmptyCatalogCard(
                    isSearchActive = uiState.searchQuery.isNotBlank(),
                    isRehearsal = uiState.policySnapshot.isRehearsalBuild,
                )
            }
        } else {
            if (uiState.discovery.updatesAvailable.isNotEmpty()) {
                item {
                    SectionHeader(
                        title = stringResource(R.string.updates_available_heading),
                        count = uiState.discovery.updatesAvailable.size,
                    )
                }
                items(
                    items = uiState.discovery.updatesAvailable,
                    key = { "update_${it.packageId}" },
                ) { app ->
                    val job = uiState.policySnapshot.transferJobs[TransferJobKey(deviceId, app.packageId)]
                    CatalogAppRowCard(
                        app = app,
                        job = job,
                        isSelected = isExpandedLayout && uiState.selectedPackageId == app.packageId,
                        isOffline = activeDevice?.isOffline == true,
                        onSelect = { onSelectApp(app.packageId) },
                        onStartTransfer = { onStartTransfer(app.packageId) },
                        onCancelTransfer = onCancelTransfer,
                        onRetryTransfer = onRetryTransfer,
                        onOpenInstallPrompt = onOpenInstallPrompt,
                        onOpenEnroll = onOpenEnroll,
                    )
                }
            }

            if (uiState.discovery.otherApps.isNotEmpty()) {
                item {
                    SectionHeader(
                        title = stringResource(R.string.collection_apps_heading),
                        count = uiState.discovery.otherApps.size,
                    )
                }
                items(
                    items = uiState.discovery.otherApps,
                    key = { "app_${it.packageId}" },
                ) { app ->
                    val job = uiState.policySnapshot.transferJobs[TransferJobKey(deviceId, app.packageId)]
                    CatalogAppRowCard(
                        app = app,
                        job = job,
                        isSelected = isExpandedLayout && uiState.selectedPackageId == app.packageId,
                        isOffline = activeDevice?.isOffline == true,
                        onSelect = { onSelectApp(app.packageId) },
                        onStartTransfer = { onStartTransfer(app.packageId) },
                        onCancelTransfer = onCancelTransfer,
                        onRetryTransfer = onRetryTransfer,
                        onOpenInstallPrompt = onOpenInstallPrompt,
                        onOpenEnroll = onOpenEnroll,
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionHeader(title: String, count: Int) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp)
            .semantics { heading() },
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Surface(
            shape = MaterialTheme.shapes.small,
            color = MaterialTheme.colorScheme.secondaryContainer,
        ) {
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CatalogAppRowCard(
    app: CatalogAppItem,
    job: TransferJob?,
    isSelected: Boolean,
    isOffline: Boolean,
    onSelect: () -> Unit,
    onStartTransfer: () -> Unit,
    onCancelTransfer: (TransferJobKey, Long, Long) -> Unit,
    onRetryTransfer: (TransferJobKey, Long, Long) -> Unit,
    onOpenInstallPrompt: (TransferJobKey, Long, Long) -> Unit,
    onOpenEnroll: () -> Unit,
) {
    val border = if (isSelected) {
        BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
    } else {
        BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("app_card_${app.packageId}")
            .clickable(onClick = onSelect),
        colors = CardDefaults.cardColors(
            containerColor = if (isSelected) {
                MaterialTheme.colorScheme.surfaceContainerHigh
            } else {
                MaterialTheme.colorScheme.surface
            },
        ),
        border = border,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CatalogAppBadge(
                    iconKind = app.iconKind,
                    appName = app.name,
                    collectionName = app.collectionName,
                )
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = app.name,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        text = "${app.collectionName} · ${app.publisher}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = app.packageId,
                        style = MonoCodeStyle,
                        color = MaterialTheme.colorScheme.secondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                InfoPill(
                    text = if (app.hasUpdate) {
                        "Update ${app.installedVersionName} → ${app.versionName}"
                    } else if (app.installedVersionCode != null) {
                        "Installed ${app.installedVersionName}"
                    } else {
                        "v${app.versionName}"
                    },
                    highlighted = app.hasUpdate,
                )
                InfoPill(text = app.sizeLabel, highlighted = false)
            }

            if (job != null && job.stage != TransferStage.INSTALLED) {
                androidx.compose.runtime.key(job.key, job.attemptId, job.scenarioGeneration) {
                    TransferProgressInline(
                        job = job,
                        onCancel = { onCancelTransfer(job.key, job.attemptId, job.scenarioGeneration) },
                        onRetry = { onRetryTransfer(job.key, job.attemptId, job.scenarioGeneration) },
                        onConfirmInstall = { onOpenInstallPrompt(job.key, job.attemptId, job.scenarioGeneration) },
                        onOpenEnroll = onOpenEnroll,
                        onInspectApp = onSelect,
                    )
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        onClick = onSelect,
                        modifier = Modifier.minimumInteractiveComponentSize(),
                    ) {
                        Text("Details")
                    }
                    when {
                        app.hasUpdate -> Button(
                            onClick = onStartTransfer,
                            enabled = !isOffline,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("action_update_${app.packageId}"),
                        ) {
                            Icon(Icons.Outlined.SystemUpdate, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.size(6.dp))
                            Text(if (isOffline) "Offline" else "Update")
                        }
                        app.installedVersionCode == null -> Button(
                            onClick = onStartTransfer,
                            enabled = !isOffline,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("action_install_${app.packageId}"),
                        ) {
                            Text(if (isOffline) "Offline" else "Get")
                        }
                        else -> OutlinedButton(
                            onClick = onSelect,
                            modifier = Modifier.minimumInteractiveComponentSize(),
                        ) {
                            Text("Up to date")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun InfoPill(text: String, highlighted: Boolean) {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = if (highlighted) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = if (highlighted) {
                MaterialTheme.colorScheme.onPrimaryContainer
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TransferProgressInline(
    job: TransferJob,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onConfirmInstall: () -> Unit,
    onOpenEnroll: (() -> Unit)? = null,
    onInspectApp: (() -> Unit)? = null,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (job.stage == TransferStage.DOWNLOADING || job.stage == TransferStage.VERIFYING) {
            LinearProgressIndicator(
                progress = { job.progress },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        val stageLabel = buildString {
            append(job.stage.name.replace('_', ' '))
            if (job.failureStage != null) {
                append(" · ${job.failureStage.name}")
            }
        }
        Text(
            text = stageLabel,
            style = MaterialTheme.typography.labelMedium,
            color = if (job.stage == TransferStage.FAILED) {
                MaterialTheme.colorScheme.error
            } else {
                MaterialTheme.colorScheme.primary
            },
        )
        Text(
            text = job.statusMessage,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            when (job.stage) {
                TransferStage.DOWNLOADING, TransferStage.AUTHORIZING, TransferStage.VERIFYING -> {
                    OutlinedButton(
                        onClick = onCancel,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("cancel_transfer_${job.key.packageId}"),
                    ) {
                        Text("Cancel")
                    }
                }
                TransferStage.AWAITING_INSTALL_CONFIRM -> {
                    Button(
                        onClick = onConfirmInstall,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("confirm_install_${job.key.packageId}"),
                    ) {
                        Text("Review Install Prompt")
                    }
                    OutlinedButton(
                        onClick = onCancel,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("cancel_transfer_${job.key.packageId}"),
                    ) {
                        Text("Cancel")
                    }
                }
                TransferStage.FAILED, TransferStage.CANCELLED -> {
                    Button(
                        onClick = onRetry,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("retry_transfer_${job.key.packageId}"),
                    ) {
                        Text(if (job.stage == TransferStage.CANCELLED) "Resume" else "Retry")
                    }
                    when (job.failureStage) {
                        com.example.domain.FailureStage.AUTHORIZATION -> if (onOpenEnroll != null) {
                            OutlinedButton(
                                onClick = onOpenEnroll,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("recovery_enroll_${job.key.packageId}"),
                            ) {
                                Text("Check Enroll")
                            }
                        }
                        com.example.domain.FailureStage.ARTIFACT_VERIFICATION,
                        com.example.domain.FailureStage.INSTALLER,
                        com.example.domain.FailureStage.OFFLINE,
                        null -> if (onInspectApp != null) {
                            OutlinedButton(
                                onClick = onInspectApp,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("recovery_inspect_${job.key.packageId}"),
                            ) {
                                Text("Inspect App")
                            }
                        }
                    }
                }
                TransferStage.INSTALLED -> Unit
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AppDetailPane(
    app: CatalogAppItem?,
    job: TransferJob?,
    isOffline: Boolean,
    helpExpanded: Boolean,
    showBackButton: Boolean,
    onBack: () -> Unit,
    onToggleHelp: () -> Unit,
    onStartTransfer: (String) -> Unit,
    onCancelTransfer: (TransferJobKey, Long, Long) -> Unit,
    onRetryTransfer: (TransferJobKey, Long, Long) -> Unit,
    onOpenInstallPrompt: (TransferJobKey, Long, Long) -> Unit,
    onOpenEnroll: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    if (showBackButton && app != null) {
        BackHandler(onBack = onBack)
    }

    if (app == null) {
        Column(
            modifier = modifier
                .fillMaxSize()
                .padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(
                imageVector = Icons.Outlined.Shield,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.secondary,
                modifier = Modifier.size(40.dp),
            )
            Spacer(Modifier.height(12.dp))
            Text(
                text = "Select an authorized app",
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                text = "Choose an app from the catalog to inspect version, compatibility, release notes, and verification state.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
            .widthIn(max = 680.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (showBackButton) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.minimumInteractiveComponentSize(),
                ) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back to catalog")
                }
                Text("Back to catalog", style = MaterialTheme.typography.titleSmall)
            }
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CatalogAppBadge(
                iconKind = app.iconKind,
                appName = app.name,
                collectionName = app.collectionName,
                size = 64.dp,
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = app.name,
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier
                        .semantics { heading() }
                        .testTag("detail_app_title"),
                )
                Text(
                    text = "${app.collectionName} collection · ${app.publisher}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = app.packageId,
                    style = MonoCodeStyle,
                    color = MaterialTheme.colorScheme.secondary,
                )
            }
        }

        if (job != null && job.stage != TransferStage.INSTALLED) {
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    androidx.compose.runtime.key(job.key, job.attemptId, job.scenarioGeneration) {
                        TransferProgressInline(
                            job = job,
                            onCancel = { onCancelTransfer(job.key, job.attemptId, job.scenarioGeneration) },
                            onRetry = { onRetryTransfer(job.key, job.attemptId, job.scenarioGeneration) },
                            onConfirmInstall = { onOpenInstallPrompt(job.key, job.attemptId, job.scenarioGeneration) },
                            onOpenEnroll = onOpenEnroll,
                        )
                    }
                }
            }
        } else {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = { onStartTransfer(app.packageId) },
                    enabled = !isOffline && (app.hasUpdate || app.installedVersionCode == null),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("detail_primary_action"),
                ) {
                    Text(
                        when {
                            isOffline -> "Offline — cannot download"
                            app.hasUpdate -> "Update to ${app.versionName}"
                            app.installedVersionCode == null -> "Download ${app.versionName}"
                            else -> "Installed (${app.installedVersionName})"
                        },
                    )
                }
            }
        }

        HorizontalDivider()

        DetailMetadataRow("Version", "${app.versionName} (code ${app.versionCode})")
        DetailMetadataRow("Installed locally", app.installedVersionName?.let { "$it (code ${app.installedVersionCode})" } ?: "Not installed")
        DetailMetadataRow("Download size", app.sizeLabel)
        DetailMetadataRow("Compatibility", app.compatibilityLabel)
        DetailMetadataRow("Publisher", app.publisher)
        DetailMetadataRow(
            "Verification state",
            when (app.verificationState) {
                VerificationBadgeState.VERIFIED -> "Verified signer & SHA-256 manifest"
                VerificationBadgeState.DIGEST_MISMATCH -> "Alert: injected digest mismatch fault"
                VerificationBadgeState.SIGNER_CHANGED -> "Alert: injected signer mismatch fault"
                VerificationBadgeState.UNVERIFIED -> "Unverified"
            },
        )
        DetailMetadataRow("APK SHA-256", app.expectedSha256, monospace = true)
        DetailMetadataRow("Signer digest", app.signerDigest, monospace = true)

        Surface(
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text("Release notes", style = MaterialTheme.typography.titleSmall)
                Text(app.releaseNotes, style = MaterialTheme.typography.bodyMedium)
            }
        }

        // Progressive disclosure for help
        Surface(
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .clickable(onClick = onToggleHelp)
                        .padding(horizontal = 14.dp, vertical = 12.dp)
                        .testTag("progressive_help_toggle"),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.AutoMirrored.Outlined.HelpOutline, contentDescription = null)
                        Text(
                            text = stringResource(R.string.how_private_installs_work),
                            style = MaterialTheme.typography.titleSmall,
                        )
                    }
                    Icon(
                        imageVector = if (helpExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                        contentDescription = if (helpExpanded) "Collapse help" else "Expand help",
                    )
                }
                AnimatedVisibility(visible = helpExpanded) {
                    Column(
                        modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(
                                Icons.Outlined.VerifiedUser,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = "1. Authorization is rechecked at download and immediately before installation. 2. SHA-256 and signer checks run before the system installer prompt. 3. System confirmation is simulated here; installed local copies stay on your device even if collection access is withdrawn.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailMetadataRow(
    label: String,
    value: String,
    monospace: Boolean = false,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = if (monospace) MonoCodeStyle else MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun NoticeBannerCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    body: String,
    containerColor: androidx.compose.ui.graphics.Color,
    contentColor: androidx.compose.ui.graphics.Color,
    testTag: String,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag),
        shape = MaterialTheme.shapes.medium,
        color = containerColor,
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Icon(icon, contentDescription = null, tint = contentColor)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = contentColor)
                Text(body, style = MaterialTheme.typography.bodySmall, color = contentColor)
            }
        }
    }
}

@Composable
private fun EmptyCatalogCard(
    isSearchActive: Boolean,
    isRehearsal: Boolean,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("empty_catalog_card"),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(
                imageVector = Icons.Outlined.Shield,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.secondary,
                modifier = Modifier.size(36.dp),
            )
            Text(
                text = if (isSearchActive) {
                    "No matching authorized apps"
                } else {
                    stringResource(R.string.empty_catalog_title)
                },
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                text = when {
                    isSearchActive -> "Try clearing your search filter or check active collections."
                    isRehearsal -> "No authorized collections remain for this device. Already installed local copies remain on the device."
                    else -> stringResource(R.string.empty_catalog_body)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
