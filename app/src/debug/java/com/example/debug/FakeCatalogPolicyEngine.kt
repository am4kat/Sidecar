package com.example.debug

import com.example.domain.AccessAuthorizationService
import com.example.domain.ArtifactRetrievalService
import com.example.domain.AuthDecision
import com.example.domain.CatalogAppItem
import com.example.domain.CatalogDiscoveryService
import com.example.domain.CatalogEnvironment
import com.example.domain.CatalogEventEntry
import com.example.domain.CatalogPolicySnapshot
import com.example.domain.CollectionManagementService
import com.example.domain.CollectionSummary
import com.example.domain.ControllableClock
import com.example.domain.DeviceProfile
import com.example.domain.DiscoverySnapshot
import com.example.domain.EnrollmentGrant
import com.example.domain.EnrollmentStatus
import com.example.domain.FailureStage
import com.example.domain.FaultType
import com.example.domain.IdentityAuthPort
import com.example.domain.InstallOutcome
import com.example.domain.PackageInstallPort
import com.example.domain.PersonaRole
import com.example.domain.RedemptionResult
import com.example.domain.RehearsalController
import com.example.domain.TransferJob
import com.example.domain.TransferJobKey
import com.example.domain.TransferStage
import com.example.domain.VerificationBadgeState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.min

/**
 * Pure Kotlin policy & rehearsal engine compiled strictly in `debug` builds.
 * Enforces:
 * - Strict enrollment expiry: `now < expiresAtMillis` (exactly 60,000 ms rejects)
 * - Device-scoped job keying: `TransferJobKey(deviceId, packageId)`
 * - Pre-install authorization recheck & stale-cache rejection
 * - Immediate listing/search/detail/grant cleanup on collection withdrawal
 */
