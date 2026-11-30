package com.aziitech.simregmonitor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CheckerSessionStateTest {
    @Test
    fun deviceAndPartnerMenusKeepIndependentWorkingStateAndProgress() {
        val device = CheckerSessionState(
            initialCodes = listOf("GLO-GD-100"),
            readyMessage = "SMS Checker ready"
        )
        val partner = CheckerSessionState(
            initialCodes = listOf("GLO-DD-200"),
            readyMessage = "Partner Menu ready"
        )

        device.records.value = mapOf(
            "GLO-GD-100" to QueryRecord("GLO-GD-100", QueryType.DEVICE, 1, 1, status = AttemptStatus.SUCCESS)
        )
        device.running.value = true
        device.currentIndex.intValue = 0
        device.pendingRecheckCodes.add("GLO-GD-101")
        device.cooldownUntil.longValue = 123456L
        device.message.value = "SMS Checker is processing"

        partner.records.value = emptyMap()
        partner.running.value = false
        partner.pendingRecheckCodes.add("GLO-DD-201")
        partner.message.value = "Partner Menu ready"

        assertEquals(listOf("GLO-GD-100"), device.codes.value)
        assertEquals(listOf("GLO-DD-200"), partner.codes.value)
        assertTrue(device.running.value)
        assertFalse(partner.running.value)
        assertEquals(listOf("GLO-GD-101"), device.pendingRecheckCodes.toList())
        assertEquals(listOf("GLO-DD-201"), partner.pendingRecheckCodes.toList())
        assertEquals(123456L, device.cooldownUntil.longValue)
        assertEquals(0L, partner.cooldownUntil.longValue)
        assertEquals("SMS Checker is processing", device.message.value)
        assertEquals("Partner Menu ready", partner.message.value)
        assertNull(partner.runJob.value)
    }

    @Test
    fun aRunRetainsItsOriginatingSessionWhenAnotherMenuIsSelected() {
        val device = CheckerSessionState(initialCodes = listOf("GLO-GD-300"))
        val partner = CheckerSessionState(initialCodes = listOf("GLO-DD-400"))
        val originatingRunState = device

        originatingRunState.running.value = true
        originatingRunState.activeRunCodes.add("GLO-GD-300")

        // Switching the UI's selected menu means using the other session object;
        // it must not reset or mutate the originating run.
        val selectedSession = partner
        selectedSession.codes.value = listOf("GLO-DD-401")

        assertTrue(originatingRunState.running.value)
        assertEquals(listOf("GLO-GD-300"), originatingRunState.activeRunCodes.toList())
        assertEquals(listOf("GLO-GD-300"), originatingRunState.codes.value)
        assertEquals(listOf("GLO-DD-401"), selectedSession.codes.value)
        assertFalse(selectedSession.running.value)
    }

    @Test
    fun partnerMenuDatabaseIsAlwaysSeparateFromDeviceMonitorDatabase() {
        assertEquals("sms_checker_partners_default.db", partnerCheckerDatabaseName(null))
        assertEquals("sms_checker_partners_default.db", partnerCheckerDatabaseName("default"))
        assertEquals("sms_checker_partners_staff01.db", partnerCheckerDatabaseName("staff01"))
        assertTrue(partnerCheckerDatabaseName(null) != "sms_checker_2.db")
    }
}
