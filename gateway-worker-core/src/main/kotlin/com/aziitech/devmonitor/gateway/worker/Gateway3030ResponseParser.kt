package com.aziitech.devmonitor.gateway.worker

import java.math.BigDecimal

enum class Gateway3030Status { SUCCESS, NOT_FOUND }

data class Gateway3030Result(
    val reportDateTime: String?,
    val todaySimRegCount: BigDecimal?,
    val mtdSimRegCount: BigDecimal?,
    val active: BigDecimal?,
    val bar48: BigDecimal?,
    val bar96: BigDecimal?,
    val duplicates: BigDecimal?,
    val monthlyTarget: BigDecimal?,
    val status: Gateway3030Status,
    val deviceCode: String? = null
) {
    fun toCanonicalPayload(): String = buildList {
        add("status=${status.name}")
        deviceCode?.let { add("deviceCode=$it") }
        reportDateTime?.let { add("dateTime=$it") }
        todaySimRegCount?.let { add("todaySimRegCount=${it.toPlainString()}") }
        mtdSimRegCount?.let { add("mtdSimRegCount=${it.toPlainString()}") }
        active?.let { add("active=${it.toPlainString()}") }
        bar48?.let { add("bar48=${it.toPlainString()}") }
        bar96?.let { add("bar96=${it.toPlainString()}") }
        duplicates?.let { add("duplicates=${it.toPlainString()}") }
        monthlyTarget?.let { add("monthlyTarget=${it.toPlainString()}") }
    }.joinToString(";")
}

sealed interface Gateway3030ParseResult {
    data class Valid(val value: Gateway3030Result) : Gateway3030ParseResult
    data class Invalid(val reason: String) : Gateway3030ParseResult
}

/**
 * Mirrors the Full app's SmsParser contract:
 * - "agent code does not exist" is NOT_FOUND.
 * - SUCCESS requires the two identifying headings, not every optional metric.
 * - Optional numeric metrics remain null when absent or not parseable as integers.
 * No metric is fabricated.
 */
object Gateway3030ResponseParser {
    /** Same explicit device-code patterns used by the Full app's SmsParser.extractCode(). */
    fun extractCode(raw: String): String? {
        val patterns = listOf(
            Regex("(?i)\\b(GLO-(?:GD|DD|FD)-[A-Z0-9]+)\\b"),
            Regex("(?im)^(?:agent\\s*code|code|device\\s*code)\\s*[:=-]\\s*([A-Z0-9-]+)\\s*$")
        )
        return patterns.firstNotNullOfOrNull { pattern ->
            pattern.find(raw)?.groupValues?.getOrNull(1)?.trim()?.uppercase()
        }
    }

    private fun metric(body: String, vararg names: String): BigDecimal? {
        for (name in names) {
            val match = Regex("(?im)^\\s*${Regex.escape(name)}\\s*:\\s*(\\d+)").find(body)
            if (match != null) return match.groupValues[1].toBigDecimalOrNull()
        }
        return null
    }

    fun parse(body: String): Gateway3030ParseResult {
        if (body.isBlank()) return Gateway3030ParseResult.Invalid("Empty 3030 message")
        if (body.contains("agent code does not exist", ignoreCase = true)) {
            return Gateway3030ParseResult.Valid(
                Gateway3030Result(null, null, null, null, null, null, null, null, Gateway3030Status.NOT_FOUND, extractCode(body))
            )
        }
        val hasTodayHeading = body.contains("Todays SIMReg Count", ignoreCase = true) ||
            body.contains("Today's SIMReg Count", ignoreCase = true)
        val hasMtdHeading = body.contains("MTD SIMReg Count", ignoreCase = true)
        if (!hasTodayHeading || !hasMtdHeading) {
            return Gateway3030ParseResult.Invalid("Reply does not contain both Full-app identifying SIMReg headings")
        }

        val dateTime = body.lineSequence().map(String::trim).firstOrNull { line ->
            (line.contains("/") || line.contains("-")) && Regex("""\d{1,2}:\d{2}""").containsMatchIn(line)
        }
        return Gateway3030ParseResult.Valid(
            Gateway3030Result(
                reportDateTime = dateTime,
                todaySimRegCount = metric(body, "Todays SIMReg Count", "Today's SIMReg Count"),
                mtdSimRegCount = metric(body, "MTD SIMReg Count"),
                active = metric(body, "Active"),
                bar48 = metric(body, "Bar 48"),
                bar96 = metric(body, "Bar 96"),
                duplicates = metric(body, "Duplicates", "Duplicate"),
                monthlyTarget = metric(body, "Monthly Target"),
                status = Gateway3030Status.SUCCESS,
                deviceCode = extractCode(body)
            )
        )
    }
}
