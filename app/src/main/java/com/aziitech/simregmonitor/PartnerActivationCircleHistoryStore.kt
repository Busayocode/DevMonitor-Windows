package com.aziitech.simregmonitor

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.time.LocalDate
import java.util.Locale

/**
 * One-circle snapshot for the on-demand previous-month activation report only; older circles are pruned.
 * The live/current partner report must continue to read current stores directly.
 */
class PartnerActivationCircleHistoryStore(context: Context) {
    data class DeviceValue(val deviceCode: String, val activation: Int)
    data class Circle(val start: LocalDate, val end: LocalDate, val deviceCount: Int)

    private class Helper(context: Context) : SQLiteOpenHelper(
        context.applicationContext, "partner_activation_circle_history.db", null, 1
    ) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                """CREATE TABLE partner_activation_circle_device (
                    trade_code TEXT NOT NULL,
                    device_code TEXT NOT NULL,
                    circle_start TEXT NOT NULL,
                    circle_end TEXT NOT NULL,
                    activation_value INTEGER NOT NULL CHECK(activation_value > 0),
                    captured_at INTEGER NOT NULL,
                    PRIMARY KEY(trade_code, device_code, circle_start, circle_end)
                )"""
            )
            db.execSQL("CREATE INDEX idx_partner_circle_lookup ON partner_activation_circle_device(trade_code, circle_start, circle_end)")
        }
        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
    }

    private val helper = Helper(context)

    /** Captures the immediately previous completed 26th–25th circle once full HQ coverage exists. */
    @Synchronized
    fun capturePreviousCompletedCircle(companyStore: CompanyActivationStore, asOf: LocalDate = LocalDate.now()): Boolean {
        val currentStart = PaymentRules.paymentCycleForDate(PaymentRules.currentAwareDate(asOf)).first
        val end = currentStart.minusDays(1)
        val start = end.minusMonths(1).withDayOfMonth(26)
        if (start.plusMonths(1).withDayOfMonth(25) != end) return false
        if (!companyStore.hasCompleteReportCoverage(start, end)) return false

        val scoped = companyStore.latestDeviceScopeRows()
            .filter { it.tradeCode.isNotBlank() && it.deviceId.isNotBlank() }
            .groupBy { it.tradeCode.trim().uppercase(Locale.US) }
        val allCodes = scoped.values.flatten().map { canonicalDeviceCode(it.deviceId) }.filter { it.isNotBlank() }.distinct()
        if (allCodes.isEmpty()) return false
        // Keep SQLite bind-variable use bounded for partners with very large device fleets.
        val daily = allCodes.chunked(400).flatMap { batch ->
            companyStore.dailyCoverageForDevices(batch, start, end).entries
        }.associate { it.key to it.value }
        val now = System.currentTimeMillis()
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            // This feature intentionally retains only the immediately previous completed circle.
            // Remove older snapshots only after the new circle has complete source coverage.
            db.delete(
                "partner_activation_circle_device",
                "circle_start<>? OR circle_end<>?",
                arrayOf(start.toString(), end.toString())
            )
            // Re-capture replaces the whole circle so corrected HQ imports cannot leave stale device rows.
            db.delete("partner_activation_circle_device", "circle_start=? AND circle_end=?", arrayOf(start.toString(), end.toString()))
            scoped.forEach { (tradeCode, rows) ->
                rows.map { canonicalDeviceCode(it.deviceId) }.filter { it.isNotBlank() }.distinct().forEach { device ->
                    val total = daily[device].orEmpty().filterKeys { !it.isBefore(start) && !it.isAfter(end) }
                        .values.sumOf { it.coerceAtLeast(0) }
                    // A device with no recorded figures is deliberately absent, not a zero row.
                    if (total > 0) {
                        db.execSQL(
                            "INSERT OR REPLACE INTO partner_activation_circle_device(trade_code,device_code,circle_start,circle_end,activation_value,captured_at) VALUES(?,?,?,?,?,?)",
                            arrayOf(tradeCode, device, start.toString(), end.toString(), total, now)
                        )
                    }
                }
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return true
    }

    @Synchronized
    fun availableCircles(tradeCode: String): List<Circle> {
        val code = tradeCode.trim().uppercase(Locale.US)
        val result = mutableListOf<Circle>()
        helper.readableDatabase.rawQuery(
            "SELECT circle_start,circle_end,COUNT(*) FROM partner_activation_circle_device WHERE trade_code=? GROUP BY circle_start,circle_end ORDER BY circle_start DESC",
            arrayOf(code)
        ).use { c ->
            while (c.moveToNext()) result += Circle(LocalDate.parse(c.getString(0)), LocalDate.parse(c.getString(1)), c.getInt(2))
        }
        return result
    }

    @Synchronized
    fun load(tradeCode: String, start: LocalDate, end: LocalDate): List<DeviceValue> {
        val code = tradeCode.trim().uppercase(Locale.US)
        val result = mutableListOf<DeviceValue>()
        helper.readableDatabase.rawQuery(
            "SELECT device_code,activation_value FROM partner_activation_circle_device WHERE trade_code=? AND circle_start=? AND circle_end=? AND activation_value>0 ORDER BY activation_value DESC,device_code ASC",
            arrayOf(code, start.toString(), end.toString())
        ).use { c ->
            while (c.moveToNext()) result += DeviceValue(c.getString(0), c.getInt(1))
        }
        return result
    }

    fun close() = helper.close()
}
