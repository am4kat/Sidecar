package com.example

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.view.WindowManager
import androidx.test.core.app.ApplicationProvider
import com.example.sidecar.core.ArtifactReadResult
import com.example.sidecar.core.SidecarValidator
import com.example.sidecar.core.ValidationOutcome
import com.example.sidecar.fixtures.ExternalEvidenceSelection
import com.example.sidecar.fixtures.SafAndCanonicalFileDataSource
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Verifies main's least-privilege manifest posture, adjustResize soft-input mode,
 * zero unjustified permissions/Firebase/Room components, and canonical local file safety.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SidecarManifestAndBuildAuditTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `manifest keeps main applicationId disables backup sets adjustResize and avoids network permissions`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals("com.aistudio.hearthcatalog.k7m2px", context.packageName)

        val appInfo = context.applicationInfo
        assertEquals(0, appInfo.flags and ApplicationInfo.FLAG_ALLOW_BACKUP)

        val pkgInfo = context.packageManager.getPackageInfo(
            context.packageName,
            PackageManager.GET_PERMISSIONS or
                PackageManager.GET_ACTIVITIES or
                PackageManager.GET_SERVICES or
                PackageManager.GET_PROVIDERS,
        )

        val requested = pkgInfo.requestedPermissions?.toSet() ?: emptySet()
        val forbiddenPermissions = listOf(
            "android.permission.INTERNET",
            "android.permission.ACCESS_NETWORK_STATE",
            "com.google.android.providers.gsf.permission.READ_GSERVICES",
            "android.permission.READ_EXTERNAL_STORAGE",
            "android.permission.WRITE_EXTERNAL_STORAGE",
            "android.permission.MANAGE_EXTERNAL_STORAGE",
            "android.permission.REQUEST_INSTALL_PACKAGES",
            "android.permission.QUERY_ALL_PACKAGES",
            "android.permission.CAMERA",
            "android.permission.ACCESS_FINE_LOCATION",
        )
        for (perm in forbiddenPermissions) {
            assertFalse("Unjustified permission present: $perm", perm in requested)
        }

        val services = pkgInfo.services?.map { it.name } ?: emptyList()
        assertFalse(services.any { it.contains("firebase", ignoreCase = true) })
        assertFalse(services.any { it.contains("room", ignoreCase = true) })

        val providers = pkgInfo.providers?.map { it.name } ?: emptyList()
        assertFalse(providers.any { it.contains("firebase", ignoreCase = true) })

        val activities = pkgInfo.activities?.toList() ?: emptyList()
        val mainActivity = activities.firstOrNull { it.name == "com.example.MainActivity" }
        assertTrue("Expected exported com.example.MainActivity", mainActivity != null && mainActivity.exported)
        @Suppress("DEPRECATION")
        val adjustMask = mainActivity!!.softInputMode and WindowManager.LayoutParams.SOFT_INPUT_MASK_ADJUST
        @Suppress("DEPRECATION")
        assertEquals(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE, adjustMask)
    }

    @Test
    fun `canonical local file source validates regular files and rejects symlinks`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val source = SafAndCanonicalFileDataSource(context)
        assertTrue("Main SafAndCanonicalFileDataSource must expose zero hardcoded presets", source.presets.isEmpty())

        val cliExamples = listOf(
            File("tools/sidecar-offline-cli/examples"),
            File("../tools/sidecar-offline-cli/examples"),
        ).firstOrNull { it.exists() } ?: error("Cannot locate tools/sidecar-offline-cli/examples")

        val sandboxDir = tempFolder.newFolder("evidence")
        val filesDir = File(sandboxDir, "files").apply { mkdirs() }
        val planFile = File(sandboxDir, "plan.json").apply {
            writeBytes(File(cliExamples, "plan.json").readBytes())
        }
        val receiptsFile = File(sandboxDir, "receipts.json").apply {
            writeBytes(File(cliExamples, "receipts.json").readBytes())
        }
        listOf("baseline.bin", "update.bin", "rescue.bin").forEach { name ->
            File(filesDir, name).writeBytes(File(cliExamples, "files/$name").readBytes())
        }

        val passOutcome = SidecarValidator.validate(
            planBytes = source.readExternalPlanBytes(planFile.absolutePath),
            receiptsBytes = source.readExternalReceiptsBytes(receiptsFile.absolutePath),
            asOfUtc = "2030-01-01T11:00:00Z",
            artifactReader = source.externalArtifactReader(
                ExternalEvidenceSelection(
                    planRef = planFile.absolutePath,
                    receiptsRef = receiptsFile.absolutePath,
                    artifactsDirRef = filesDir.absolutePath,
                ),
            ),
        )
        assertTrue(passOutcome is ValidationOutcome.Pass)
        assertEquals(
            """{"status":"PASS","metadata":"consistent","files":"matched","signature":"reported","recovery":"reported"}""",
            passOutcome.compactJson,
        )

        // Replace update.bin with a symlink and verify FILE_ACCESS rejection
        val updateBin = File(filesDir, "update.bin")
        val targetBin = File(sandboxDir, "target_update.bin").apply {
            writeBytes(updateBin.readBytes())
        }
        updateBin.delete()
        Files.createSymbolicLink(updateBin.toPath(), targetBin.toPath())

        val symlinkOutcome = SidecarValidator.validate(
            planBytes = source.readExternalPlanBytes(planFile.absolutePath),
            receiptsBytes = source.readExternalReceiptsBytes(receiptsFile.absolutePath),
            asOfUtc = "2030-01-01T11:00:00Z",
            artifactReader = source.externalArtifactReader(
                ExternalEvidenceSelection(
                    planRef = planFile.absolutePath,
                    receiptsRef = receiptsFile.absolutePath,
                    artifactsDirRef = filesDir.absolutePath,
                ),
            ),
        )
        assertEquals(
            """{"status":"HOLD","code":"FILE_ACCESS","at":"files.update"}""",
            symlinkOutcome.compactJson,
        )

        // Symlinked JSON plan must also be rejected cleanly
        val symlinkPlan = File(sandboxDir, "plan_link.json")
        Files.createSymbolicLink(symlinkPlan.toPath(), planFile.toPath())
        assertNull(source.readExternalPlanBytes(symlinkPlan.absolutePath))

        // Unreadable / directory ref in ArtifactReader returns MissingOrUnreadable
        val reader = source.externalArtifactReader(
            ExternalEvidenceSelection(artifactsDirRef = sandboxDir.absolutePath),
        )
        assertEquals(ArtifactReadResult.MissingOrUnreadable, reader.openStageArtifact("baseline"))
    }
}
