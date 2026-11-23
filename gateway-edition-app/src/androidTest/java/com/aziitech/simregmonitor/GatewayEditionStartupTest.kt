package com.aziitech.simregmonitor

import com.google.firebase.FirebaseApp
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith

/** Device-level launch smoke test for the generated, SMS-free Gateway Edition activity. */
@RunWith(AndroidJUnit4::class)
class GatewayEditionStartupTest {
    @Test
    fun firebaseDefaultAppIsConfiguredForGatewayEdition() {
        val app = FirebaseApp.getInstance()
        assertFalse("Gateway Edition Firebase app ID is missing", app.options.applicationId.isNullOrBlank())
        assertFalse("Gateway Edition Firebase project ID is missing", app.options.projectId.isNullOrBlank())
        assertFalse("Gateway Edition Firebase sender ID is missing", app.options.gcmSenderId.isNullOrBlank())
    }

    @Test
    fun mainActivityLaunchesWithoutCrashing() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                assertFalse("Gateway Edition unexpectedly finished during startup", activity.isFinishing)
            }
        }
    }
}
