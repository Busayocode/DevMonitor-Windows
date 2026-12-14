package com.aziitech.devmonitor.gateway.worker

/**
 * Pure guard for an operator cancellation request.
 *
 * This policy does not mutate local state or call the controller. In particular,
 * a sent SMS cannot be recalled. Cancellation only stops future work; the exact
 * in-flight attempt remains active until its reply or timeout is safely resolved.
 */
enum class GatewayCancellationDecision {
    CANCEL_BEFORE_SEND,
    KEEP_IN_FLIGHT_FOR_REPLY,
    BLOCK_AND_QUARANTINE
}

data class GatewayCancellationSnapshot(
    val controllerState: String,
    val localJobState: String,
    val localAttemptState: String,
    val transactionId: String?,
    val sendStartedAt: String?,
    val sentAt: String?
)

object GatewayCancellationPolicy {
    fun assess(snapshot: GatewayCancellationSnapshot): GatewayCancellationDecision {
        val controller = snapshot.controllerState.uppercase()
        val job = snapshot.localJobState.uppercase()
        val attempt = snapshot.localAttemptState.uppercase()

        if (controller == "LEASED" && job == "LEASED" && attempt == "LEASED" &&
            snapshot.transactionId == null &&
            snapshot.sendStartedAt == null &&
            snapshot.sentAt == null
        ) {
            return GatewayCancellationDecision.CANCEL_BEFORE_SEND
        }

        if (controller == "AWAITING_REPLY" && job == "AWAITING_REPLY" &&
            attempt == "AWAITING_REPLY" &&
            !snapshot.transactionId.isNullOrBlank() &&
            !snapshot.sendStartedAt.isNullOrBlank() &&
            !snapshot.sentAt.isNullOrBlank()
        ) {
            return GatewayCancellationDecision.KEEP_IN_FLIGHT_FOR_REPLY
        }

        // SENDING without a confirmed callback, mismatched states, missing
        // attempt evidence and already ambiguous work must never be released.
        return GatewayCancellationDecision.BLOCK_AND_QUARANTINE
    }
}
