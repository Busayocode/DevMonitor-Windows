package com.aziitech.devmonitor.gateway.worker

/**
 * Fail-closed gate for acquiring new queue leases.
 *
 * Reconciliation of already persisted attempts is independent of this gate.
 * The worker must not reserve work unless outbound dispatch is explicitly enabled.
 */
object GatewayDispatchPermissionPolicy {
    fun mayClaimFreshWork(outboundSmsEnabled: Boolean): Boolean = outboundSmsEnabled
}
