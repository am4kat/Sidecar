package com.example.debug

import com.example.domain.AppIconKind
import com.example.domain.CatalogAppItem
import com.example.domain.CollectionSummary
import com.example.domain.DeviceFormFactor
import com.example.domain.DeviceProfile
import com.example.domain.PersonaRole
import com.example.domain.TransferJobKey

/**
 * Synthetic personas, devices, collections, and catalog fixtures compiled strictly in `debug` builds.
 */
object SyntheticSeedFixtures {
    const val BASE_TIME_MILLIS = 1_765_500_000_000L

    const val COLLECTION_HOME = "home"
    const val COLLECTION_GARDEN = "garden"

    const val DEVICE_ROWAN_PHONE = "rowan_phone"
    const val DEVICE_ROWAN_TABLET = "rowan_tablet"
    const val DEVICE_JULES_PHONE = "jules_phone"
    const val DEVICE_PUBLISHER_CONSOLE = "publisher_console"

    const val PKG_HOME_PANTRY = "org.sidecar.home.pantrycards"
    const val PKG_HOME_CHORES = "org.sidecar.home.choreboard"
    const val PKG_HOME_SUPPER = "org.sidecar.home.sundaysupper"
    const val PKG_GARDEN_PANTRY = "org.cedarshed.garden.pantrycards"
    const val PKG_GARDEN_FROST = "org.cedarshed.garden.frostwatch"

    fun seedCollections(): Map<String, CollectionSummary> = linkedMapOf(
        COLLECTION_HOME to CollectionSummary(
            id = COLLECTION_HOME,
            displayName = "Home",
            description = "Kitchen, pantry, and weekly household utilities",
            isWithdrawn = false,
        ),
        COLLECTION_GARDEN to CollectionSummary(
            id = COLLECTION_GARDEN,
            displayName = "Garden",
            description = "Seed inventory, frost alerts, and shed tools",
            isWithdrawn = false,
        ),
    )

    fun seedDevices(): Map<String, DeviceProfile> = linkedMapOf(
        DEVICE_ROWAN_PHONE to DeviceProfile(
            deviceId = DEVICE_ROWAN_PHONE,
            label = "Rowan · Phone",
            formFactor = DeviceFormFactor.PHONE,
            personaId = "rowan",
            personaName = "Rowan",
            role = PersonaRole.RECIPIENT,
            isRevoked = false,
            isOffline = false,
        ),
        DEVICE_ROWAN_TABLET to DeviceProfile(
            deviceId = DEVICE_ROWAN_TABLET,
            label = "Rowan · Tablet",
            formFactor = DeviceFormFactor.TABLET,
            personaId = "rowan",
            personaName = "Rowan",
            role = PersonaRole.RECIPIENT,
            isRevoked = false,
            isOffline = false,
        ),
        DEVICE_JULES_PHONE to DeviceProfile(
            deviceId = DEVICE_JULES_PHONE,
            label = "Jules · Phone",
            formFactor = DeviceFormFactor.PHONE,
            personaId = "jules",
            personaName = "Jules",
            role = PersonaRole.RECIPIENT,
            isRevoked = false,
            isOffline = false,
        ),
        DEVICE_PUBLISHER_CONSOLE to DeviceProfile(
            deviceId = DEVICE_PUBLISHER_CONSOLE,
            label = "Publisher · Owner",
            formFactor = DeviceFormFactor.TABLET,
            personaId = "publisher",
            personaName = "Publisher",
            role = PersonaRole.PUBLISHER,
            isRevoked = false,
            isOffline = false,
        ),
    )

    fun seedMemberships(): MutableMap<String, MutableSet<String>> = linkedMapOf(
        DEVICE_ROWAN_PHONE to linkedSetOf(COLLECTION_HOME, COLLECTION_GARDEN),
        DEVICE_ROWAN_TABLET to linkedSetOf(COLLECTION_HOME, COLLECTION_GARDEN),
        DEVICE_JULES_PHONE to linkedSetOf(COLLECTION_HOME),
        DEVICE_PUBLISHER_CONSOLE to linkedSetOf(COLLECTION_HOME, COLLECTION_GARDEN),
    )

    fun seedInstalledVersions(): MutableMap<TransferJobKey, Int> = linkedMapOf(
        TransferJobKey(DEVICE_ROWAN_PHONE, PKG_HOME_PANTRY) to 10,
        TransferJobKey(DEVICE_ROWAN_PHONE, PKG_HOME_CHORES) to 4,
        TransferJobKey(DEVICE_ROWAN_PHONE, PKG_GARDEN_PANTRY) to 2,
        TransferJobKey(DEVICE_ROWAN_TABLET, PKG_HOME_PANTRY) to 10,
        TransferJobKey(DEVICE_JULES_PHONE, PKG_HOME_PANTRY) to 10,
    )

