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

    data class OrderedSessionResult(
        val matches: List<Pair<SmsCorrelationRequest, SmsCorrelationResponse>>,
        val ambiguousResponseIds: Set<Long>,
        val unmatchedResponseIds: Set<Long>
    )

    /** Return only pairs present in every maximum-cardinality monotonic matching. */
    fun reconcileOrderedSession(
        requests: List<SmsCorrelationRequest>,
        responses: List<SmsCorrelationResponse>,
        responseWindowMs: Long = DEFAULT_RESPONSE_WINDOW_MS
    ): OrderedSessionResult {
        val rs = requests.sortedWith(compareBy<SmsCorrelationRequest> { it.sentAt }.thenBy { it.requestId })
        val ss = responses.sortedWith(compareBy<SmsCorrelationResponse> { it.receivedAt }.thenBy { it.responseId })
        val edges = Array(ss.size) { i ->
            val response = ss[i]
            val explicit = SmsParser.extractCode(response.body)
            if (!isServiceSender(response.sender)) emptySet<Int>() else rs.indices.filterTo(mutableSetOf()) { j ->
                val request = rs[j]
                digits(request.destination) == SERVICE_NUMBER &&
                    response.receivedAt >= request.sentAt &&
                    response.receivedAt - request.sentAt <= responseWindowMs &&
                    (explicit == null || request.code.trim().equals(explicit.trim(), ignoreCase = true))
            }
        }
        fun optimum(skipI: Int = -1, skipJ: Int = -1): Int {
            val dp = Array(ss.size + 1) { IntArray(rs.size + 1) }
            for (i in 1..ss.size) for (j in 1..rs.size) {
                var best = maxOf(dp[i - 1][j], dp[i][j - 1])
                if (!(i - 1 == skipI && j - 1 == skipJ) && j - 1 in edges[i - 1])
                    best = maxOf(best, dp[i - 1][j - 1] + 1)
                dp[i][j] = best
            }
            return dp[ss.size][rs.size]
        }
        val maxPairs = optimum()
        val forced = mutableListOf<Pair<Int, Int>>()
        for (i in ss.indices) for (j in edges[i]) {
            if (optimum(i, j) < maxPairs) forced += i to j
        }
        val matched = forced.map { it.first }.toSet()
        return OrderedSessionResult(
            forced.map { (i, j) -> rs[j] to ss[i] },
            ss.indices.filter { it !in matched && edges[it].isNotEmpty() }.map { ss[it].responseId }.toSet(),
            ss.indices.filter { it !in matched && edges[it].isEmpty() }.map { ss[it].responseId }.toSet()
        )
    }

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
