package com.aziitech.devmonitor.gateway

import com.aziitech.devmonitor.gateway.worker.AndroidGatewayLeaseTokenStore
import com.aziitech.devmonitor.gateway.worker.AndroidGatewayCredentialStore
import com.aziitech.devmonitor.gateway.worker.GatewayAttemptRecord
import com.aziitech.devmonitor.gateway.worker.GatewayAttemptState
import com.aziitech.devmonitor.gateway.worker.GatewayJobRecord
import com.aziitech.devmonitor.gateway.worker.GatewayJobState
import com.aziitech.devmonitor.gateway.worker.SqliteSmsChannelStateStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONObject
import java.io.IOException
import java.time.Instant
import java.util.UUID
import java.util.concurrent.TimeUnit

class GatewayControllerHttpException(val statusCode: Int, message: String) : IOException(message)

data class RegisteredGateway(val gatewayId: String, val controllerBaseUrl: String)

data class GatewayPairingDetails(val code: String, val expiresAt: String, val qrPayload: String)

data class GatewayHeartbeatState(val gatewayId: String, val healthState: String)

data class ControllerActiveAttempt(
    val jobId: String,
    val attemptId: String,
    val state: String,
    val leaseExpiresAt: String,
    val canonicalDeviceId: String,
    val queryProfile: String,
    val localLeaseTokenAvailable: Boolean,
    val batchCancellationRequested: Boolean = false,
    val cancellationOutcome: String? = null,
    val cancellationCooldownUntil: String? = null
)

data class ClaimedGatewayWork(
    val jobId: String,
    val attemptId: String,
    val canonicalDeviceId: String,
    val queryProfile: String,
    val attemptNumber: Int,
    val leaseExpiresAt: String
)

data class GatewayClaimResult(
    val work: ClaimedGatewayWork?,
    val dispatchState: String?,
    val quietUntil: String?,
    val retryAfterSeconds: Int
)

/**
 * Gateway-worker transport for the reference controller contract.
 * Uses the dedicated opaque Gateway bearer credential, never a Firebase user token.
 * This client only claims work and records state transitions; it does not send SMS.
 */
