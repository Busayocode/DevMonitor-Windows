package com.aziitech.devmonitor.gateway.worker

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GatewayDispatchPermissionPolicyTest {
    @Test fun disabledOutboundSmsCannotClaimFreshQueueWork() {
        assertFalse(GatewayDispatchPermissionPolicy.mayClaimFreshWork(outboundSmsEnabled = false))
    }

    @Test fun explicitlyEnabledDispatchMayClaimFreshQueueWork() {
        assertTrue(GatewayDispatchPermissionPolicy.mayClaimFreshWork(outboundSmsEnabled = true))
    }
}