class FakeCatalogPolicyEngine :
    CatalogEnvironment,
    ControllableClock,
    IdentityAuthPort,
    CollectionManagementService,
    CatalogDiscoveryService,
    AccessAuthorizationService,
    ArtifactRetrievalService,
    PackageInstallPort,
    RehearsalController {

    companion object {
        const val ENROLLMENT_TTL_MILLIS = 60_000L
    }

    private val lock = Any()

    private var nowOffsetMillis: Long = 0L
    private var activeDeviceId: String = SyntheticSeedFixtures.DEVICE_ROWAN_PHONE
    private var devices: MutableMap<String, DeviceProfile> = linkedMapOf()
    private var collectionsMap: MutableMap<String, CollectionSummary> = linkedMapOf()
    private var memberships: MutableMap<String, MutableSet<String>> = linkedMapOf()
    private var installedVersions: MutableMap<TransferJobKey, Int> = linkedMapOf()
    private var apps: List<CatalogAppItem> = emptyList()
    private var transferJobs: MutableMap<TransferJobKey, TransferJob> = linkedMapOf()
    private var grants: MutableMap<String, EnrollmentGrant> = linkedMapOf()
    private var activeGrantId: String? = null
    private var staleGrantIds: MutableList<String> = mutableListOf()
    private var installedCopiesNote: String? = null
    private var activeFault: FaultType = FaultType.NONE
    private var staleCacheSimulated: Boolean = false
    private var grantCounter: Int = 100
    private var transferAttemptCounter: Long = 0L
    private var scenarioGeneration: Long = 0L
    private var eventLog: MutableList<CatalogEventEntry> = mutableListOf()

    private val _state = MutableStateFlow(buildSnapshotLocked())
    override val state: StateFlow<CatalogPolicySnapshot> = _state.asStateFlow()

    override val clock: ControllableClock = this
    override val identityAuth: IdentityAuthPort = this
    override val collections: CollectionManagementService = this
    override val discovery: CatalogDiscoveryService = this
    override val authorization: AccessAuthorizationService = this
    override val retrieval: ArtifactRetrievalService = this
    override val installer: PackageInstallPort = this
    override val rehearsal: RehearsalController = this

    init {
        resetAll()
    }

    override fun nowMillis(): Long = synchronized(lock) {
        SyntheticSeedFixtures.BASE_TIME_MILLIS + nowOffsetMillis
    }

    override fun advanceByMillis(deltaMillis: Long) = synchronized(lock) {
        require(deltaMillis >= 0L) { "Controllable clock can only advance forward." }
        nowOffsetMillis += deltaMillis
        expireStaleGrantIfNeededLocked()
        appendLogLocked("Clock", "Advanced clock by +${deltaMillis} ms (offset=${nowOffsetMillis} ms).")
        publishLocked()
    }

    override fun reset() = synchronized(lock) {
        nowOffsetMillis = 0L
        appendLogLocked("Clock", "Reset clock offset to 0 ms.")
        publishLocked()
    }

    override fun activeDevice(): DeviceProfile? = synchronized(lock) {
        devices[activeDeviceId]
    }

    override fun availableDevices(): List<DeviceProfile> = synchronized(lock) {
        devices.values.toList()
    }

    override fun selectDevice(deviceId: String) = synchronized(lock) {
        if (devices.containsKey(deviceId)) {
            activeDeviceId = deviceId
            val device = devices.getValue(deviceId)
            appendLogLocked("Persona", "Switched active device to ${device.label}.")
            publishLocked()
        }
    }

    override fun confirmIdentityForGrant(grantId: String): EnrollmentGrant? = synchronized(lock) {
        val current = grants[grantId] ?: return@synchronized null
        if (current.status != EnrollmentStatus.AWAITING_GATES) return@synchronized current
        val updated = current.copy(identityConfirmed = true)
        grants[grantId] = updated
        appendLogLocked("Enroll", "Confirmed recipient identity for grant $grantId.")
        publishLocked()
        updated
    }

    override fun collectionsForDevice(deviceId: String): List<CollectionSummary> = synchronized(lock) {
        val device = devices[deviceId] ?: return@synchronized emptyList()
        if (device.isRevoked) return@synchronized emptyList()
        val allowedIds = memberships[deviceId].orEmpty()
        allowedIds.mapNotNull { id ->
            collectionsMap[id]?.takeIf { !it.isWithdrawn }
        }
    }

    override fun withdrawCollection(collectionId: String) = synchronized(lock) {
        val col = collectionsMap[collectionId] ?: return@synchronized
        collectionsMap[collectionId] = col.copy(isWithdrawn = true)
        memberships.values.forEach { it.remove(collectionId) }

        // Fail any active or awaiting-confirmation jobs in this collection across ALL devices.
        val updatedJobs = LinkedHashMap<TransferJobKey, TransferJob>()
        transferJobs.forEach { (key, job) ->
            if (job.collectionId == collectionId && !job.isTerminal) {
                updatedJobs[key] = job.copy(
                    stage = TransferStage.FAILED,
                    failureStage = FailureStage.AUTHORIZATION,
                    statusMessage = "${col.displayName} access withdrawn. Authorization recheck failed; listings and pending grants cleared.",
                )
            } else {
                updatedJobs[key] = job
            }
        }
        transferJobs = updatedJobs

        // Revoke any pending/active grants targeting this collection.
        grants.forEach { (id, grant) ->
            if (grant.collectionId == collectionId && grant.status == EnrollmentStatus.AWAITING_GATES) {
                grants[id] = grant.copy(
                    status = EnrollmentStatus.REVOKED,
                    failureReason = "${col.displayName} collection withdrawn.",
                )
                if (!staleGrantIds.contains(id)) staleGrantIds.add(id)
            }
        }

        val hadLocalCopies = installedVersions.keys.any { key ->
            apps.any { it.packageId == key.packageId && it.collectionId == collectionId }
        }
        installedCopiesNote = if (hadLocalCopies) {
            "${col.displayName} access was withdrawn on all devices. Installed local copies remain on the device, while Home and Jules remain untouched."
        } else {
            "${col.displayName} access was withdrawn on all devices. Home and Jules remain untouched."
        }

        appendLogLocked("Policy", "Withdrew ${col.displayName} collection across devices; preserved Home and Jules.")
        publishLocked()
    }

    override fun restoreCollection(collectionId: String) = synchronized(lock) {
        val col = collectionsMap[collectionId] ?: return@synchronized
        collectionsMap[collectionId] = col.copy(isWithdrawn = false)
        memberships[SyntheticSeedFixtures.DEVICE_ROWAN_PHONE]?.add(collectionId)
        memberships[SyntheticSeedFixtures.DEVICE_ROWAN_TABLET]?.add(collectionId)
        memberships[SyntheticSeedFixtures.DEVICE_PUBLISHER_CONSOLE]?.add(collectionId)
        installedCopiesNote = null
        appendLogLocked("Policy", "Restored ${col.displayName} collection for Rowan.")
        publishLocked()
    }

    override fun discover(deviceId: String, query: String): DiscoverySnapshot = synchronized(lock) {
        val authorizedColIds = collectionsForDevice(deviceId).map { it.id }.toSet()
        val normalized = query.trim().lowercase()
        val hydrated = apps
            .filter { it.collectionId in authorizedColIds }
            .map { app -> hydrateForDeviceLocked(deviceId, app) }
            .filter { app ->
                normalized.isEmpty() ||
                    app.name.lowercase().contains(normalized) ||
                    app.publisher.lowercase().contains(normalized) ||
                    app.packageId.lowercase().contains(normalized) ||
                    app.collectionName.lowercase().contains(normalized)
            }

        val updates = hydrated.filter { it.hasUpdate }.sortedBy { it.name }
        val others = hydrated.filter { !it.hasUpdate }.sortedBy { it.name }
        val localCopiesCount = installedVersions.keys.count { it.deviceId == deviceId }
        val withdrawnNames = collectionsMap.values.filter { it.isWithdrawn }.map { it.displayName }

        DiscoverySnapshot(
            updatesAvailable = updates,
            otherApps = others,
            installedLocalCopiesCount = localCopiesCount,
            withdrawnCollectionNames = withdrawnNames,
        )
    }

    override fun findApp(deviceId: String, packageId: String): CatalogAppItem? = synchronized(lock) {
        val authorizedColIds = collectionsForDevice(deviceId).map { it.id }.toSet()
        val app = apps.firstOrNull { it.packageId == packageId && it.collectionId in authorizedColIds }
            ?: return@synchronized null
        hydrateForDeviceLocked(deviceId, app)
    }

    override fun authorizeDownload(deviceId: String, packageId: String): AuthDecision = synchronized(lock) {
        authorizeInternalLocked(deviceId, packageId, isPreInstall = false)
    }

    override fun authorizePreInstall(deviceId: String, packageId: String): AuthDecision = synchronized(lock) {
        authorizeInternalLocked(deviceId, packageId, isPreInstall = true)
    }

    private fun authorizeInternalLocked(
        deviceId: String,
        packageId: String,
        isPreInstall: Boolean,
    ): AuthDecision {
        val targetDevice = devices[deviceId]
            ?: return AuthDecision.Denied("Unknown device $deviceId.")
        val currentSession = devices[activeDeviceId]

        if (isPreInstall) {
            if (currentSession == null || currentSession.deviceId != targetDevice.deviceId) {
                return AuthDecision.Denied(
                    reason = "Active device switched to ${currentSession?.label ?: "none"}; pre-install confirmation requires active device ${targetDevice.label}.",
                    isRevoked = false,
                )
            }
            if (currentSession.role != PersonaRole.RECIPIENT) {
                return AuthDecision.Denied(
                    reason = "${currentSession.label} cannot confirm recipient installations; switch to an authorized recipient device.",
                    isRevoked = false,
                )
            }
        }

        if (targetDevice.isOffline && !isPreInstall) {
            return AuthDecision.Denied(
                reason = "${targetDevice.label} is offline. Connect to verify authorization and download.",
                isOffline = true,
            )
        }

        val app = apps.firstOrNull { it.packageId == packageId }
            ?: return AuthDecision.Denied("Package $packageId does not exist.")
        val collection = collectionsMap[app.collectionId]
            ?: return AuthDecision.Denied("Collection ${app.collectionId} not found.")

        val stalePrefix = if (staleCacheSimulated) {
            "Live recheck overrode stale cached permission: "
        } else {
            ""
        }

        if (targetDevice.isRevoked) {
            return AuthDecision.Denied(
                reason = "${stalePrefix}${targetDevice.label} has been revoked.",
                isRevoked = true,
                isStaleCache = staleCacheSimulated,
            )
        }

        if (collection.isWithdrawn) {
            return AuthDecision.Denied(
                reason = "${stalePrefix}${collection.displayName} collection was withdrawn.",
                isRevoked = true,
                isStaleCache = staleCacheSimulated,
            )
        }

        val memberCols = memberships[deviceId].orEmpty()
        if (app.collectionId !in memberCols) {
            return AuthDecision.Denied(
                reason = "${stalePrefix}${targetDevice.label} is not authorized for ${collection.displayName}.",
                isRevoked = false,
                isStaleCache = staleCacheSimulated,
            )
        }

        return AuthDecision.Allowed
    }

    override fun createEnrollmentOffer(targetDeviceId: String, collectionId: String): EnrollmentGrant = synchronized(lock) {
        val targetDevice = devices[targetDeviceId] ?: devices.getValue(SyntheticSeedFixtures.DEVICE_ROWAN_TABLET)
        val collection = collectionsMap[collectionId] ?: collectionsMap.getValue(SyntheticSeedFixtures.COLLECTION_GARDEN)
        val createdAt = nowMillis()
        val id = "grant-${++grantCounter}"
        val grant = EnrollmentGrant(
            grantId = id,
            linkUri = "sidecar://enroll/$id?device=${targetDevice.deviceId}&collection=${collection.id}",
            targetDeviceId = targetDevice.deviceId,
            targetDeviceLabel = targetDevice.label,
            collectionId = collection.id,
            collectionName = collection.displayName,
            createdAtMillis = createdAt,
            expiresAtMillis = createdAt + ENROLLMENT_TTL_MILLIS,
            identityConfirmed = false,
            ownerApproved = false,
            status = EnrollmentStatus.AWAITING_GATES,
        )
        grants[id] = grant
        activeGrantId = id
        appendLogLocked("Enroll", "Created 60s device-bound offer $id for ${targetDevice.label} (${collection.displayName}).")
        publishLocked()
        grant
    }

    override fun approveByOwner(grantId: String): EnrollmentGrant? = synchronized(lock) {
        val current = grants[grantId] ?: return@synchronized null
        if (current.status != EnrollmentStatus.AWAITING_GATES) return@synchronized current
        val updated = current.copy(ownerApproved = true)
        grants[grantId] = updated
        appendLogLocked("Enroll", "Publisher approved enrollment grant $grantId.")
        publishLocked()
        updated
    }

    override fun redeemGrant(grantId: String, redeemingDeviceId: String): RedemptionResult = synchronized(lock) {
        redeemInternalLocked(grantId, redeemingDeviceId, isReopen = false)
    }

    override fun reopenGrantLink(grantId: String, attemptingDeviceId: String): RedemptionResult = synchronized(lock) {
        redeemInternalLocked(grantId, attemptingDeviceId, isReopen = true)
    }

    private fun redeemInternalLocked(
        grantId: String,
        redeemingDeviceId: String,
        isReopen: Boolean,
    ): RedemptionResult {
        val current = grants[grantId]
            ?: return RedemptionResult.Failure("Link rejected (fail-closed): grant $grantId does not exist.", null)
        val now = nowMillis()

        // Single-use & terminal status guard (fail-closed on reopen or simultaneous attempt)
        if (current.status != EnrollmentStatus.AWAITING_GATES) {
            val reason = when (current.status) {
                EnrollmentStatus.REDEEMED -> "Link rejected (fail-closed): single-use grant $grantId was already redeemed."
                EnrollmentStatus.EXPIRED -> "Link rejected (fail-closed): grant $grantId expired."
                EnrollmentStatus.CANCELLED -> "Link rejected (fail-closed): grant $grantId was cancelled."
                EnrollmentStatus.REVOKED -> "Link rejected (fail-closed): collection or device was revoked."
                EnrollmentStatus.AWAITING_GATES -> ""
            }
            val failed = current.copy(failureReason = reason)
            grants[grantId] = failed
            appendLogLocked("Enroll", reason)
            publishLocked()
            return RedemptionResult.Failure(reason, failed)
        }

        // Strict expiry check: strictly `now < expiresAtMillis` (60,000 ms must reject)
        if (!(now < current.expiresAtMillis)) {
            val reason = "Enrollment expired (now=$now >= expiresAt=${current.expiresAtMillis}; 60s window elapsed)."
            val expired = current.copy(
                status = EnrollmentStatus.EXPIRED,
                failureReason = reason,
            )
            grants[grantId] = expired
            if (!staleGrantIds.contains(grantId)) staleGrantIds.add(grantId)
            appendLogLocked("Enroll", reason)
            publishLocked()
            return RedemptionResult.Failure(reason, expired)
        }

        if (current.targetDeviceId != redeemingDeviceId) {
            val label = devices[redeemingDeviceId]?.label ?: redeemingDeviceId
            val reason = "Device-bound check failed: $grantId is bound to ${current.targetDeviceLabel}, not $label."
            val failed = current.copy(failureReason = reason)
            grants[grantId] = failed
            appendLogLocked("Enroll", reason)
            publishLocked()
            return RedemptionResult.Failure(reason, failed)
        }

        if (!current.identityConfirmed) {
            val reason = "Copied link alone grants nothing: complete Identity Confirmation first."
            val failed = current.copy(failureReason = reason)
            grants[grantId] = failed
            appendLogLocked("Enroll", reason)
            publishLocked()
            return RedemptionResult.Failure(reason, failed)
        }

        if (!current.ownerApproved) {
            val reason = "Copied link alone grants nothing: Publisher Owner Approval is still pending."
            val failed = current.copy(failureReason = reason)
            grants[grantId] = failed
            appendLogLocked("Enroll", reason)
            publishLocked()
            return RedemptionResult.Failure(reason, failed)
        }

        val targetDevice = devices[redeemingDeviceId]
        if (targetDevice == null || targetDevice.isRevoked) {
            val reason = "Redemption rejected: device is revoked."
            val failed = current.copy(status = EnrollmentStatus.REVOKED, failureReason = reason)
            grants[grantId] = failed
            if (!staleGrantIds.contains(grantId)) staleGrantIds.add(grantId)
            appendLogLocked("Enroll", reason)
            publishLocked()
            return RedemptionResult.Failure(reason, failed)
        }

        if (targetDevice.isOffline) {
            val reason = "Redemption paused: ${targetDevice.label} is offline."
            val failed = current.copy(failureReason = reason)
            grants[grantId] = failed
            appendLogLocked("Enroll", reason)
            publishLocked()
            return RedemptionResult.Failure(reason, failed)
        }

        val collection = collectionsMap[current.collectionId]
        if (collection == null || collection.isWithdrawn) {
            val reason = "Redemption rejected: ${current.collectionName} collection is withdrawn."
            val failed = current.copy(status = EnrollmentStatus.REVOKED, failureReason = reason)
            grants[grantId] = failed
            if (!staleGrantIds.contains(grantId)) staleGrantIds.add(grantId)
            appendLogLocked("Enroll", reason)
            publishLocked()
            return RedemptionResult.Failure(reason, failed)
        }

        // Redeem atomically as single-use
        memberships.getOrPut(redeemingDeviceId) { linkedSetOf() }.add(current.collectionId)
        val redeemed = current.copy(
            status = EnrollmentStatus.REDEEMED,
            failureReason = null,
        )
        grants[grantId] = redeemed
        if (!staleGrantIds.contains(grantId)) staleGrantIds.add(grantId)
        appendLogLocked("Enroll", "Redeemed $grantId for ${targetDevice.label} -> ${collection.displayName}.")
        publishLocked()
        return RedemptionResult.Success(redeemed)
    }

    override fun cancelGrant(grantId: String): EnrollmentGrant? = synchronized(lock) {
        val current = grants[grantId] ?: return@synchronized null
        if (current.status != EnrollmentStatus.AWAITING_GATES) return@synchronized current
        val cancelled = current.copy(
            status = EnrollmentStatus.CANCELLED,
            failureReason = "Enrollment cancelled before redemption.",
        )
        grants[grantId] = cancelled
        if (!staleGrantIds.contains(grantId)) staleGrantIds.add(grantId)
        appendLogLocked("Enroll", "Cancelled enrollment grant $grantId.")
        publishLocked()
        cancelled
    }

    override fun startOrResumeTransfer(deviceId: String, packageId: String): TransferJob = synchronized(lock) {
        val key = TransferJobKey(deviceId, packageId)
        val existing = transferJobs[key]
        if (existing != null && !existing.isTerminal) {
            // Preserve the single active job per (deviceId, packageId) across rotation or re-entry.
            return@synchronized existing
        }

        val attemptId = ++transferAttemptCounter
        val generation = scenarioGeneration
        val app = apps.firstOrNull { it.packageId == packageId }
            ?: return@synchronized TransferJob(
                key = key,
                attemptId = attemptId,
                scenarioGeneration = generation,
                appName = packageId,
                collectionId = "",
                targetVersionCode = 0,
                targetVersionName = "",
                progress = 0f,
                stage = TransferStage.FAILED,
                failureStage = FailureStage.ARTIFACT_VERIFICATION,
                statusMessage = "Package not found in catalog.",
                downloadedBytes = 0L,
                totalBytes = 0L,
            )

        when (val auth = authorizeDownload(deviceId, packageId)) {
            is AuthDecision.Denied -> {
                val failStage = if (auth.isOffline) FailureStage.OFFLINE else FailureStage.AUTHORIZATION
                val failedJob = TransferJob(
                    key = key,
                    attemptId = attemptId,
                    scenarioGeneration = generation,
                    appName = app.name,
                    collectionId = app.collectionId,
                    targetVersionCode = app.versionCode,
                    targetVersionName = app.versionName,
                    progress = 0f,
                    stage = TransferStage.FAILED,
                    failureStage = failStage,
                    statusMessage = auth.reason,
                    downloadedBytes = 0L,
                    totalBytes = app.sizeBytes,
                )
                transferJobs[key] = failedJob
                appendLogLocked("Transfer", "Start denied for ${key.deviceId}/${app.name}: ${auth.reason}")
                publishLocked()
                return@synchronized failedJob
            }
            AuthDecision.Allowed -> {
                val job = TransferJob(
                    key = key,
                    attemptId = attemptId,
                    scenarioGeneration = generation,
                    appName = app.name,
                    collectionId = app.collectionId,
                    targetVersionCode = app.versionCode,
                    targetVersionName = app.versionName,
                    progress = 0.10f,
                    stage = TransferStage.DOWNLOADING,
                    failureStage = null,
                    statusMessage = "Authorized. Downloading ${app.versionName} (${app.sizeLabel})...",
                    downloadedBytes = (app.sizeBytes * 0.10f).toLong(),
                    totalBytes = app.sizeBytes,
                )
                transferJobs[key] = job
                appendLogLocked("Transfer", "Started attempt #$attemptId (gen #$generation) for (${key.deviceId}, ${app.packageId}) -> v${app.versionCode}.")
                publishLocked()
                return@synchronized job
            }
        }
    }

    override fun advanceTransfer(
        key: TransferJobKey,
        stepFraction: Float,
        expectedAttemptId: Long?,
        expectedGeneration: Long?,
    ): TransferJob? = synchronized(lock) {
        if (expectedGeneration != null && scenarioGeneration != expectedGeneration) {
            appendLogLocked("Transfer", "Ignored stale advance (gen #$expectedGeneration != active gen #$scenarioGeneration) for (${key.deviceId}, ${key.packageId}).")
            return@synchronized null
        }
        val current = transferJobs[key] ?: return@synchronized null
        if (expectedAttemptId != null && current.attemptId != expectedAttemptId) {
            appendLogLocked("Transfer", "Ignored stale advance (attempt #$expectedAttemptId != active attempt #${current.attemptId}) for (${key.deviceId}, ${key.packageId}).")
            return@synchronized null
        }
        if (expectedGeneration != null && current.scenarioGeneration != expectedGeneration) {
            appendLogLocked("Transfer", "Ignored stale advance (job gen #${current.scenarioGeneration} != expected #$expectedGeneration) for (${key.deviceId}, ${key.packageId}).")
            return@synchronized null
        }
        if (current.isTerminal || current.stage == TransferStage.AWAITING_INSTALL_CONFIRM) {
            return@synchronized current
        }

        // Recheck live authorization at every retrieval step
        when (val auth = authorizeDownload(key.deviceId, key.packageId)) {
            is AuthDecision.Denied -> {
                val failStage = if (auth.isOffline) FailureStage.OFFLINE else FailureStage.AUTHORIZATION
                val failed = current.copy(
                    stage = TransferStage.FAILED,
                    failureStage = failStage,
                    statusMessage = auth.reason,
                )
                transferJobs[key] = failed
                appendLogLocked("Transfer", "Mid-transfer auth recheck failed (${key.deviceId}, ${key.packageId}): ${auth.reason}")
                publishLocked()
                return@synchronized failed
            }
            AuthDecision.Allowed -> Unit
        }

        val nextProgress = min(1.0f, current.progress + stepFraction)
        val nextBytes = (current.totalBytes * nextProgress).toLong()

        val updated = if (nextProgress < 1.0f) {
            current.copy(
                progress = nextProgress,
                downloadedBytes = nextBytes,
                stage = TransferStage.DOWNLOADING,
                statusMessage = "Downloading ${(nextProgress * 100).toInt()}%...",
            )
        } else {
            // Verification & fault injection checks (prior to installer prompt)
            when (activeFault) {
                FaultType.DIGEST_MISMATCH -> current.copy(
                    progress = 1.0f,
                    downloadedBytes = current.totalBytes,
                    stage = TransferStage.FAILED,
                    failureStage = FailureStage.ARTIFACT_VERIFICATION,
                    statusMessage = "SHA-256 digest mismatch detected. Existing install and local data left intact.",
                )
                FaultType.CHANGED_SIGNER -> current.copy(
                    progress = 1.0f,
                    downloadedBytes = current.totalBytes,
                    stage = TransferStage.FAILED,
                    failureStage = FailureStage.ARTIFACT_VERIFICATION,
                    statusMessage = "Signing certificate digest changed. Update blocked; existing install intact.",
                )
                FaultType.LOWER_VERSION -> current.copy(
                    progress = 1.0f,
                    downloadedBytes = current.totalBytes,
                    stage = TransferStage.FAILED,
                    failureStage = FailureStage.ARTIFACT_VERIFICATION,
                    statusMessage = "Lower versionCode rejected (downgrade protection). Existing install intact.",
                )
                FaultType.LOW_SPACE -> current.copy(
                    progress = 1.0f,
                    downloadedBytes = current.totalBytes,
                    stage = TransferStage.FAILED,
                    failureStage = FailureStage.INSTALLER,
                    statusMessage = "Insufficient device storage for staging APK. Existing install intact.",
                )
                FaultType.NONE, FaultType.USER_CANCELLED -> current.copy(
                    progress = 1.0f,
                    downloadedBytes = current.totalBytes,
                    stage = TransferStage.AWAITING_INSTALL_CONFIRM,
                    failureStage = null,
                    statusMessage = "Digest & signer verified. Awaiting simulated system installer confirmation.",
                )
            }
        }

        transferJobs[key] = updated
        if (updated.stage == TransferStage.FAILED) {
            appendLogLocked("Verify", "${updated.appName}: ${updated.statusMessage}")
        } else if (updated.stage == TransferStage.AWAITING_INSTALL_CONFIRM) {
            appendLogLocked("Verify", "${updated.appName} passed artifact verification; awaiting install confirmation.")
        }
        publishLocked()
        updated
    }

    override fun cancelTransfer(
        key: TransferJobKey,
        expectedAttemptId: Long?,
        expectedGeneration: Long?,
    ): TransferJob? = synchronized(lock) {
        if (expectedGeneration != null && scenarioGeneration != expectedGeneration) {
            appendLogLocked("Transfer", "Rejected stale cancel (gen #$expectedGeneration != active gen #$scenarioGeneration) for (${key.deviceId}, ${key.packageId}).")
            publishLocked()
            return@synchronized null
        }
        val current = transferJobs[key]
        if (current == null) {
            appendLogLocked("Transfer", "Rejected cancel (no job present) for (${key.deviceId}, ${key.packageId}).")
            publishLocked()
            return@synchronized null
        }
        if (expectedAttemptId != null && current.attemptId != expectedAttemptId) {
            appendLogLocked("Transfer", "Rejected stale cancel (attempt #$expectedAttemptId != active attempt #${current.attemptId}) for (${key.deviceId}, ${key.packageId}).")
            publishLocked()
            return@synchronized null
        }
        if (expectedGeneration != null && current.scenarioGeneration != expectedGeneration) {
            appendLogLocked("Transfer", "Rejected stale cancel (job gen #${current.scenarioGeneration} != expected #$expectedGeneration) for (${key.deviceId}, ${key.packageId}).")
            publishLocked()
            return@synchronized null
        }
        if (current.isTerminal) {
            appendLogLocked("Transfer", "Rejected cancel in ineligible terminal stage ${current.stage.name} (attempt #${current.attemptId}, gen #$scenarioGeneration) for (${key.deviceId}, ${key.packageId}).")
            publishLocked()
            return@synchronized null
        }
        val cancelled = current.copy(
            stage = TransferStage.CANCELLED,
            failureStage = null,
            statusMessage = "Transfer cancelled by user. Any prior installed version remains intact.",
        )
        transferJobs[key] = cancelled
        appendLogLocked("Transfer", "Cancelled job (${key.deviceId}, ${key.packageId}) attempt #${current.attemptId} (gen #$scenarioGeneration).")
        publishLocked()
        cancelled
    }

    override fun retryTransfer(
        key: TransferJobKey,
        expectedAttemptId: Long?,
        expectedGeneration: Long?,
    ): TransferJob? = synchronized(lock) {
        if (expectedGeneration != null && scenarioGeneration != expectedGeneration) {
            appendLogLocked("Transfer", "Rejected stale retry (gen #$expectedGeneration != active gen #$scenarioGeneration) for (${key.deviceId}, ${key.packageId}).")
            publishLocked()
            return@synchronized null
        }
        val current = transferJobs[key]
        if (current == null) {
            appendLogLocked("Transfer", "Rejected retry (no job present) for (${key.deviceId}, ${key.packageId}).")
            publishLocked()
            return@synchronized null
        }
        if (expectedAttemptId != null && current.attemptId != expectedAttemptId) {
            appendLogLocked("Transfer", "Rejected stale retry (attempt #$expectedAttemptId != active attempt #${current.attemptId}) for (${key.deviceId}, ${key.packageId}).")
            publishLocked()
            return@synchronized null
        }
        if (expectedGeneration != null && current.scenarioGeneration != expectedGeneration) {
            appendLogLocked("Transfer", "Rejected stale retry (job gen #${current.scenarioGeneration} != expected #$expectedGeneration) for (${key.deviceId}, ${key.packageId}).")
            publishLocked()
            return@synchronized null
        }
        if (current.stage != TransferStage.FAILED && current.stage != TransferStage.CANCELLED) {
            appendLogLocked("Transfer", "Rejected retry in ineligible stage ${current.stage.name} (attempt #${current.attemptId}, gen #$scenarioGeneration) for (${key.deviceId}, ${key.packageId}).")
            publishLocked()
            return@synchronized null
        }
        transferJobs.remove(key)
        startOrResumeTransfer(key.deviceId, key.packageId)
    }

    override fun confirmSystemInstall(
        key: TransferJobKey,
        expectedAttemptId: Long,
        userCancelled: Boolean,
        expectedGeneration: Long?,
    ): InstallOutcome = synchronized(lock) {
        if (expectedGeneration != null && scenarioGeneration != expectedGeneration) {
            val reason = "Stale transfer generation (callback gen #$expectedGeneration != active gen #$scenarioGeneration). Replacement state left intact."
            appendLogLocked("Installer", "Rejected stale generation #$expectedGeneration for (${key.deviceId}, ${key.packageId}).")
            publishLocked()
            return@synchronized InstallOutcome.Rejected(FailureStage.INSTALLER, reason)
        }
        val current = transferJobs[key]
            ?: return@synchronized InstallOutcome.Rejected(
                FailureStage.INSTALLER,
                "No pending transfer found for (${key.deviceId}, ${key.packageId}).",
            )

        // 1. Bind confirmation strictly to a specific transfer attempt & generation so stale/superseded callbacks
        //    cannot hijack a replacement job or mutate unrelated state.
        if (current.attemptId != expectedAttemptId ||
            (expectedGeneration != null && current.scenarioGeneration != expectedGeneration)
        ) {
            val reason = "Superseded transfer prompt (callback attempt #$expectedAttemptId != active attempt #${current.attemptId}). Existing job left intact."
            appendLogLocked("Installer", "Rejected stale attempt #$expectedAttemptId for (${key.deviceId}, ${key.packageId}).")
            publishLocked()
            return@synchronized InstallOutcome.Rejected(FailureStage.INSTALLER, reason)
        }

        // 2. Reject any job not awaiting install confirmation (unfinished, failed, cancelled, or replay).
        if (current.stage != TransferStage.AWAITING_INSTALL_CONFIRM) {
            val failureStage = if (current.stage == TransferStage.FAILED &&
                current.failureStage == FailureStage.AUTHORIZATION
            ) {
                FailureStage.AUTHORIZATION
            } else {
                FailureStage.INSTALLER
            }
            val reason = when (current.stage) {
                TransferStage.FAILED -> "Transfer failed before confirmation: ${current.statusMessage}"
                TransferStage.CANCELLED -> "Transfer was cancelled; stale confirmation rejected."
                TransferStage.INSTALLED -> "Transfer already completed; replay confirmation rejected."
                TransferStage.AUTHORIZING, TransferStage.DOWNLOADING, TransferStage.VERIFYING ->
                    "Transfer is still in ${current.stage.name}; only AWAITING_INSTALL_CONFIRM may install."
                TransferStage.AWAITING_INSTALL_CONFIRM -> ""
            }
            appendLogLocked("Installer", "Rejected confirm in stage ${current.stage.name} for (${key.deviceId}, ${key.packageId}).")
            publishLocked()
            return@synchronized InstallOutcome.Rejected(failureStage, reason)
        }

        // 3. Mandatory live pre-install authorization recheck bound strictly to the active recipient device.
        when (val preInstallAuth = authorizeInternalLocked(key.deviceId, key.packageId, isPreInstall = true)) {
            is AuthDecision.Denied -> {
                if (preInstallAuth.isRevoked) {
                    val failed = current.copy(
                        stage = TransferStage.FAILED,
                        failureStage = FailureStage.AUTHORIZATION,
                        statusMessage = "Pre-install authorization denied: ${preInstallAuth.reason}",
                    )
                    transferJobs[key] = failed
                }
                appendLogLocked("PreInstall", "Blocked install for (${key.deviceId}, ${key.packageId}): ${preInstallAuth.reason}")
                publishLocked()
                return@synchronized InstallOutcome.Rejected(FailureStage.AUTHORIZATION, preInstallAuth.reason)
            }
            AuthDecision.Allowed -> Unit
        }

        if (userCancelled || activeFault == FaultType.USER_CANCELLED) {
            val cancelled = current.copy(
                stage = TransferStage.CANCELLED,
                failureStage = FailureStage.INSTALLER,
                statusMessage = "Simulated system prompt cancelled by user. Working install and local data remain intact.",
            )
            transferJobs[key] = cancelled
            appendLogLocked("Installer", "User cancelled system prompt for ${current.appName}.")
            publishLocked()
            return@synchronized InstallOutcome.Cancelled(cancelled.statusMessage)
        }

        // 4. Re-check injected verification/installer faults in case toggled while awaiting confirmation.
        if (activeFault != FaultType.NONE) {
            val stage = if (activeFault == FaultType.LOW_SPACE) FailureStage.INSTALLER else FailureStage.ARTIFACT_VERIFICATION
            val msg = "${activeFault.label}: staged install rejected; existing install and data intact."
            val failed = current.copy(
                stage = TransferStage.FAILED,
                failureStage = stage,
                statusMessage = msg,
            )
            transferJobs[key] = failed
            appendLogLocked("Installer", msg)
            publishLocked()
            return@synchronized InstallOutcome.Rejected(stage, msg)
        }

        val app = apps.firstOrNull { it.packageId == key.packageId }
            ?: return@synchronized InstallOutcome.Rejected(FailureStage.INSTALLER, "Package ${key.packageId} not found.")
        installedVersions[key] = app.versionCode
        val installed = current.copy(
            stage = TransferStage.INSTALLED,
            failureStage = null,
            statusMessage = "Simulated installer succeeded: ${current.appName} ${current.targetVersionName} active on ${devices[key.deviceId]?.label}.",
        )
        transferJobs[key] = installed
        appendLogLocked("Installer", installed.statusMessage)
        publishLocked()
        InstallOutcome.Installed(key.packageId, current.targetVersionCode, installed.statusMessage)
    }

    override fun setOffline(offline: Boolean) = synchronized(lock) {
        val active = devices[activeDeviceId] ?: return@synchronized
        devices[activeDeviceId] = active.copy(isOffline = offline)
        appendLogLocked("Network", "${active.label} is now ${if (offline) "OFFLINE" else "ONLINE"}.")
        publishLocked()
    }

    override fun setDeviceRevoked(deviceId: String, revoked: Boolean) = synchronized(lock) {
        val device = devices[deviceId] ?: return@synchronized
        devices[deviceId] = device.copy(isRevoked = revoked)
        if (revoked) {
            val updatedJobs = LinkedHashMap<TransferJobKey, TransferJob>()
            transferJobs.forEach { (key, job) ->
                if (key.deviceId == deviceId && !job.isTerminal) {
                    updatedJobs[key] = job.copy(
                        stage = TransferStage.FAILED,
                        failureStage = FailureStage.AUTHORIZATION,
                        statusMessage = "${device.label} revoked. Installed local copies remain on device.",
                    )
                } else {
                    updatedJobs[key] = job
                }
            }
            transferJobs = updatedJobs
            installedCopiesNote = "${device.label} was revoked while sibling devices remain active. Locally installed copies remain on ${device.label}."
        }
        appendLogLocked("Policy", "${device.label} revocation=${revoked}.")
        publishLocked()
    }

    override fun setStaleCacheSimulated(stale: Boolean) = synchronized(lock) {
        staleCacheSimulated = stale
        appendLogLocked("Cache", "Stale client permission cache simulation = $stale.")
        publishLocked()
    }

    override fun setInjectedFault(fault: FaultType) = synchronized(lock) {
        activeFault = fault
        appendLogLocked("Fault", "Fault injector set to: ${fault.label}.")
        publishLocked()
    }

    override fun advanceClockMillis(deltaMillis: Long) {
        advanceByMillis(deltaMillis)
    }

    override fun triggerSimultaneousRedemption(
        grantId: String,
        secondDeviceId: String,
    ): Pair<RedemptionResult, RedemptionResult> = synchronized(lock) {
        val grant = grants[grantId]
            ?: return@synchronized RedemptionResult.Failure("Grant not found", null) to
                RedemptionResult.Failure("Grant not found", null)
        val firstResult = redeemInternalLocked(grantId, grant.targetDeviceId, isReopen = false)
        val secondResult = redeemInternalLocked(grantId, secondDeviceId, isReopen = false)
        firstResult to secondResult
    }

    override fun resetScenario() = synchronized(lock) {
        scenarioGeneration++
        nowOffsetMillis = 0L
        transferJobs = linkedMapOf()
        grants = linkedMapOf()
        activeGrantId = null
        staleGrantIds = mutableListOf()
        activeFault = FaultType.NONE
        staleCacheSimulated = false
        installedCopiesNote = null
        devices = devices.mapValues { (_, d) -> d.copy(isOffline = false) }.toMutableMap()
        appendLogLocked("Reset", "Reset transient scenario -> gen #$scenarioGeneration (attempt counter kept monotonic at #$transferAttemptCounter).")
        publishLocked()
    }

    override fun resetAll() = synchronized(lock) {
        scenarioGeneration++
        nowOffsetMillis = 0L
        activeDeviceId = SyntheticSeedFixtures.DEVICE_ROWAN_PHONE
        devices = SyntheticSeedFixtures.seedDevices().toMutableMap()
        collectionsMap = SyntheticSeedFixtures.seedCollections().toMutableMap()
        memberships = SyntheticSeedFixtures.seedMemberships()
        installedVersions = SyntheticSeedFixtures.seedInstalledVersions()
        apps = SyntheticSeedFixtures.seedCatalogApps()
        transferJobs = linkedMapOf()
        grants = linkedMapOf()
        activeGrantId = null
        staleGrantIds = mutableListOf()
        installedCopiesNote = null
        activeFault = FaultType.NONE
        staleCacheSimulated = false
        grantCounter = 100
        // Note: transferAttemptCounter NEVER resets so prior attempts cannot collide across resets.
        eventLog = mutableListOf(
            CatalogEventEntry(
                timestampMillis = SyntheticSeedFixtures.BASE_TIME_MILLIS,
                category = "Init",
                message = "Seeded Rowan (Phone + Tablet in Home & Garden) and Jules (Phone in Home) [gen #$scenarioGeneration].",
            )
        )
        publishLocked()
    }

    private fun expireStaleGrantIfNeededLocked() {
        val now = SyntheticSeedFixtures.BASE_TIME_MILLIS + nowOffsetMillis
        grants.forEach { (id, grant) ->
            if (grant.status == EnrollmentStatus.AWAITING_GATES && !(now < grant.expiresAtMillis)) {
                grants[id] = grant.copy(
                    status = EnrollmentStatus.EXPIRED,
                    failureReason = "60s enrollment window elapsed (now=$now >= expiresAt=${grant.expiresAtMillis}).",
                )
                if (!staleGrantIds.contains(id)) staleGrantIds.add(id)
            }
        }
    }

    private fun hydrateForDeviceLocked(deviceId: String, app: CatalogAppItem): CatalogAppItem {
        val installedCode = installedVersions[TransferJobKey(deviceId, app.packageId)]
        val installedName = installedCode?.let { "v$it" }
        val badge = when (activeFault) {
            FaultType.DIGEST_MISMATCH -> VerificationBadgeState.DIGEST_MISMATCH
            FaultType.CHANGED_SIGNER -> VerificationBadgeState.SIGNER_CHANGED
            else -> VerificationBadgeState.VERIFIED
        }
        return app.copy(
            installedVersionCode = installedCode,
            installedVersionName = installedName,
            verificationState = badge,
        )
    }

    private fun appendLogLocked(category: String, message: String) {
        val ts = SyntheticSeedFixtures.BASE_TIME_MILLIS + nowOffsetMillis
        eventLog.add(0, CatalogEventEntry(ts, category, message))
        if (eventLog.size > 40) {
            eventLog = eventLog.take(40).toMutableList()
        }
    }

    private fun buildSnapshotLocked(): CatalogPolicySnapshot {
        val active = devices[activeDeviceId]
        val authorizedCols = active?.let { dev ->
            if (dev.isRevoked) emptyList()
            else memberships[dev.deviceId].orEmpty().mapNotNull { id ->
                collectionsMap[id]?.takeIf { !it.isWithdrawn }
            }
        }.orEmpty()

        return CatalogPolicySnapshot(
            nowMillis = SyntheticSeedFixtures.BASE_TIME_MILLIS + nowOffsetMillis,
            activeDevice = active,
            availableDevices = devices.values.toList(),
            authorizedCollections = authorizedCols,
            allCollections = collectionsMap.values.toList(),
            activeGrant = activeGrantId?.let { grants[it] },
            staleGrantIds = staleGrantIds.toList(),
            transferJobs = transferJobs.toMap(),
            installedCopiesNote = installedCopiesNote,
            activeFault = activeFault,
            staleCacheSimulated = staleCacheSimulated,
            eventLog = eventLog.toList(),
            isRehearsalBuild = true,
            scenarioGeneration = scenarioGeneration,
        )
    }

    private fun publishLocked() {
        _state.value = buildSnapshotLocked()
    }
}
