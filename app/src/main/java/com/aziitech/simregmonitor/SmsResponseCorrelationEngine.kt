package com.aziitech.simregmonitor

/**
 * Conservative correlation for independent 3030 SMS events.
 *
 * This policy intentionally contains no cascade state, queue progression,
 * automatic retry, or "next device" behavior. Ambiguous responses stay
 * unresolved rather than being assigned to whichever device is currently active.
 */
data class SmsCorrelationRequest(
    val requestId: Long,
    val operationId: String,
    val code: String,
    val destination: String,
    val sentAt: Long,
    val attempt: Int = 1
)

data class SmsCorrelationResponse(
    val responseId: Long,
    val sender: String,
    val body: String,
    val receivedAt: Long
)

enum class SmsCorrelationStatus {
    MATCHED,
    DUPLICATE,
    WRONG_SENDER,
    EXPLICIT_CODE_NOT_REQUESTED,
    NO_CANDIDATE,
    AMBIGUOUS
}

data class SmsCorrelationDecision(
    val status: SmsCorrelationStatus,
    val request: SmsCorrelationRequest? = null,
    val explicitCode: String? = null,
    val candidateRequestIds: List<Long> = emptyList(),
    val reason: String
)

object SmsResponseCorrelationEngine {
    const val SERVICE_NUMBER = "3030"
    const val DEFAULT_RESPONSE_WINDOW_MS = 10 * 60 * 1000L

    fun reconcile(
        response: SmsCorrelationResponse,
        requests: List<SmsCorrelationRequest>,
        consumedResponseIds: Set<Long> = emptySet(),
        responseWindowMs: Long = DEFAULT_RESPONSE_WINDOW_MS
    ): SmsCorrelationDecision {
        if (response.responseId in consumedResponseIds) {
            return SmsCorrelationDecision(
                SmsCorrelationStatus.DUPLICATE,
                reason = "This inbound SMS has already been consumed by a prior reconciliation."
            )
        }

        if (!isServiceSender(response.sender)) {
            return SmsCorrelationDecision(
                SmsCorrelationStatus.WRONG_SENDER,
                reason = "The sender is not exactly the 3030 service number."
            )
        }

        val explicitCode = SmsParser.extractCode(response.body)
        val eligible = requests.filter { request ->
            digits(request.destination) == SERVICE_NUMBER &&
                response.receivedAt >= request.sentAt &&
                response.receivedAt - request.sentAt <= responseWindowMs
        }

        if (explicitCode != null) {
            val matching = eligible.filter {
                it.code.trim().equals(explicitCode.trim(), ignoreCase = true)
            }
            if (matching.isEmpty()) {
                return SmsCorrelationDecision(
                    SmsCorrelationStatus.EXPLICIT_CODE_NOT_REQUESTED,
                    explicitCode = explicitCode,
                    candidateRequestIds = eligible.map { it.requestId },
                    reason = "The response names $explicitCode, but no eligible 3030 request for that code exists."
                )
            }
            if (matching.size != 1) {
                return SmsCorrelationDecision(
                    SmsCorrelationStatus.AMBIGUOUS,
                    explicitCode = explicitCode,
                    candidateRequestIds = matching.map { it.requestId },
                    reason = "More than one request for the explicit device code remains eligible; time proximity alone is not enough to guess which attempt received the reply."
                )
            }
            return SmsCorrelationDecision(
                SmsCorrelationStatus.MATCHED,
                request = matching.single(),
                explicitCode = explicitCode,
                candidateRequestIds = matching.map { it.requestId },
                reason = "The explicit device code identifies exactly one eligible 3030 request."
            )
        }

        return when (eligible.size) {
            0 -> SmsCorrelationDecision(
                SmsCorrelationStatus.NO_CANDIDATE,
                reason = "No 3030 request falls within the response time window."
            )
            1 -> SmsCorrelationDecision(
                SmsCorrelationStatus.MATCHED,
                request = eligible.single(),
                candidateRequestIds = eligible.map { it.requestId },
                reason = "Only one 3030 request is eligible and the response contains no conflicting device code."
            )
            else -> SmsCorrelationDecision(
                SmsCorrelationStatus.AMBIGUOUS,
                candidateRequestIds = eligible.map { it.requestId },
                reason = "The response has no explicit device code and more than one request could own it; no assignment was made."
            )
        }
    }

    fun isServiceSender(value: String): Boolean =
        digits(value) in setOf(SERVICE_NUMBER, "2343030")

    private fun digits(value: String): String = value.filter(Char::isDigit)
}

/**
 * A questionable result pauses only future sends. It does not cancel or discard
 * outstanding requests and it does not enqueue or auto-start any device.
 */
class SmsQuestionablePausePolicy(
    private val pauseDurationMs: Long = 4 * 60 * 1000L,
    initialPausedUntil: Long = 0L
) {
    @Volatile private var pausedUntil: Long = initialPausedUntil.coerceAtLeast(0L)

    init {
        require(pauseDurationMs > 0L) { "Pause duration must be positive." }
    }

    @Synchronized
    fun pauseNewSends(now: Long): Long {
        pausedUntil = maxOf(pausedUntil, now + pauseDurationMs)
        return pausedUntil
    }

    @Synchronized
    fun canStartNewSend(now: Long): Boolean = now >= pausedUntil

    @Synchronized
    fun remainingPauseMs(now: Long): Long = (pausedUntil - now).coerceAtLeast(0L)
}