    fun seedCatalogApps(): List<CatalogAppItem> = listOf(
        CatalogAppItem(
            packageId = PKG_HOME_PANTRY,
            name = "Pantry Cards",
            collectionId = COLLECTION_HOME,
            collectionName = "Home",
            publisher = "Sidecar Kitchen Press",
            iconKind = AppIconKind.PANTRY_JAR,
            versionCode = 12,
            versionName = "1.2.12",
            sizeBytes = 2_450_000L,
            sizeLabel = "2.4 MB",
            minSdk = 28,
            compatibilityLabel = "Android 9+ (API 28+)",
            releaseNotes = "Restores calm two-column shelf cards, preserves aisle notes across edits, and tightens atomic backup safety.",
            expectedSha256 = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            signerDigest = "sha256:7f4a21c9d0b1e8a33f10a9e442c01f7b",
            installedVersionCode = null,
            installedVersionName = null,
        ),
        CatalogAppItem(
            packageId = PKG_GARDEN_PANTRY,
            name = "Pantry Cards",
            collectionId = COLLECTION_GARDEN,
            collectionName = "Garden",
            publisher = "Cedar Shed Tools",
            iconKind = AppIconKind.SEED_PACKET,
            versionCode = 3,
            versionName = "0.3.0",
            sizeBytes = 1_890_000L,
            sizeLabel = "1.8 MB",
            minSdk = 28,
            compatibilityLabel = "Android 9+ (API 28+)",
            releaseNotes = "Adds germination date tags, cold-frame lot lookup, and seed packet batch weights.",
            expectedSha256 = "9f86d081884c7d659a2feaa0c55ad015a3bf4f1b2b0b822cd15d6c15b0f00a08",
            signerDigest = "sha256:2b8e9014cc7a19d2e5f0418b9a3c12e0",
            installedVersionCode = null,
            installedVersionName = null,
        ),
        CatalogAppItem(
            packageId = PKG_HOME_CHORES,
            name = "Chore Ledger",
            collectionId = COLLECTION_HOME,
            collectionName = "Home",
            publisher = "Sidecar Kitchen Press",
            iconKind = AppIconKind.HOME_LEDGER,
            versionCode = 5,
            versionName = "1.1.5",
            sizeBytes = 1_420_000L,
            sizeLabel = "1.4 MB",
            minSdk = 28,
            compatibilityLabel = "Android 9+ (API 28+)",
            releaseNotes = "Improves weekly rotation reminders and offline checklist exports.",
            expectedSha256 = "4b227777d4dd1fc61c6f884f48641d02b4d121d3fd328cb08b5531fcacdabf8a",
            signerDigest = "sha256:7f4a21c9d0b1e8a33f10a9e442c01f7b",
            installedVersionCode = null,
            installedVersionName = null,
        ),
        CatalogAppItem(
            packageId = PKG_HOME_SUPPER,
            name = "Sunday Supper",
            collectionId = COLLECTION_HOME,
            collectionName = "Home",
            publisher = "Aunt Bea Studio",
            iconKind = AppIconKind.RECIPE_BOOK,
            versionCode = 3,
            versionName = "1.0.3",
            sizeBytes = 3_120_000L,
            sizeLabel = "3.1 MB",
            minSdk = 28,
            compatibilityLabel = "Android 9+ (API 28+)",
            releaseNotes = "Offline family table planner with oven-timing cues and large-type recipe mode.",
            expectedSha256 = "ef2d127de37b942baad06145e54b0c619a1f22327b2ebbcfbec78f5564afe39d",
            signerDigest = "sha256:55c910a7bd2284e19044d2a1f88e33c1",
            installedVersionCode = null,
            installedVersionName = null,
        ),
        CatalogAppItem(
            packageId = PKG_GARDEN_FROST,
            name = "Frost Watch",
            collectionId = COLLECTION_GARDEN,
            collectionName = "Garden",
            publisher = "Cedar Shed Tools",
            iconKind = AppIconKind.LEAF_GAUGE,
            versionCode = 7,
            versionName = "2.1.0",
            sizeBytes = 1_640_000L,
            sizeLabel = "1.6 MB",
            minSdk = 28,
            compatibilityLabel = "Android 9+ (API 28+)",
            releaseNotes = "Adds raised-bed soil temperature logbook and row-cover reminders.",
            expectedSha256 = "7902699be42c8a8e46fbbb4501726517e86b22c56a189f7625a6da49081b2451",
            signerDigest = "sha256:2b8e9014cc7a19d2e5f0418b9a3c12e0",
            installedVersionCode = null,
            installedVersionName = null,
        ),
    )
}
