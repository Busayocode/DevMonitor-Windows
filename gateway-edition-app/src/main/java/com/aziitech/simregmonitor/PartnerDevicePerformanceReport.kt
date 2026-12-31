package com.aziitech.simregmonitor

import java.time.LocalDate
import java.util.Locale

/** Read-only per-device figures for the on-demand current partner report. */
object PartnerDevicePerformanceReport {
    data class DeviceValue(
        val deviceCode: String,
        val activationCircle: Int?,
        val orscSimSales: Int?,
        val promoActivationContribution: Int?,
        val promoTargetContributionPercent: Double?
    )

    data class PartnerValue(
        val tradeCode: String,
        val activationStart: LocalDate,
        val activationEnd: LocalDate,
        val orscStart: LocalDate,
        val orscEnd: LocalDate,
        val promoTarget: Int?,
        val promoActivation: Int?,
        val promoAchievementPercent: Double?,
        val devices: List<DeviceValue>
    )

    fun calculate(
        tradeCode: String,
        companyStore: CompanyActivationStore,
        deviceStore: DatabaseStore,
        promoTarget: Int?,
        asOfRequested: LocalDate = LocalDate.now()
    ): PartnerValue {
        val asOf = PaymentRules.currentAwareDate(asOfRequested)
        val (activationStart, _) = PaymentRules.paymentCycleForDate(asOf)
        val orscStart = asOf.minusMonths(1).withDayOfMonth(21)
        val orscEnd = asOf.withDayOfMonth(20)
        val orscThrough = minOf(orscEnd, asOf)
        val code = tradeCode.trim().uppercase(Locale.US)
        val devices = companyStore.latestDeviceScopeRows()
            .asSequence()
            .filter { it.tradeCode.trim().equals(code, ignoreCase = true) && it.deviceId.isNotBlank() }
            .map { canonicalDeviceCode(it.deviceId) }
            .filter { it.isNotBlank() }
            .distinct()
            .mapNotNull { device ->
                val activation = runCatching {
                    PaymentEngine.LoadedReports.calculate(device, asOf, companyStore).activations
                }.getOrNull()?.takeIf { it > 0 }
                val promoActivation = runCatching {
                    PaymentEngine.DeviceMonitor.calculate(device, asOf, deviceStore, companyStore).activations
                }.getOrNull()?.takeIf { it > 0 }
                val orsc = runCatching {
                    companyStore.dailyCoverageForDevice(device, orscStart, orscThrough)
                        .values.sumOf { it.coerceAtLeast(0) }
                }.getOrNull()?.takeIf { it > 0 }
                if (activation == null && orsc == null && promoActivation == null) null
                else DeviceValue(
                    deviceCode = device,
                    activationCircle = activation,
                    orscSimSales = orsc,
                    promoActivationContribution = promoActivation,
                    promoTargetContributionPercent = if (promoActivation != null && promoTarget != null && promoTarget > 0)
                        promoActivation * 100.0 / promoTarget else null
                )
            }
            .sortedWith(compareByDescending<DeviceValue> { it.activationCircle ?: 0 }.thenBy { it.deviceCode })
            .toList()
        val activation = devices.mapNotNull { it.promoActivationContribution }.takeIf { it.isNotEmpty() }?.sum()
        return PartnerValue(
            tradeCode = code,
            activationStart = activationStart,
            activationEnd = asOf,
            orscStart = orscStart,
            orscEnd = orscEnd,
            promoTarget = promoTarget,
            promoActivation = activation,
            promoAchievementPercent = if (activation != null && promoTarget != null && promoTarget > 0)
                activation * 100.0 / promoTarget else null,
            devices = devices
        )
    }
}
