package com.aziitech.simregmonitor

import org.junit.Assert.assertEquals
import org.junit.Test

class ProfileDeviceMergeTest {
    @Test
    fun profileEditKeepsUserAddedDevicesMissingFromCompanySeedAndDeduplicates() {
        val merged = mergeProfileDeviceCodes(
            discoveredCodes = listOf("GLO-GD-1001", "GLO-GD-1002"),
            preservedCodes = listOf("glo-gd-1002", "GLO-GD-USER", "GLO-FR-OGN-2F0-FROGU0255-076A"),
            userType = "STAFF",
            agentDeviceId = ""
        )
        assertEquals(listOf("GLO-GD-1001", "GLO-GD-1002", "GLO-GD-USER", "GLO-FR-076A"), merged)
    }

    @Test
    fun partnerProfileEditPreservesUserDevicesAbsentFromSkeleton() {
        val merged = mergeProfileDeviceCodes(
            discoveredCodes = listOf("GLO-GD-1001"),
            preservedCodes = listOf("GLO-GD-CUSTOM"),
            userType = "PARTNER",
            agentDeviceId = ""
        )
        assertEquals(listOf("GLO-GD-1001", "GLO-GD-CUSTOM"), merged)
    }

    @Test
    fun agentProfileRemainsBoundToItsSingleSelectedDevice() {
        val merged = mergeProfileDeviceCodes(
            discoveredCodes = listOf("GLO-GD-1001", "GLO-GD-1002"),
            preservedCodes = listOf("GLO-GD-CUSTOM"),
            userType = "AGENT",
            agentDeviceId = "glo-gd-076a"
        )
        assertEquals(listOf("GLO-GD-076A"), merged)
    }
}
