package com.aziitech.simregmonitor

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Telephony
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object SmsInbox {
    data class ReceivedSms(val sender: String, val body: String, val receivedAt: Long, val id: Long)
    data class RecoveryDiagnostics(
        val permissionGranted: Boolean,
        val queryStatus: String,
        val totalRows: Int,
        val serviceRows: Int,
        val imported: Int,
        val duplicates: Int,
        val localRows: Int,
        val lastError: String,
        val checkedAt: Long
    )

    private const val SYSTEM_INBOX_SYNC_INTERVAL_MS = 2_000L
    private const val SYSTEM_INBOX_LOOKBACK_MS = 10 * 60 * 1000L
    private const val DUPLICATE_TIME_TOLERANCE_MS = 15_000L
    private const val TAG = "DevMonitorSmsInbox"
    private val syncLock = Any()
    @Volatile private var lastSystemInboxSyncAt = 0L
    @Volatile private var diagnostics = RecoveryDiagnostics(
        permissionGranted = false, queryStatus = "Not checked", totalRows = 0,
        serviceRows = 0, imported = 0, duplicates = 0, localRows = 0,
        lastError = "", checkedAt = 0L
    )

    private inline fun <T> withStore(context: Context, block: (StateStore) -> T): T {
        val store = StateStore(context.applicationContext)
        return try { block(store) } finally { store.close() }
    }

    fun add(context: Context, sender: String, body: String, receivedAt: Long): ReceivedSms =
        synchronized(syncLock) {
            withStore(context) { store ->
                val id = store.addSms(sender, body, receivedAt)
                ReceivedSms(sender, body, receivedAt, id)
            }
        }

    suspend fun after(context: Context, id: Long): List<ReceivedSms> = withContext(Dispatchers.IO) {
        syncSystemInboxIntoCaptureTable(context.applicationContext)
        withStore(context) { it.smsAfter(id) }
    }

    /** Explicit refresh used by the in-app diagnostic panel. */
    suspend fun refreshRecovery(context: Context) = withContext(Dispatchers.IO) {
        lastSystemInboxSyncAt = 0L
        syncSystemInboxIntoCaptureTable(context.applicationContext)
    }

    fun recoveryDiagnostics(context: Context): RecoveryDiagnostics {
        val granted = ContextCompat.checkSelfPermission(
            context.applicationContext, Manifest.permission.READ_SMS
        ) == PackageManager.PERMISSION_GRANTED
        val current = diagnostics
        return current.copy(
            permissionGranted = granted,
            localRows = runCatching { withStore(context) { it.smsCount() } }.getOrDefault(-1)
        )
    }

    private fun syncSystemInboxIntoCaptureTable(context: Context) {
        val permission = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED
        if (!permission) {
            diagnostics = diagnostics.copy(
                permissionGranted = false, queryStatus = "BLOCKED: READ_SMS permission not granted",
                lastError = "Android denied READ_SMS", checkedAt = System.currentTimeMillis()
            )
            Log.w(TAG, "Inbox recovery skipped: READ_SMS permission is not granted")
            return
        }

        synchronized(syncLock) {
            val now = System.currentTimeMillis()
            if (now - lastSystemInboxSyncAt < SYSTEM_INBOX_SYNC_INTERVAL_MS) return
            lastSystemInboxSyncAt = now

            val queried = systemInbox(
                context, (now - SYSTEM_INBOX_LOOKBACK_MS).coerceAtLeast(0L)
            )
            if (queried == null) return // detailed failure already recorded by systemInbox

            val serviceMessages = queried.filter { SmsResponseCorrelationEngine.isServiceSender(it.sender) }
                .sortedBy { it.receivedAt }
            var imported = 0
            var duplicates = 0
            withStore(context) { store ->
                val knownMessages = store.allSms().toMutableList()
                for (message in serviceMessages) {
                    val duplicate = knownMessages.any { known ->
                        known.sender.filter(Char::isDigit) == message.sender.filter(Char::isDigit) &&
                            known.body.trim() == message.body.trim() &&
                            kotlin.math.abs(known.receivedAt - message.receivedAt) <= DUPLICATE_TIME_TOLERANCE_MS
                    }
                    if (!duplicate) {
                        val localId = store.addSms(message.sender, message.body, message.receivedAt)
                        knownMessages.add(ReceivedSms(message.sender, message.body, message.receivedAt, localId))
                        imported++
                    } else duplicates++
                }
            }
            diagnostics = RecoveryDiagnostics(
                permissionGranted = true,
                queryStatus = "SUCCESS",
                totalRows = queried.size,
                serviceRows = serviceMessages.size,
                imported = imported,
                duplicates = duplicates,
                localRows = runCatching { withStore(context) { it.smsCount() } }.getOrDefault(-1),
                lastError = "",
                checkedAt = now
            )
            Log.i(TAG, "Inbox recovery: rows=${queried.size}, serviceMessages=${serviceMessages.size}, imported=$imported, duplicates=$duplicates")
        }
    }

    /** null means the provider query failed; an empty list means it succeeded with zero rows. */
    private fun systemInbox(context: Context, since: Long): List<ReceivedSms>? {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS) != PackageManager.PERMISSION_GRANTED) {
            diagnostics = diagnostics.copy(permissionGranted = false, queryStatus = "BLOCKED", lastError = "READ_SMS not granted", checkedAt = System.currentTimeMillis())
            return null
        }
        try {
            val cursor = context.contentResolver.query(
                Telephony.Sms.Inbox.CONTENT_URI,
                arrayOf(Telephony.Sms._ID, Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE),
                "${Telephony.Sms.DATE} >= ?",
                arrayOf(since.toString()),
                "${Telephony.Sms.DATE} ASC"
            ) ?: run {
                diagnostics = diagnostics.copy(permissionGranted = true, queryStatus = "FAILED: null cursor", lastError = "ContentResolver returned a null cursor", checkedAt = System.currentTimeMillis())
                Log.e(TAG, "Inbox recovery query failed: ContentResolver returned a null cursor")
                return null
            }
            val out = mutableListOf<ReceivedSms>()
            cursor.use { c ->
                val idCol = c.getColumnIndexOrThrow(Telephony.Sms._ID)
                val addressCol = c.getColumnIndexOrThrow(Telephony.Sms.ADDRESS)
                val bodyCol = c.getColumnIndexOrThrow(Telephony.Sms.BODY)
                val dateCol = c.getColumnIndexOrThrow(Telephony.Sms.DATE)
                while (c.moveToNext()) {
                    out.add(ReceivedSms(
                        c.getString(addressCol) ?: "",
                        c.getString(bodyCol) ?: "",
                        c.getLong(dateCol),
                        c.getLong(idCol)
                    ))
                }
            }
            val serviceCount = out.count { SmsResponseCorrelationEngine.isServiceSender(it.sender) }
            diagnostics = diagnostics.copy(
                permissionGranted = true, queryStatus = "SUCCESS",
                totalRows = out.size, serviceRows = serviceCount, lastError = "",
                checkedAt = System.currentTimeMillis()
            )
            Log.i(TAG, "Inbox recovery query succeeded: rows=${out.size}, serviceSenderRows=$serviceCount, since=$since")
            return out
        } catch (error: Exception) {
            val detail = "${error.javaClass.simpleName}: ${error.message.orEmpty()}"
            diagnostics = diagnostics.copy(permissionGranted = true, queryStatus = "FAILED", lastError = detail, checkedAt = System.currentTimeMillis())
            Log.e(TAG, "Inbox recovery query failed: $detail", error)
            return null
        }
    }

    fun all(context: Context): List<ReceivedSms> = withStore(context) { it.allSms() }
    fun latestId(context: Context): Long = withStore(context) { it.latestSmsId() }
}

class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val messages = Telephony.Sms.Intents.getMessagesFromIntent(intent) ?: return
        val sender = messages.firstOrNull()?.displayOriginatingAddress ?: return
        val body = messages.joinToString("\n") { it.messageBody ?: "" }
        SmsInbox.add(context.applicationContext, sender, body, System.currentTimeMillis())
    }
}
