package com.aziitech.simregmonitor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ActiveCountAnomalyDetectorTest {
    private fun event(code: String, active: Int, at: Long, warning: String? = null): SmsCheckerHistoryEvent {
        val result = SimRegResult(
            code, QueryType.from(code), "2026-11-26 10:00:00",
            today = 1, mtd = 20, active = active, bar48 = 0, bar96 = 0,
            duplicates = 0, monthlyTarget = 100, status = AttemptStatus.SUCCESS, raw = "Active: $active"
        )
        val record = QueryRecord(
            code, QueryType.from(code), 1, 1, 1, AttemptStatus.SUCCESS,
            result = result, completedAt = at, qualityWarning = warning
        )
        return SmsCheckerHistoryEvent("2026-11-26", at, record)
    }

    @Test fun noHistoryDoesNotFlagFirstResult() {
        assertNull(ActiveCountAnomalyDetector.evaluate("GLO-GD-001", 50, emptyList()))
    }

    @Test fun decreasingActiveCountIsFlagged() {
        val warning = ActiveCountAnomalyDetector.evaluate(
            "GLO-GD-001", 45, listOf(event("GLO-GD-001", 50, 100L))
        )
        assertNotNull(warning)
        assertEquals(true, warning!!.contains("fell from 50 to 45"))
    }

    @Test fun threefoldIncreaseIsFlagged() {
        val warning = ActiveCountAnomalyDetector.evaluate(
            "GLO-GD-001", 150, listOf(event("GLO-GD-001", 50, 100L))
        )
        assertNotNull(warning)
        assertEquals(true, warning!!.contains("jumped from 50 to 150"))
    }

    @Test fun normalSmallIncreaseIsNotFlagged() {
        assertNull(
            ActiveCountAnomalyDetector.evaluate(
                "GLO-GD-001", 55, listOf(event("GLO-GD-001", 50, 100L))
            )
        )
    }

    @Test fun partnerCodeUsesItsOwnHistory() {
        assertNull(
            ActiveCountAnomalyDetector.evaluate(
                "PARTNER-01", 150, listOf(event("PARTNER-02", 50, 100L))
            )
        )
    }

    @Test fun previouslyFlaggedResultCannotBecomeTheBaseline() {
        val history = listOf(
            event("GLO-GD-001", 50, 100L),
            event("GLO-GD-001", 150, 200L, warning = "previous anomaly")
        )
        val warning = ActiveCountAnomalyDetector.evaluate("GLO-GD-001", 45, history)
        assertNotNull(warning)
        assertEquals(true, warning!!.contains("fell from 50 to 45"))
    }
}
