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

    private const val SYSTEM_INBOX_SYNC_INTERVAL_MS = 2_000L
    private const val SYSTEM_INBOX_LOOKBACK_MS = 10 * 60 * 1000L
    private const val DUPLICATE_TIME_TOLERANCE_MS = 15_000L
    private const val TAG = "DevMonitorSmsInbox"
    private val syncLock = Any()
    @Volatile private var lastSystemInboxSyncAt = 0L

    // Every inbox lookup can happen repeatedly while a query is waiting for a 3030 reply.
    // Always close the temporary SQLiteOpenHelper so polling does not accumulate open DB handles.
    private inline fun <T> withStore(context: Context, block: (StateStore) -> T): T {
        val store = StateStore(context.applicationContext)
        return try {
            block(store)
        } finally {
            store.close()
        }
    }

    fun add(context: Context, sender: String, body: String, receivedAt: Long): ReceivedSms =
        synchronized(syncLock) {
            withStore(context) { store ->
                val id = store.addSms(sender, body, receivedAt)
                ReceivedSms(sender, body, receivedAt, id)
            }
        }

    /**
     * Keep the live listener's local cursor/table as its single source of events,
     * but backfill it from Android's real inbox while a request is being monitored.
     * This closes the gap where the SMS reaches Messages but the SMS_RECEIVED
     * broadcast was not captured by DevMonitor.
     */
    suspend fun after(context: Context, id: Long): List<ReceivedSms> = withContext(Dispatchers.IO) {
        syncSystemInboxIntoCaptureTable(context.applicationContext)
        withStore(context) { it.smsAfter(id) }
    }

    /**
     * Backfill the local event table from Android's real inbox before returning
     * each live poll. This runs on Dispatchers.IO and is throttled, so the
     * listener never blocks the UI and never exits on timeout while a recovery
     * query is still in flight.
     */
    private fun syncSystemInboxIntoCaptureTable(context: Context) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS) != PackageManager.PERMISSION_GRANTED) {
            Log.w(TAG, "Inbox recovery skipped: READ_SMS permission is not granted")
            return
        }

        synchronized(syncLock) {
            val now = System.currentTimeMillis()
            if (now - lastSystemInboxSyncAt < SYSTEM_INBOX_SYNC_INTERVAL_MS) return
            lastSystemInboxSyncAt = now

            val systemMessages = systemInbox(
                context,
                (now - SYSTEM_INBOX_LOOKBACK_MS).coerceAtLeast(0L)
            ).filter { SmsResponseCorrelationEngine.isServiceSender(it.sender) }
                .sortedBy { it.receivedAt }
            if (systemMessages.isEmpty()) {
                Log.i(TAG, "Inbox recovery query succeeded: no 3030 service messages in the last ${SYSTEM_INBOX_LOOKBACK_MS / 1000}s")
                return
            }

            var imported = 0
            var duplicates = 0
            withStore(context) { store ->
                val knownMessages = store.allSms().toMutableList()
                for (message in systemMessages) {
                    val duplicate = knownMessages.any { known ->
                        known.sender.filter(Char::isDigit) == message.sender.filter(Char::isDigit) &&
                            known.body.trim() == message.body.trim() &&
                            kotlin.math.abs(known.receivedAt - message.receivedAt) <= DUPLICATE_TIME_TOLERANCE_MS
                    }
                    if (!duplicate) {
                        val localId = store.addSms(message.sender, message.body, message.receivedAt)
                        knownMessages.add(ReceivedSms(message.sender, message.body, message.receivedAt, localId))
                        imported++
                    } else {
                        duplicates++
                    }
                }
            }
            Log.i(TAG, "Inbox recovery: serviceMessages=${systemMessages.size}, imported=$imported, duplicates=$duplicates")
        }
    }
    fun all(context: Context): List<ReceivedSms> = withStore(context) { it.allSms() }
    fun latestId(context: Context): Long = withStore(context) { it.latestSmsId() }

    /** Reads the real Android SMS inbox. This is intentionally separate from DevMonitor's
     * local capture table so recovery also works when the app was killed. */
    fun systemInbox(context: Context, since: Long = 0L): List<ReceivedSms> {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS) != PackageManager.PERMISSION_GRANTED) return emptyList()
        val out = mutableListOf<ReceivedSms>()
        try {
            val cursor = context.contentResolver.query(
                Telephony.Sms.Inbox.CONTENT_URI,
                arrayOf(Telephony.Sms._ID, Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE),
                "${Telephony.Sms.DATE} >= ?",
                arrayOf(since.toString()),
                "${Telephony.Sms.DATE} ASC"
            )
            if (cursor == null) {
                Log.e(TAG, "Inbox recovery query failed: ContentResolver returned a null cursor")
                return emptyList()
            }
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
            Log.i(TAG, "Inbox recovery query succeeded: rows=${out.size}, serviceSenderRows=$serviceCount, since=$since")
        } catch (error: Exception) {
            Log.e(TAG, "Inbox recovery query failed: ${error.javaClass.simpleName}: ${error.message}", error)
            return emptyList()
        }
        return out
    }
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
