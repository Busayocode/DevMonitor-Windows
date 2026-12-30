package com.aziitech.simregmonitor

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs

data class SmsHistoricalCandidateScore(
    val messageId: Long,
    val code: String,
    val historyDays: Int,
    val score: Int?,
    val comparedMetrics: Int,
    val explanation: String,
    val result: SimRegResult
)

/**
 * Ranks candidate 3030 replies against the selected device's prior daily observations.
 * This is supporting evidence only; it must never auto-assign a reply.
 */
object SmsHistoricalComparison {
    fun evaluate(
        message: SmsThreadMessage,
        code: String,
        history: List<DailyObservation>
    ): SmsHistoricalCandidateScore {
        val date = Instant.ofEpochMilli(message.timestamp).atZone(ZoneId.systemDefault()).toLocalDate()
        val result = SmsParser.parse(code, message.body, Instant.ofEpochMilli(message.timestamp).toString())
        val prior = history.filter { runCatching { LocalDate.parse(it.date).isBefore(date) }.getOrDefault(false) }
        if (result.status != AttemptStatus.SUCCESS) {
            return SmsHistoricalCandidateScore(message.id, code, prior.size, null, 0, "This message does not parse as a complete SIMReg result for the selected code.", result)
        }
        if (prior.isEmpty()) {
            return SmsHistoricalCandidateScore(message.id, code, 0, null, 0, "No earlier daily performance observations are available for this device.", result)
        }

        fun median(values: List<Int?>): Double? {
            val sorted = values.filterNotNull().sorted()
            if (sorted.isEmpty()) return null
            val mid = sorted.size / 2
            return if (sorted.size % 2 == 0) (sorted[mid - 1] + sorted[mid]) / 2.0 else sorted[mid].toDouble()
        }
        val metrics = listOf(
            "Today's SIMReg" to (result.today to median(prior.map { it.today })),
            "Activation Value" to (simActivationValue(result.mtd, result.bar48) to median(prior.map { simActivationValue(it.mtd, it.bar48) })),
            "Bar 48" to (result.bar48 to median(prior.map { it.bar48 })),
            "Bar 96" to (result.bar96 to median(prior.map { it.bar96 })),
            "Duplicates" to (result.duplicates to median(prior.map { it.duplicates }))
        )
        val usable = metrics.mapNotNull { (name, pair) ->
            val observed = pair.first
            val baseline = pair.second
            if (observed == null || baseline == null) null else {
                val scale = maxOf(1.0, abs(baseline))
                val relativeDifference = abs(observed - baseline) / scale
                val points = (100.0 * (1.0 - (relativeDifference / 2.0).coerceIn(0.0, 1.0))).toInt()
                Triple(name, points, relativeDifference)
            }
        }
        val score = usable.takeIf { it.isNotEmpty() }?.map { it.second }?.average()?.toInt()
        val closest = usable.sortedBy { it.third }.take(3).joinToString(", ") { it.first }
        val explanation = if (score == null) {
            "Historical records exist, but none of the comparable fields are populated in both the reply and history."
        } else {
            "Similarity uses the historical median for Today's SIMReg, Activation Value (MTD − Bar 48), Bar 48, Bar 96 and Duplicates. Closest fields: $closest. MTD is shown but not scored because it accumulates and resets monthly."
        }
        return SmsHistoricalCandidateScore(message.id, code, prior.size, score, usable.size, explanation, result)
    }
}
