package com.aziitech.simregmonitor

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Telephony
import androidx.core.content.ContextCompat

object SmsInbox {
    data class ReceivedSms(val sender: String, val body: String, val receivedAt: Long, val id: Long)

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
        withStore(context) { store ->
            val id = store.addSms(sender, body, receivedAt)
            ReceivedSms(sender, body, receivedAt, id)
        }

    fun after(context: Context, id: Long): List<ReceivedSms> = withStore(context) { it.smsAfter(id) }
    fun all(context: Context): List<ReceivedSms> = withStore(context) { it.allSms() }
    fun latestId(context: Context): Long = withStore(context) { it.latestSmsId() }

    /** Reads the real Android SMS inbox. This is intentionally separate from DevMonitor's
     * local capture table so recovery also works when the app was killed. */
    fun systemInbox(context: Context, since: Long = 0L): List<ReceivedSms> {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS) != PackageManager.PERMISSION_GRANTED) return emptyList()
        val out = mutableListOf<ReceivedSms>()
        runCatching {
            context.contentResolver.query(
                Telephony.Sms.Inbox.CONTENT_URI,
                arrayOf(Telephony.Sms._ID, Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE),
                "${Telephony.Sms.DATE} >= ?",
                arrayOf(since.toString()),
                "${Telephony.Sms.DATE} ASC"
            )?.use { c ->
                val idCol = c.getColumnIndexOrThrow(Telephony.Sms._ID)
                val addressCol = c.getColumnIndexOrThrow(Telephony.Sms.ADDRESS)
                val bodyCol = c.getColumnIndexOrThrow(Telephony.Sms.BODY)
                val dateCol = c.getColumnIndexOrThrow(Telephony.Sms.DATE)
                while (c.moveToNext()) out.add(ReceivedSms(c.getString(addressCol) ?: "", c.getString(bodyCol) ?: "", c.getLong(dateCol), c.getLong(idCol)))
            }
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
