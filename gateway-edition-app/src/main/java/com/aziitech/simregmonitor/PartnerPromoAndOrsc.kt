package com.aziitech.simregmonitor

import android.content.Context
import java.time.LocalDate
import java.util.Locale

/** Device-local targets keyed by HQ Trade Code; no cloud synchronization is used. */
object PartnerPromoTargetStore {
    private const val PREFS = "devmonitor_partner_promo_targets"
    fun load(context: Context): Map<String, Int> =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).all.mapNotNull { (key, value) ->
            val code = key.trim().uppercase(Locale.US)
            val target = (value as? Int) ?: value?.toString()?.toIntOrNull()
            if (code.isNotBlank() && target != null && target > 0) code to target else null
        }.toMap()
    fun get(context: Context, tradeCode: String): Int? =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getInt(tradeCode.trim().uppercase(Locale.US), 0).takeIf { it > 0 }
    fun set(context: Context, tradeCode: String, target: Int?) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val key = tradeCode.trim().uppercase(Locale.US)
        if (target == null || target <= 0) prefs.edit().remove(key).apply()
        else prefs.edit().putInt(key, target).apply()
    }
}

/** Separate ORSC 21st-to-20th view over the same retained HQ activation-day data. */
object OrscSimSalesPerformance {
    data class PartnerResult(
        val tradeCode: String, val periodStart: LocalDate, val periodEnd: LocalDate,
        val deviceCount: Int, val devicesWithValue: Int, val total: Int?,
        val availableThrough: LocalDate?
    ) {
        val complete: Boolean get() = deviceCount > 0 && devicesWithValue == deviceCount && availableThrough?.let { it >= periodEnd } == true
        val unavailableDevices: Int get() = (deviceCount - devicesWithValue).coerceAtLeast(0)
    }
    fun periodForDate(date: LocalDate = LocalDate.now()): Pair<LocalDate, LocalDate> {
        val asOf = PaymentRules.currentAwareDate(date)
        return asOf.minusMonths(1).withDayOfMonth(21) to asOf.withDayOfMonth(20)
    }
    fun calculate(
        tradeCodes: List<String>, companyStore: CompanyActivationStore,
        asOfRequested: LocalDate = LocalDate.now()
    ): Map<String, PartnerResult> {
        val asOf = PaymentRules.currentAwareDate(asOfRequested)
        val (periodStart, periodEnd) = periodForDate(asOf)
        val dataEnd = minOf(periodEnd, asOf)
        val byTradeCode = companyStore.latestDeviceScopeRows().asSequence()
            .filter { it.tradeCode.isNotBlank() && it.deviceId.isNotBlank() }
            .groupBy { it.tradeCode.trim().uppercase(Locale.US) }
            .mapValues { (_, rows) -> rows.map { canonicalDeviceCode(it.deviceId) }.filter { it.isNotBlank() }.distinct() }
        return tradeCodes.map { it.trim().uppercase(Locale.US) }.filter { it.isNotBlank() }.distinct().associateWith { tradeCode ->
            val devices = byTradeCode[tradeCode].orEmpty()
            val values = devices.mapNotNull { device ->
                runCatching { companyStore.dailyCoverageForDevice(device, periodStart, dataEnd) }
                    .getOrNull()?.takeIf { it.isNotEmpty() }
            }
            PartnerResult(
                tradeCode, periodStart, periodEnd, devices.size, values.size,
                values.takeIf { it.isNotEmpty() }?.sumOf { daily -> daily.values.sumOf { it.coerceAtLeast(0) } },
                values.mapNotNull { it.keys.maxOrNull() }.minOrNull()
            )
        }
    }
}
