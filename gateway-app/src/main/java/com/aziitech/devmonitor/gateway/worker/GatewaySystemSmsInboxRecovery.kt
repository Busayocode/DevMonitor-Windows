package com.aziitech.devmonitor.gateway.worker

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Telephony
import androidx.core.content.ContextCompat
import java.time.Instant

/**
 * Supplements SMS_RECEIVED broadcasts by importing only 3030 inbox rows
 * received during the currently reconciled active attempt's reply window.
 *
 * This class never assigns a result or submits to the controller. Imported
 * messages must still pass Gateway3030InboxProcessor and the transaction gate.
 */
object GatewaySystemSmsInboxRecovery {
    fun importActiveAttemptReplies(
        context: Context,
        inbox: GatewayInboundSmsStore,
        attemptStartedAt: Instant
    ): Int {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS) != PackageManager.PERMISSION_GRANTED) {
            return 0
        }
        val since = attemptStartedAt.toEpochMilli().coerceAtLeast(0L)
        var imported = 0
        runCatching {
            context.contentResolver.query(
                Telephony.Sms.Inbox.CONTENT_URI,
                arrayOf(Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE),
                "${Telephony.Sms.DATE} >= ?",
                arrayOf(since.toString()),
                "${Telephony.Sms.DATE} ASC"
            )?.use { cursor ->
                val addressColumn = cursor.getColumnIndexOrThrow(Telephony.Sms.ADDRESS)
                val bodyColumn = cursor.getColumnIndexOrThrow(Telephony.Sms.BODY)
                val dateColumn = cursor.getColumnIndexOrThrow(Telephony.Sms.DATE)
                while (cursor.moveToNext()) {
                    val sender = cursor.getString(addressColumn).orEmpty()
                    val body = cursor.getString(bodyColumn).orEmpty()
                    val receivedAt = cursor.getLong(dateColumn)
                    if (!SmsSenderPolicy.is3030(sender) || body.isBlank() || receivedAt < since) continue
                    if (inbox.record3030(sender, receivedAt, null, body)) imported++
                }
            }
        }
        return imported
    }
}
