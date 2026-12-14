package com.aziitech.simregmonitor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class DailyQualityAlertPolicyTest {
    @Test
    fun warningIsVisibleOnItsResultDay() {
        val today = LocalDate.now()
        val timestamp = today.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val record = QueryRecord("GLO-GD-1001", QueryType.DEVICE, 1, 1, status = AttemptStatus.SUCCESS, completedAt = timestamp, qualityWarning = "MTD anomaly")
        assertEquals("MTD anomaly", record.activeQualityWarning(today))
    }

    @Test
    fun previousDayWarningExpiresWithoutDeletingTheStoredWarning() {
        val today = LocalDate.now()
        val yesterday = today.minusDays(1)
        val timestamp = yesterday.atTime(23, 55).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val record = QueryRecord("GLO-GD-1001", QueryType.DEVICE, 1, 1, status = AttemptStatus.SUCCESS, completedAt = timestamp, qualityWarning = "MTD anomaly")
        assertNull(record.activeQualityWarning(today))
        assertEquals("MTD anomaly", record.qualityWarning)
    }
}
