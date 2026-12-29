package com.aziitech.simregmonitor

import org.junit.Assert.*
import org.junit.Test

class SmsResponseCorrelationEngineTest {
    private fun request(id: Long, code: String, sentAt: Long) =
        SmsCorrelationRequest(id, "op-$id", code, "3030", sentAt)

    private fun response(id: Long, body: String, receivedAt: Long, sender: String = "3030") =
        SmsCorrelationResponse(id, sender, body, receivedAt)

    @Test fun explicitCodeSelectsItsOwnRequestNotTheCurrentlyActiveOne() {
        val requests = listOf(
            request(1, "GLO-GD-1111", 1_000),
            request(2, "GLO-GD-2222", 2_000)
        )
        val decision = SmsResponseCorrelationEngine.reconcile(
            response(10, "Device Code: GLO-GD-1111\nMTD SIMReg Count: 20", 3_000),
            requests
        )
        assertEquals(SmsCorrelationStatus.MATCHED, decision.status)
        assertEquals(1L, decision.request?.requestId)
    }

    @Test fun explicitPartnerTradeCodeCanIdentifyItsOwnSummaryRequest() {
        val decision = SmsResponseCorrelationEngine.reconcile(
            response(19, "Trade Code: ABC123\nMTD SIMReg Count: 20", 5_000),
            listOf(request(19, "ABC123", 4_000))
        )
        assertEquals(SmsCorrelationStatus.MATCHED, decision.status)
        assertEquals("ABC123", decision.request?.code)
    }

    @Test fun oneCandidateCanBeMatchedWithoutAnExplicitCode() {
        val decision = SmsResponseCorrelationEngine.reconcile(
            response(11, "MTD SIMReg Count: 20", 5_000),
            listOf(request(3, "GLO-GD-3333", 4_000))
        )
        assertEquals(SmsCorrelationStatus.MATCHED, decision.status)
        assertEquals(3L, decision.request?.requestId)
    }

    @Test fun multipleCandidatesWithoutExplicitCodeRemainAmbiguous() {
        val decision = SmsResponseCorrelationEngine.reconcile(
            response(12, "MTD SIMReg Count: 20", 5_000),
            listOf(request(4, "GLO-GD-4444", 4_000), request(5, "GLO-GD-5555", 4_500))
        )
        assertEquals(SmsCorrelationStatus.AMBIGUOUS, decision.status)
        assertNull(decision.request)
    }

    @Test fun repeatedRequestsForSameExplicitCodeRemainAmbiguous() {
        val decision = SmsResponseCorrelationEngine.reconcile(
            response(17, "Device Code: GLO-GD-1717\nMTD SIMReg Count: 20", 5_000),
            listOf(request(17, "GLO-GD-1717", 3_000), request(18, "GLO-GD-1717", 4_000))
        )
        assertEquals(SmsCorrelationStatus.AMBIGUOUS, decision.status)
        assertNull(decision.request)
    }

    @Test fun explicitCodeThatWasNotRequestedIsNeverAssignedToAnotherDevice() {
        val decision = SmsResponseCorrelationEngine.reconcile(
            response(13, "Device Code: GLO-GD-9999\nMTD SIMReg Count: 20", 5_000),
            listOf(request(6, "GLO-GD-6666", 4_000))
        )
        assertEquals(SmsCorrelationStatus.EXPLICIT_CODE_NOT_REQUESTED, decision.status)
        assertNull(decision.request)
    }

    @Test fun onlyExact3030SenderIsAccepted() {
        val decision = SmsResponseCorrelationEngine.reconcile(
            response(14, "MTD SIMReg Count: 20", 5_000, sender = "13030"),
            listOf(request(7, "GLO-GD-7777", 4_000))
        )
        assertEquals(SmsCorrelationStatus.WRONG_SENDER, decision.status)
    }

    @Test fun exact3030CountryCodeSenderFormIsAccepted() {
        val decision = SmsResponseCorrelationEngine.reconcile(
            response(20, "MTD SIMReg Count: 20", 5_000, sender = "+234 3030"),
            listOf(request(20, "GLO-GD-2020", 4_000))
        )
        assertEquals(SmsCorrelationStatus.MATCHED, decision.status)
    }

