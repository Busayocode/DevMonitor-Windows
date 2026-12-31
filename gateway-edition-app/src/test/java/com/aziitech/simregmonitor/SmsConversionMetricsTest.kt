package com.aziitech.simregmonitor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.YearMonth

class SmsConversionMetricsTest {
    @Test
    fun activationIsMtdMinusBar48AndLossIsBar48Only() {
        assertEquals(1013, simActivationValue(1542, 529))
        assertEquals(100, simActivationValue(100, 0))
        assertEquals(0, simActivationValue(40, 40))
        assertEquals(0, simActivationValue(10, 15))
        assertNull(simActivationValue(null, 10))
        assertNull(simActivationValue(10, null))
    }

    @Test
    fun reportingCutoffExcludesSmsSnapshotsAfterTheSelectedOperatingDay() {
        val code = "GLO-GD-0001"
        fun event(date: String, at: Long, mtd: Int, bar48: Int) = SmsCheckerHistoryEvent(
            activityDate = date,
            completedAt = at,
            record = QueryRecord(
                code = code,
                type = QueryType.DEVICE,
                attempt = 1,
                repetitionsSent = 1,
                status = AttemptStatus.SUCCESS,
                result = SimRegResult(
                    code = code,
                    type = QueryType.DEVICE,
                    receivedAt = date + "T18:30:00Z",
                    today = 10,
                    mtd = mtd,
                    active = 9999,
                    bar48 = bar48,
                    bar96 = 100,
                    duplicates = 0,
                    monthlyTarget = 2000,
                    status = AttemptStatus.SUCCESS,
                    raw = ""
                )
            )
        )
        val summary = SmsConversionMetrics.calculate(
            events = listOf(
                event("2026-12-30", 1L, 1000, 400),
                event("2026-12-31", 2L, 1542, 529)
            ),
            deviceCodes = listOf(code),
            month = YearMonth.of(2026, 12),
            asOfDate = java.time.LocalDate.of(2026, 12, 30)
        )
        assertEquals(1000, summary.mtd)
        assertEquals(600, summary.activationValue)
        assertEquals(60.0, summary.conversionPercent, 0.1)
    }

    @Test
    fun monthlySummaryUsesLatestSuccessfulSnapshotAndSeparatesBar48Loss() {
        val code = "GLO-GD-0001"
        fun event(at: Long, status: AttemptStatus, mtd: Int, bar48: Int) = SmsCheckerHistoryEvent(
            activityDate = "2026-12-31",
            completedAt = at,
            record = QueryRecord(
                code = code,
                type = QueryType.DEVICE,
                attempt = 1,
                repetitionsSent = 1,
                status = status,
                result = SimRegResult(
                    code = code,
                    type = QueryType.DEVICE,
                    receivedAt = "2026-12-31T00:00:00Z",
                    today = 10,
                    mtd = mtd,
                    active = 9999,
                    bar48 = bar48,
                    bar96 = 100,
                    duplicates = 0,
                    monthlyTarget = 2000,
                    status = status,
                    raw = ""
                )
            )
        )
        val summary = SmsConversionMetrics.calculate(
            events = listOf(
                event(1L, AttemptStatus.SUCCESS, 1000, 400),
                event(2L, AttemptStatus.SUCCESS, 1542, 529),
                event(3L, AttemptStatus.TIMEOUT, 2000, 100)
            ),
            deviceCodes = listOf(code),
            month = YearMonth.of(2026, 12)
        )
        assertEquals(1542, summary.mtd)
        assertEquals(1013, summary.activationValue)
        assertEquals(529, summary.loss)
        assertEquals(1, summary.devicesWithResults)
        assertEquals(1, summary.deviceCount)
        assertEquals(65.7, summary.conversionPercent, 0.1)
    }
}
