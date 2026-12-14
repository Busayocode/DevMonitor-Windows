package com.aziitech.simregmonitor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class SmsOperationCoordinatorTest {
    @Test
    fun onlyOnePhysicalSmsOperationCanOwnTheLease() {
        val first = SmsOperationCoordinator.tryAcquire("SMS Checker")
        assertNotNull(first)
        assertEquals("SMS Checker", SmsOperationCoordinator.activeOwner())
        assertNull(SmsOperationCoordinator.tryAcquire("Partner Menu"))

        SmsOperationCoordinator.release("not-the-active-lease")
        assertEquals("SMS Checker", SmsOperationCoordinator.activeOwner())

        SmsOperationCoordinator.release(first!!)
        assertNull(SmsOperationCoordinator.activeOwner())

        val second = SmsOperationCoordinator.tryAcquire("Partner Menu")
        assertNotNull(second)
        assertEquals("Partner Menu", SmsOperationCoordinator.activeOwner())
        SmsOperationCoordinator.release(second!!)
    }
}
