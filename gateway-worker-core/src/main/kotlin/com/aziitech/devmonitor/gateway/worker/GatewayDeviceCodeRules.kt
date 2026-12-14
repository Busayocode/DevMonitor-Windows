package com.aziitech.devmonitor.gateway.worker

import java.util.Locale

/**
 * Canonical format for device identifiers sent to 3030 by Gateway Worker.
 * This function is only called for device jobs; partner-code handling stays
 * in the partner path and must never be routed through this normalizer.
 */
object GatewayDeviceCodeRules {
    fun normalizeForSms(code: String): String {
        val clean = code.trim().uppercase(Locale.US)
        val match = Regex("^(GLO-[A-Z]{2})-(?:.+)-([A-Z0-9]{4})$").matchEntire(clean)
        return if (match != null) "${match.groupValues[1]}-${match.groupValues[2]}" else clean
    }
}
