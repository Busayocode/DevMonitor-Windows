package com.aziitech.simregmonitor

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class MtdResultAnomalyDetectorTest {
    private fun event(code: String, mtd: Int, at: Long, warning: String? = null, date: String = "2026-11-26", active: Int = 50): SmsCheckerHistoryEvent {
        val result = SimRegResult(code, QueryType.from(code), "$date 10:00:00", today = 1, mtd = mtd, active = active,
            bar48 = 0, bar96 = 0, duplicates = 0, monthlyTarget = 100, status = AttemptStatus.SUCCESS, raw = "MTD: $mtd")
        val record = QueryRecord(code, QueryType.from(code), 1, 1, 1, AttemptStatus.SUCCESS, result = result, completedAt = at, qualityWarning = warning)
        return SmsCheckerHistoryEvent(date, at, record)
    }

    @Test fun firstMtdResultDoesNotFlag() {
        assertNull(MtdResultAnomalyDetector.evaluateDevice("GLO-GD-001", 50, emptyList(), LocalDate.parse("2026-11-27")))
    }

    @Test fun deviceMtdDecreaseIsFlagged() {
        val warning = MtdResultAnomalyDetector.evaluateDevice("GLO-GD-001", 45, listOf(event("GLO-GD-001", 50, 100L)), LocalDate.parse("2026-11-27"))
        assertNotNull(warning); assertTrue(warning!!.contains("MTD fell from 50 to 45"))
    }

    @Test fun deviceMtdIncreaseGreaterThanThirtyIsFlagged() {
        val warning = MtdResultAnomalyDetector.evaluateDevice("GLO-GD-001", 81, listOf(event("GLO-GD-001", 50, 100L)), LocalDate.parse("2026-11-27"))
        assertNotNull(warning); assertTrue(warning!!.contains("+31"))
    }

    @Test fun deviceMtdIncreaseOfExactlyThirtyIsAllowed() {
        assertNull(MtdResultAnomalyDetector.evaluateDevice("GLO-GD-001", 80, listOf(event("GLO-GD-001", 50, 100L)), LocalDate.parse("2026-11-27")))
    }

    @Test fun activeDecreaseDoesNotAffectMtdDecision() {
        assertNull(MtdResultAnomalyDetector.evaluateDevice("GLO-GD-001", 55, listOf(event("GLO-GD-001", 50, 100L, active = 90)), LocalDate.parse("2026-11-27")))
    }

    @Test fun previousMonthMtdDoesNotBecomeCurrentMonthBaseline() {
        assertNull(MtdResultAnomalyDetector.evaluateDevice("GLO-GD-001", 5, listOf(event("GLO-GD-001", 500, 100L, date = "2026-10-31")), LocalDate.parse("2026-11-01")))
    }

    @Test fun flaggedDeviceResultCannotBecomeTheBaseline() {
        val history = listOf(event("GLO-GD-001", 50, 100L), event("GLO-GD-001", 150, 200L, warning = "previous anomaly"))
        val warning = MtdResultAnomalyDetector.evaluateDevice("GLO-GD-001", 45, history, LocalDate.parse("2026-11-27"))
        assertNotNull(warning); assertTrue(warning!!.contains("MTD fell from 50 to 45"))
    }

    @Test fun partnerMoreThanFortyPercentAbovePeerMeanIsFlagged() {
        val history = listOf(event("PARTNER-01", 100, 100L), event("PARTNER-02", 100, 200L))
        val warning = MtdResultAnomalyDetector.evaluatePartner("PARTNER-03", 141, history, LocalDate.parse("2026-11-27"))
        assertNotNull(warning); assertTrue(warning!!.contains("mean partner MTD of 100.0"))
    }

    @Test fun partnerExactlyFortyPercentAbovePeerMeanIsAllowed() {
        val history = listOf(event("PARTNER-01", 100, 100L), event("PARTNER-02", 100, 200L))
        assertNull(MtdResultAnomalyDetector.evaluatePartner("PARTNER-03", 140, history, LocalDate.parse("2026-11-27")))
    }

    @Test fun partnerMeanUsesLatestTrustedValuePerPeer() {
        val history = listOf(event("PARTNER-01", 300, 100L), event("PARTNER-01", 100, 200L), event("PARTNER-02", 100, 300L))
        assertNotNull(MtdResultAnomalyDetector.evaluatePartner("PARTNER-03", 141, history, LocalDate.parse("2026-11-27")))
    }

    @Test fun flaggedPartnerResultIsExcludedFromPeerMean() {
        val history = listOf(event("PARTNER-01", 100, 100L), event("PARTNER-02", 100, 200L), event("PARTNER-04", 1000, 300L, warning = "previous anomaly"))
        assertNotNull(MtdResultAnomalyDetector.evaluatePartner("PARTNER-03", 141, history, LocalDate.parse("2026-11-27")))
    }

    @Test fun partnerMtdDecreaseIsFlagged() {
        val history = listOf(event("PARTNER-03", 200, 100L), event("PARTNER-01", 100, 150L))
        val warning = MtdResultAnomalyDetector.evaluatePartner("PARTNER-03", 150, history, LocalDate.parse("2026-11-27"))
        assertNotNull(warning); assertTrue(warning!!.contains("Partner MTD fell from 200 to 150"))
    }
}
