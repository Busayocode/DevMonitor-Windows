package com.aziitech.simregmonitor

import kotlinx.coroutines.delay
import org.json.JSONObject
import java.time.Instant

data class HybridBatchProgress(
    val batchStatus: String,
    val total: Int,
    val completed: Int,
    val failed: Int,
    val cancelled: Int,
    val active: Int,
    val waiting: Int,
    val newRecords: Map<String, QueryRecord>
)

/**
 * Full-app orchestration for one Hybrid operation. It grants only the device IDs
 * the user actually submitted, creates one idempotent remote batch, and merges
 * only results whose checked_at is newer than that batch's creation time.
 */
class HybridRemoteRunCoordinator(
    private val api: GatewayHybridApiClient,
    private val tenantId: String
) {
    suspend fun dispatch(
        deviceIds: List<String>,
        appVersion: String
    ): HybridRemoteDispatchResult {
        val devices = deviceIds.map(::canonicalDeviceCode).filter(String::isNotBlank).distinct()
        require(devices.isNotEmpty()) { "No device IDs were supplied for Hybrid mode" }
        require(devices.size <= 100) {
            "Hybrid batches support up to 100 device IDs. Use Local mode for a larger batch."
        }

        // The user's explicit Hybrid-mode run authorizes exactly this submitted set.
        api.grantDevices(tenantId, devices)
        return HybridRemoteDispatcher(api).dispatch(
            tenantId = tenantId,
            deviceIds = devices,
            queryProfile = { code ->
                when (QueryType.from(code)) {
                    QueryType.DEVICE -> "DEVICE"
                    QueryType.PARTNER -> "PARTNER"
                    QueryType.UNKNOWN -> "PARTNER"
                }
            },
            appVersion = appVersion
        )
    }

    suspend fun monitor(
        batchId: String,
        maxPolls: Int = 180,
        pollIntervalMs: Long = 5_000L,
        onProgress: suspend (HybridBatchProgress) -> Unit
    ) {
        require(maxPolls > 0 && pollIntervalMs >= 1_000L)
        val merged = mutableSetOf<String>()
        repeat(maxPolls) {
            val snapshot = api.getCheckBatch(batchId, tenantId)
            val batch = snapshot.optJSONObject("batch")
                ?: throw IllegalStateException("Controller did not return the Hybrid batch")
            val createdAt = runCatching { Instant.parse(batch.optString("created_at")) }.getOrNull()
                ?: throw IllegalStateException("Hybrid batch creation timestamp is invalid")
            val jobs = snapshot.optJSONArray("jobs")
            val newRecords = linkedMapOf<String, QueryRecord>()
            var completed = 0
            var failed = 0
            var cancelled = 0
            var active = 0
            var waiting = 0
            if (jobs != null) {
                for (index in 0 until jobs.length()) {
                    val job = jobs.optJSONObject(index) ?: continue
                    val code = job.optString("canonical_device_id").takeIf(String::isNotBlank) ?: continue
                    when (job.optString("state").uppercase()) {
                        "COMPLETED" -> {
                            completed++
                            if (code !in merged) {
                                val cached = runCatching { api.latestDeviceResult(tenantId, code) }.getOrNull()
                                val checkedAt = cached?.optString("checked_at").orEmpty()
                                val checkedInstant = runCatching { Instant.parse(checkedAt) }.getOrNull()
                                // Never merge an older shared-cache row into this operation.
                                val cacheBelongsToThisJob = cached?.optString("job_id") == job.optString("id")
                                if (cached != null && checkedInstant != null &&
                                    !checkedInstant.isBefore(createdAt) && cacheBelongsToThisJob
                                ) {
                                    val record = cached.toHybridQueryRecord(code, job.optInt("attempt_count", 1))
                                    newRecords[code] = record
                                    merged += code
                                }
                            }
                        }
                        "FAILED", "AMBIGUOUS" -> {
                            failed++
                            if (code !in merged) {
                                val attempt = job.optInt("attempt_count", 1).coerceAtLeast(1)
                                val status = if (job.optString("state").equals("AMBIGUOUS", true)) AttemptStatus.TIMEOUT else AttemptStatus.SEND_FAILED
                                newRecords[code] = QueryRecord(
                                    code = code,
                                    type = QueryType.from(code),
                                    attempt = attempt,
                                    repetitionsSent = attempt,
                                    responseCount = 0,
                                    status = status,
                                    error = "Gateway operation ended as ${job.optString("state")}; no fresh result was merged."
                                )
                                merged += code
                            }
                        }
                        "CANCELLED" -> {
                            cancelled++
                            if (code !in merged) {
                                val attempt = job.optInt("attempt_count", 1).coerceAtLeast(1)
                                newRecords[code] = QueryRecord(
                                    code = code,
                                    type = QueryType.from(code),
                                    attempt = attempt,
                                    repetitionsSent = attempt,
                                    responseCount = 0,
                                    status = AttemptStatus.TIMEOUT,
                                    error = "Gateway work was cancelled before completion."
                                )
                                merged += code
                            }
                        }
                        "LEASED", "SENDING", "AWAITING_REPLY" -> active++
                        else -> waiting++
                    }
                }
            }
            val status = batch.optString("status", "RUNNING").uppercase()
            onProgress(
                HybridBatchProgress(
                    batchStatus = status,
                    total = jobs?.length() ?: batch.optInt("total_jobs", 0),
                    completed = completed,
                    failed = failed,
                    cancelled = cancelled,
                    active = active,
                    waiting = waiting,
                    newRecords = newRecords
                )
            )
            if (status in setOf("COMPLETED", "PARTIAL", "FAILED", "CANCELLED")) {
                // A COMPLETED controller job without a cache row newer than this batch
                // is a consistency fault; never substitute an older shared-cache value.
                if (jobs != null) {
                    for (index in 0 until jobs.length()) {
                        val job = jobs.optJSONObject(index) ?: continue
                        val code = job.optString("canonical_device_id").takeIf(String::isNotBlank) ?: continue
                        if (job.optString("state").equals("COMPLETED", true) && code !in merged) {
                            newRecords[code] = QueryRecord(
                                code = code,
                                type = QueryType.from(code),
                                attempt = job.optInt("attempt_count", 1).coerceAtLeast(1),
                                repetitionsSent = job.optInt("attempt_count", 1).coerceAtLeast(1),
                                responseCount = 0,
                                status = AttemptStatus.UNRECOGNIZED,
                                error = "Gateway marked this job complete, but no fresh result was available. Older cache was not used."
                            )
                            merged += code
                        }
                    }
                }
                if (newRecords.isNotEmpty()) {
                    onProgress(
                        HybridBatchProgress(
                            batchStatus = status,
                            total = jobs?.length() ?: batch.optInt("total_jobs", 0),
                            completed = completed,
                            failed = failed,
                            cancelled = cancelled,
                            active = active,
                            waiting = waiting,
                            newRecords = newRecords
                        )
                    )
                }
                return
            }
            delay(pollIntervalMs)
        }
        throw IllegalStateException("Hybrid Gateway batch is still running after the 15-minute monitoring window")
    }

    suspend fun cancel(batchId: String, reason: String = "User cancelled the Hybrid operation") =
        api.cancelCheckBatch(batchId, tenantId, reason)

    suspend fun cancelWorker(batchId: String, gatewayId: String) =
        api.cancelGatewayWork(batchId, gatewayId)

    suspend fun moveWorker(batchId: String, sourceGatewayId: String, targetGatewayId: String) =
        api.moveGatewayWork(batchId, sourceGatewayId, targetGatewayId)
}

