package com.aziitech.devmonitor.gateway.worker

import android.content.Context
import com.aziitech.devmonitor.gateway.GatewayWorkerControllerClient
import com.aziitech.devmonitor.gateway.GatewayForegroundService
import com.aziitech.devmonitor.gateway.ClaimedGatewayWork
import java.time.Duration
import java.time.Instant
import java.util.UUID

sealed interface GatewayCoordinatedDispatch {
    data class Submitted(val attemptId: String) : GatewayCoordinatedDispatch
    data class NotSent(val reason: String) : GatewayCoordinatedDispatch
}

/**
 * One-at-a-time controller-authorised SMS dispatch coordinator.
 * Invoked by GatewayForegroundService only after the saved SMS-processing
 * setting, recovery, selected-SIM validation and controller lease authorization.
 */
class GatewaySmsDispatchCoordinator(context: Context) {
    private val appContext = context.applicationContext
    private val sender = GatewaySmsSender(appContext)

    suspend fun dispatch(
        work: ClaimedGatewayWork,
        selectedSubscriptionId: Int?,
        controller: GatewayWorkerControllerClient,
        ledger: SqliteSmsChannelStateStore,
        leaseTokens: AndroidGatewayLeaseTokenStore,
        gate: GatewaySmsTransactionGate,
        responseTimeout: Duration
    ): GatewayCoordinatedDispatch {
        require(!responseTimeout.isNegative && !responseTimeout.isZero) {
            "A reviewed positive response timeout is required"
        }

        // Server acceptance precedes every local gate transition and SMS attempt.
        try {
            controller.markSending(work.jobId, work.attemptId, ledger, leaseTokens)
        } catch (failure: Exception) {
            // If the parent batch was cancelled before the SENDING transition,
            // release the lease as a clean pre-send cancellation, not ambiguity.
            val latest = runCatching { controller.fetchActiveAttempt(leaseTokens) }.getOrNull()
            if (latest?.batchCancellationRequested == true &&
                latest.jobId == work.jobId && latest.attemptId == work.attemptId
            ) {
                safelyRecordConfirmedPreSubmission(
                    work, "Parent Hybrid batch cancellation arrived before Android SMS submission",
                    controller, ledger, leaseTokens, gate
                )
                return GatewayCoordinatedDispatch.NotSent(
                    "Parent batch cancellation stopped dispatch before Android SMS submission."
                )
            }
            // No Android SMS call has occurred. Record a definitive pre-submission
            // failure; only the controller may release the lease for retry/cancellation.
            safelyRecordConfirmedPreSubmission(
                work, "SENDING acceptance could not be confirmed; no SMS was submitted",
                controller, ledger, leaseTokens, gate
            )
            return GatewayCoordinatedDispatch.NotSent(
                "Controller SENDING acceptance could not be confirmed; no SMS was sent. Reconcile this lease before further work."
            )
            }
            // No Android SMS call has occurred. Ask the controller to cancel the
            // accepted-or-uncertain lease as a confirmed pre-send cancellation.
            safelyRecordConfirmedPreSubmission(work, "SENDING acceptance could not be confirmed; no SMS was submitted", controller, ledger, leaseTokens, gate)
            return GatewayCoordinatedDispatch.NotSent(
                "Controller SENDING acceptance could not be confirmed; no SMS was sent. Reconcile this lease before further work."
            )
        }

        val startedAt = Instant.now()
        val transactionId = UUID.randomUUID().toString()
        val transaction = try {
            gate.begin(
                transactionId = transactionId,
                jobId = work.jobId,
                attemptId = work.attemptId,
                canonicalDeviceId = work.canonicalDeviceId,
                queryProfile = work.queryProfile,
                startedAt = startedAt,
                responseTimeout = responseTimeout
            )
        } catch (failure: Exception) {
            safelyRecordConfirmedPreSubmission(work, "Local SMS channel was not safe to begin: ${failure.javaClass.simpleName}",
                controller, ledger, leaseTokens, gate)
            return GatewayCoordinatedDispatch.NotSent("SMS channel is not idle; controller attempt was marked ambiguous.")
        }

