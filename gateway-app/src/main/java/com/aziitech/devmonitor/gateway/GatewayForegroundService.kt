package com.aziitech.devmonitor.gateway

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.IBinder
import com.aziitech.devmonitor.gateway.worker.GatewaySystemSmsInboxRecovery
import com.aziitech.devmonitor.gateway.worker.AndroidGatewayCredentialStore
import com.aziitech.devmonitor.gateway.worker.AndroidGatewayLeaseTokenStore
import com.aziitech.devmonitor.gateway.worker.GatewayAttemptState
import com.aziitech.devmonitor.gateway.worker.GatewayCancellationPolicy
import com.aziitech.devmonitor.gateway.worker.GatewayCancellationSnapshot
import com.aziitech.devmonitor.gateway.worker.Gateway3030InboxProcessor
import com.aziitech.devmonitor.gateway.worker.GatewayDispatchRecoveryAdapter
import com.aziitech.devmonitor.gateway.worker.GatewayDispatchPermissionPolicy
import com.aziitech.devmonitor.gateway.worker.GatewayCoordinatedDispatch
import com.aziitech.devmonitor.gateway.worker.GatewayRecoveryStatus
import com.aziitech.devmonitor.gateway.worker.GatewayInboundSmsStore
import com.aziitech.devmonitor.gateway.worker.GatewaySmsTransactionGate
import com.aziitech.devmonitor.gateway.worker.GatewayQueryTimeoutPolicy
import java.time.Duration
import java.time.Instant
import com.aziitech.devmonitor.gateway.worker.GatewaySmsDispatchCoordinator
import com.aziitech.devmonitor.gateway.ClaimedGatewayWork
import com.aziitech.devmonitor.gateway.worker.SqliteSmsChannelStateStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * User-started Gateway heartbeat service foundation.
 *
 * The user-started service reports readiness, reconciles durable attempts,
 * processes exactly correlated 3030 replies, and dispatches at most one leased
 * job when Save has enabled SMS processing and the selected SIM and readiness gates pass.
 */
