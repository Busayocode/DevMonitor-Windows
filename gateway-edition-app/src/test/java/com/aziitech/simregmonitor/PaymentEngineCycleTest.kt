package com.aziitech.simregmonitor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class PaymentEngineCycleTest {
    @Test
    fun historicalActiveBaselineStartsOnThe26thNotThe21st() {
        assertFalse(requiresCurrentMonthBaseline(LocalDate.of(2026, 9, 25)))
        assertTrue(requiresCurrentMonthBaseline(LocalDate.of(2026, 9, 26)))
    }

    @Test
    fun cycleBaselineBoundaryIsThe25th() {
        val cycleStart = PaymentRules.paymentCycleForDate(LocalDate.of(2026, 9, 26)).first
        assertEquals(LocalDate.of(2026, 9, 25), cycleStart.minusDays(1))
    }
}
