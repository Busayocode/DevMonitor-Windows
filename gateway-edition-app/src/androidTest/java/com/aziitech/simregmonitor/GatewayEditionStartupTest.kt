package com.aziitech.simregmonitor

import com.google.firebase.FirebaseApp
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith

/** Device-level launch smoke test for the signed Gateway Edition release variant. */
@RunWith(AndroidJUnit4::class)
class GatewayEditionStartupTest {
    @Test
    fun firebaseDefaultAppIsConfiguredForGatewayEdition() {
        val app = FirebaseApp.getInstance()
        assertEquals("1:276884313547:android:d9fb924e6fecb10c04d24e", app.options.applicationId)
        assertEquals("fieldpulse-b3eb3", app.options.projectId)
        assertEquals("276884313547", app.options.gcmSenderId)
        assertFalse("Firebase API key is missing", app.options.apiKey.isNullOrBlank())
    }

    @Test
    fun mainActivityLaunchesWithoutCrashing() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            // Allow first Compose composition and startup effects to execute.
            Thread.sleep(5000)
            scenario.onActivity { activity ->
                assertFalse("Gateway Edition unexpectedly finished during startup", activity.isFinishing)
                assertFalse("Gateway Edition is destroyed during startup", activity.isDestroyed)
            }
        }
    }
}
