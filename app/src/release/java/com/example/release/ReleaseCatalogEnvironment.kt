package com.example.release

import com.example.domain.AccessAuthorizationService
import com.example.domain.ArtifactRetrievalService
import com.example.domain.AuthDecision
import com.example.domain.CatalogAppItem
import com.example.domain.CatalogDiscoveryService
import com.example.domain.CatalogEnvironment
import com.example.domain.CatalogPolicySnapshot
import com.example.domain.CollectionManagementService
import com.example.domain.CollectionSummary
import com.example.domain.ControllableClock
import com.example.domain.DeviceProfile
import com.example.domain.DiscoverySnapshot
import com.example.domain.EnrollmentGrant
import com.example.domain.EnrollmentStatus
import com.example.domain.FaultType
import com.example.domain.IdentityAuthPort
import com.example.domain.InstallOutcome
import com.example.domain.PackageInstallPort
import com.example.domain.RedemptionResult
import com.example.domain.RehearsalController
import com.example.domain.TransferJob
import com.example.domain.TransferJobKey
import com.example.domain.TransferStage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Clean production environment compiled exclusively into `release` builds.
 * Contains zero synthetic personas, fault injectors, or demo seed fixtures.
 */
class ReleaseCatalogEnvironment :
    CatalogEnvironment,
    ControllableClock,
    IdentityAuthPort,
    CollectionManagementService,
    CatalogDiscoveryService,
    AccessAuthorizationService,
    ArtifactRetrievalService,
    PackageInstallPort {

    private val _state = MutableStateFlow(
        CatalogPolicySnapshot(
            nowMillis = System.currentTimeMillis(),
            activeDevice = null,
            availableDevices = emptyList(),
            authorizedCollections = emptyList(),
            allCollections = emptyList(),
            activeGrant = null,
            staleGrantIds = emptyList(),
            transferJobs = emptyMap(),
            installedCopiesNote = null,
            activeFault = FaultType.NONE,
            staleCacheSimulated = false,
            eventLog = emptyList(),
            isRehearsalBuild = false,
        )
    )

    override val state: StateFlow<CatalogPolicySnapshot> = _state.asStateFlow()
    override val clock: ControllableClock = this
    override val identityAuth: IdentityAuthPort = this
    override val collections: CollectionManagementService = this
    override val discovery: CatalogDiscoveryService = this
    override val authorization: AccessAuthorizationService = this
    override val retrieval: ArtifactRetrievalService = this
    override val installer: PackageInstallPort = this
    override val rehearsal: RehearsalController? = null

    override fun nowMillis(): Long = System.currentTimeMillis()
    override fun advanceByMillis(deltaMillis: Long) = Unit
    override fun reset() = Unit

    override fun activeDevice(): DeviceProfile? = null
    override fun availableDevices(): List<DeviceProfile> = emptyList()
    override fun selectDevice(deviceId: String) = Unit
    override fun confirmIdentityForGrant(grantId: String): EnrollmentGrant? = null

    override fun collectionsForDevice(deviceId: String): List<CollectionSummary> = emptyList()
    override fun withdrawCollection(collectionId: String) = Unit
    override fun restoreCollection(collectionId: String) = Unit

    override fun discover(deviceId: String, query: String): DiscoverySnapshot =
        DiscoverySnapshot(
            updatesAvailable = emptyList(),
            otherApps = emptyList(),
            installedLocalCopiesCount = 0,
            withdrawnCollectionNames = emptyList(),
        )

    override fun findApp(deviceId: String, packageId: String): CatalogAppItem? = null

    override fun authorizeDownload(deviceId: String, packageId: String): AuthDecision =
        AuthDecision.Denied("No private catalog host configured in production shell.")

    override fun authorizePreInstall(deviceId: String, packageId: String): AuthDecision =
        AuthDecision.Denied("No private catalog host configured in production shell.")

    override fun createEnrollmentOffer(targetDeviceId: String, collectionId: String): EnrollmentGrant =
        EnrollmentGrant(
            grantId = "unconfigured",
            linkUri = "",
            targetDeviceId = targetDeviceId,
            targetDeviceLabel = "",
            collectionId = collectionId,
            collectionName = "",
            createdAtMillis = nowMillis(),
            expiresAtMillis = nowMillis(),
            identityConfirmed = false,
            ownerApproved = false,
            status = EnrollmentStatus.CANCELLED,
            failureReason = "No catalog server configured.",
        )

    override fun approveByOwner(grantId: String): EnrollmentGrant? = null
    override fun redeemGrant(grantId: String, redeemingDeviceId: String): RedemptionResult =
        RedemptionResult.Failure("No catalog server configured.", null)

    override fun cancelGrant(grantId: String): EnrollmentGrant? = null
    override fun reopenGrantLink(grantId: String, attemptingDeviceId: String): RedemptionResult =
        RedemptionResult.Failure("No catalog server configured.", null)

    override fun startOrResumeTransfer(deviceId: String, packageId: String): TransferJob =
        TransferJob(
            key = TransferJobKey(deviceId, packageId),
            appName = packageId,
            collectionId = "",
            targetVersionCode = 0,
            targetVersionName = "",
            progress = 0f,
            stage = TransferStage.FAILED,
            statusMessage = "No catalog server configured.",
            downloadedBytes = 0L,
            totalBytes = 0L,
        )

    override fun advanceTransfer(
        key: TransferJobKey,
        stepFraction: Float,
        expectedAttemptId: Long?,
        expectedGeneration: Long?,
    ): TransferJob? = null
    override fun cancelTransfer(
        key: TransferJobKey,
        expectedAttemptId: Long?,
        expectedGeneration: Long?,
    ): TransferJob? = null
    override fun retryTransfer(
        key: TransferJobKey,
        expectedAttemptId: Long?,
        expectedGeneration: Long?,
    ): TransferJob? = null
    override fun confirmSystemInstall(
        key: TransferJobKey,
        expectedAttemptId: Long,
        userCancelled: Boolean,
        expectedGeneration: Long?,
    ): InstallOutcome =
        InstallOutcome.Cancelled("No catalog server configured.")
}
