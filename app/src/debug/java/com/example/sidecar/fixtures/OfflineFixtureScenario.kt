package com.example.sidecar.fixtures

/**
 * Debug-only fictional QA scenarios backed by `debug/assets/examples/`.
 * Excluded physically from release APKs.
 */
enum class OfflineFixtureScenario(
    val id: String,
    val title: String,
    val subtitle: String,
    val planAssetPath: String,
    val receiptsAssetPath: String,
    val artifactAssetDir: String,
    val defaultAsOfUtc: String,
    val defaultCheckFiles: Boolean,
    val simulatedMutatedStage: String? = null,
    val simulatedMutatedBytes: ByteArray? = null,
    val simulatedRescueReopenSeed: Boolean = false,
) {
    GOLDEN_METADATA(
        id = "golden_metadata",
        title = "Golden · Metadata PASS",
        subtitle = "orchard-01 at 11:00:00Z (boundary 3600s)",
        planAssetPath = "examples/plan.json",
        receiptsAssetPath = "examples/receipts.json",
        artifactAssetDir = "examples/files",
        defaultAsOfUtc = "2030-01-01T11:00:00Z",
        defaultCheckFiles = false,
    ),
    GOLDEN_ARTIFACTS(
        id = "golden_artifacts",
        title = "Golden · Artifacts PASS",
        subtitle = "orchard-01 with local .bin SHA-256 check",
        planAssetPath = "examples/plan.json",
        receiptsAssetPath = "examples/receipts.json",
        artifactAssetDir = "examples/files",
        defaultAsOfUtc = "2030-01-01T11:00:00Z",
        defaultCheckFiles = true,
    ),
    GOLDEN_STALE(
        id = "golden_stale",
        title = "Golden · Stale HOLD",
        subtitle = "orchard-01 at 11:00:01Z (+1s past limit)",
        planAssetPath = "examples/plan.json",
        receiptsAssetPath = "examples/receipts.json",
        artifactAssetDir = "examples/files",
        defaultAsOfUtc = "2030-01-01T11:00:01Z",
        defaultCheckFiles = false,
    ),
    GOLDEN_TAMPERED_FILE(
        id = "golden_tampered_file",
        title = "Golden · Tampered update.bin HOLD",
        subtitle = "Simulates update.bin replaced with 'UPDATE'",
        planAssetPath = "examples/plan.json",
        receiptsAssetPath = "examples/receipts.json",
        artifactAssetDir = "examples/files",
        defaultAsOfUtc = "2030-01-01T11:00:00Z",
        defaultCheckFiles = true,
        simulatedMutatedStage = "update",
        simulatedMutatedBytes = "UPDATE".toByteArray(Charsets.US_ASCII),
    ),
    GOLDEN_LOST_EDIT(
        id = "golden_lost_edit",
        title = "Golden · Lost Edit HOLD",
        subtitle = "Simulates rescue reopened_sha256 reverted to seed",
        planAssetPath = "examples/plan.json",
        receiptsAssetPath = "examples/receipts.json",
        artifactAssetDir = "examples/files",
        defaultAsOfUtc = "2030-01-01T11:00:00Z",
        defaultCheckFiles = true,
        simulatedRescueReopenSeed = true,
    ),
    ALTERNATE_MEADOW(
        id = "alternate_meadow",
        title = "Alternate · meadow-02 PASS",
        subtitle = "invalid.example.meadow (v200..210, 1800s)",
        planAssetPath = "examples/alternate/plan.json",
        receiptsAssetPath = "examples/alternate/receipts.json",
        artifactAssetDir = "examples/alternate/files",
        defaultAsOfUtc = "2031-06-15T08:30:00Z",
        defaultCheckFiles = true,
    );

    fun toPreset(): ScenarioPreset = ScenarioPreset(
        id = id,
        title = title,
        subtitle = subtitle,
        defaultAsOfUtc = defaultAsOfUtc,
        defaultCheckFiles = defaultCheckFiles,
    )

    companion object {
        fun byId(id: String?): OfflineFixtureScenario =
            entries.firstOrNull { it.id == id } ?: GOLDEN_METADATA
    }
}
