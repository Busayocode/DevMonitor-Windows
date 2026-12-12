package com.aziitech.simregmonitor

import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.Job
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Independent, long-lived state for one checker menu. Each run retains this
 * session when navigation changes the selected menu.
 */
class CheckerSessionState(
    initialCodes: List<String> = emptyList(),
    initialRecords: Map<String, QueryRecord> = emptyMap(),
    initialLastCheckedCode: String? = null,
    initialCooldownUntil: Long = 0L,
    initialPendingCooldownCodes: List<String> = emptyList(),
    initialPendingCooldownRetryOnly: Boolean = false,
    initialPendingCooldownTab: Int = 1,
    initialHybridBatchId: String? = null,
    readyMessage: String = "Ready"
) {
    val input: MutableState<String> = mutableStateOf("")
    val codes: MutableState<List<String>> = mutableStateOf(initialCodes.toList())
    val records: MutableState<Map<String, QueryRecord>> = mutableStateOf(initialRecords.toMap())
    val currentIndex = mutableIntStateOf(-1)
    val lastCheckedSmsCode: MutableState<String?> = mutableStateOf(initialLastCheckedCode)
    val runTotal = mutableIntStateOf(0)
    val running = mutableStateOf(false)
    val cooldownUntil = mutableLongStateOf(initialCooldownUntil)
    val cooldownNow = mutableLongStateOf(System.currentTimeMillis())
    val pendingCooldownCodes: MutableState<List<String>> = mutableStateOf(initialPendingCooldownCodes.toList())
    val pendingCooldownRetryOnly = mutableStateOf(initialPendingCooldownRetryOnly)
    val pendingCooldownTab = mutableIntStateOf(initialPendingCooldownTab)
    val pauseAfterCurrent = mutableStateOf(false)
    val pendingRecheckCodes = mutableStateListOf<String>()
    val queuedRecheckRetryModes = mutableStateMapOf<String, Boolean>()
    val activeRunCodes = mutableStateListOf<String>()
    val recheckPriorityCodes = mutableStateListOf<String>()
    val waitingCode: MutableState<String?> = mutableStateOf(null)
    val secondsLeft = mutableLongStateOf(0L)
    val message: MutableState<String> = mutableStateOf(if (initialCodes.isNotEmpty()) "Restored previous progress" else readyMessage)
    val repeatCount = mutableIntStateOf(1)
    val runJob: MutableState<Job?> = mutableStateOf(null)
    val oneOffRunRequested = mutableStateOf(false)
    val oneOffCodes: MutableState<List<String>> = mutableStateOf(emptyList())
    val smsListSearchQuery: MutableState<String> = mutableStateOf("")
    val hybridActiveBatchId: MutableState<String?> = mutableStateOf(initialHybridBatchId)
    val hybridRemoteSummary: MutableState<String> = mutableStateOf("")
    val hybridRemoteCompleted = mutableIntStateOf(0)
    val hybridRemoteTotal = mutableIntStateOf(0)
    val hybridRemoteProvenance: MutableState<Map<String, String>> = mutableStateOf(emptyMap())
    val activeHybridCancellation: MutableState<Pair<AtomicBoolean, AtomicBoolean>?> = mutableStateOf(null)

    companion object {
        fun fromStore(store: StateStore, readyMessage: String): CheckerSessionState {
            val snapshot = store.loadCurrent()
            return CheckerSessionState(
                initialCodes = snapshot.first,
                initialRecords = snapshot.second,
                initialLastCheckedCode = store.getSetting("sms_checker_last_checked_code").orEmpty().ifBlank { null },
                initialCooldownUntil = store.getSetting("sms_checker_cooldown_until")?.toLongOrNull() ?: 0L,
                initialPendingCooldownCodes = store.getSetting("sms_checker_pending_codes").orEmpty().split("\n").filter(String::isNotBlank),
                initialPendingCooldownRetryOnly = store.getSetting("sms_checker_pending_retry") == "true",
                initialPendingCooldownTab = store.getSetting("sms_checker_pending_tab")?.toIntOrNull() ?: 1,
                initialHybridBatchId = store.getSetting("gateway_hybrid_active_batch_id").orEmpty().ifBlank { null },
                readyMessage = readyMessage
            )
        }
    }
}
