package com.example

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import java.security.MessageDigest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Verifies least-privilege manifest posture, zero unjustified permissions, and intact asset fixtures.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SidecarManifestAndBuildAuditTest {
  @Test
  fun `manifest disables backup and requests zero network or storage permissions`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    assertEquals("com.example", context.packageName)

    val appInfo = context.applicationInfo
    assertEquals(0, appInfo.flags and ApplicationInfo.FLAG_ALLOW_BACKUP)

    val pkgInfo =
      context.packageManager.getPackageInfo(
        context.packageName,
        PackageManager.GET_PERMISSIONS or
          PackageManager.GET_ACTIVITIES or
          PackageManager.GET_SERVICES or
          PackageManager.GET_PROVIDERS,
      )

    val requested = pkgInfo.requestedPermissions?.toSet() ?: emptySet()
    val forbiddenPermissions =
      listOf(
        "android.permission.INTERNET",
        "android.permission.ACCESS_NETWORK_STATE",
        "com.google.android.providers.gsf.permission.READ_GSERVICES",
        "android.permission.READ_EXTERNAL_STORAGE",
        "android.permission.WRITE_EXTERNAL_STORAGE",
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

    val exportedActivities = pkgInfo.activities?.filter { it.exported }?.map { it.name } ?: emptyList()
    assertTrue(exportedActivities.contains("com.example.MainActivity"))
  }

  @Test
  fun `bundled golden and alternate binary assets match exact digests`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val expected =
      mapOf(
        "examples/files/baseline.bin" to
          "8ba8496a2525ae171ffd104d632dede6ef418d9b95962a9d88e2fcdbc8d48d24",
        "examples/files/update.bin" to
          "2937013f2181810606b2a799b05bda2849f3e369a20982a4138f0e0a55984ce4",
        "examples/files/rescue.bin" to
          "824ef7874151e9c8c4f7c3c821d0e5da563a40bbfad1675d991aafabecb73139",
        "examples/alternate/files/baseline.bin" to
          "01c5bc7e03d58460c13aeff6a5e6129b862f20574443846cba7db2065a8b9bce",
        "examples/alternate/files/update.bin" to
          "d0ac5d6a3c8872399dfca03d2e910f103ab02fbead74aa90ce2b162dee2017a4",
        "examples/alternate/files/rescue.bin" to
          "e4ef95e1d0e5113b9cdc80f61280cb8469211c370eab5fcb435e9dcb44a7cd3f",
      )
    val digest = MessageDigest.getInstance("SHA-256")
    for ((assetPath, expectedHex) in expected) {
      val bytes = context.assets.open(assetPath).use { it.readBytes() }
      digest.reset()
      val actualHex = digest.digest(bytes).joinToString("") { "%02x".format(it) }
      assertEquals("Asset digest mismatch for $assetPath", expectedHex, actualHex)
    }
  }
}