private fun JSONObject.toHybridQueryRecord(code: String, attemptCount: Int): QueryRecord {
    val values = optJSONObject("values_json") ?: JSONObject()
    fun optionalInt(key: String): Int? =
        if (values.has(key) && !values.isNull(key)) values.optInt(key) else null

    val receivedAt = optString("received_at").ifBlank { optString("checked_at") }
    val gatewayId = optString("gateway_id")
    val checkedAt = optString("checked_at")
    val reportDateTime = values.optString("reportDateTime").takeIf(String::isNotBlank)
    val raw = buildString {
        append("GATEWAY_RESULT")
        append("; gateway_id=").append(gatewayId)
        append("; checked_at=").append(checkedAt)
        append("; received_at=").append(receivedAt)
        if (reportDateTime != null) append("; report_date_time=").append(reportDateTime)
    }
    val result = SimRegResult(
        code = code,
        type = QueryType.from(code),
        receivedAt = receivedAt,
        today = optionalInt("todaySimRegCount"),
        mtd = optionalInt("mtdSimRegCount"),
        active = optionalInt("active"),
        bar48 = optionalInt("bar48"),
        bar96 = optionalInt("bar96"),
        duplicates = optionalInt("duplicates"),
        monthlyTarget = optionalInt("monthlyTarget"),
        status = AttemptStatus.SUCCESS,
        raw = raw
    )
    val completedAt = runCatching { Instant.parse(checkedAt).toEpochMilli() }.getOrDefault(System.currentTimeMillis())
    return QueryRecord(
        code = code,
        type = QueryType.from(code),
        attempt = attemptCount.coerceAtLeast(1),
        repetitionsSent = attemptCount.coerceAtLeast(1),
        responseCount = 1,
        status = AttemptStatus.SUCCESS,
        result = result,
        error = null,
        completedAt = completedAt
    )
}