        try {
            val job = ledger.loadJob(work.jobId) ?: error("Durable claimed job is missing")
            val attempt = ledger.loadAttempts(work.jobId).firstOrNull { it.attemptId == work.attemptId }
                ?: error("Durable claimed attempt is missing")
            check(job.state == GatewayJobState.SENDING && attempt.state == GatewayAttemptState.SENDING) {
                "Durable job/attempt did not remain in SENDING"
            }
            ledger.saveJobAndAttempt(
                job,
                attempt.copy(
                    transactionId = transaction.transactionId,
                    sendStartedAt = startedAt.toString(),
                    responseDeadline = transaction.responseDeadline.toString(),
                    updatedAt = startedAt.toString()
                )
            )
        } catch (failure: Exception) {
            safelyRecordConfirmedPreSubmission(work, "Could not persist transaction before SMS submission",
                controller, ledger, leaseTokens, gate)
            return GatewayCoordinatedDispatch.NotSent("Durable transaction preparation failed; no SMS was sent.")
        }

        // Recheck the operator's opt-in at the last possible point. If it was
        // switched off after the controller entered SENDING, do not call Android.
        // The state is conservatively marked ambiguous because the server cannot
        // prove whether the irreversible send boundary was crossed.
        val stillEnabled = appContext.getSharedPreferences(
            GatewayForegroundService.PREFERENCES,
            Context.MODE_PRIVATE
        ).getBoolean(GatewayForegroundService.KEY_OUTBOUND_SMS_ENABLED, true)
        if (!stillEnabled) {
            safelyRecordConfirmedPreSubmission(
                work,
                "Operator disabled outbound SMS after SENDING was accepted; no Android SMS call was made.",
                controller, ledger, leaseTokens, gate
            )
            return GatewayCoordinatedDispatch.NotSent(
                "Outbound SMS was switched OFF before Android submission. The attempt remains protected for operator reconciliation."
            )
        }

        // Revalidate the exact controller attempt immediately before Android submission.
        // A Full-app batch cancellation must win over a still-running local dispatch.
        val latestControllerAttempt = runCatching {
            controller.fetchActiveAttempt(leaseTokens)
        }.getOrElse { failure ->
            safelyRecordConfirmedPreSubmission(
                work,
                "Could not revalidate controller authorization immediately before SMS submission: ${failure.javaClass.simpleName}",
                controller, ledger, leaseTokens, gate
            )
            return GatewayCoordinatedDispatch.NotSent(
                "Controller authorization could not be revalidated. No Android SMS call was made."
            )
        }
        if (latestControllerAttempt == null ||
            latestControllerAttempt.jobId != work.jobId ||
            latestControllerAttempt.attemptId != work.attemptId ||
            latestControllerAttempt.state != "SENDING" ||
            !latestControllerAttempt.localLeaseTokenAvailable
        ) {
            safelyRecordConfirmedPreSubmission(
                work,
                "Controller no longer reports the exact persisted SENDING attempt immediately before SMS submission.",
                controller, ledger, leaseTokens, gate
            )
            return GatewayCoordinatedDispatch.NotSent(
                "The exact controller SENDING authorization is no longer valid. No Android SMS call was made."
            )
        }
        if (latestControllerAttempt.batchCancellationRequested) {
            safelyRecordConfirmedPreSubmission(
                work, "Parent Hybrid batch was cancelled before Android SMS submission",
                controller, ledger, leaseTokens, gate
            )
            return GatewayCoordinatedDispatch.NotSent(
                "Parent batch cancellation stopped the request before Android SMS submission."
            )
        }

        val dispatchResult = runCatching {
            sender.sendQuery(
                selectedSubscriptionId = selectedSubscriptionId,
                canonicalDeviceId = work.canonicalDeviceId,
                sentResultIntent = GatewaySmsSender.createSendResultPendingIntent(appContext, work.attemptId),
                controllerAcceptedSending = true
            )
        }.getOrElse {
            GatewaySmsDispatchResult.Blocked("SMS preparation failed: ${it.javaClass.simpleName}")
        }

