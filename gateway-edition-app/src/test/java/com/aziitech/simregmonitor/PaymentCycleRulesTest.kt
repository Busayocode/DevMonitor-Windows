package com.aziitech.simregmonitor

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

class PaymentCycleRulesTest {
    @Test
    fun paymentCycleUsesPreviousMonth26ThroughCurrentMonth25() {
        val date = LocalDate.of(2026, 9, 25)
        assertEquals(LocalDate.of(2026, 8, 26) to LocalDate.of(2026, 9, 25), PaymentRules.paymentCycleForDate(date))
        assertEquals(YearMonth.of(2026, 8), PaymentRules.paymentCycleStartYearMonth(date))
    }

    @Test
    fun cycleRollsForwardOnThe26th() {
        val date = LocalDate.of(2026, 9, 26)
        assertEquals(LocalDate.of(2026, 9, 26) to LocalDate.of(2026, 10, 25), PaymentRules.paymentCycleForDate(date))
        assertEquals(YearMonth.of(2026, 9), PaymentRules.paymentCycleStartYearMonth(date))
    }

    @Test
    fun myDevicesWorkingWindowMatchesTheCurrent26thTo25thCycle() {
        assertEquals(
            LocalDate.of(2026, 8, 26) to LocalDate.of(2026, 9, 25),
            PaymentRules.myDevicesWorkingWindow(LocalDate.of(2026, 9, 25))
        )
        assertEquals(
            LocalDate.of(2026, 9, 26) to LocalDate.of(2026, 9, 26),
            PaymentRules.myDevicesWorkingWindow(LocalDate.of(2026, 9, 26))
        )
    }
}
