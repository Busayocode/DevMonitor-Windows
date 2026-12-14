package com.aziitech.devmonitor.gateway.worker

import java.time.Duration

/** Mirrors the Full SMS Checker response windows for Gateway-originated queries. */
object GatewayQueryTimeoutPolicy {
    fun responseTimeout(queryProfile: String): Duration =
        if (queryProfile.trim().equals("PARTNER", ignoreCase = true)) {
            Duration.ofMinutes(3)
        } else {
            Duration.ofMinutes(2)
        }
}
