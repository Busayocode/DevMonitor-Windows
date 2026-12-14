package com.aziitech.devmonitor.gateway.worker

import com.aziitech.devmonitor.gateway.GatewayWorkerControllerClient
import com.aziitech.devmonitor.gateway.GatewayControllerHttpException
import org.json.JSONObject
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

data class GatewayInboxProcessingSummary(
    val scanned: Int,
    val acceptedPendingController: Int,
    val unassigned: Int,
    val duplicates: Int
)

/**
 * Explicit processing step for the durable 3030 inbox.
 *
 * This class is intentionally not invoked by the SMS BroadcastReceiver. The
 * worker must call it only after it has restored the durable per-phone channel
 * gate and configured a reviewed post-reply quiet period. Accepted results are
 * staged locally first. Controller result submission is a separate guarded step; this class never starts sends.
 */
class Gateway3030InboxProcessor(
    private val inbox: GatewayInboundSmsStore,
    private val gate: GatewaySmsTransactionGate
) {
    fun processUnassigned(limit: Int = 50): GatewayInboxProcessingSummary {
        var accepted = 0
        var unassigned = 0
        var duplicates = 0
        val rows = inbox.loadUnassigned(limit)
        rows.forEach { row ->
            val receivedAt = runCatching { Instant.ofEpochMilli(row.receivedAtMillis) }
                .getOrElse {
                    inbox.markDecision(row.fingerprint, "UNASSIGNED_INVALID", "Invalid receive timestamp")
                    unassigned++
                    return@forEach
                }
            // Do not parse or normalize the 3030 business message here. Correlate
            // the untouched body to the active attempt and forward it verbatim.
            when (val decision = gate.on3030Message(row.fingerprint, receivedAt, row.body)) {
                is InboundSmsDecision.Accepted -> {
                    val staged = inbox.stageAccepted(
                        fingerprint = row.fingerprint,
                        jobId = decision.transaction.jobId,
                        attemptId = decision.transaction.attemptId,
                        normalizedPayload = row.body
                    )
                    if (staged) {
                        accepted++
                    } else {
                        gate.quarantine("3030 reply was correlated but could not be durably staged")
                        inbox.markDecision(row.fingerprint, "QUARANTINED", "Could not persist raw reply and attempt identity")
                        unassigned++
                    }
                }
                is InboundSmsDecision.Unassigned -> {
                    val state = when {
                        decision.reason.contains("quarantin", ignoreCase = true) ||
                            gate.state(receivedAt) == SmsChannelState.QUARANTINED -> "QUARANTINED"
                        decision.reason.contains("drain", ignoreCase = true) -> "UNASSIGNED_DRAINING"
                        decision.reason.contains("deadline", ignoreCase = true) -> "UNASSIGNED_LATE"
                        else -> "UNASSIGNED_NO_TRANSACTION"
                    }
                    inbox.markDecision(row.fingerprint, state, decision.reason)
                    unassigned++
                }
                InboundSmsDecision.Duplicate -> {
                    inbox.markDecision(row.fingerprint, "DUPLICATE", "Fingerprint already seen by transaction gate")
                    duplicates++
                }
            }
        }
        return GatewayInboxProcessingSummary(rows.size, accepted, unassigned, duplicates)
    }

    /**
     * Transport only the original 3030 text and its exact attempt identity.
     * Full DevMonitor parses the raw message after fetching the shared result.
     */
    suspend fun submitAcceptedPending(
        controller: GatewayWorkerControllerClient,
        ledger: SqliteSmsChannelStateStore,
        leaseTokens: AndroidGatewayLeaseTokenStore,
        limit: Int = 20
    ): Int {
        var submitted = 0
        inbox.loadPendingController(limit).forEach { row ->
            val jobId = row.matchedJobId
            val attemptId = row.matchedAttemptId
            if (jobId.isNullOrBlank() || attemptId.isNullOrBlank()) {
                inbox.markSubmissionUncertain(row.fingerprint, "Raw inbox row is missing its durable job/attempt identity")
                gate.quarantine("3030 inbox correlation metadata is incomplete")
                return@forEach
            }
            if (row.body.isBlank() || row.normalizedPayload != row.body) {
                inbox.markSubmissionUncertain(row.fingerprint, "Raw 3030 message changed after correlation")
                gate.quarantine("3030 raw message changed after correlation")
                return@forEach
            }
            val attempt = ledger.loadAttempts(jobId).firstOrNull { it.attemptId == attemptId }
            if (attempt?.state == GatewayAttemptState.COMPLETED) {
                // The controller POST was acknowledged and the local ledger was saved,
                // but the process may have stopped before the inbox row was marked submitted.
                inbox.markDecision(
                    row.fingerprint,
                    "SUBMITTED_TO_CONTROLLER",
                    "Local durable attempt already records controller acknowledgement; no replay required"
                )
                submitted++
                return@forEach
            }
            if (attempt == null || attempt.state != GatewayAttemptState.AWAITING_REPLY) {
                inbox.markSubmissionUncertain(row.fingerprint, "Matching durable attempt is missing or no longer awaiting a reply")
                gate.quarantine("3030 reply does not match an awaiting durable attempt")
                return@forEach
            }

            val receivedAt = Instant.ofEpochMilli(row.receivedAtMillis)
            val checkedAt = runCatching { Instant.parse(attempt.sentAt) }.getOrNull()
                ?: runCatching { Instant.parse(attempt.sendStartedAt) }.getOrNull()
                ?: receivedAt
            val businessDate = receivedAt.atZone(ZoneId.of("Africa/Lagos")).toLocalDate().toString()
            val values = JSONObject().put("rawMessage", row.body)
            if (!inbox.markSubmissionStarted(row.fingerprint)) {
                gate.quarantine("Could not persist controller-submission intent before network request")
                return@forEach
            }
            try {
                controller.submitResult(
                    jobId = jobId,
                    attemptId = attemptId,
                    leaseTokenStore = leaseTokens,
                    ledger = ledger,
                    businessDate = businessDate,
                    checkedAt = checkedAt.toString(),
                    receivedAt = receivedAt.toString(),
                    values = values,
                    parserVersion = "raw-3030-transport-v1"
                )
                inbox.markDecision(row.fingerprint, "SUBMITTED_TO_CONTROLLER", "Original 3030 message transported for Full-app parsing; attempt $attemptId")
                submitted++
            } catch (failure: GatewayControllerHttpException) {
                if (failure.statusCode == 408 || failure.statusCode == 425 || failure.statusCode == 429 || failure.statusCode >= 500) {
                    inbox.markSubmissionRetryPending(
                        row.fingerprint,
                        "Controller returned HTTP ${failure.statusCode}; exact attempt-bound result will be retried idempotently"
                    )
                } else {
                    inbox.markSubmissionUncertain(
                        row.fingerprint,
                        "Controller definitively rejected the correlated reply (HTTP ${failure.statusCode}); operator reconciliation required"
                    )
                    gate.quarantine("3030 raw-message submission was rejected by the controller; operator reconciliation required")
                }
            } catch (failure: IOException) {
                inbox.markSubmissionRetryPending(
                    row.fingerprint,
                    "No controller response was received (${failure.javaClass.simpleName}); exact attempt-bound result will be retried idempotently"
                )
            } catch (failure: Exception) {
                inbox.markSubmissionUncertain(
                    row.fingerprint,
                    "Controller result could not be reconciled locally (${failure.javaClass.simpleName}); operator reconciliation required"
                )
                gate.quarantine("3030 raw-message submission could not be reconciled locally; operator review required")
            }
        }
        return submitted
    }

}