class GatewayForegroundService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var heartbeatJob: Job? = null
    private lateinit var credentials: AndroidGatewayCredentialStore

    override fun onCreate() {
        super.onCreate()
        credentials = AndroidGatewayCredentialStore(applicationContext)
        val dispatchPreferences = getSharedPreferences(PREFERENCES, MODE_PRIVATE)
        if (!dispatchPreferences.getBoolean(KEY_OUTBOUND_SMS_OPT_IN_CONFIRMED, false)) {
            // Fail closed even if Android recreates the foreground service before MainActivity opens.
            dispatchPreferences.edit().putBoolean(KEY_OUTBOUND_SMS_ENABLED, false).apply()
        }
        // A process may have died after writing SUBMISSION_IN_PROGRESS but before
        // receiving the controller response. Re-queue the identical attempt-bound
        // POST; the controller deduplicates completed attempts by their exact lease.
        val recoveredInbox = GatewayInboundSmsStore(applicationContext)
        try {
            runCatching { recoveredInbox.recoverInterruptedControllerSubmissions() }
        } finally {
            recoveredInbox.close()
        }
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val savedState = getSharedPreferences(PREFERENCES, MODE_PRIVATE)
            .getString(KEY_WORKER_STATE, STATE_STOPPED)
        val action = intent?.action ?: if (savedState == STATE_PAUSED) ACTION_PAUSE else ACTION_START
        when (action) {
            ACTION_START, ACTION_RESUME -> {
                enterForeground()
                startHeartbeatLoop()
            }
            ACTION_PAUSE -> {
                enterForeground()
                heartbeatJob?.cancel()
                heartbeatJob = null
                saveState(STATE_PAUSED)
                updateNotification("Paused by operator. No SMS activity is enabled.")
            }
            ACTION_STOP -> stopWorker()
            ACTION_CANCEL_ACTIVE -> {
                enterForeground()
                serviceScope.launch { cancelActiveAttempt() }
            }
            ACTION_PROCESS_INBOUND_REPLY -> {
                // SMS_RECEIVED is an event trigger: submit a correlated 3030 reply now,
                // independently of the 60-second readiness heartbeat.
                enterForeground()
                serviceScope.launch {
                    processInboundReplyImmediately()
                }
            }
            ACTION_RESOLVE_QUARANTINE -> {
                enterForeground()
                serviceScope.launch {
                    val resumeHeartbeat = heartbeatJob?.isActive == true
                    heartbeatJob?.cancelAndJoin()
                    heartbeatJob = null
                    resolveQuarantinedChannel(intent?.getBooleanExtra(EXTRA_OPERATOR_CONFIRMED_INBOX_DRAINED, false) == true)
                    if (resumeHeartbeat) startHeartbeatLoop()
                }
            }
            else -> {
                enterForeground()
                updateNotification("Unknown command. Heartbeat is not running.")
            }
        }
        // Android may recreate a user-started foreground worker after process death.
        // Preserve an explicit operator pause; active workers restart and reconcile durable state.
        return if (action == ACTION_PAUSE || action == ACTION_STOP) START_NOT_STICKY else START_STICKY
    }

    private fun enterForeground() {
        val notification = buildNotification("Starting controller heartbeat…", paused = false)
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun startHeartbeatLoop() {
        if (heartbeatJob?.isActive == true) return
        heartbeatJob = serviceScope.launch {
            val prefs = getSharedPreferences(PREFERENCES, MODE_PRIVATE)
            val baseUrl = prefs.getString(KEY_CONTROLLER_URL, "").orEmpty().trim()
            val credential = runCatching { credentials.load() }.getOrNull()
            if (!baseUrl.startsWith("https://", ignoreCase = true) || credential == null || credential.controllerBaseUrl != baseUrl) {
                saveState("SETUP_REQUIRED")
                updateNotification("Setup required. Register this phone and configure HTTPS.")
                stopSelf()
                return@launch
            }

            saveState(STATE_VERIFYING)
            while (isActive) {
                var failingStage = "registration verification"
                try {
                    val client = GatewayWorkerControllerClient(
                        baseUrl = baseUrl,
                        gatewayTokenProvider = {
                            credentials.load()?.gatewayToken
                                ?: throw IllegalStateException("Gateway credential is unavailable")
                        }
                    )
                    client.verifyRegistration(credential.gatewayId)
                    failingStage = "controller heartbeat"
                    val readiness = GatewayPhoneReadiness.inspect(applicationContext)
                    val networkReady = hasValidatedNetwork()
                    val dispatchPreferences = getSharedPreferences(PREFERENCES, MODE_PRIVATE)
                    val outboundSmsEnabled = dispatchPreferences.getBoolean(KEY_OUTBOUND_SMS_ENABLED, false)
                    val selectedSimReady = readiness.selectedSubscriptionId != null
                    val heartbeat = client.heartbeat(
                        appVersion = BuildConfig.VERSION_NAME,
                        smsPermissionReady = readiness.smsPermissionReady,
                        telephonyReady = readiness.telephonyReady,
                        networkReady = networkReady,
                        inboxReadReady = readiness.inboxReadReady,
                        workerServiceRunning = true,
                        outboundSmsEnabled = outboundSmsEnabled,
                        selectedSimReady = selectedSimReady
                    )
                    failingStage = "on-demand readiness challenges"
                    val challenges = client.fetchReadinessChallenges()
                    for (challenge in challenges) {
                        try {
                            client.respondReadinessChallenge(
                                challenge = challenge,
                                smsPermissionReady = readiness.smsPermissionReady,
                                inboxReadReady = readiness.inboxReadReady,
                                telephonyReady = readiness.telephonyReady,
                                networkReady = networkReady,
                                workerServiceRunning = true,
                                outboundSmsEnabled = outboundSmsEnabled,
                                selectedSimReady = selectedSimReady
                            )
                        } catch (_: Exception) {
                            // One expired/stale challenge must not interrupt reply forwarding or queue work.
                        }
                    }
                    failingStage = "send-callback reconciliation"
                    val callbackNote = reconcileDurableSendCallback(client)
                    failingStage = "incoming SMS reply processing"
                    val replyNote = processDurableReplyInbox(client)
                    failingStage = "queue claim / readiness check"
                    val claimNote = claimControllerWorkIfIdle(client, readiness, networkReady)
                    failingStage = "status update"
                    saveState(STATE_RUNNING)
                    updateNotification(
                        "Controller heartbeat acknowledged (${heartbeat.healthState}). " +
                            readiness.summary + ". " +
                            (claimNote ?: replyNote ?: callbackNote ?: "No active work. SMS sending remains disabled.")
                    )
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    if (failure is GatewayControllerHttpException && (failure.statusCode == 401 || failure.statusCode == 403 || failure.statusCode == 404)) {
                        runCatching { credentials.clear() }
                        getSharedPreferences(PREFERENCES, MODE_PRIVATE).edit().putBoolean(KEY_OUTBOUND_SMS_ENABLED, false).apply()
                        saveState(STATE_NOT_REGISTERED)
                        updateNotification("Not Registered. The backend no longer recognises this Gateway. Register Gateway again in the app.")
                        stopSelf()
                        return@launch
                    }
                    if (failingStage == "registration verification") {
                        saveState(STATE_VERIFY_UNAVAILABLE)
                        updateNotification("Unable to Verify Registration. No heartbeat or task assignment will run. Retrying the backend check.")
                    } else {
                    saveState(STATE_DEGRADED)
                    val detail = failure.localizedMessage?.take(120).orEmpty()
                    val diagnostic = "Gateway $failingStage failed"
                    updateNotification(
                        if (detail.isBlank()) "$diagnostic. Retrying; SMS processing is disabled."
                        else "$diagnostic: $detail. Retrying; SMS processing is disabled."
                    )
                    }
                }
                delay(HEARTBEAT_INTERVAL_MS)
            }
        }
    }


    /** Clears quarantine only after explicit operator confirmation and independent state checks. */
    private suspend fun resolveQuarantinedChannel(operatorConfirmedInboxDrained: Boolean) {
        if (!operatorConfirmedInboxDrained) {
            updateNotification("Quarantine resolution was not confirmed. The SMS channel remains blocked.")
            return
        }
        val ledger = SqliteSmsChannelStateStore(applicationContext)
        val leaseTokens = AndroidGatewayLeaseTokenStore(applicationContext)
        val inbox = GatewayInboundSmsStore(applicationContext)
        try {
            val saved = credentials.load()
                ?: throw IllegalStateException("Gateway identity is unavailable; quarantine was not cleared.")
            val baseUrl = saved.controllerBaseUrl
                ?: throw IllegalStateException("Pinned controller URL is unavailable; quarantine was not cleared.")
            val controller = GatewayWorkerControllerClient(
                baseUrl = baseUrl,
                gatewayTokenProvider = {
                    credentials.load()?.gatewayToken
                        ?: throw IllegalStateException("Gateway credential is unavailable")
                }
            )
            val serverAttempt = controller.fetchActiveAttempt(leaseTokens)
            val blockingLocal = ledger.loadUnresolvedDispatches().filter {
                it.attempt.state in setOf(
                    GatewayAttemptState.LEASED,
                    GatewayAttemptState.SENDING,
                    GatewayAttemptState.AWAITING_REPLY
                )
            }
            val pendingResults = inbox.loadPendingController()
            val unresolvedReplySubmission = inbox.hasUnresolvedControllerSubmission()
            if (serverAttempt != null || blockingLocal.isNotEmpty() || pendingResults.isNotEmpty() || unresolvedReplySubmission) {
                updateNotification(
                    "Quarantine retained: controller active attempt, local in-flight work, or an unsubmitted/uncertain 3030 result still exists. No state was cleared."
                )
                return
            }
            val gate = GatewaySmsTransactionGate(ledger, Duration.ZERO)
            gate.resolveQuarantineByOperator(
                operatorId = saved.gatewayId,
                resolutionNote = "Operator confirmed the 3030 inbox was reviewed and drained; controller and local pending-result checks passed.",
                confirmedInboxDrained = true
            )
            updateNotification("SMS channel quarantine resolved after operator confirmation and controller/local safety checks. Gateway can resume normal readiness checks.")
        } catch (failure: Exception) {
            updateNotification("Quarantine was not cleared: " + (failure.localizedMessage ?: failure.javaClass.simpleName).take(180))
        } finally {
            inbox.close()
            ledger.close()
        }
    }

    private suspend fun processInboundReplyImmediately() {
        val saved = runCatching { credentials.load() }.getOrNull() ?: return
        val baseUrl = saved.controllerBaseUrl?.takeIf { it.startsWith("https://", ignoreCase = true) } ?: return
        val controller = GatewayWorkerControllerClient(
            baseUrl = baseUrl,
            gatewayTokenProvider = {
                credentials.load()?.gatewayToken
                    ?: throw IllegalStateException("Gateway credential is unavailable")
            }
        )
        try {
            controller.verifyRegistration(saved.gatewayId)
        } catch (failure: GatewayControllerHttpException) {
            if (failure.statusCode == 401 || failure.statusCode == 403 || failure.statusCode == 404) {
                runCatching { credentials.clear() }
                getSharedPreferences(PREFERENCES, MODE_PRIVATE).edit().putBoolean(KEY_OUTBOUND_SMS_ENABLED, false).apply()
                saveState(STATE_NOT_REGISTERED)
                updateNotification("Not Registered. Incoming reply processing is blocked until re-registration.")
                stopSelf()
            } else {
                saveState(STATE_VERIFY_UNAVAILABLE)
                updateNotification("Unable to Verify Registration. Incoming reply processing is paused.")
                stopSelf()
            }
            return
        } catch (_: Exception) {
            saveState(STATE_VERIFY_UNAVAILABLE)
            updateNotification("Unable to Verify Registration. Incoming reply processing is paused.")
            stopSelf()
            return
        }
        runCatching {
            val note = processDurableReplyInbox(controller)
            // Once the reply is committed, immediately ask the controller for the next
            // eligible device instead of waiting for the next periodic heartbeat.
            val readiness = GatewayPhoneReadiness.inspect(applicationContext)
            val nextJob = claimControllerWorkIfIdle(controller, readiness, hasValidatedNetwork())
            val details = listOfNotNull(note, nextJob).filter(String::isNotBlank).joinToString(" ")
            updateNotification("3030 reply event processed immediately. $details")
        }.onFailure { failure ->
            updateNotification("3030 reply saved locally; immediate controller submission failed and will be reconciled: " +
                (failure.localizedMessage ?: failure.javaClass.simpleName).take(140))
        }
    }

    /**
     * Restore controller/local attempt state before processing the durable inbox.
     * This submits only a reply correlated to an existing AWAITING_REPLY attempt.
     * It never claims work, sends SMS, retries, or advances the queue.
     */
    private suspend fun processDurableReplyInbox(
        controller: GatewayWorkerControllerClient
    ): String? {
        val ledger = SqliteSmsChannelStateStore(applicationContext)
        val leaseTokens = AndroidGatewayLeaseTokenStore(applicationContext)
        val inbox = GatewayInboundSmsStore(applicationContext)
        // The controller enforces the two-minute inter-user quiet interval only after a requester turn ends.
        // Do not impose a per-reply pause here; same-user work may continue immediately.
        val gate = GatewaySmsTransactionGate(ledger, Duration.ZERO)
        try {
            // Reconcile any already-received reply before generic recovery can quarantine
            // an expired server-side reply window and discard the exact lease token.
            // The controller independently verifies that this reply arrived inside the
            // original deadline and still belongs to the job's active attempt.
            val localAwaiting = ledger.loadUnresolvedDispatches()
                .singleOrNull { it.attempt.state == GatewayAttemptState.AWAITING_REPLY }
            val localAttemptStart = localAwaiting?.attempt?.sendStartedAt
                ?.let { runCatching { Instant.parse(it) }.getOrNull() }
                ?: localAwaiting?.attempt?.sentAt
                    ?.let { runCatching { Instant.parse(it) }.getOrNull() }
            if (localAttemptStart != null) {
                GatewaySystemSmsInboxRecovery.importActiveAttemptReplies(applicationContext, inbox, localAttemptStart)
            }
            val earlyProcessor = Gateway3030InboxProcessor(inbox, gate)
            earlyProcessor.processUnassigned()
            val pendingBeforeRecovery = inbox.loadPendingController()
            val earlySubmitted = earlyProcessor.submitAcceptedPending(
                controller = controller,
                ledger = ledger,
                leaseTokens = leaseTokens
            )
            if (earlySubmitted > 0) {
                val acknowledgedAttemptId = pendingBeforeRecovery.firstOrNull()?.matchedAttemptId
                if (acknowledgedAttemptId != null &&
                    !inbox.hasUnresolvedControllerSubmission() &&
                    ledger.loadUnresolvedDispatches().isEmpty()
                ) {
                    gate.resolveQuarantineAfterVerifiedReply(
                        attemptId = acknowledgedAttemptId,
                        resolutionNote = "The exact durable 3030 reply was accepted by the controller before any new SMS dispatch.",
                        controllerConfirmedCompletion = true
                    )
                }
                return "Reconciled $earlySubmitted verified 3030 reply/replies from the durable inbox before queue recovery. No SMS resend."
            }

            val recovery = GatewayDispatchRecoveryAdapter().reconcile(
                controller = controller,
                ledger = ledger,
                leaseTokens = leaseTokens,
                gate = gate
            )
            return when (recovery.status) {
                GatewayRecoveryStatus.RESUME_WAITING_FOR_REPLY -> {
                    // System-inbox recovery supplements the live SMS_RECEIVED receiver. It is
                    // limited to 3030 messages received after the exact active attempt began.
                    val awaiting = ledger.loadUnresolvedDispatches()
                        .singleOrNull { it.attempt.state == GatewayAttemptState.AWAITING_REPLY }
                    // sendStartedAt is persisted before SmsManager submission; sentAt is
                    // the later SMS_SENT callback and could otherwise exclude a very fast reply.
                    val attemptStart = awaiting?.attempt?.sendStartedAt?.let { runCatching { Instant.parse(it) }.getOrNull() }
                        ?: awaiting?.attempt?.sentAt?.let { runCatching { Instant.parse(it) }.getOrNull() }
                    val recoveredFromSystemInbox = if (attemptStart != null) {
                        GatewaySystemSmsInboxRecovery.importActiveAttemptReplies(applicationContext, inbox, attemptStart)
                    } else 0
                    val processor = Gateway3030InboxProcessor(inbox, gate)
                    val intake = processor.processUnassigned()
                    val submitted = processor.submitAcceptedPending(
                        controller = controller,
                        ledger = ledger,
                        leaseTokens = leaseTokens
                    )
                    when {
                        submitted > 0 -> recovery.cooldownUntil?.let { cooldownStatusText(it) + " Submitted " + submitted + " verified 3030 result(s); original replies remain correlated." } ?: "Submitted " + submitted + " verified 3030 result(s)."
                        intake.acceptedPendingController > 0 -> "Verified 3030 reply durably staged; guarded controller submission is pending."
                        intake.unassigned > 0 || intake.duplicates > 0 -> "3030 inbox reviewed: " + intake.unassigned + " unassigned, " + intake.duplicates + " duplicate."
                        recoveredFromSystemInbox > 0 -> "Recovered $recoveredFromSystemInbox missed 3030 inbox message(s); existing attempt gate and controller checks still apply. No resend."
                        else -> recovery.cooldownUntil?.let { cooldownStatusText(it) + " Original reply intake remains active." } ?: "Recovered the exact active attempt and resumed 3030 reply intake. No resend."
                    }
                }
                GatewayRecoveryStatus.NO_ACTIVE_WORK -> {
                    val intake = Gateway3030InboxProcessor(inbox, gate).processUnassigned()
                    "No active controller attempt. Inbox reviewed: ${intake.unassigned} unassigned, ${intake.duplicates} duplicate."
                }
                GatewayRecoveryStatus.ELIGIBLE_LEASED_WORK -> "Controller lease is persisted; guarded dispatch will proceed only if operator opt-in and readiness remain valid."
                GatewayRecoveryStatus.WAITING_FOR_DRAIN_WINDOW -> {
                    val intake = Gateway3030InboxProcessor(inbox, gate).processUnassigned()
                    "Waiting for the channel interval. Replies during the drain interval remain unassigned (${intake.unassigned} reviewed)."
                }
                GatewayRecoveryStatus.WAITING_FOR_CANCELLATION_COOLDOWN -> {
                    val intake = Gateway3030InboxProcessor(inbox, gate).processUnassigned()
                    cooldownStatusText(recovery.cooldownUntil) + " Replies received during this safety interval remain unassigned (${intake.unassigned} reviewed)."
                }
                GatewayRecoveryStatus.QUARANTINED -> {
                    val intake = Gateway3030InboxProcessor(inbox, gate).processUnassigned()
                    "Gateway channel quarantined: " + recovery.reason + " Inbox replies remain unassigned (${intake.unassigned} reviewed)."
                }
            }
        } finally {
            inbox.close()
            ledger.close()
        }
    }
    /**
     * Executes at most one controller-authorised 3030 query per physical SIM.
     * SMS processing is enabled by the first-use Save action and remains a
     * persisted setting. Existing attempts are reconciled before this method;
     * no fresh lease is taken unless the setting, SIM, permissions and network are ready.
     */
    private suspend fun claimControllerWorkIfIdle(
        controller: GatewayWorkerControllerClient,
        readiness: GatewayPhoneReadinessState,
        networkReady: Boolean
    ): String? {
        val prefs = getSharedPreferences(PREFERENCES, MODE_PRIVATE)
        val outboundSmsEnabled = prefs.getBoolean(KEY_OUTBOUND_SMS_ENABLED, false)
        if (!GatewayDispatchPermissionPolicy.mayClaimFreshWork(outboundSmsEnabled)) {
            return "SMS processing is not enabled. Tap Save & Start Gateway to enable this phone to process authorised work."
        }
        if (!readiness.smsPermissionReady || !readiness.inboxReadReady || !readiness.telephonyReady || !networkReady) {
            return "Dispatch is enabled, but SMS send/receive permission, inbox-read permission, selected SIM readiness or validated network is not ready. No job was claimed."
        }
        val selectedSubscriptionId = readiness.selectedSubscriptionId
            ?: return "Dispatch is enabled, but no explicit ready SIM is selected. No job was claimed."

        val stored = runCatching { credentials.load() }.getOrNull()
            ?: return "Gateway identity unavailable; no job was claimed."
        val ledger = SqliteSmsChannelStateStore(applicationContext)
        val leaseTokens = AndroidGatewayLeaseTokenStore(applicationContext)
        val gate = GatewaySmsTransactionGate(ledger, Duration.ZERO)
        try {
            val recovery = GatewayDispatchRecoveryAdapter().reconcile(
                controller = controller,
                ledger = ledger,
                leaseTokens = leaseTokens,
                gate = gate
            )
            val work = when (recovery.status) {
                GatewayRecoveryStatus.NO_ACTIVE_WORK -> {
                    val claim = controller.claimAndPersist(
                        gatewayId = stored.gatewayId,
                        ledger = ledger,
                        leaseTokens = leaseTokens
                    )
                    claim.work ?: return when (claim.dispatchState) {
                        "INTER_USER_COOLDOWN" -> "Cooldown: another requester turn has finished. Waiting ${claim.retryAfterSeconds}s before the next user can start."
                        "PREEMPT_DRAIN" -> "Owner priority requested. Waiting for already-started community SMS work to settle; no additional community jobs will be sent."
                        "OWNER_PRIORITY" -> "Owner priority is ready. This Gateway will process its account owner's queued jobs first."
                        "ACTIVE" -> "The current requester turn is still being processed by another Gateway worker. No device is assigned to this phone yet."
                        else -> "No queued work is currently available."
                    }
                }
                GatewayRecoveryStatus.ELIGIBLE_LEASED_WORK -> {
                    val jobId = recovery.jobId ?: return "A leased job has no durable job ID; dispatch is blocked."
                    val attemptId = recovery.attemptId ?: return "A leased job has no durable attempt ID; dispatch is blocked."
                    val job = ledger.loadJob(jobId) ?: return "The durable leased job is missing; dispatch is blocked."
                    val attempt = ledger.loadAttempts(jobId).firstOrNull { it.attemptId == attemptId }
                        ?: return "The durable leased attempt is missing; dispatch is blocked."
                    if (job.gatewayId != stored.gatewayId || attempt.gatewayId != stored.gatewayId) {
                        gate.quarantine("Leased job does not belong to this registered Gateway identity.")
                        return "Leased job identity mismatch. Gateway quarantined; no SMS was sent."
                    }
                    ClaimedGatewayWork(
                        jobId = job.jobId,
                        attemptId = attempt.attemptId,
                        canonicalDeviceId = job.canonicalDeviceId,
                        queryProfile = job.queryProfile,
                        attemptNumber = job.attemptNumber,
                        leaseExpiresAt = job.leaseExpiresAt
                    )
                }
                GatewayRecoveryStatus.WAITING_FOR_DRAIN_WINDOW ->
                    return "The previous 3030 reply is inside its quiet period. No new SMS was sent."
                GatewayRecoveryStatus.WAITING_FOR_CANCELLATION_COOLDOWN ->
                    return cooldownStatusText(recovery.cooldownUntil)
                GatewayRecoveryStatus.RESUME_WAITING_FOR_REPLY ->
                    return recovery.cooldownUntil?.let { cooldownStatusText(it) + " Original reply intake remains active." } ?: "An existing 3030 query is waiting for its matching reply. No second SMS was sent."
                GatewayRecoveryStatus.QUARANTINED ->
                    return "Gateway channel quarantined: " + recovery.reason
            }

            // Recheck the opt-in immediately before the irreversible send path.
            if (!prefs.getBoolean(KEY_OUTBOUND_SMS_ENABLED, false)) {
                return "Dispatch was switched OFF before SMS submission. The leased job remains protected for reconciliation."
            }
            return when (val result = GatewaySmsDispatchCoordinator(applicationContext).dispatch(
                work = work,
                selectedSubscriptionId = selectedSubscriptionId,
                controller = controller,
                ledger = ledger,
                leaseTokens = leaseTokens,
                gate = gate,
                responseTimeout = GatewayQueryTimeoutPolicy.responseTimeout(work.queryProfile)
            )) {
                is GatewayCoordinatedDispatch.Submitted ->
                    "SMS submitted to Android for ${work.canonicalDeviceId}. Waiting for the attempt-specific send callback and matching 3030 reply."
                is GatewayCoordinatedDispatch.NotSent ->
                    "No SMS was sent: ${result.reason}"
            }
        } finally {
            ledger.close()
        }
    }

    /**
     * Reconcile only an already-persisted Android SMS_SENT callback.
     *
     * This never claims work, sends/retries SMS, or treats a received 3030
     * message as a result. A callback is replayed only when the controller's
     * single active attempt exactly matches the durable local attempt.
     */
    private suspend fun reconcileDurableSendCallback(
        controller: GatewayWorkerControllerClient
    ): String? {
        val ledger = SqliteSmsChannelStateStore(applicationContext)
        val leaseTokens = AndroidGatewayLeaseTokenStore(applicationContext)
        return try {
            val unresolved = ledger.loadUnresolvedDispatches()
            if (unresolved.size != 1) return null
            val local = unresolved.single()
            if (local.attempt.state !in setOf(
                    GatewayAttemptState.AWAITING_REPLY,
                    GatewayAttemptState.SEND_FAILED
                )
            ) return null

            val server = controller.fetchActiveAttempt(leaseTokens) ?: return null
            if (server.jobId != local.job.jobId ||
                server.attemptId != local.attempt.attemptId ||
                server.state != "SENDING"
            ) return null

            GatewaySmsDispatchCoordinator(applicationContext).reconcileSendCallback(
                jobId = local.job.jobId,
                attemptId = local.attempt.attemptId,
                controller = controller,
                ledger = ledger,
                leaseTokens = leaseTokens
            )
            when (local.attempt.state) {
                GatewayAttemptState.AWAITING_REPLY ->
                    "A previously recorded successful Android send callback was reconciled. Waiting for the matching 3030 reply; no resend."
                GatewayAttemptState.SEND_FAILED ->
                    "Android reported that the SMS send failed. The attempt was marked for manual reconciliation; no retry."
                else -> null
            }
        } finally {
            ledger.close()
        }
    }


    /**
     * Operator cancellation is fail-closed. The controller's exact active attempt,
     * the one unresolved SQLite pair and the encrypted lease token must all agree.
     * Any transport uncertainty quarantines locally; it is never reported as success.
     */
    private suspend fun cancelActiveAttempt() {
        val wasRunning = heartbeatJob?.isActive == true
        heartbeatJob?.cancelAndJoin()
        val prefs = getSharedPreferences(PREFERENCES, MODE_PRIVATE)
        val baseUrl = prefs.getString(KEY_CONTROLLER_URL, "").orEmpty().trim()
        val credential = runCatching { credentials.load() }.getOrNull()
        if (!baseUrl.startsWith("https://", ignoreCase = true) ||
            credential == null || credential.controllerBaseUrl != baseUrl
        ) {
            publishWorkerMessage("Cancellation unavailable: this Gateway has no valid pinned HTTPS controller identity.")
            if (wasRunning) startHeartbeatLoop()
            return
        }

        val ledger = SqliteSmsChannelStateStore(applicationContext)
        val leaseTokens = AndroidGatewayLeaseTokenStore(applicationContext)
        val gate = GatewaySmsTransactionGate(ledger, Duration.ZERO)
        try {
            publishWorkerMessage("Checking the exact active controller attempt before cancellation…")
            val controller = GatewayWorkerControllerClient(
                baseUrl = baseUrl,
                gatewayTokenProvider = {
                    credentials.load()?.gatewayToken
                        ?: throw IllegalStateException("Gateway credential is unavailable")
                }
            )
            val server = controller.fetchActiveAttempt(leaseTokens)
            val unresolved = ledger.loadUnresolvedDispatches()
            if (server == null) {
                publishWorkerMessage("There is no active controller attempt to cancel.")
                return
            }
            if (unresolved.size != 1) {
                gate.quarantine("Operator cancellation found zero or multiple local unresolved attempts.")
                publishWorkerMessage("Cancellation blocked: local attempt records do not identify exactly one active job. Gateway is quarantined for reconciliation.")
                return
            }
            val local = unresolved.single()
            if (server.jobId != local.job.jobId ||
                server.attemptId != local.attempt.attemptId ||
                local.job.gatewayId != credential.gatewayId ||
                local.attempt.gatewayId != credential.gatewayId ||
                !server.localLeaseTokenAvailable
            ) {
                gate.quarantine("Operator cancellation could not prove exact controller, local job, attempt, Gateway and lease-token identity.")
                publishWorkerMessage("Cancellation blocked: controller, local record or secure lease token mismatch. No job was released; Gateway is quarantined.")
                return
            }

            val decision = GatewayCancellationPolicy.assess(
                GatewayCancellationSnapshot(
                    controllerState = server.state,
                    localJobState = local.job.state.name,
                    localAttemptState = local.attempt.state.name,
                    transactionId = local.attempt.transactionId,
                    sendStartedAt = local.attempt.sendStartedAt,
                    sentAt = local.attempt.sentAt
                )
            )
            publishWorkerMessage(
                when (decision) {
                    com.aziitech.devmonitor.gateway.worker.GatewayCancellationDecision.CANCEL_BEFORE_SEND ->
                        "Cancelling the exact leased job before SMS submission…"
                    com.aziitech.devmonitor.gateway.worker.GatewayCancellationDecision.KEEP_IN_FLIGHT_FOR_REPLY ->
                        "The SMS is already sent. Keeping its original reply window active; the next user waits for the server-controlled two-minute quiet interval after this turn resolves…"
                    com.aziitech.devmonitor.gateway.worker.GatewayCancellationDecision.BLOCK_AND_QUARANTINE ->
                        "Attempt state is uncertain. Asking the controller to quarantine it; it will not be released."
                }
            )
            val result = controller.cancelAttempt(
                jobId = server.jobId,
                attemptId = server.attemptId,
                reason = "Operator requested cancellation from Gateway phone",
                ledger = ledger,
                leaseTokens = leaseTokens,
                transactionGate = gate
            )
            val message = when (result.outcome) {
                "CANCELLED_BEFORE_SEND" ->
                    "Job cancelled before SMS submission. The controller confirmed closure; no SMS was sent."
                "CANCEL_REQUESTED_IN_FLIGHT" ->
                    "Cancellation requested. The sent SMS cannot be recalled; its original reply window remains active. Shared Cooldown · %d:%02d remaining before any new requester may start."
                        .format(result.cooldownSeconds / 60, result.cooldownSeconds % 60)
                "BLOCKED_QUARANTINED" ->
                    "Cancellation was blocked because the attempt was uncertain. Controller and local channel are quarantined; operator reconciliation is required."
                else -> "Controller returned an unrecognised cancellation outcome. Treat this attempt as unresolved."
            }
            publishWorkerMessage(message)
        } catch (failure: Exception) {
            gate.quarantine("Operator cancellation outcome is uncertain: " + (failure.message ?: "controller request failed"))
            publishWorkerMessage("Cancellation not confirmed. The channel has been quarantined because the controller response may be uncertain. Do not retry or assume the job was cancelled.")
        } finally {
            ledger.close()
            if (wasRunning) startHeartbeatLoop()
        }
    }

    private fun publishWorkerMessage(message: String) {
        getSharedPreferences(PREFERENCES, MODE_PRIVATE).edit()
            .putString(KEY_WORKER_MESSAGE, message)
            .apply()
        sendBroadcast(Intent(ACTION_STATE_CHANGED).setPackage(packageName)
            .putExtra(EXTRA_STATE, readState(this))
            .putExtra(EXTRA_STATUS, message))
        updateNotification(message)
    }

    private fun cooldownStatusText(deadline: Instant?): String {
        val remainingSeconds = deadline?.let {
            Duration.between(Instant.now(), it).seconds.coerceAtLeast(0)
        } ?: 0L
        val minutes = remainingSeconds / 60
        val seconds = remainingSeconds % 60
        return "Cooldown · %d:%02d remaining. No new 3030 query will start until it expires."
            .format(minutes, seconds)
    }

    private fun hasValidatedNetwork(): Boolean {
        val manager = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = manager.activeNetwork ?: return false
        val capabilities = manager.getNetworkCapabilities(network) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    private fun stopWorker() {
        heartbeatJob?.cancel()
        heartbeatJob = null
        saveState(STATE_STOPPED)
        if (Build.VERSION.SDK_INT >= 24) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
        stopSelf()
    }

    private fun saveState(state: String) {
        getSharedPreferences(PREFERENCES, MODE_PRIVATE).edit()
            .putString(KEY_WORKER_STATE, state)
            .apply()
        sendBroadcast(Intent(ACTION_STATE_CHANGED).setPackage(packageName)
            .putExtra(EXTRA_STATE, state))
    }

    private fun updateNotification(message: String) {
        val paused = getSharedPreferences(PREFERENCES, MODE_PRIVATE)
            .getString(KEY_WORKER_STATE, STATE_STOPPED) == STATE_PAUSED
        getSystemService(NotificationManager::class.java)
            .notify(NOTIFICATION_ID, buildNotification(message, paused))
    }

    private fun buildNotification(message: String, paused: Boolean): Notification {
        val openApp = PendingIntent.getActivity(
            this,
            REQUEST_OPEN_APP,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val pauseOrResumeAction = if (paused) ACTION_RESUME else ACTION_PAUSE
        val pauseOrResumeLabel = if (paused) "Resume" else "Pause"
        return notificationBuilder()
            .setSmallIcon(R.drawable.ic_devmonitor_notification)
            .setContentTitle("DevMonitor Gateway")
            .setContentText(message)
            .setStyle(Notification.BigTextStyle().bigText(message))
            .setContentIntent(openApp)
            .setCategory(Notification.CATEGORY_SERVICE)
            .setPriority(Notification.PRIORITY_LOW)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(
                if (paused) android.R.drawable.ic_media_play else android.R.drawable.ic_media_pause,
                pauseOrResumeLabel,
                servicePendingIntent(pauseOrResumeAction, REQUEST_TOGGLE)
            )
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                "Stop",
                servicePendingIntent(ACTION_STOP, REQUEST_STOP)
            )
            .build()
    }

    private fun notificationBuilder(): Notification.Builder =
        if (Build.VERSION.SDK_INT >= 26) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }

    private fun servicePendingIntent(action: String, requestCode: Int): PendingIntent {
        val intent = Intent(this, GatewayForegroundService::class.java).setAction(action)
        return PendingIntent.getService(
            this,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Gateway worker status",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Persistent status and operator controls for the Gateway phone."
                setShowBadge(false)
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        heartbeatJob?.cancel()
        serviceScope.cancel()
        saveState(STATE_STOPPED)
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "com.aziitech.devmonitor.gateway.action.START"
        const val ACTION_PAUSE = "com.aziitech.devmonitor.gateway.action.PAUSE"
        const val ACTION_RESUME = "com.aziitech.devmonitor.gateway.action.RESUME"
        const val ACTION_STOP = "com.aziitech.devmonitor.gateway.action.STOP"
        const val ACTION_CANCEL_ACTIVE = "com.aziitech.devmonitor.gateway.action.CANCEL_ACTIVE"
        const val ACTION_PROCESS_INBOUND_REPLY = "com.aziitech.devmonitor.gateway.action.PROCESS_INBOUND_REPLY"
        const val ACTION_RESOLVE_QUARANTINE = "com.aziitech.devmonitor.gateway.action.RESOLVE_QUARANTINE"
        const val EXTRA_OPERATOR_CONFIRMED_INBOX_DRAINED = "operator_confirmed_inbox_drained"
        const val ACTION_STATE_CHANGED = "com.aziitech.devmonitor.gateway.action.STATE_CHANGED"
        const val EXTRA_STATE = "worker_state"
        const val EXTRA_STATUS = "worker_status"

        const val PREFERENCES = "devmonitor_gateway_runtime"
        const val KEY_CONTROLLER_URL = "controller_base_url"
        const val KEY_WORKER_MESSAGE = "worker_message"
        const val KEY_OUTBOUND_SMS_ENABLED = "outbound_sms_enabled"
        const val KEY_OUTBOUND_SMS_OPT_IN_CONFIRMED = "outbound_sms_opt_in_confirmed"
        private const val KEY_WORKER_STATE = "worker_state"
        private const val CHANNEL_ID = "gateway_worker_status"
        private const val NOTIFICATION_ID = 5300
        private const val REQUEST_OPEN_APP = 5301
        private const val REQUEST_TOGGLE = 5302
        private const val REQUEST_STOP = 5303
        private const val HEARTBEAT_INTERVAL_MS = 5_000L

        const val STATE_RUNNING = "RUNNING"
        const val STATE_PAUSED = "PAUSED"
        const val STATE_DEGRADED = "DEGRADED"
        const val STATE_VERIFYING = "VERIFYING_REGISTRATION"
        const val STATE_VERIFY_UNAVAILABLE = "VERIFY_UNAVAILABLE"
        const val STATE_NOT_REGISTERED = "NOT_REGISTERED"
        const val STATE_STOPPED = "STOPPED"

        fun readState(context: Context): String {
            val saved = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
                .getString(KEY_WORKER_STATE, STATE_STOPPED) ?: STATE_STOPPED
            if (saved == STATE_RUNNING || saved == STATE_PAUSED || saved == STATE_DEGRADED || saved == STATE_VERIFYING || saved == STATE_VERIFY_UNAVAILABLE) {
                @Suppress("DEPRECATION")
                val running = (context.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager)
                    .getRunningServices(Int.MAX_VALUE)
                    .any { it.service.className == GatewayForegroundService::class.java.name }
                if (!running) {
                    context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit()
                        .putString(KEY_WORKER_STATE, STATE_STOPPED).apply()
                    return STATE_STOPPED
                }
            }
            return saved
        }
    }
}
