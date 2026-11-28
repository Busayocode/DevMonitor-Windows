package com.aziitech.devmonitor.gatewayedition

import java.util.UUID

/**
 * Process-wide guard for the physical SMS radio.
 *
 * Checker screens may keep independent state, but an Android installation can
 * only run one physical SMS transaction at a time. The lease is released when
 * the owning coroutine completes (including cancellation/failure).
 */
object SmsOperationCoordinator {
    data class ActiveOperation(val owner: String, val leaseId: String)

    private var active: ActiveOperation? = null

    @Synchronized
    fun tryAcquire(owner: String): String? {
        if (active != null) return null
        val lease = UUID.randomUUID().toString()
        active = ActiveOperation(owner, lease)
        return lease
    }

    @Synchronized
    fun release(leaseId: String) {
        if (active?.leaseId == leaseId) active = null
    }

    @Synchronized
    fun activeOwner(): String? = active?.owner
}
