package com.example.release

import com.example.di.EnvironmentFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ReleaseIsolationTest {

    @Test
    fun `release build physically excludes rehearsal controller and synthetic personas`() {
        val env = EnvironmentFactory.createEnvironment()
        assertNull(env.rehearsal)
        assertFalse(env.state.value.isRehearsalBuild)
        assertNull(env.identityAuth.activeDevice())
        assertTrue(env.identityAuth.availableDevices().isEmpty())
        assertEquals(0, env.discovery.discover("any", "").updatesAvailable.size)
        assertEquals(0, env.discovery.discover("any", "").otherApps.size)
    }
}
