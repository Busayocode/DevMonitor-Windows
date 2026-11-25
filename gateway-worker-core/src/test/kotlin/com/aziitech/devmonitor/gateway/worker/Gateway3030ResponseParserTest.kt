package com.aziitech.devmonitor.gateway.worker

import org.junit.Assert.*
import org.junit.Test

class Gateway3030ResponseParserTest {
    private val valid = """
        15/11/2026 10:30
        Today's SIMReg Count: 12
        MTD SIMReg Count: 145
        Active: 89
        Bar 48: 3
        Bar 96: 1
        Duplicates: 2
        Monthly Target: 500
    """.trimIndent()

    @Test fun parsesAllDocumentedMetrics() {
        val parsed = Gateway3030ResponseParser.parse(valid)
        assertTrue(parsed is Gateway3030ParseResult.Valid)
        val value = (parsed as Gateway3030ParseResult.Valid).value
        assertEquals("15/11/2026 10:30", value.reportDateTime)
        assertEquals("12", value.todaySimRegCount?.toPlainString())
        assertEquals("145", value.mtdSimRegCount?.toPlainString())
        assertEquals("500", value.monthlyTarget?.toPlainString())
        assertEquals(Gateway3030Status.SUCCESS, value.status)
    }

    @Test fun acceptsFullAppSuccessWithOnlyRequiredHeadingsAndNoInventedMetrics() {
        val parsed = Gateway3030ResponseParser.parse(
            "Todays SIMReg Count:\nMTD SIMReg Count:"
        )
        assertTrue(parsed is Gateway3030ParseResult.Valid)
        val value = (parsed as Gateway3030ParseResult.Valid).value
        assertNull(value.todaySimRegCount)
        assertNull(value.mtdSimRegCount)
        assertNull(value.active)
        assertEquals(Gateway3030Status.SUCCESS, value.status)
    }

    @Test fun extractsExplicitDeviceCodesUsingFullAppPatterns() {
        assertEquals("GLO-GD-ABC123", Gateway3030ResponseParser.extractCode("Reply for GLO-GD-ABC123"))
        assertEquals("GLO-FD-XYZ9", Gateway3030ResponseParser.extractCode("Device Code: GLO-FD-XYZ9"))
        assertNull(Gateway3030ResponseParser.extractCode("Today's SIMReg Count: 4"))
    }

    @Test fun mapsFullAppAgentCodeNotFoundResponse() {
        val parsed = Gateway3030ResponseParser.parse("Agent code does not exist")
        assertTrue(parsed is Gateway3030ParseResult.Valid)
        val value = (parsed as Gateway3030ParseResult.Valid).value
        assertEquals(Gateway3030Status.NOT_FOUND, value.status)
        assertNull(value.todaySimRegCount)
    }

    @Test fun retainsOptionalMetricsIndependently() {
        val parsed = Gateway3030ResponseParser.parse(
            "Todays SIMReg Count: 12\nMTD SIMReg Count: 145\nActive: 89"
        ) as Gateway3030ParseResult.Valid
        assertEquals("89", parsed.value.active?.toPlainString())
        assertNull(parsed.value.bar48)
        assertNull(parsed.value.monthlyTarget)
    }

    @Test fun rejectsMessagesWithoutBothIdentifyingHeadings() {
        assertTrue(Gateway3030ResponseParser.parse("Today's SIMReg Count: 12\nActive: 4") is Gateway3030ParseResult.Invalid)
    }

    @Test fun rejectsEmptyMessages() {
        assertTrue(Gateway3030ResponseParser.parse(" ") is Gateway3030ParseResult.Invalid)
    }
}