        return when (dispatchResult) {
            GatewaySmsDispatchResult.SubmittedToAndroid ->
                GatewayCoordinatedDispatch.Submitted(work.attemptId)
            is GatewaySmsDispatchResult.Blocked -> {
                if (dispatchResult.submissionMayHaveOccurred) {
                    safelyMarkAmbiguous(work, dispatchResult.reason, controller, ledger, leaseTokens, gate)
                } else {
                    safelyRecordConfirmedPreSubmission(work, dispatchResult.reason, controller, ledger, leaseTokens, gate)
                }
                GatewayCoordinatedDispatch.NotSent(dispatchResult.reason)
            }
        }
    }

    /** Replays the durable SMS_SENT callback outcome to the controller after process restart. */
    suspend fun reconcileSendCallback(
        jobId: String,
        attemptId: String,
        controller: GatewayWorkerControllerClient,
        ledger: SqliteSmsChannelStateStore,
        leaseTokens: AndroidGatewayLeaseTokenStore
    ) {
        val attempt = ledger.loadAttempts(jobId).firstOrNull { it.attemptId == attemptId }
            ?: throw IllegalStateException("Durable SMS attempt is unavailable")
        when (attempt.state) {
            GatewayAttemptState.AWAITING_REPLY -> {
                val sentAt = attempt.sentAt
                    ?: throw IllegalStateException("Successful SMS callback has no sent timestamp")
                controller.markAwaitingReply(jobId, attemptId, sentAt, ledger, leaseTokens)
            }
            GatewayAttemptState.SEND_FAILED -> {
                controller.markAmbiguous(
                    jobId, attemptId,
                    "Android SMS_SENT callback reported failure; operator reconciliation required",
                    ledger, leaseTokens
                )
            }
            else -> throw IllegalStateException(
                "No reconciliable SMS_SENT outcome is stored for this attempt (${attempt.state})"
            )
        }
    }

    /** Releases only after the controller durably confirms Android submission never began. */
    private suspend fun safelyRecordConfirmedPreSubmission(
        work: ClaimedGatewayWork,
        reason: String,
        controller: GatewayWorkerControllerClient,
        ledger: SqliteSmsChannelStateStore,
        leaseTokens: AndroidGatewayLeaseTokenStore,
        gate: GatewaySmsTransactionGate
    ) {
        val recorded = runCatching {
            controller.markNotSentBeforeSubmission(work.jobId, work.attemptId, reason.take(160), ledger, leaseTokens)
        }.isSuccess
        if (recorded) {
            runCatching { gate.releaseAfterConfirmedPreSubmission(work.attemptId, reason.take(160)) }
                .onFailure {
                    gate.quarantine("Controller recorded pre-submission failure but local channel could not be released safely: ${it.javaClass.simpleName}")
                }
            return
        }
        safelyQuarantineUncertainPreSubmission(work, reason, controller, ledger, leaseTokens, gate)
    }

    private suspend fun safelyQuarantineUncertainPreSubmission(
        work: ClaimedGatewayWork,
        reason: String,
        controller: GatewayWorkerControllerClient,
        ledger: SqliteSmsChannelStateStore,
        leaseTokens: AndroidGatewayLeaseTokenStore,
        gate: GatewaySmsTransactionGate
    ) {
        gate.quarantine("Pre-submission outcome could not be confirmed: $reason")
        runCatching {
            controller.markAmbiguous(work.jobId, work.attemptId, reason.take(160), ledger, leaseTokens)
        }
    }

    private suspend fun safelyMarkAmbiguous(
        work: ClaimedGatewayWork,
        reason: String,
        controller: GatewayWorkerControllerClient,
        ledger: SqliteSmsChannelStateStore,
        leaseTokens: AndroidGatewayLeaseTokenStore,
        gate: GatewaySmsTransactionGate
    ) {
        gate.quarantine(reason)
        runCatching {
            controller.markAmbiguous(work.jobId, work.attemptId, reason.take(160), ledger, leaseTokens)
        }
    }
}
