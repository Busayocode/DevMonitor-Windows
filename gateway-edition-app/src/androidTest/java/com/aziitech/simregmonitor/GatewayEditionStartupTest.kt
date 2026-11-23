package com.aziitech.simregmonitor

import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith

/** Device-level launch smoke test for the generated, SMS-free Gateway Edition activity. */
@RunWith(AndroidJUnit4::class)
class GatewayEditionStartupTest {
    @Test
    fun mainActivityLaunchesWithoutCrashing() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                assertFalse("Gateway Edition unexpectedly finished during startup", activity.isFinishing)
            }
        }
    }
}