    @Test fun consumedResponseCannotBeUsedTwice() {
        val decision = SmsResponseCorrelationEngine.reconcile(
            response(15, "MTD SIMReg Count: 20", 5_000),
            listOf(request(8, "GLO-GD-8888", 4_000)),
            consumedResponseIds = setOf(15)
        )
        assertEquals(SmsCorrelationStatus.DUPLICATE, decision.status)
    }

    @Test fun responseOutsideTheWindowIsNotMatched() {
        val decision = SmsResponseCorrelationEngine.reconcile(
            response(16, "MTD SIMReg Count: 20", 700_000),
            listOf(request(9, "GLO-GD-9991", 1_000))
        )
        assertEquals(SmsCorrelationStatus.NO_CANDIDATE, decision.status)
    }


    @Test fun orderedSessionUsesSequenceToResolveReplyWithTwoCandidates() {
        val requests = listOf(request(1, "GLO-GD-1111", 1_000), request(2, "GLO-GD-2222", 2_000))
        val responses = listOf(
            response(101, "MTD SIMReg Count: 20", 2_500),
            response(102, "Device Code: GLO-GD-2222\\nMTD SIMReg Count: 21", 3_000)
        )
        val result = SmsResponseCorrelationEngine.reconcileOrderedSession(requests, responses)
        assertEquals(listOf(1L, 2L), result.matches.map { it.first.requestId })
        assertTrue(result.ambiguousResponseIds.isEmpty())
    }

    @Test fun orderedSessionLeavesMultiplePossibleAssignmentsAmbiguous() {
        val requests = listOf(request(1, "GLO-GD-1111", 1_000), request(2, "GLO-GD-2222", 1_100))
        val result = SmsResponseCorrelationEngine.reconcileOrderedSession(
            requests, listOf(response(201, "MTD SIMReg Count: 20", 2_000))
        )
        assertTrue(result.matches.isEmpty())
        assertEquals(setOf(201L), result.ambiguousResponseIds)
    }

    @Test fun orderedSessionDoesNotShiftReplyAcrossUnresolvedGap() {
        val requests = listOf(
            request(1, "GLO-GD-1111", 1_000),
            request(2, "GLO-GD-2222", 10_000),
            request(3, "GLO-GD-3333", 20_000)
        )
        val responses = listOf(
            response(301, "Device Code: GLO-GD-1111\\nMTD SIMReg Count: 20", 2_000),
            response(302, "MTD SIMReg Count: 22", 21_000)
        )
        val result = SmsResponseCorrelationEngine.reconcileOrderedSession(requests, responses)
        assertEquals(listOf(1L), result.matches.map { it.first.requestId })
        assertEquals(setOf(302L), result.ambiguousResponseIds)
    }

    @Test fun orderedSessionRejectsResponseBeforeSessionRequest() {
        val result = SmsResponseCorrelationEngine.reconcileOrderedSession(
            listOf(request(1, "GLO-GD-1111", 5_000)),
            listOf(response(401, "MTD SIMReg Count: 20", 4_999))
        )
        assertTrue(result.matches.isEmpty())
        assertEquals(setOf(401L), result.unmatchedResponseIds)
    }

    @Test fun questionablePauseBlocksOnlyNewSendsForFourMinutes() {
        val policy = SmsQuestionablePausePolicy()
        val start = 10_000L
        val until = policy.pauseNewSends(start)
        assertEquals(start + 240_000L, until)
        assertFalse(policy.canStartNewSend(start + 239_999L))
        assertEquals(1L, policy.remainingPauseMs(start + 239_999L))
        assertTrue(policy.canStartNewSend(until))
    }

    @Test fun persistedPauseIsHonouredByANewPolicyInstance() {
        val policy = SmsQuestionablePausePolicy(initialPausedUntil = 250_000L)
        assertFalse(policy.canStartNewSend(249_999L))
        assertTrue(policy.canStartNewSend(250_000L))
    }

    @Test fun repeatedQuestionableEventExtendsRatherThanShortensPause() {
        val policy = SmsQuestionablePausePolicy()
        policy.pauseNewSends(10_000L)
        val secondUntil = policy.pauseNewSends(20_000L)
        assertEquals(260_000L, secondUntil)
    }
}
