package com.aziitech.devmonitor.gateway.worker

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Duration

class GatewayQueryTimeoutPolicyTest {
    @Test fun partnerQueriesKeepThreeMinuteReplyWindow() {
        assertEquals(Duration.ofMinutes(3), GatewayQueryTimeoutPolicy.responseTimeout("PARTNER"))
    }

    @Test fun deviceQueriesKeepTwoMinuteReplyWindow() {
        assertEquals(Duration.ofMinutes(2), GatewayQueryTimeoutPolicy.responseTimeout("DEVICE"))
    }

    @Test fun profileMatchingIsCaseInsensitiveAndTrimmed() {
        assertEquals(Duration.ofMinutes(3), GatewayQueryTimeoutPolicy.responseTimeout(" partner "))
    }
}
