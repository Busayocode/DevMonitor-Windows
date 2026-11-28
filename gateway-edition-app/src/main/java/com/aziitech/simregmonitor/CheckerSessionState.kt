package com.aziitech.simregmonitor

import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.Job
import java.util.concurrent.atomic.AtomicBoolean

/** Independent persistent-in-composition state for one SMS checker menu. */
class CheckerSessionState(store: StateStore, readyMessage: String = "Ready") {
    private val snapshot = store.loadCurrent()
    val input: MutableState<String> = mutableStateOf("")
    val codes: MutableState<List<String>> = mutableStateOf(snapshot.first)
    val records: MutableState<Map<String, QueryRecord>> = mutableStateOf(snapshot.second)
    val currentIndex = mutableIntStateOf(-1)
    val lastCheckedSmsCode: MutableState<String?> = mutableStateOf(store.getSetting("sms_checker_last_checked_code").orEmpty().ifBlank { null })
    val runTotal = mutableIntStateOf(0)
    val running = mutableStateOf(false)
    val cooldownUntil = mutableLongStateOf(store.getSetting("sms_checker_cooldown_until")?.toLongOrNull() ?: 0L)
    val cooldownNow = mutableLongStateOf(System.currentTimeMillis())
    val pendingCooldownCodes: MutableState<List<String>> = mutableStateOf(store.getSetting("sms_checker_pending_codes").orEmpty().split("\n").filter(String::isNotBlank))
    val pendingCooldownRetryOnly = mutableStateOf(store.getSetting("sms_checker_pending_retry") == "true")
    val pendingCooldownTab = mutableIntStateOf(store.getSetting("sms_checker_pending_tab")?.toIntOrNull() ?: 1)
    val pauseAfterCurrent = mutableStateOf(false)
    val pendingRecheckCodes = mutableStateListOf<String>()
    val queuedRecheckRetryModes = mutableStateMapOf<String, Boolean>()
    val activeRunCodes = mutableStateListOf<String>()
    val recheckPriorityCodes = mutableStateListOf<String>()
    val waitingCode: MutableState<String?> = mutableStateOf(null)
    val secondsLeft = mutableLongStateOf(0L)
    val message: MutableState<String> = mutableStateOf(if (snapshot.first.isNotEmpty()) "Restored previous progress" else readyMessage)
    val repeatCount = mutableIntStateOf(1)
    val runJob: MutableState<Job?> = mutableStateOf(null)
    val oneOffRunRequested = mutableStateOf(false)
    val oneOffCodes: MutableState<List<String>> = mutableStateOf(emptyList())
    val smsListSearchQuery: MutableState<String> = mutableStateOf("")
    val showSmsHistory = mutableStateOf(false)
    val smsHistoryDeviceCode: MutableState<String?> = mutableStateOf(null)
    val showSmsDeviceManager = mutableStateOf(false)
    val showSmsDeviceDeleteConfirm = mutableStateOf(false)
    val selectedSmsDeviceCodes = mutableStateListOf<String>()
    val smsDeviceEditTarget: MutableState<String?> = mutableStateOf(null)
    val smsDeviceEditValue: MutableState<String> = mutableStateOf("")
    val showHybridCacheDialog = mutableStateOf(false)
    val hybridCacheDeviceCode: MutableState<String?> = mutableStateOf(null)
    val hybridCacheLatest: MutableState<org.json.JSONObject?> = mutableStateOf(null)
    val hybridCacheHistory: MutableState<List<org.json.JSONObject>> = mutableStateOf(emptyList())
    val hybridCacheLoading = mutableStateOf(false)
    val hybridCacheMessage: MutableState<String> = mutableStateOf("")
    val hybridWorkerRows: MutableState<List<org.json.JSONObject>> = mutableStateOf(emptyList())
    val hybridWorkerActionBusy = mutableStateOf(false)
    val hybridActiveBatchId: MutableState<String?> = mutableStateOf(store.getSetting("gateway_hybrid_active_batch_id").orEmpty().ifBlank { null })
    val hybridRemoteSummary: MutableState<String> = mutableStateOf("")
    val hybridRemoteCompleted = mutableIntStateOf(0)
    val hybridRemoteTotal = mutableIntStateOf(0)
    val hybridRemoteProvenance: MutableState<Map<String, String>> = mutableStateOf(emptyMap())
    val activeHybridCancellation: MutableState<Pair<AtomicBoolean, AtomicBoolean>?> = mutableStateOf(null)
}
