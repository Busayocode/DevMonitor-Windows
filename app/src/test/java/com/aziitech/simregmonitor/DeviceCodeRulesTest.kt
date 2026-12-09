package com.aziitech.simregmonitor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceCodeRulesTest {
    @Test fun normalizesExtendedFrDeviceCodeToPrefixAndFinalFour() {
        assertEquals(
            "GLO-FR-076A",
            canonicalDeviceCode("GLO-FR-OGN-2F0-FROGU0255-076A")
        )
    }

    @Test fun normalizesExtendedFhDeviceCodeToPrefixAndFinalFour() {
        assertEquals(
            "GLO-FH-859K",
            canonicalDeviceCode("GLO-FH-OGN-2F0-FROGU0255-859K")
        )
    }

    @Test fun keepsAlreadyShortDeviceCodesStable() {
        assertEquals("GLO-GD-678J", canonicalDeviceCode("glo-gd-678j"))
    }

    @Test fun recognizesPreviouslyUnseenExtendedGloDevicePrefix() {
        val code = "GLO-ZZ-ABC-123-DEVICE-5678"
        assertEquals("GLO-ZZ-5678", canonicalDeviceCode(code))
        assertTrue(QueryType.from(code) == QueryType.DEVICE)
    }
    
    @Test fun partnerCodesAreUppercasedWithoutShortening() {
        assertEquals(
            "PARTNER-OGN-2F0-FROGU0255-076A",
            canonicalDeviceCode("partner-OGN-2F0-FROGU0255-076a")
        )
        assertTrue(QueryType.from("partner-OGN-2F0-FROGU0255-076a") == QueryType.PARTNER)
    }
}
