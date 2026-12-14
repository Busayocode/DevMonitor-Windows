package com.aziitech.devmonitor.gateway.worker

import java.time.Duration
import java.time.Instant

enum class SmsChannelState { IDLE, ACTIVE, DRAINING, CANCELLATION_COOLDOWN, QUARANTINED }

data class SmsTransaction(
    val transactionId: String,
    val jobId: String,
    val attemptId: String,
    val canonicalDeviceId: String,
    val queryProfile: String,
    val startedAt: Instant,
    val responseDeadline: Instant
)

data class SmsChannelSnapshot(
    val state: SmsChannelState = SmsChannelState.IDLE,
    val transaction: SmsTransaction? = null,
    val drainUntil: Instant? = null,
    val cancellationCooldownUntil: Instant? = null,
    val seenMessageFingerprints: Set<String> = emptySet(),
    val lastResolutionNote: String? = null,
    val cancellationRequestedAt: Instant? = null
)

interface SmsChannelStateStore {
    fun load(): SmsChannelSnapshot
    fun save(snapshot: SmsChannelSnapshot)
}

/** Test adapter only. Android production must supply a durable, atomic store. */
class InMemorySmsChannelStateStore(initial: SmsChannelSnapshot = SmsChannelSnapshot()) :
    SmsChannelStateStore {
    private var value = initial
    @Synchronized override fun load(): SmsChannelSnapshot = value
    @Synchronized override fun save(snapshot: SmsChannelSnapshot) { value = snapshot }
}

sealed interface InboundSmsDecision {
    data class Accepted(val transaction: SmsTransaction, val normalizedPayload: String) : InboundSmsDecision
    data class Unassigned(val reason: String) : InboundSmsDecision
    data object Duplicate : InboundSmsDecision
}

