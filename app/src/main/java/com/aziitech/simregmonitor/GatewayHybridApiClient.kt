package com.aziitech.simregmonitor

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit

data class GatewayHybridDeviceRequest(
    val deviceId: String,
    val queryProfile: String
)

data class GatewayHybridBatchCreated(
    val batchId: String,
    val status: String,
    val totalJobs: Int,
    val replayed: Boolean
)

/**
 * Authenticated Full-edition client for the Cloudflare Gateway controller.
 *
 * It deliberately has no SMS APIs or worker credentials. Full-edition local
 * SMS remains in MainActivity; this client only manages remote Gateway work.
 * Tenant membership and device grants are checked again by the controller.
 */
class GatewayHybridApiClient(
    baseUrl: String,
    private val firebaseIdToken: suspend () -> String,
    http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .callTimeout(60, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()
) {
    private val http = http.newBuilder().followRedirects(false).followSslRedirects(false).build()
    private val root = requireNotNull(baseUrl.trim().toHttpUrlOrNull()) {
        "Enter a valid Gateway controller URL"
    }

    init {
        require(root.isHttps && root.username.isEmpty() && root.password.isEmpty() && root.fragment == null) {
            "Gateway controller must be an HTTPS URL without embedded credentials or a fragment"
        }
    }

    suspend fun listPersonalGateways(): JSONObject =
        request("GET", listOf("v1", "client", "gateways"))

    /** Returns the server-authoritative operator role for the signed-in Firebase identity. */
    suspend fun getOperatorStatus(): JSONObject =
        request("GET", listOf("v1", "operator", "status"))

    /** Admin-only operational overview: batches, Gateway readiness and ambiguous attempts. */
    suspend fun getOperatorOverview(): JSONObject =
        request("GET", listOf("v1", "operator", "overview"))

    /** Claims an existing community Gateway using its short-lived physical pairing code. */
    suspend fun claimCommunityGateway(pairingCode: String): JSONObject {
        require(pairingCode.matches(Regex("^[0-9]{8}$"))) { "Enter the 8-digit code shown on the Gateway phone." }
        return request(
            "POST",
            listOf("v1", "client", "gateways", "claim"),
            body = JSONObject().put("pairing_code", pairingCode)
        )
    }

    suspend fun listTenantGateways(tenantId: String): JSONObject {
        requireUuid(tenantId)
        return request("GET", listOf("v1", "client", "tenants", tenantId, "gateways"))
    }

    suspend fun setGatewayPoolParticipation(gatewayId: String, enabled: Boolean): JSONObject {
        requireUuid(gatewayId)
        return request(
            "PATCH",
            listOf("v1", "client", "gateways", gatewayId, "pool-participation"),
            body = JSONObject().put("accept_pool_jobs", enabled)
        )
    }

    /** Tenants are returned only when the signed-in Firebase user is a member. */
    suspend fun listTenants(): JSONObject =
        request("GET", listOf("v1", "client", "tenants"))

    /** Creates a private tenant owned by the currently authenticated Firebase user. */
    suspend fun createTenant(displayName: String): JSONObject {
        require(displayName.isNotBlank() && displayName.length <= 80)
        return request(
            "POST",
            listOf("v1", "client", "tenants"),
            body = JSONObject().put("display_name", displayName.trim())
        )
    }

    /** Grants only the supplied device IDs; controller requires OWNER/ADMIN membership. */
    suspend fun grantDevices(tenantId: String, deviceIds: List<String>): JSONObject {
        requireUuid(tenantId)
        require(deviceIds.isNotEmpty() && deviceIds.size <= 500)
        require(deviceIds.all { it.isNotBlank() && it.length <= 128 })
        require(deviceIds.distinct().size == deviceIds.size)
        return request(
            "POST",
            listOf("v1", "client", "tenants", tenantId, "devices"),
            body = JSONObject().put("devices", JSONArray().apply {
                deviceIds.forEach { deviceId -> put(deviceId) }
            })
        )
    }

    /** Lists only active device grants for a tenant the signed-in user belongs to. */
    suspend fun listAuthorizedDevices(tenantId: String): JSONObject {
        requireUuid(tenantId)
        return request("GET", listOf("v1", "client", "tenants", tenantId, "devices"))
    }

    suspend fun createCheckBatch(
        tenantId: String,
        devices: List<GatewayHybridDeviceRequest>,
        gatewayIds: List<String>,
        idempotencyKey: String = UUID.randomUUID().toString(),
        appVersion: String
    ): GatewayHybridBatchCreated {
        requireUuid(tenantId)
        require(devices.isNotEmpty() && devices.size <= 100)
        require(devices.all { it.deviceId.isNotBlank() && it.deviceId.length <= 128 })
        require(devices.map { it.deviceId }.distinct().size == devices.size)
        require(devices.all { it.queryProfile.isNotBlank() && it.queryProfile.length <= 64 })
        require(gatewayIds.size <= 10 && gatewayIds.distinct().size == gatewayIds.size)
        gatewayIds.forEach(::requireUuid)
        require(idempotencyKey.length in 12..128)
        require(appVersion.isNotBlank() && appVersion.length <= 40)

        val body = JSONObject()
            .put("tenant_id", tenantId)
            .put("devices", JSONArray().apply {
                devices.forEach { device ->
                    put(JSONObject()
                        .put("device_id", device.deviceId)
                        .put("query_profile", device.queryProfile))
                }
            })
            .put("app_version", appVersion)
        if (gatewayIds.isNotEmpty()) {
            body.put("gateway_ids", JSONArray().apply { gatewayIds.forEach { gatewayId -> put(gatewayId) } })
        }

        val response = request(
            method = "POST",
            segments = listOf("v1", "client", "check-batches"),
            body = body,
            idempotencyKey = idempotencyKey
        )
        return GatewayHybridBatchCreated(
            batchId = response.getString("batch_id").also(::requireUuid),
            status = response.getString("status"),
            totalJobs = response.getInt("total_jobs"),
            replayed = response.optBoolean("replayed", false)
        )
    }

    suspend fun getCheckBatch(
        batchId: String,
        tenantId: String,
        includeQueue: Boolean = false
    ): JSONObject {
        requireUuid(batchId)
        requireUuid(tenantId)
        val segments = mutableListOf("v1", "client", "check-batches", batchId)
        if (includeQueue) segments += "queue"
        return request("GET", segments, query = mapOf("tenant_id" to tenantId))
    }

    suspend fun cancelCheckBatch(
        batchId: String,
        tenantId: String,
        reason: String
    ): JSONObject {
        requireUuid(batchId)
        requireUuid(tenantId)
        require(reason.length <= 240)
        return request(
            "POST",
            listOf("v1", "client", "check-batches", batchId, "cancel"),
            query = mapOf("tenant_id" to tenantId),
            body = JSONObject().put("reason", reason)
        )
    }

    suspend fun cancelGatewayWork(batchId: String, gatewayId: String): JSONObject {
        requireUuid(batchId)
        requireUuid(gatewayId)
        return request(
            "POST",
            listOf("v1", "client", "check-batches", batchId, "workers", gatewayId, "cancel"),
            body = JSONObject()
        )
    }

    suspend fun moveGatewayWork(
        batchId: String,
        sourceGatewayId: String,
        targetGatewayId: String
    ): JSONObject {
        requireUuid(batchId)
        requireUuid(sourceGatewayId)
        requireUuid(targetGatewayId)
        require(sourceGatewayId != targetGatewayId)
        return request(
            "POST",
            listOf("v1", "client", "check-batches", batchId, "workers", sourceGatewayId, "move"),
            body = JSONObject().put("target_gateway_id", targetGatewayId)
        )
    }

    suspend fun latestDeviceResult(tenantId: String, deviceId: String): JSONObject {
        requireUuid(tenantId)
        require(deviceId.isNotBlank() && deviceId.length <= 128)
        return request(
            "GET",
            listOf("v1", "client", "devices", deviceId, "latest"),
            query = mapOf("tenant_id" to tenantId)
        )
    }

    suspend fun deviceHistory(
        tenantId: String,
        deviceId: String,
        from: String,
        to: String
    ): JSONObject {
        requireUuid(tenantId)
        require(deviceId.isNotBlank() && deviceId.length <= 128)
        require(from.isNotBlank() && to.isNotBlank())
        return request(
            "GET",
            listOf("v1", "client", "devices", deviceId, "history"),
            query = mapOf("tenant_id" to tenantId, "from" to from, "to" to to)
        )
    }


    suspend fun adminResetQueue(): JSONObject =
        request("POST", listOf("v1", "operator", "queue", "reset"),
            body = JSONObject().put("confirmation", "CLEAR ALL QUEUE"))

    suspend fun adminRemoveStaleGateways(): JSONObject =
        request("POST", listOf("v1", "operator", "gateways", "prune-stale"),
            body = JSONObject().put("confirmation", "REMOVE STALE GATEWAYS"))

    suspend fun adminFactoryReset(): JSONObject =
        request("POST", listOf("v1", "operator", "database", "factory-reset"),
            body = JSONObject().put("confirmation", "FACTORY RESET DEVMONITOR"))

    suspend fun getSenderNotifications(): JSONObject =
        request("GET", listOf("v1", "client", "notifications"))

    suspend fun markSenderNotificationRead(notificationId: Int): JSONObject {
        require(notificationId > 0)
        return request("POST", listOf("v1", "client", "notifications", "read"),
            body = JSONObject().put("notification_id", notificationId))
    }

    private suspend fun request(
        method: String,
        segments: List<String>,
        query: Map<String, String> = emptyMap(),
        body: JSONObject? = null,
        idempotencyKey: String? = null
    ): JSONObject = withContext(Dispatchers.IO) {
        val token = firebaseIdToken().takeIf(String::isNotBlank)
            ?: throw IOException("Firebase sign-in is required for Gateway requests")
        val urlBuilder = root.newBuilder()
        segments.forEach { segment -> urlBuilder.addPathSegment(segment) }
        val url = urlBuilder
            .apply { query.forEach { (key, value) -> addQueryParameter(key, value) } }
            .build()
        val builder = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $token")
            .header("Accept", "application/json")
        if (!idempotencyKey.isNullOrBlank()) builder.header("Idempotency-Key", idempotencyKey)

        when (method) {
            "GET" -> builder.get()
            "POST" -> builder.post(
                (body ?: JSONObject()).toString().toRequestBody(JSON_MEDIA_TYPE)
            )
            "PATCH" -> builder.patch(
                (body ?: JSONObject()).toString().toRequestBody(JSON_MEDIA_TYPE)
            )
            else -> throw IllegalArgumentException("Unsupported controller method")
        }

        http.newCall(builder.build()).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val detail = runCatching { JSONObject(text).optString("error") }
                    .getOrDefault("")
                throw IOException(
                    "Gateway controller returned HTTP ${response.code}" +
                        if (detail.isBlank()) "" else ": ${detail.take(200)}"
                )
            }
            if (text.isBlank()) JSONObject() else JSONObject(text)
        }
    }

    private fun requireUuid(value: String) {
        val canonical = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[1-8][0-9a-fA-F]{3}-[89aAbB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}$")
        require(canonical.matches(value) && runCatching { UUID.fromString(value) }.isSuccess) {
            "Invalid controller ID"
        }
    }

    private companion object {
        val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
