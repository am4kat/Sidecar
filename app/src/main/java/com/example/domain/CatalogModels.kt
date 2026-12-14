package com.example.domain

enum class AppIconKind {
    PANTRY_JAR,
    SEED_PACKET,
    HOME_LEDGER,
    RECIPE_BOOK,
    LEAF_GAUGE,
}

enum class PersonaRole {
    PUBLISHER,
    RECIPIENT,
}

enum class DeviceFormFactor {
    PHONE,
    TABLET,
}

data class DeviceProfile(
    val deviceId: String,
    val label: String,
    val formFactor: DeviceFormFactor,
    val personaId: String,
    val personaName: String,
    val role: PersonaRole,
    val isRevoked: Boolean,
    val isOffline: Boolean,
)

data class CollectionSummary(
    val id: String,
    val displayName: String,
    val description: String,
    val isWithdrawn: Boolean = false,
)

enum class VerificationBadgeState {
    VERIFIED,
    DIGEST_MISMATCH,
    SIGNER_CHANGED,
    UNVERIFIED,
}

data class CatalogAppItem(
    val packageId: String,
    val name: String,
    val collectionId: String,
    val collectionName: String,
    val publisher: String,
    val iconKind: AppIconKind,
    val versionCode: Int,
    val versionName: String,
    val sizeBytes: Long,
    val sizeLabel: String,
    val minSdk: Int,
    val compatibilityLabel: String,
    val releaseNotes: String,
    val expectedSha256: String,
    val signerDigest: String,
    val installedVersionCode: Int?,
    val installedVersionName: String?,
    val verificationState: VerificationBadgeState = VerificationBadgeState.VERIFIED,
) {
    val hasUpdate: Boolean
        get() = installedVersionCode != null && versionCode > installedVersionCode
}

enum class EnrollmentStatus {
    AWAITING_GATES,
    REDEEMED,
    EXPIRED,
    CANCELLED,
    REVOKED,
}

data class EnrollmentGrant(
    val grantId: String,
    val linkUri: String,
    val targetDeviceId: String,
    val targetDeviceLabel: String,
    val collectionId: String,
    val collectionName: String,
    val createdAtMillis: Long,
    val expiresAtMillis: Long,
    val identityConfirmed: Boolean,
    val ownerApproved: Boolean,
    val status: EnrollmentStatus,
    val failureReason: String? = null,
) {
    fun remainingSeconds(nowMillis: Long): Long {
        val diff = expiresAtMillis - nowMillis
        return if (diff <= 0L) 0L else (diff + 999L) / 1000L
    }
}

data class TransferJobKey(
    val deviceId: String,
    val packageId: String,
)

enum class FailureStage {
    AUTHORIZATION,
    OFFLINE,
    ARTIFACT_VERIFICATION,
    INSTALLER,
}

enum class FaultType(val label: String) {
    NONE("No fault injected"),
    DIGEST_MISMATCH("Digest mismatch"),
    CHANGED_SIGNER("Changed signer certificate"),
    LOWER_VERSION("Lower version downgrade"),
    LOW_SPACE("Insufficient device storage"),
    USER_CANCELLED("User cancelled system prompt"),
}

enum class TransferStage {
    AUTHORIZING,
    DOWNLOADING,
    VERIFYING,
    AWAITING_INSTALL_CONFIRM,
    INSTALLED,
    CANCELLED,
    FAILED,
}

data class PendingInstallPrompt(
    val key: TransferJobKey,
    val attemptId: Long,
    val scenarioGeneration: Long = 1L,
)

data class TransferJob(
    val key: TransferJobKey,
    val attemptId: Long = 1L,
    val scenarioGeneration: Long = 1L,
    val appName: String,
    val collectionId: String,
    val targetVersionCode: Int,
    val targetVersionName: String,
    val progress: Float,
    val stage: TransferStage,
    val failureStage: FailureStage? = null,
    val statusMessage: String,
    val downloadedBytes: Long,
    val totalBytes: Long,
) {
    val isTerminal: Boolean
        get() = stage == TransferStage.INSTALLED ||
            stage == TransferStage.CANCELLED ||
            stage == TransferStage.FAILED
}

data class DiscoverySnapshot(
    val updatesAvailable: List<CatalogAppItem>,
    val otherApps: List<CatalogAppItem>,
    val installedLocalCopiesCount: Int,
    val withdrawnCollectionNames: List<String>,
)

sealed interface AuthDecision {
    data object Allowed : AuthDecision
    data class Denied(
        val reason: String,
        val isRevoked: Boolean = false,
        val isStaleCache: Boolean = false,
        val isOffline: Boolean = false,
    ) : AuthDecision
}

sealed interface RedemptionResult {
    data class Success(val grant: EnrollmentGrant) : RedemptionResult
    data class Failure(val reason: String, val grant: EnrollmentGrant?) : RedemptionResult
}

sealed interface InstallOutcome {
    data class Installed(val packageId: String, val versionCode: Int, val message: String) : InstallOutcome
    data class Cancelled(val message: String) : InstallOutcome
    data class Rejected(val stage: FailureStage, val reason: String) : InstallOutcome
}

data class CatalogEventEntry(
    val timestampMillis: Long,
    val category: String,
    val message: String,
)

data class CatalogPolicySnapshot(
    val nowMillis: Long,
    val activeDevice: DeviceProfile?,
    val availableDevices: List<DeviceProfile>,
    val authorizedCollections: List<CollectionSummary>,
    val allCollections: List<CollectionSummary>,
    val activeGrant: EnrollmentGrant?,
    val staleGrantIds: List<String>,
    val transferJobs: Map<TransferJobKey, TransferJob>,
    val installedCopiesNote: String?,
    val activeFault: FaultType,
    val staleCacheSimulated: Boolean,
    val eventLog: List<CatalogEventEntry>,
    val isRehearsalBuild: Boolean,
    val scenarioGeneration: Long = 1L,
)
