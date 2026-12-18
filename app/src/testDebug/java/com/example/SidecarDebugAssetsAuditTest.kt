package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import java.security.MessageDigest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Debug-only asset audit verifying bundled synthetic examples match SHA-256 digests.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SidecarDebugAssetsAuditTest {

    @Test
    fun `bundled golden and alternate binary debug assets match exact digests`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val expected = mapOf(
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
