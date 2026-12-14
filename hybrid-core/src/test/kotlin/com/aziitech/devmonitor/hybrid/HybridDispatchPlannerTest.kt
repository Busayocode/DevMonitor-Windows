package com.aziitech.devmonitor.hybrid

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class HybridDispatchPlannerTest {
    @Test fun initialPlanDistributesEvenlyAndPreservesDeviceOrder() {
        val plan = HybridDispatchPlanner.initialPlan(
            listOf("COMP-1", "COMP-2", "PART-1", "PART-2", "PART-3"),
            listOf(
                HybridWorker("local", HybridWorkerKind.LOCAL),
                HybridWorker("g1", HybridWorkerKind.GATEWAY),
                HybridWorker("g2", HybridWorkerKind.GATEWAY)
            )
        )
        assertEquals(listOf("COMP-1", "COMP-2", "PART-1", "PART-2", "PART-3"), plan.map { it.deviceId })
        assertEquals(listOf("local", "g1", "g2", "local", "g1"), plan.map { it.workerId })
    }

    @Test fun moveOnlyMovesUnstartedWork() {
        val input = listOf(
            HybridAssignment("D1", "g1"),
            HybridAssignment("D2", "g1", HybridDeviceState.IN_FLIGHT),
            HybridAssignment("D3", "g1", HybridDeviceState.COMPLETED)
        )
        val moved = HybridDispatchPlanner.moveUnstarted(input, "g1", "g2")
        assertEquals("g2", moved[0].workerId)
        assertEquals("g1", moved[1].workerId)
        assertEquals("g1", moved[2].workerId)
    }

    @Test fun workerFailureReassignsOnlyUnstartedWorkToLeastLoadedWorker() {
        val input = listOf(
            HybridAssignment("D1", "g1"),
            HybridAssignment("D2", "g1", HybridDeviceState.IN_FLIGHT),
            HybridAssignment("D3", "g1"),
            HybridAssignment("D4", "g2", HybridDeviceState.IN_FLIGHT)
        )
        val result = HybridDispatchPlanner.reassignUnstarted(
            input, "g1",
            listOf(
                HybridWorker("g1", HybridWorkerKind.GATEWAY),
                HybridWorker("g2", HybridWorkerKind.GATEWAY),
                HybridWorker("local", HybridWorkerKind.LOCAL)
            )
        )
        assertEquals("local", result[0].workerId)
        assertEquals("g1", result[1].workerId)
        assertEquals("g2", result[2].workerId)
        assertEquals("g2", result[3].workerId)
    }

    @Test fun cancellationDoesNotFreeInflightSms() {
        val input = listOf(
            HybridAssignment("D1", "g1"),
            HybridAssignment("D2", "g1", HybridDeviceState.IN_FLIGHT),
            HybridAssignment("D3", "local", HybridDeviceState.COMPLETED)
        )
        val result = HybridDispatchPlanner.cancelUnstartedOperation(input)
        assertEquals(HybridDeviceState.CANCELLED, result[0].state)
        assertEquals(HybridDeviceState.IN_FLIGHT, result[1].state)
        assertEquals(HybridDeviceState.COMPLETED, result[2].state)
    }

    @Test fun noAvailableWorkerLeavesUnstartedWorkAssignedButDoesNotTouchInflight() {
        val input = listOf(
            HybridAssignment("D1", "g1"),
            HybridAssignment("D2", "g1", HybridDeviceState.IN_FLIGHT)
        )
        val result = HybridDispatchPlanner.reassignUnstarted(input, "g1", emptyList())
        assertEquals(input, result)
        assertNotEquals(HybridDeviceState.CANCELLED, result[0].state)
    }

    @Test fun fasterIdleWorkerReceivesUnstartedWorkBeforeSlowerWorker() {
        val input = listOf(HybridAssignment("D1", "failed"))
        val result = HybridDispatchPlanner.reassignUnstarted(
            input, "failed",
            listOf(
                HybridWorker("slow", HybridWorkerKind.GATEWAY, averageReplyLatencyMs = 180_000),
                HybridWorker("fast", HybridWorkerKind.GATEWAY, averageReplyLatencyMs = 35_000)
            )
        )
        assertEquals("fast", result.single().workerId)
    }

    @Test fun progressCombinesLocalAndGatewayWork() {
        val result = HybridDispatchPlanner.progress(
            listOf(
                HybridAssignment("D1", "local", HybridDeviceState.COMPLETED),
                HybridAssignment("D2", "g1", HybridDeviceState.IN_FLIGHT),
                HybridAssignment("D3", "g2"),
                HybridAssignment("D4", "g1", HybridDeviceState.FAILED),
                HybridAssignment("D5", "local", HybridDeviceState.CANCELLED)
            )
        )
        assertEquals(HybridProgress(5, 1, 1, 1, 1, 1), result)
    }
}
