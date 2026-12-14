package com.aziitech.devmonitor.gateway

import com.aziitech.devmonitor.gateway.auth.FirebaseBearerRequestSigner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Operator-only controller API. Uses a Firebase ID token, never the private
 * per-Gateway bearer credential used by GatewayWorkerControllerClient.
 */
class GatewayOperatorAdminClient(
    baseUrl: String,
    private val signer: FirebaseBearerRequestSigner,
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .callTimeout(45, TimeUnit.SECONDS)
        .build()
) {
    private val root = requireNotNull(baseUrl.trim().toHttpUrlOrNull()) { "Enter a valid controller URL" }

    init { require(root.isHttps) { "Operator actions require HTTPS" } }

    suspend fun status(): Boolean = request("GET", "v1/operator/status", null).optBoolean("is_operator")
    suspend fun overview(): JSONObject = request("GET", "v1/operator/overview", null)
    suspend fun clearQueue(): JSONObject = request("POST", "v1/operator/queue/reset", JSONObject().put("confirmation", "CLEAR ALL QUEUE"))
    suspend fun pruneStaleGateways(): JSONObject = request("POST", "v1/operator/gateways/prune-stale", JSONObject().put("confirmation", "REMOVE STALE GATEWAYS"))
    suspend fun factoryReset(): JSONObject = request("POST", "v1/operator/database/factory-reset", JSONObject().put("confirmation", "FACTORY RESET DEVMONITOR"))

    private suspend fun request(method: String, path: String, body: JSONObject?): JSONObject = withContext(Dispatchers.IO) {
        val url = root.newBuilder().addPathSegments(path).build()
        val builder = Request.Builder().url(url).header("Accept", "application/json")
        if (method == "GET") builder.get() else builder.post(
            (body ?: JSONObject()).toString().toRequestBody("application/json; charset=utf-8".toMediaType())
        )
        val signed = signer.sign(builder.build())
        http.newCall(signed).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw IOException("Operator controller returned HTTP ${response.code}: ${raw.take(240)}")
            if (raw.isBlank()) JSONObject() else JSONObject(raw)
        }
    }
}
