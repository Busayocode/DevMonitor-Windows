package com.aziitech.simregmonitor

import java.time.YearMonth
import java.time.LocalDate
import java.util.Locale

/** Activation is the MTD sales total less Bar 48. Bar 48 alone is conversion loss. */
fun simActivationValue(mtd: Int?, bar48: Int?): Int? =
    if (mtd != null && bar48 != null) (mtd - bar48).coerceAtLeast(0) else null

data class SmsConversionDeviceRow(
    val code: String,
    val mtd: Int?,
    val activationValue: Int?,
    val bar48: Int?,
    val loss: Int?,
    val conversionPercent: Double?,
    val completedAt: Long?
) {
    /** Compatibility alias for existing callers; this is the corrected activation value, not raw Active. */
    val active: Int? get() = activationValue
}

data class SmsConversionSummary(
    val rows: List<SmsConversionDeviceRow>,
    val mtd: Int,
    val activationValue: Int,
    val loss: Int,
    val conversionPercent: Double,
    val devicesWithResults: Int,
    val deviceCount: Int
) {
    /** Compatibility alias for existing UI callers. */
    val active: Int get() = activationValue
}

/** Current-calendar-month conversion based on each device's latest successful saved SMS return. */
object SmsConversionMetrics {
    fun calculate(events: List<SmsCheckerHistoryEvent>, deviceCodes: List<String>, month: YearMonth = YearMonth.now(), asOfDate: LocalDate? = null): SmsConversionSummary {
        val wanted = deviceCodes.map(::canonicalDeviceCode).filter { it.isNotBlank() }.distinctBy { it.uppercase(Locale.US) }
        val latestByCode = events.asSequence()
            .filter { it.activityDate.startsWith(month.toString()) }
            .filter { asOfDate == null || runCatching { LocalDate.parse(it.activityDate) }.getOrNull()?.let { date -> !date.isAfter(asOfDate) } == true }
            .filter { it.record.status == AttemptStatus.SUCCESS }
            .mapNotNull { event ->
                val result = event.record.result ?: return@mapNotNull null
                val mtd = result.mtd ?: return@mapNotNull null
                val bar48 = result.bar48 ?: return@mapNotNull null
                val code = canonicalDeviceCode(event.record.code)
                if (code.isBlank()) return@mapNotNull null
                Triple(code.uppercase(Locale.US), event, Pair(mtd, bar48))
            }
            .groupBy { it.first }
            .mapValues { (_, rows) -> rows.maxByOrNull { it.second.completedAt }!! }
        val rows = wanted.map { code ->
            val latest = latestByCode[code.uppercase(Locale.US)]
            if (latest == null) SmsConversionDeviceRow(code, null, null, null, null, null, null)
            else {
                val (mtd, bar48) = latest.third
                val activation = simActivationValue(mtd, bar48)!!
                SmsConversionDeviceRow(
                    code = code,
                    mtd = mtd,
                    activationValue = activation,
                    bar48 = bar48,
                    loss = bar48,
                    conversionPercent = if (mtd > 0) activation * 100.0 / mtd else 0.0,
                    completedAt = latest.second.completedAt
                )
            }
        }
        val populated = rows.filter { it.mtd != null && it.activationValue != null && it.bar48 != null }
        val totalMtd = populated.sumOf { it.mtd ?: 0 }
        val totalActivation = populated.sumOf { it.activationValue ?: 0 }
        val totalBar48 = populated.sumOf { it.bar48 ?: 0 }
        return SmsConversionSummary(
            rows = rows,
            mtd = totalMtd,
            activationValue = totalActivation,
            loss = totalBar48,
            conversionPercent = if (totalMtd > 0) totalActivation * 100.0 / totalMtd else 0.0,
            devicesWithResults = populated.size,
            deviceCount = wanted.size
        )
    }
}
