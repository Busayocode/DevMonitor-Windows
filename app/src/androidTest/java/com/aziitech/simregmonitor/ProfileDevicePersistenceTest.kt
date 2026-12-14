package com.aziitech.simregmonitor

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ProfileDevicePersistenceTest {
    @Test
    fun targetFigureEditMergeSurvivesProfileStoreRecreation() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences(ProfileStore.PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().clear().commit()

        val originalCodes = listOf("GLO-GD-1001", "GLO-GD-CUSTOM", "GLO-FR-076A")
        val merged = mergeProfileDeviceCodes(
            discoveredCodes = listOf("GLO-GD-1001", "GLO-GD-1002"),
            preservedCodes = originalCodes,
            userType = "STAFF",
            agentDeviceId = ""
        )
        val edited = DeviceProfile(
            id = "profile-persistence-test",
            name = "Persistence test",
            phone = "",
            userType = "STAFF",
            staffLevel = "",
            partnerCode = "",
            deviceId = "",
            division = "",
            region = "",
            staffName = "",
            territory = "",
            codes = merged,
            monthlyTarget = 123
        )

        ProfileStore(context).saveAll(listOf(edited))
        val restored = ProfileStore(context).load().single()

        assertEquals(123, restored.monthlyTarget)
        assertEquals(listOf("GLO-GD-1001", "GLO-GD-1002", "GLO-GD-CUSTOM", "GLO-FR-076A"), restored.codes)
        prefs.edit().clear().commit()
    }
}