class GatewaySmsTransactionGate(
    private val store: SmsChannelStateStore,
    private val postReplyQuietPeriod: Duration
) {
    companion object {
        private val DEFAULT_CANCELLATION_COOLDOWN: Duration = Duration.ofMinutes(4)
    }

    init {
        require(!postReplyQuietPeriod.isNegative) {
            "Post-reply quiet period cannot be negative"
        }
    }

    @Synchronized
    fun begin(
        transactionId: String,
        jobId: String,
        attemptId: String,
        canonicalDeviceId: String,
        queryProfile: String,
        startedAt: Instant,
        responseTimeout: Duration
    ): SmsTransaction {
        require(transactionId.isNotBlank() && jobId.isNotBlank() && attemptId.isNotBlank())
        require(canonicalDeviceId.isNotBlank() && queryProfile.isNotBlank())
        require(!responseTimeout.isNegative && !responseTimeout.isZero)
        val current = store.load()
        val ready = when (current.state) {
            SmsChannelState.IDLE -> true
            SmsChannelState.DRAINING -> current.drainUntil?.let { !startedAt.isBefore(it) } == true
            SmsChannelState.CANCELLATION_COOLDOWN ->
                current.cancellationCooldownUntil?.let { !startedAt.isBefore(it) } == true
            else -> false
        }
        check(ready) { "SMS channel is ${current.state}; a new 3030 request is not safe" }

        val transaction = SmsTransaction(
            transactionId, jobId, attemptId, canonicalDeviceId, queryProfile,
            startedAt, startedAt.plus(responseTimeout)
        )
        store.save(current.copy(
            state = SmsChannelState.ACTIVE,
            transaction = transaction,
            drainUntil = null,
            cancellationCooldownUntil = null,
            lastResolutionNote = null,
            cancellationRequestedAt = null
        ))
        return transaction
    }


    /**
     * Records cancellation after a confirmed SMS_SENT callback without discarding
     * the in-flight transaction. The original reply window must finish safely;
     * the controller enforces the separate two-minute inter-user quiet interval.
     */
    @Synchronized
    fun recordCancellationAfterSubmission(
        attemptId: String,
        now: Instant,
        androidSubmissionSucceeded: Boolean
    ): Boolean {
        require(attemptId.isNotBlank())
        if (!androidSubmissionSucceeded) return false
        val current = store.load()
        val tx = current.transaction ?: return false
        if (current.state != SmsChannelState.ACTIVE || tx.attemptId != attemptId) return false
        store.save(current.copy(
            cancellationCooldownUntil = current.cancellationCooldownUntil?.let { maxOf(it, now.plus(DEFAULT_CANCELLATION_COOLDOWN)) }
                ?: now.plus(DEFAULT_CANCELLATION_COOLDOWN),
            cancellationRequestedAt = now,
            lastResolutionNote = "Cancellation after confirmed SMS submission; the original reply remains correlated while the four-minute safety cooldown is retained."
        ))
        return true
    }

    /** Apply the controller's authoritative cancellation result to the durable local gate. */
    @Synchronized
    fun applyControllerCancellation(
        attemptId: String,
        outcome: String,
        cooldownUntil: Instant?,
        now: Instant = Instant.now()
    ) {
        require(attemptId.isNotBlank())
        val current = store.load()
        when (outcome) {
            "CANCELLED_BEFORE_SEND" -> {
                val active = current.transaction
                check(active == null || active.attemptId == attemptId) {
                    "A different local SMS attempt is active; cancellation result cannot be applied"
                }
                store.save(current.copy(
                    state = SmsChannelState.IDLE,
                    transaction = null,
                    drainUntil = null,
                    cancellationCooldownUntil = null,
                    cancellationRequestedAt = null,
                    lastResolutionNote = "Cancelled before SMS transmission; no reply is outstanding."
                ))
            }
            "CANCEL_REQUESTED_IN_FLIGHT", "CANCELLED_AFTER_SEND" -> {
                val active = current.transaction
                check(active != null && active.attemptId == attemptId &&
                    current.state in setOf(SmsChannelState.ACTIVE, SmsChannelState.CANCELLATION_COOLDOWN)
                ) {
                    "The original in-flight SMS transaction is not present; refusing to clear its safety state"
                }
                val deadline = cooldownUntil
                    ?: throw IllegalStateException("Controller did not provide the shared cancellation safety deadline")
                val effectiveDeadline = current.cancellationCooldownUntil?.let { maxOf(it, deadline) } ?: deadline
                // Keep the original attempt ACTIVE so a delayed 3030 reply can
                // still be correlated to it. The separate safety deadline is
                // retained and becomes the drain deadline after that reply.
                store.save(current.copy(
                    state = SmsChannelState.ACTIVE,
                    cancellationCooldownUntil = effectiveDeadline,
                    cancellationRequestedAt = current.cancellationRequestedAt ?: now,
                    lastResolutionNote = "Cancellation after confirmed SMS submission; original transaction retained, four-minute safety cooldown active, and replies during cooldown remain unassigned."
                ))
            }
            "BLOCKED_QUARANTINED" -> quarantine(
                "Controller blocked cancellation because SMS transmission state is uncertain"
            )
            else -> throw IllegalStateException("Unknown controller cancellation outcome")
        }
    }

    /** Call only for a newly observed SMS from the verified 3030 sender. */
    @Synchronized
    fun on3030Message(
        messageFingerprint: String,
        receivedAt: Instant,
        normalizedPayload: String
    ): InboundSmsDecision {
        require(messageFingerprint.isNotBlank())
        val current = store.load()
        if (messageFingerprint in current.seenMessageFingerprints) return InboundSmsDecision.Duplicate

        val seen = current.seenMessageFingerprints + messageFingerprint
        return when (current.state) {
            SmsChannelState.ACTIVE -> {
                val tx = current.transaction
                    ?: error("ACTIVE channel has no persisted transaction")
                if (receivedAt.isBefore(tx.startedAt)) {
                    store.save(current.copy(seenMessageFingerprints = seen))
                    InboundSmsDecision.Unassigned("Message timestamp predates the active request")
                } else if (receivedAt.isAfter(tx.responseDeadline)) {
                    store.save(current.copy(
                        state = SmsChannelState.QUARANTINED,
                        seenMessageFingerprints = seen
                    ))
                    InboundSmsDecision.Unassigned("Reply arrived after the response deadline; channel quarantined")
                } else if (normalizedPayload.isBlank()) {
                    store.save(current.copy(seenMessageFingerprints = seen))
                    InboundSmsDecision.Unassigned("Message did not produce a valid normalized 3030 result")
                } else {
                    val naturalDrainUntil = receivedAt.plus(postReplyQuietPeriod)
                    val effectiveDrainUntil = current.cancellationCooldownUntil?.let { maxOf(naturalDrainUntil, it) }
                        ?: naturalDrainUntil
                    store.save(current.copy(
                        state = SmsChannelState.DRAINING,
                        drainUntil = effectiveDrainUntil,
                        cancellationRequestedAt = null,
                        seenMessageFingerprints = seen
                    ))
                    InboundSmsDecision.Accepted(tx, normalizedPayload)
                }
            }
            SmsChannelState.DRAINING -> {
                val naturalDrainUntil = receivedAt.plus(postReplyQuietPeriod)
                val effectiveDrainUntil = listOfNotNull(current.drainUntil, current.cancellationCooldownUntil, naturalDrainUntil).maxOrNull()
                store.save(current.copy(
                    drainUntil = effectiveDrainUntil,
                    seenMessageFingerprints = seen
                ))
                InboundSmsDecision.Unassigned("Message arrived during the post-reply drain window")
            }
            SmsChannelState.CANCELLATION_COOLDOWN -> {
                store.save(current.copy(seenMessageFingerprints = seen))
                InboundSmsDecision.Unassigned("Reply arrived during cancellation cooldown; previous attempt is not assigned")
            }
            SmsChannelState.QUARANTINED ->
                InboundSmsDecision.Unassigned("Channel is quarantined; operator resolution is required")
            SmsChannelState.IDLE -> {
                store.save(current.copy(seenMessageFingerprints = seen))
                InboundSmsDecision.Unassigned("No active 3030 transaction")
            }
        }
    }

    @Synchronized
    fun markTimedOut(now: Instant): Boolean {
        val current = store.load()
        if (current.state != SmsChannelState.ACTIVE) return false
        val tx = current.transaction ?: return false
        if (now.isBefore(tx.responseDeadline)) return false
        store.save(current.copy(state = SmsChannelState.QUARANTINED))
        return true
    }


    /**
     * Releases only the matching active transaction after the controller confirms
     * that Android's SMS API was never invoked.
     */
    @Synchronized
    fun releaseAfterConfirmedPreSubmission(attemptId: String, resolutionNote: String) {
        require(attemptId.isNotBlank() && resolutionNote.isNotBlank())
        val current = store.load()
        if (current.state == SmsChannelState.IDLE && current.transaction == null) {
            store.save(current.copy(lastResolutionNote = resolutionNote.take(240)))
            return
        }
        val tx = current.transaction
        check(current.state == SmsChannelState.ACTIVE && tx?.attemptId == attemptId) {
            "Only the matching active pre-submission transaction can be released"
        }
        store.save(current.copy(
            state = SmsChannelState.IDLE,
            transaction = null,
            drainUntil = null,
            cancellationCooldownUntil = null,
            cancellationRequestedAt = null,
            lastResolutionNote = resolutionNote.take(240)
        ))
    }

    /** Permanently blocks the channel after a pre-send or send-result uncertainty. */
    @Synchronized
    fun quarantine(reason: String) {
        require(reason.isNotBlank())
        val current = store.load()
        store.save(current.copy(
            state = SmsChannelState.QUARANTINED,
            lastResolutionNote = "Automatic safety quarantine: ${reason.take(180)}"
        ))
    }

    /**
     * Clears only the matching local timeout quarantine after the controller has
     * acknowledged the exact attempt's reply. This is not an operator override.
     */
    @Synchronized
    fun resolveQuarantineAfterVerifiedReply(
        attemptId: String,
        resolutionNote: String,
        controllerConfirmedCompletion: Boolean
    ): Boolean {
        require(attemptId.isNotBlank() && resolutionNote.isNotBlank())
        if (!controllerConfirmedCompletion) return false
        val current = store.load()
        val active = current.transaction ?: return false
        if (current.state != SmsChannelState.QUARANTINED || active.attemptId != attemptId) return false
        store.save(current.copy(
            state = SmsChannelState.IDLE,
            transaction = null,
            drainUntil = null,
            cancellationCooldownUntil = null,
            cancellationRequestedAt = null,
            lastResolutionNote = "Controller-confirmed reply for $attemptId: ${resolutionNote.take(180)}"
        ))
        return true
    }

    @Synchronized
    fun resolveQuarantineByOperator(
        operatorId: String,
        resolutionNote: String,
        confirmedInboxDrained: Boolean
    ) {
        val current = store.load()
        check(current.state == SmsChannelState.QUARANTINED) { "Channel is not quarantined" }
        require(operatorId.isNotBlank() && resolutionNote.isNotBlank())
        check(confirmedInboxDrained) {
            "Operator must explicitly confirm the 3030 inbox/transaction was reviewed and drained"
        }
        store.save(current.copy(
            state = SmsChannelState.IDLE,
            transaction = null,
            drainUntil = null,
            cancellationCooldownUntil = null,
            cancellationRequestedAt = null,
            lastResolutionNote = "$operatorId: $resolutionNote"
        ))
    }

    @Synchronized
    fun state(now: Instant): SmsChannelState {
        val current = store.load()
        return when (current.state) {
            SmsChannelState.DRAINING ->
                if (current.drainUntil?.let { !now.isBefore(it) } == true) SmsChannelState.IDLE else current.state
            SmsChannelState.CANCELLATION_COOLDOWN ->
                if (current.cancellationCooldownUntil?.let { !now.isBefore(it) } == true) SmsChannelState.IDLE else current.state
            else -> current.state
        }
    }
}
