package com.aziitech.simregmonitor

import com.aziitech.devmonitor.hybrid.HybridAssignment
import com.aziitech.devmonitor.hybrid.HybridDispatchPlanner
import com.aziitech.devmonitor.hybrid.HybridWorker
import com.aziitech.devmonitor.hybrid.HybridWorkerKind
import org.json.JSONObject
import java.time.Instant

data class HybridRemoteDispatchResult(
    val assignments: List<HybridAssignment>,
    val localDeviceIds: List<String>,
    val remoteDeviceIds: List<String>,
    val gatewayIds: List<String>,
    val remoteBatch: GatewayHybridBatchCreated?,
    val gatewayUnavailableReason: String? = null
)

/**
 * Builds one operation's local/Gateway split. Only owned, healthy, recently
 * connected Gateway phones with all required capabilities are eligible.
 * The caller retains the local IDs and uses the existing local SMS loop;
 * remote IDs are submitted once as one idempotent controller batch.
 */
class HybridRemoteDispatcher(
    private val api: GatewayHybridApiClient,
    private val localWorkerId: String = "local"
) {
    suspend fun dispatch(
        tenantId: String,
        deviceIds: List<String>,
        queryProfile: (String) -> String,
        appVersion: String,
        selectedGatewayIds: Set<String>? = null,
        remoteOnly: Boolean = false
    ): HybridRemoteDispatchResult {
        val devices = deviceIds.map(String::trim).filter(String::isNotEmpty).distinct()
        require(devices.isNotEmpty()) { "No devices were supplied for Hybrid dispatch" }

        var gatewayUnavailableReason: String? = null
        val gatewayRows = try {
            api.listTenantGateways(tenantId).optJSONArray("gateways")
        } catch (failure: Exception) {
            if (remoteOnly) {
                throw IllegalStateException(
                    "No Gateway connection is available right now. Your check hasn't been sent. Please try again when a Gateway is online.",
                    failure
                )
            }
            gatewayUnavailableReason = "Gateway connection unavailable"
            null
        }
        val readyGateways = buildList {
            if (gatewayRows != null) {
                for (index in 0 until gatewayRows.length()) {
                    val row = gatewayRows.optJSONObject(index) ?: continue
                    if (!isReady(row)) continue
                    // Use this account's own gateways or gateways whose owners have
                    // opted into the shared pool. Never route work to an opted-out phone.
                    val isOwner = row.optInt("is_owner") == 1
                    val acceptsPoolJobs = row.optInt("accept_pool_jobs") == 1
                    if (!isOwner && !acceptsPoolJobs) continue
                    val id = row.optString("id").takeIf(String::isNotBlank) ?: continue
                    if (selectedGatewayIds != null && id !in selectedGatewayIds) continue
                    add(
                        HybridWorker(
                            id = id,
                            kind = HybridWorkerKind.GATEWAY,
                            averageReplyLatencyMs = row.optDouble("average_reply_seconds")
                                .takeIf { it.isFinite() && it > 0.0 }
                                ?.times(1000.0)?.toLong()
                        )
                    )
                }
            }
        }

        if (readyGateways.isEmpty() && gatewayUnavailableReason == null) {
            gatewayUnavailableReason = "No Gateway is available right now"
        }
        // Hybrid must reserve work for the Gateway pool even when no phone is
        // currently dispatch-ready. A worker may be running while its latest
        // readiness report/heartbeat is still catching up. Creating no remote
        // assignments in that window silently turns Hybrid into local-only mode
        // and leaves the Worker queue empty.
        //
        // When no explicit Gateway selection was made, use an unpinned pool worker.
        // The controller will keep those jobs QUEUED and lease them when an eligible
        // Gateway next heartbeats READY. Explicit selections remain restrictive.
        val poolWorker = HybridWorker("gateway-pool", HybridWorkerKind.GATEWAY)
        val dispatchGateways = when {
            readyGateways.isNotEmpty() -> readyGateways
            selectedGatewayIds.isNullOrEmpty() -> listOf(poolWorker)
            else -> emptyList()
        }
        val workers = when {
            remoteOnly && dispatchGateways.isEmpty() ->
                throw IllegalStateException("No selected Gateway is ready. No SMS has been sent.")
            remoteOnly -> dispatchGateways
            dispatchGateways.isNotEmpty() ->
                listOf(HybridWorker(localWorkerId, HybridWorkerKind.LOCAL)) + dispatchGateways
            else -> listOf(HybridWorker(localWorkerId, HybridWorkerKind.LOCAL))
        }
        val plan = HybridDispatchPlanner.initialPlan(devices, workers)
        val localIds = plan.filter { it.workerId == localWorkerId }.map { it.deviceId }
        val remote = plan.filter { it.workerId != localWorkerId }
        if (remote.isEmpty()) {
            return HybridRemoteDispatchResult(
                plan, localIds, emptyList(), emptyList(), null, gatewayUnavailableReason
            )
        }

        val gatewayIds = readyGateways.map { it.id }
        val batch = api.createCheckBatch(
            tenantId = tenantId,
            devices = remote.map { assignment ->
                GatewayHybridDeviceRequest(
                    deviceId = assignment.deviceId,
                    queryProfile = queryProfile(assignment.deviceId)
                )
            },
            gatewayIds = gatewayIds,
            appVersion = appVersion
        )
        return HybridRemoteDispatchResult(
            assignments = plan,
            localDeviceIds = localIds,
            remoteDeviceIds = remote.map { it.deviceId },
            gatewayIds = gatewayIds,
            remoteBatch = batch,
            gatewayUnavailableReason = gatewayUnavailableReason
        )
    }

    private fun isReady(row: JSONObject): Boolean {
        // The controller exposes effective_health_state because the stored health_state
        // can remain READY after a phone disappears. Never trust the stored value alone.
        if (row.optString("effective_health_state", row.optString("health_state")) != "READY") return false
        if (!row.has("can_accept_work") || !row.optBoolean("can_accept_work")) return false
        if (!row.optBoolean("dispatch_readiness_reported")) return false
        if (!row.optBoolean("worker_service_running") ||
            !row.optBoolean("outbound_sms_enabled") ||
            !row.optBoolean("selected_sim_ready")) return false
        if (row.optString("quality_state", "HEALTHY") == "SUSPENDED") return false
        val suspendedUntil = row.optString("suspended_until")
        if (suspendedUntil.isNotBlank() && runCatching { Instant.parse(suspendedUntil).isAfter(Instant.now()) }.getOrDefault(false)) return false
        if (!row.optBoolean("sms_permission_ready") ||
            !row.optBoolean("inbox_read_ready") ||
            !row.optBoolean("telephony_ready") ||
            !row.optBoolean("network_ready") ||
            row.has("revoked_at") && !row.isNull("revoked_at")
        ) return false
        val heartbeat = row.optString("heartbeat_at").takeIf(String::isNotBlank) ?: return false
        val age = runCatching { Instant.now().toEpochMilli() - Instant.parse(heartbeat).toEpochMilli() }
            .getOrNull() ?: return false
        return age in 0..90_000L
    }
}
