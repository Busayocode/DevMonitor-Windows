package com.aziitech.devmonitor.gateway.worker

import org.junit.Assert.assertEquals
import org.junit.Test

class GatewayDeviceCodeRulesTest {
    @Test fun normalizesExtendedFrDeviceCode() {
        assertEquals(
            "GLO-FR-076A",
            GatewayDeviceCodeRules.normalizeForSms("GLO-FR-OGN-2F0-FROGU0255-076A")
        )
    }

    @Test fun normalizesExtendedFhDeviceCode() {
        assertEquals(
            "GLO-FH-859K",
            GatewayDeviceCodeRules.normalizeForSms("GLO-FH-OGN-2F0-FROGU0255-859K")
        )
    }

    @Test fun supportsPreviouslyUnseenGloDevicePrefix() {
        assertEquals(
            "GLO-ZZ-5678",
            GatewayDeviceCodeRules.normalizeForSms("glo-zz-ABC-123-DEVICE-5678")
        )
    }

    @Test fun keepsAlreadyShortDeviceCodeStable() {
        assertEquals("GLO-GD-678J", GatewayDeviceCodeRules.normalizeForSms("glo-gd-678j"))
    }
}
