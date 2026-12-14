package com.example.domain

import kotlinx.coroutines.flow.StateFlow

/**
 * Controllable clock interface for deterministic time-based policy verification
 * (e.g., 60-second enrollment expiry tests).
 */
interface ControllableClock {
    fun nowMillis(): Long
    fun advanceByMillis(deltaMillis: Long)
    fun reset()
}

/**
 * Replaceable identity and session port.
 * In a future self-hosted deployment, this maps to OIDC / passkey / signed device identity checks.
 */
interface IdentityAuthPort {
    fun activeDevice(): DeviceProfile?
    fun availableDevices(): List<DeviceProfile>
    fun selectDevice(deviceId: String)
    fun confirmIdentityForGrant(grantId: String): EnrollmentGrant?
}

/**
 * Replaceable collection membership and withdrawal port.
 */
interface CollectionManagementService {
    fun collectionsForDevice(deviceId: String): List<CollectionSummary>
    fun withdrawCollection(collectionId: String)
    fun restoreCollection(collectionId: String)
}

/**
 * Replaceable catalog listing and search service.
 * Always separates available updates first and excludes withdrawn/revoked collections.
 */
interface CatalogDiscoveryService {
    fun discover(deviceId: String, query: String): DiscoverySnapshot
    fun findApp(deviceId: String, packageId: String): CatalogAppItem?
}

/**
 * Replaceable authorization and single-use enrollment gate.
 * Enforces strict `now < expiresAtMillis` expiry and fail-closed link reopening.
 */
interface AccessAuthorizationService {
    fun authorizeDownload(deviceId: String, packageId: String): AuthDecision
    fun authorizePreInstall(deviceId: String, packageId: String): AuthDecision
    fun createEnrollmentOffer(targetDeviceId: String, collectionId: String): EnrollmentGrant
    fun approveByOwner(grantId: String): EnrollmentGrant?
    fun redeemGrant(grantId: String, redeemingDeviceId: String): RedemptionResult
    fun cancelGrant(grantId: String): EnrollmentGrant?
    fun reopenGrantLink(grantId: String, attemptingDeviceId: String): RedemptionResult
}

/**
 * Replaceable artifact download and verification service.
 * Enforces one active job per `(deviceId, packageId)` and rechecks authorization mid-transfer.
 */
interface ArtifactRetrievalService {
    fun startOrResumeTransfer(deviceId: String, packageId: String): TransferJob
    fun advanceTransfer(
        key: TransferJobKey,
        stepFraction: Float = 0.35f,
        expectedAttemptId: Long? = null,
        expectedGeneration: Long? = null,
    ): TransferJob?
    fun cancelTransfer(
        key: TransferJobKey,
        expectedAttemptId: Long? = null,
        expectedGeneration: Long? = null,
    ): TransferJob?
    fun retryTransfer(
        key: TransferJobKey,
        expectedAttemptId: Long? = null,
        expectedGeneration: Long? = null,
    ): TransferJob?
}

/**
 * Simulated installer port by default.
 *
 * Boundary to a future system-confirmed installer:
 * A production self-hosted catalog adapter would replace this port with an implementation backed by
 * `android.content.pm.PackageInstaller.Session` and `IntentSender` user confirmation (`ACTION_CONFIRM_INSTALL`),
 * triggered strictly after [AccessAuthorizationService.authorizePreInstall] and SHA-256 verification pass.
 * This prototype intentionally omits `REQUEST_INSTALL_PACKAGES`, silent installs, device admin,
 * `QUERY_ALL_PACKAGES`, and accessibility services.
 */
interface PackageInstallPort {
    fun confirmSystemInstall(
        key: TransferJobKey,
        expectedAttemptId: Long,
        userCancelled: Boolean = false,
        expectedGeneration: Long? = null,
    ): InstallOutcome
}

/**
 * Debug-only rehearsal controls interface. Physically omitted (null) in release builds.
 */
interface RehearsalController {
    fun setOffline(offline: Boolean)
    fun setDeviceRevoked(deviceId: String, revoked: Boolean)
    fun setStaleCacheSimulated(stale: Boolean)
    fun setInjectedFault(fault: FaultType)
    fun advanceClockMillis(deltaMillis: Long)
    fun triggerSimultaneousRedemption(grantId: String, secondDeviceId: String): Pair<RedemptionResult, RedemptionResult>
    fun resetScenario()
    fun resetAll()
}

/**
 * Top-level environment wiring pure Kotlin services and reactive state for the UI layer.
 */
interface CatalogEnvironment {
    val state: StateFlow<CatalogPolicySnapshot>
    val clock: ControllableClock
    val identityAuth: IdentityAuthPort
    val collections: CollectionManagementService
    val discovery: CatalogDiscoveryService
    val authorization: AccessAuthorizationService
    val retrieval: ArtifactRetrievalService
    val installer: PackageInstallPort
    val rehearsal: RehearsalController?
}