class GatewayWorkerControllerClient(
    baseUrl: String,
    private val gatewayTokenProvider: suspend () -> String,
    private val http: OkHttpClient = OkHttpClient.Builder()
        // Mobile networks can take longer to establish TLS routes to Cloudflare
        // after radio handover. Retry transient connection failures without
        // changing request bodies or weakening controller authentication.
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .callTimeout(60, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()
) {
    private val root = requireNotNull(baseUrl.trim().toHttpUrlOrNull()) {
        "Enter a valid controller URL"
    }

    init {
        require(root.isHttps) { "Gateway controller must use HTTPS" }
    }

    /** Register this installation using the signed-in Firebase user token. The returned opaque token is stored encrypted. */
    suspend fun registerGateway(
        displayName: String,
        firebaseIdToken: String,
        credentialStore: AndroidGatewayCredentialStore
    ): RegisteredGateway = withContext(Dispatchers.IO) {
        require(displayName.isNotBlank() && displayName.length <= 80)
        require(firebaseIdToken.isNotBlank())
        val response = postWithBearer(
            "v1/client/gateways",
            JSONObject().put("display_name", displayName.trim()),
            firebaseIdToken
        )
        val gatewayId = response.getString("gateway_id").also(::requireUuid)
        val gatewayToken = response.getString("gateway_token")
        require(gatewayToken.length >= 32) { "Controller returned an invalid Gateway credential" }
        credentialStore.save(gatewayId, gatewayToken, root.toString())
        RegisteredGateway(gatewayId, root.toString())
    }

    /** Enrol this phone as an account-free community gateway. The installation key is a
     * high-entropy, device-local bootstrap secret used only for safe registration retries. */
    suspend fun registerCommunityGateway(
        displayName: String,
        installationKey: String,
        credentialStore: AndroidGatewayCredentialStore
    ): RegisteredGateway = withContext(Dispatchers.IO) {
        require(displayName.isNotBlank() && displayName.length <= 80)
        require(installationKey.matches(Regex("^[0-9a-fA-F]{64}$")))
        val response = postPublic(
            "v1/community/gateways",
            JSONObject().put("display_name", displayName.trim())
                .put("installation_key", installationKey)
        )
        val gatewayId = response.getString("gateway_id").also(::requireUuid)
        val gatewayToken = response.getString("gateway_token")
        require(gatewayToken.matches(Regex("^[0-9a-fA-F]{64}$"))) {
            "Controller returned an invalid Gateway credential"
        }
        credentialStore.save(gatewayId, gatewayToken, root.toString())
        RegisteredGateway(gatewayId, root.toString())
    }

    /** Create a five-minute, single-use code that proves physical access to this Gateway phone. */
    suspend fun createClaimPairing(): GatewayPairingDetails {
        val response = post("v1/gateway/claim-pairing", JSONObject())
        val code = response.getString("pairing_code")
        require(code.matches(Regex("^[0-9]{8}$"))) { "Controller returned an invalid pairing code" }
        return GatewayPairingDetails(
            code = code,
            expiresAt = response.getString("expires_at"),
            qrPayload = response.getString("qr_payload")
        )
    }

    /** Report real phone readiness; do not claim SMS readiness until Android permissions/SIM checks exist. */
    suspend fun heartbeat(
        appVersion: String,
        smsPermissionReady: Boolean,
        telephonyReady: Boolean,
        networkReady: Boolean,
        inboxReadReady: Boolean = false,
        workerServiceRunning: Boolean = true,
        outboundSmsEnabled: Boolean = false,
        selectedSimReady: Boolean = false,
        lastSuccessful3030At: String? = null
    ): GatewayHeartbeatState {
        require(appVersion.isNotBlank() && appVersion.length <= 40)
        val body = JSONObject().put("app_version", appVersion)
        val response = post("v1/gateway/heartbeat", body)
        return GatewayHeartbeatState(
            response.getString("gateway_id").also(::requireUuid),
            response.optString("presence", "ONLINE")
        )
    }

    data class ReadinessChallenge(val challengeId: String, val batchId: String, val expiresAt: String)

    /** Presence heartbeat is deliberately independent of device/SMS readiness. */
    suspend fun fetchReadinessChallenges(): List<ReadinessChallenge> {
        val response = get("v1/gateway/readiness-challenges")
        val items = response.optJSONArray("challenges") ?: return emptyList()
        return (0 until items.length()).mapNotNull { index ->
            val item = items.optJSONObject(index) ?: return@mapNotNull null
            ReadinessChallenge(
                challengeId = item.getString("challenge_id").also(::requireUuid),
                batchId = item.getString("batch_id").also(::requireUuid),
                expiresAt = item.getString("expires_at")
            )
        }
    }

    suspend fun respondReadinessChallenge(
        challenge: ReadinessChallenge,
        smsPermissionReady: Boolean,
        inboxReadReady: Boolean,
        telephonyReady: Boolean,
        networkReady: Boolean,
        workerServiceRunning: Boolean,
        outboundSmsEnabled: Boolean,
        selectedSimReady: Boolean
    ): String {
        val body = JSONObject()
            .put("sms_permission_ready", smsPermissionReady)
            .put("inbox_read_ready", inboxReadReady)
            .put("telephony_ready", telephonyReady)
            .put("network_ready", networkReady)
            .put("worker_service_running", workerServiceRunning)
            .put("outbound_sms_enabled", outboundSmsEnabled)
            .put("selected_sim_ready", selectedSimReady)
        val response = post(
            "v1/gateway/readiness-challenges/${challenge.challengeId}/response",
            body
        )
        return response.optString("readiness", "NOT_READY")
    }

    /** Read server-side active work and compare it with locally retained lease material.
     * The server deliberately never returns lease tokens; missing local tokens require safe reconciliation.
     */
    /** Verify the saved credential against the authoritative backend before any Worker activity. */
    suspend fun verifyRegistration(expectedGatewayId: String) {
        requireUuid(expectedGatewayId)
        val response = get("v1/gateway/queue")
        val backendGatewayId = response.getString("gateway_id").also(::requireUuid)
        if (backendGatewayId != expectedGatewayId) {
            throw IOException("Controller identity does not match this installation's saved Gateway ID")
        }
    }

    /** Authenticated read-only view of this Gateway's active attempt and eligible waiting jobs. */
    suspend fun getQueueSnapshot(): JSONObject = get("v1/gateway/queue")

    suspend fun fetchActiveAttempt(
        leaseTokens: AndroidGatewayLeaseTokenStore
    ): ControllerActiveAttempt? {
        val response = get("v1/gateway/active-attempt")
        val active = response.optJSONObject("active_attempt") ?: return null
        val attemptId = active.getString("attempt_id").also(::requireUuid)
        return ControllerActiveAttempt(
            jobId = active.getString("job_id").also(::requireUuid),
            attemptId = attemptId,
            state = active.getString("state"),
            leaseExpiresAt = active.getString("lease_expires_at"),
            canonicalDeviceId = active.getString("canonical_device_id"),
            queryProfile = active.getString("query_profile"),
            localLeaseTokenAvailable = withContext(Dispatchers.IO) { leaseTokens.get(attemptId) != null },
            batchCancellationRequested = active.optBoolean("batch_cancellation_requested", false),
            cancellationOutcome = active.optString("cancellation_outcome").takeIf(String::isNotBlank),
            cancellationCooldownUntil = active.optString("cancellation_cooldown_until").takeIf(String::isNotBlank)
        )
    }

    suspend fun claimAndPersist(
        gatewayId: String,
        ledger: SqliteSmsChannelStateStore,
        leaseTokens: AndroidGatewayLeaseTokenStore
    ): GatewayClaimResult {
        requireUuid(gatewayId)
        val response = post("v1/gateway/jobs/claim", JSONObject(), allowEmpty = true)
        val dispatch = response.optJSONObject("dispatch_state")
        val job = response.optJSONObject("job") ?: return GatewayClaimResult(
            work = null,
            dispatchState = dispatch?.optString("state")?.takeIf(String::isNotBlank),
            quietUntil = dispatch?.optString("quiet_until")?.takeIf(String::isNotBlank),
            retryAfterSeconds = dispatch?.optInt("retry_after_seconds", 0) ?: 0
        )
        val jobId = job.getString("job_id").also(::requireUuid)
        val attemptId = job.getString("attempt_id").also(::requireUuid)
        val leaseToken = job.getString("lease_token")
        val deviceId = job.getString("canonical_device_id")
        val profile = job.getString("query_profile")
        val attemptNumber = job.getInt("attempt_number")
        val expiresAt = job.getString("lease_expires_at")
        require(leaseToken.isNotBlank() && deviceId.isNotBlank() && profile.isNotBlank() && attemptNumber > 0)

        val now = Instant.now().toString()
        val jobRecord = GatewayJobRecord(
            jobId = jobId,
            gatewayId = gatewayId,
            canonicalDeviceId = deviceId,
            queryProfile = profile,
            attemptNumber = attemptNumber,
            leaseExpiresAt = expiresAt,
            state = GatewayJobState.LEASED,
            updatedAt = now
        )
        val attemptRecord = GatewayAttemptRecord(
            attemptId = attemptId,
            jobId = jobId,
            attemptNumber = attemptNumber,
            state = GatewayAttemptState.LEASED,
            createdAt = now,
            updatedAt = now,
            gatewayId = gatewayId,
            leaseExpiresAt = expiresAt
        )

        // Persist the secret first. SQLite stores only the attempt reference, never the token.
        withContext(Dispatchers.IO) {
            leaseTokens.put(attemptId, leaseToken)
            try {
                ledger.saveClaim(jobRecord, attemptRecord)
            } catch (failure: Throwable) {
                leaseTokens.remove(attemptId)
                throw failure
            }
        }
        return GatewayClaimResult(
            work = ClaimedGatewayWork(jobId, attemptId, deviceId, profile, attemptNumber, expiresAt),
            dispatchState = dispatch?.optString("state")?.takeIf(String::isNotBlank),
            quietUntil = dispatch?.optString("quiet_until")?.takeIf(String::isNotBlank),
            retryAfterSeconds = dispatch?.optInt("retry_after_seconds", 0) ?: 0
        )
    }

    suspend fun markSending(
        jobId: String,
        attemptId: String,
        ledger: SqliteSmsChannelStateStore,
        leaseTokens: AndroidGatewayLeaseTokenStore
    ) {
        requireUuid(jobId)
        requireUuid(attemptId)
        val token = requireLeaseToken(leaseTokens, attemptId)
        post(jobPath(jobId, "sending"), JSONObject()
            .put("attempt_id", attemptId)
            .put("lease_token", token))
        withContext(Dispatchers.IO) {
            val (job, attempt) = requireLocalPair(ledger, jobId, attemptId)
            val now = Instant.now().toString()
            ledger.saveJobAndAttempt(
                job.copy(state = GatewayJobState.SENDING, updatedAt = now),
                attempt.copy(state = GatewayAttemptState.SENDING, sendStartedAt = now, updatedAt = now)
            )
        }
    }


    /**
     * Records a definitive block before the Android SMS API was invoked.
     * The controller decides whether to retry or cancel a parent-cancelled batch.
     */
    suspend fun markNotSentBeforeSubmission(
        jobId: String,
        attemptId: String,
        reason: String,
        ledger: SqliteSmsChannelStateStore,
        leaseTokens: AndroidGatewayLeaseTokenStore
    ) {
        requireUuid(jobId)
        requireUuid(attemptId)
        require(reason.isNotBlank())
        val token = requireLeaseToken(leaseTokens, attemptId)
        val response = post(jobPath(jobId, "send-failed"), JSONObject()
            .put("attempt_id", attemptId)
            .put("lease_token", token)
            .put("failure_code", "PRE_ANDROID_SUBMISSION_BLOCKED")
            .put("failure_stage", "BEFORE_ANDROID_SUBMISSION")
            .put("reason", reason.take(160)))
        val nextJobState = GatewayJobState.valueOf(response.getString("state"))
        val nextAttemptState = GatewayAttemptState.valueOf(response.getString("attempt_state"))
        withContext(Dispatchers.IO) {
            val (job, attempt) = requireLocalPair(ledger, jobId, attemptId)
            val now = Instant.now().toString()
            ledger.saveJobAndAttempt(
                job.copy(state = nextJobState, updatedAt = now),
                attempt.copy(
                    state = nextAttemptState,
                    completedAt = now,
                    errorCode = "PRE_ANDROID_SUBMISSION_BLOCKED",
                    errorMessage = reason.take(160),
                    updatedAt = now
                )
            )
            leaseTokens.remove(attemptId)
        }
    }

    suspend fun markAwaitingReply(
        jobId: String,
        attemptId: String,
        smsSentAt: String,
        ledger: SqliteSmsChannelStateStore,
        leaseTokens: AndroidGatewayLeaseTokenStore
    ) {
        requireUuid(jobId)
        requireUuid(attemptId)
        val token = requireLeaseToken(leaseTokens, attemptId)
        post(jobPath(jobId, "awaiting-reply"), JSONObject()
            .put("attempt_id", attemptId)
            .put("lease_token", token)
            .put("sms_sent_at", smsSentAt))
        withContext(Dispatchers.IO) {
            val (job, attempt) = requireLocalPair(ledger, jobId, attemptId)
            val now = Instant.now().toString()
            ledger.saveJobAndAttempt(
                job.copy(state = GatewayJobState.AWAITING_REPLY, updatedAt = now),
                attempt.copy(
                    state = GatewayAttemptState.AWAITING_REPLY,
                    sentAt = smsSentAt,
                    updatedAt = now
                )
            )
        }
    }

    suspend fun markAmbiguous(
        jobId: String,
        attemptId: String,
        reason: String,
        ledger: SqliteSmsChannelStateStore,
        leaseTokens: AndroidGatewayLeaseTokenStore
    ) {
        requireUuid(jobId)
        requireUuid(attemptId)
        require(reason.isNotBlank())
        post(jobPath(jobId, "ambiguous"), JSONObject()
            .put("attempt_id", attemptId)
            .put("reason", reason.take(160)))
        withContext(Dispatchers.IO) {
            val (job, attempt) = requireLocalPair(ledger, jobId, attemptId)
            val now = Instant.now().toString()
            ledger.saveJobAndAttempt(
                job.copy(state = GatewayJobState.AMBIGUOUS, updatedAt = now),
                attempt.copy(
                    state = GatewayAttemptState.AMBIGUOUS,
                    errorMessage = reason.take(160),
                    updatedAt = now
                )
            )
            leaseTokens.remove(attemptId)
        }
    }


    /** Cancel only the exact controller lease. The server response is persisted locally before this returns. */
    suspend fun cancelAttempt(
        jobId: String,
        attemptId: String,
        reason: String,
        ledger: SqliteSmsChannelStateStore,
        leaseTokens: AndroidGatewayLeaseTokenStore,
        transactionGate: com.aziitech.devmonitor.gateway.worker.GatewaySmsTransactionGate
    ): GatewayCancellationResult {
        requireUuid(jobId)
        requireUuid(attemptId)
        require(reason.isNotBlank() && reason.length <= 240)
        val token = requireLeaseToken(leaseTokens, attemptId)
        val response = post(jobPath(jobId, "cancel"), JSONObject()
            .put("attempt_id", attemptId)
            .put("lease_token", token)
            .put("reason", reason))
        val returnedJobId = response.getString("job_id").also(::requireUuid)
        val returnedAttemptId = response.getString("attempt_id").also(::requireUuid)
        check(returnedJobId == jobId && returnedAttemptId == attemptId) {
            "Controller cancellation response did not match the requested attempt"
        }
        val outcome = response.getString("outcome")
        val cooldownUntil = if (response.isNull("cooldown_until") || !response.has("cooldown_until")) {
            null
        } else {
            Instant.parse(response.getString("cooldown_until"))
        }
        val cooldownSeconds = response.optInt("cooldown_seconds", 0)
        if (outcome == "CANCEL_REQUESTED_IN_FLIGHT") {
            check(cooldownUntil != null) {
                "Controller must return the persisted shared cancellation safety deadline for an in-flight cancellation"
            }
        }

        transactionGate.applyControllerCancellation(attemptId, outcome, cooldownUntil)
        withContext(Dispatchers.IO) {
            val (job, attempt) = requireLocalPair(ledger, jobId, attemptId)
            when (outcome) {
                "CANCELLED_BEFORE_SEND" -> {
                    ledger.saveJobAndAttempt(
                        job.copy(state = GatewayJobState.CANCELLED, updatedAt = Instant.now().toString()),
                        attempt.copy(
                            state = GatewayAttemptState.REJECTED,
                            completedAt = Instant.now().toString(),
                            errorCode = outcome,
                            errorMessage = reason.take(160),
                            updatedAt = Instant.now().toString()
                        )
                    )
                    leaseTokens.remove(attemptId)
                }
                "CANCEL_REQUESTED_IN_FLIGHT" -> {
                    ledger.saveJobAndAttempt(
                        job.copy(updatedAt = Instant.now().toString()),
                        attempt.copy(
                            errorCode = outcome,
                            errorMessage = "Cancellation requested; waiting for the original SMS reply or timeout.",
                            updatedAt = Instant.now().toString()
                        )
                    )
                }
                "BLOCKED_QUARANTINED" -> {
                    ledger.saveJobAndAttempt(
                        job.copy(state = GatewayJobState.AMBIGUOUS, updatedAt = Instant.now().toString()),
                        attempt.copy(
                            state = GatewayAttemptState.AMBIGUOUS,
                            errorCode = outcome,
                            errorMessage = reason.take(160),
                            updatedAt = Instant.now().toString()
                        )
                    )
                }
                else -> throw IllegalStateException("Controller returned an unknown cancellation outcome")
            }
        }
        return GatewayCancellationResult(outcome, cooldownUntil, cooldownSeconds)
    }

    suspend fun submitResult(
        jobId: String,
        attemptId: String,
        leaseTokenStore: AndroidGatewayLeaseTokenStore,
        ledger: SqliteSmsChannelStateStore,
        businessDate: String,
        checkedAt: String,
        receivedAt: String,
        values: JSONObject,
        parserVersion: String
    ) {
        requireUuid(jobId)
        requireUuid(attemptId)
        require(businessDate.isNotBlank() && checkedAt.isNotBlank() && receivedAt.isNotBlank() && parserVersion.isNotBlank())
        val token = requireLeaseToken(leaseTokenStore, attemptId)
        post(jobPath(jobId, "result"), JSONObject()
            .put("attempt_id", attemptId)
            .put("lease_token", token)
            .put("business_date", businessDate)
            .put("checked_at", checkedAt)
            .put("received_at", receivedAt)
            .put("values", values)
            .put("parser_version", parserVersion))
        withContext(Dispatchers.IO) {
            val (job, attempt) = requireLocalPair(ledger, jobId, attemptId)
            val now = Instant.now().toString()
            ledger.saveJobAndAttempt(
                job.copy(state = GatewayJobState.COMPLETED, updatedAt = now),
                attempt.copy(
                    state = GatewayAttemptState.COMPLETED,
                    completedAt = now,
                    resultJson = values.toString(),
                    updatedAt = now
                )
            )
            leaseTokenStore.remove(attemptId)
        }
    }

    private suspend fun requireLeaseToken(
        store: AndroidGatewayLeaseTokenStore,
        attemptId: String
    ): String = store.get(attemptId)
        ?: throw IllegalStateException("The secure lease token for this attempt is unavailable")

    private fun requireLocalPair(
        ledger: SqliteSmsChannelStateStore,
        jobId: String,
        attemptId: String
    ): Pair<GatewayJobRecord, GatewayAttemptRecord> {
        val job = ledger.loadJob(jobId)
            ?: throw IllegalStateException("Claimed Gateway job is missing from durable storage")
        val attempt = ledger.loadAttempts(jobId).firstOrNull { it.attemptId == attemptId }
            ?: throw IllegalStateException("Claimed Gateway attempt is missing from durable storage")
        return job to attempt
    }

    private suspend fun post(
        path: String,
        body: JSONObject,
        allowEmpty: Boolean = false
    ): JSONObject = withContext(Dispatchers.IO) {
        val token = gatewayTokenProvider()
        if (token.isBlank()) throw IllegalStateException("Gateway credential is unavailable")
        postWithBearer(path, body, token, allowEmpty)
    }

    private fun postPublic(path: String, body: JSONObject): JSONObject {
        val url = root.newBuilder().addPathSegments(path).build()
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .post(body.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()
        return http.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IOException("Community enrolment returned HTTP ${response.code}: ${raw.take(240)}")
            }
            JSONObject(raw)
        }
    }

    private fun postWithBearer(
        path: String,
        body: JSONObject,
        bearer: String,
        allowEmpty: Boolean = false
    ): JSONObject {
        val url = root.newBuilder().addPathSegments(path).build()
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $bearer")
            .header("Accept", "application/json")
            .post(body.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()
        return http.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw GatewayControllerHttpException(response.code, "Gateway controller returned HTTP ${response.code}: ${raw.take(240)}")
            }
            if (raw.isBlank() && allowEmpty) JSONObject() else JSONObject(raw)
        }
    }

    private suspend fun get(path: String): JSONObject = withContext(Dispatchers.IO) {
        val token = gatewayTokenProvider()
        if (token.isBlank()) throw IllegalStateException("Gateway credential is unavailable")
        val url = root.newBuilder().addPathSegments(path).build()
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $token")
            .header("Accept", "application/json")
            .get()
            .build()
        http.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw GatewayControllerHttpException(response.code, "Gateway controller returned HTTP ${response.code}: ${raw.take(240)}")
            }
            JSONObject(raw)
        }
    }

    private fun jobPath(jobId: String, action: String): String =
        "v1/gateway/jobs/$jobId/$action"

    private fun requireUuid(value: String) {
        try {
            UUID.fromString(value)
        } catch (failure: IllegalArgumentException) {
            throw IllegalArgumentException("Controller returned an invalid identifier", failure)
        }
    }

    private companion object {
        val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}


data class GatewayCancellationResult(
    val outcome: String,
    val cooldownUntil: Instant?,
    val cooldownSeconds: Int
)
