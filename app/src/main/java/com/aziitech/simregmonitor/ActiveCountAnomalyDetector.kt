package com.aziitech.simregmonitor

import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale

/**
 * MTD-based integrity checks for 3030 results.
 * Device results compare with the same device's last trusted MTD in the same
 * calendar month. Partner results also compare with the mean of other partners'
 * latest trusted MTD values in that month. Active, Bar48 and Bar96 are not inputs.
 * Suspicious results are preserved for review and never become baselines.
 */
object MtdResultAnomalyDetector {
    const val DEVICE_MAX_NORMAL_INCREASE = 30
    const val PARTNER_MEAN_SPIKE_FACTOR = 1.40

    fun evaluateDevice(code: String, currentMtd: Int, history: List<SmsCheckerHistoryEvent>, currentDate: LocalDate = LocalDate.now()): String? {
        if (currentMtd < 0) return "MTD is negative ($currentMtd), which is not a valid result."
        val previous = latestTrustedMtd(code, history, YearMonth.from(currentDate)) ?: return null
        val previousMtd = previous.record.result?.mtd ?: return null
        if (currentMtd < previousMtd) {
            val decrease = previousMtd - currentMtd
            return "MTD fell from $previousMtd to $currentMtd (down $decrease) within the same month. MTD is cumulative; verify the 3030 response and recheck this device."
        }
        val increase = currentMtd - previousMtd
        if (increase > DEVICE_MAX_NORMAL_INCREASE) {
            return "MTD jumped from $previousMtd to $currentMtd (+$increase) since the last trusted result. An increase greater than $DEVICE_MAX_NORMAL_INCREASE is highly unusual for one device. Verify the 3030 response and recheck this device."
        }
        return null
    }

    fun evaluatePartner(partnerCode: String, currentMtd: Int, history: List<SmsCheckerHistoryEvent>, currentDate: LocalDate = LocalDate.now()): String? {
        if (currentMtd < 0) return "Partner MTD is negative ($currentMtd), which is not a valid result."
        val month = YearMonth.from(currentDate)
        val previousMtd = latestTrustedMtd(partnerCode, history, month)?.record?.result?.mtd
        if (previousMtd != null && currentMtd < previousMtd) {
            val decrease = previousMtd - currentMtd
            return "Partner MTD fell from $previousMtd to $currentMtd (down $decrease) within the same month. MTD is cumulative; verify the 3030 partner response."
        }

        val target = canonical(partnerCode)
        val peerLatest = history.asSequence()
            .filter { it.record.status == AttemptStatus.SUCCESS && it.record.qualityWarning == null }
            .filter { QueryType.from(it.record.code) == QueryType.PARTNER || it.record.type == QueryType.PARTNER }
            .filter { canonical(it.record.code) != target }
            .filter { eventMonth(it) == month }
            .mapNotNull { event ->
                event.record.result?.mtd?.takeIf { it >= 0 }?.let { event.record.code to (event.completedAt to it) }
            }
            .groupBy { canonical(it.first) }
            .values
            .mapNotNull { events -> events.maxByOrNull { it.second.first }?.second?.second }

        if (peerLatest.isEmpty()) return null
        val meanPartnerMtd = peerLatest.average()
        if (meanPartnerMtd > 0.0 && currentMtd > meanPartnerMtd * PARTNER_MEAN_SPIKE_FACTOR) {
            val percentAbove = ((currentMtd / meanPartnerMtd - 1.0) * 100.0).toInt()
            return "Partner MTD $currentMtd is $percentAbove% above the current-month mean partner MTD of ${"%.1f".format(Locale.US, meanPartnerMtd)}. This exceeds the 40% review threshold; verify the 3030 partner response."
        }
        return null
    }

    private fun latestTrustedMtd(code: String, history: List<SmsCheckerHistoryEvent>, month: YearMonth): SmsCheckerHistoryEvent? {
        val target = canonical(code)
        return history.asSequence()
            .filter { canonical(it.record.code) == target }
            .filter { it.record.status == AttemptStatus.SUCCESS && it.record.qualityWarning == null }
            .filter { eventMonth(it) == month }
            .filter { it.record.result?.mtd != null }
            .maxByOrNull { it.completedAt }
    }

    private fun eventMonth(event: SmsCheckerHistoryEvent): YearMonth? =
        runCatching { YearMonth.from(LocalDate.parse(event.activityDate)) }.getOrNull()

    private fun canonical(code: String): String = canonicalDeviceCode(code).uppercase(Locale.US)
}
