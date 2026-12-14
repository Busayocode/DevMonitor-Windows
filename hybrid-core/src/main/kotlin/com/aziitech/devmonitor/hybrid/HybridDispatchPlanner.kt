package com.aziitech.devmonitor.hybrid

enum class HybridWorkerKind { LOCAL, GATEWAY }
enum class HybridDeviceState { UNSTARTED, IN_FLIGHT, COMPLETED, FAILED, CANCELLED }

data class HybridWorker(
    val id: String,
    val kind: HybridWorkerKind,
    val enabled: Boolean = true,
    val averageReplyLatencyMs: Long? = null
)

data class HybridAssignment(
    val deviceId: String,
    val workerId: String,
    val state: HybridDeviceState = HybridDeviceState.UNSTARTED
)

data class HybridProgress(
    val total: Int,
    val unstarted: Int,
    val inFlight: Int,
    val completed: Int,
    val failed: Int,
    val cancelled: Int
)

/**
 * Pure, deterministic Hybrid dispatch policy. It never moves an in-flight
 * transaction: only work that has not started may be redistributed.
 *
 * Device ordering is preserved so the caller can retain the Full app's
 * existing company/partner ordering when constructing the input list.
 */
object HybridDispatchPlanner {
    private const val DEFAULT_REPLY_LATENCY_MS = 120_000L
    fun initialPlan(deviceIds: List<String>, workers: List<HybridWorker>): List<HybridAssignment> {
        val devices = deviceIds.map(String::trim).filter(String::isNotEmpty).distinct()
        val eligible = workers.filter { it.enabled && it.id.isNotBlank() }
        require(eligible.isNotEmpty()) { "At least one enabled Hybrid worker is required" }
        return devices.mapIndexed { index, device ->
            HybridAssignment(device, eligible[index % eligible.size].id)
        }
    }

    fun moveUnstarted(
        assignments: List<HybridAssignment>,
        sourceWorkerId: String,
        targetWorkerId: String
    ): List<HybridAssignment> {
        require(sourceWorkerId.isNotBlank() && targetWorkerId.isNotBlank())
        require(sourceWorkerId != targetWorkerId)
        return assignments.map { assignment ->
            if (assignment.workerId == sourceWorkerId && assignment.state == HybridDeviceState.UNSTARTED) {
                assignment.copy(workerId = targetWorkerId)
            } else assignment
        }
    }

    fun reassignUnstarted(
        assignments: List<HybridAssignment>,
        unavailableWorkerId: String,
        availableWorkers: List<HybridWorker>
    ): List<HybridAssignment> {
        val candidates = availableWorkers.filter {
            it.enabled && it.id.isNotBlank() && it.id != unavailableWorkerId
        }
        if (candidates.isEmpty()) return assignments.toList()

        val load = candidates.associate { worker ->
            worker.id to assignments.count {
                it.workerId == worker.id &&
                    (it.state == HybridDeviceState.UNSTARTED || it.state == HybridDeviceState.IN_FLIGHT)
            }.toLong()
        }.toMutableMap()

        return assignments.map { assignment ->
            if (assignment.workerId != unavailableWorkerId ||
                assignment.state != HybridDeviceState.UNSTARTED
            ) return@map assignment

            // Prefer the worker with the shortest estimated outstanding workload.
            // Missing latency data uses the conservative 120-second profile.
            val target = candidates.minByOrNull { worker ->
                ((load[worker.id] ?: 0L) + 1L) * (worker.averageReplyLatencyMs?.coerceAtLeast(1L) ?: DEFAULT_REPLY_LATENCY_MS)
            } ?: return@map assignment
            load[target.id] = (load[target.id] ?: 0L) + 1L
            assignment.copy(workerId = target.id)
        }
    }

    /** Cancels future work for one worker; a sent/in-flight SMS remains protected. */
    fun cancelUnstartedForWorker(
        assignments: List<HybridAssignment>,
        workerId: String
    ): List<HybridAssignment> = assignments.map { assignment ->
        if (assignment.workerId == workerId && assignment.state == HybridDeviceState.UNSTARTED) {
            assignment.copy(state = HybridDeviceState.CANCELLED)
        } else assignment
    }

    /** Whole-operation cancellation stops queued work but preserves in-flight transactions. */
    fun cancelUnstartedOperation(
        assignments: List<HybridAssignment>
    ): List<HybridAssignment> = assignments.map { assignment ->
        if (assignment.state == HybridDeviceState.UNSTARTED) {
            assignment.copy(state = HybridDeviceState.CANCELLED)
        } else assignment
    }

    fun progress(assignments: List<HybridAssignment>): HybridProgress = HybridProgress(
        total = assignments.size,
        unstarted = assignments.count { it.state == HybridDeviceState.UNSTARTED },
        inFlight = assignments.count { it.state == HybridDeviceState.IN_FLIGHT },
        completed = assignments.count { it.state == HybridDeviceState.COMPLETED },
        failed = assignments.count { it.state == HybridDeviceState.FAILED },
        cancelled = assignments.count { it.state == HybridDeviceState.CANCELLED }
    )
}
