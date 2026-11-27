package com.aziitech.simregmonitor

import java.util.Locale

/**
 * Compares a newly received 3030 Active count with the latest trusted saved
 * result for the same canonical device or partner code.
 *
 * Active is treated as a cumulative count: decreases are always suspicious.
 * A sudden increase is flagged when it at least doubles the previous count
 * and also adds at least 20. The rule deliberately flags for human review;
 * it never edits or discards the original SMS result.
 */
object ActiveCountAnomalyDetector {
    const val MIN_ABSOLUTE_SPIKE = 20

    fun evaluate(
        code: String,
        currentActive: Int,
        history: List<SmsCheckerHistoryEvent>
    ): String? {
        if (currentActive < 0) return "Active count is negative ($currentActive), which is not a valid result."

        val canonical = canonicalDeviceCode(code).uppercase(Locale.US)
        val previous = history.asSequence()
            .filter { canonicalDeviceCode(it.record.code).uppercase(Locale.US) == canonical }
            .filter { it.record.status == AttemptStatus.SUCCESS }
            .filter { it.record.qualityWarning == null }
            .mapNotNull { event ->
                event.record.result?.active?.let { active ->
                    Triple(active, event.completedAt, event.activityDate)
                }
            }
            .maxByOrNull { it.second }
            ?: return null

        val previousActive = previous.first
        if (currentActive < previousActive) {
            val decrease = previousActive - currentActive
            return "Active fell from $previousActive to $currentActive (down $decrease). Active is a cumulative count and should not decrease. Verify the 3030 response and recheck this code."
        }

        val increase = currentActive - previousActive
        val spikeThreshold = maxOf(MIN_ABSOLUTE_SPIKE, previousActive)
        if (increase >= spikeThreshold && increase > 0) {
            val percent = if (previousActive > 0) (increase * 100.0 / previousActive).toInt() else null
            val change = percent?.let { " (+$it%)" } ?: ""
            return "Active jumped from $previousActive to $currentActive (+$increase)$change since the last trusted result. This is at least a doubling and is highly unusual. Verify the 3030 response and recheck this code."
        }

        return null
    }
}
