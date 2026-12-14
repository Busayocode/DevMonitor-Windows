package com.aziitech.devmonitor.gateway

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import android.provider.Telephony
import android.telephony.SubscriptionManager
import android.telephony.SmsMessage
import com.aziitech.devmonitor.gateway.worker.GatewayInboundSmsStore
import com.aziitech.devmonitor.gateway.worker.SmsSenderPolicy

/**
 * Receives Android SMS broadcasts but stores only messages from the exact 3030
 * service short code. It deliberately does not parse, assign, retry or submit
 * results; those actions require the transaction gate and worker orchestration.
 */
class GatewaySmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return

        val messages = runCatching {
            Telephony.Sms.Intents.getMessagesFromIntent(intent)
        }.getOrNull()?.filterNotNull().orEmpty()
        if (messages.isEmpty()) return

        val groups = messages.groupBy { it.originatingAddress.orEmpty() }
        val subscriptionId = intent.getIntExtra(
            SubscriptionManager.EXTRA_SUBSCRIPTION_INDEX,
            SubscriptionManager.INVALID_SUBSCRIPTION_ID
        ).takeIf { it != SubscriptionManager.INVALID_SUBSCRIPTION_ID && it >= 0 }

        val store = runCatching { GatewayInboundSmsStore(context) }.getOrNull() ?: return
        try {
            groups.forEach { (sender, parts) ->
                if (!SmsSenderPolicy.is3030(sender)) return@forEach
                val ordered = parts.sortedBy { it.timestampMillis }
                val body = ordered.joinToString(separator = "\n") { it.messageBody.orEmpty() }
                if (body.isBlank()) return@forEach
                // Carrier timestamps can be skewed or arrive out of order. Correlation
                // uses the handset receipt time; the carrier timestamp is not authoritative.
                val receivedAt = System.currentTimeMillis()
                runCatching {
                    store.record3030(sender, receivedAt, subscriptionId, body)
                    // The durable inbox is the source of truth; this event only wakes the
                    // already-running foreground service to correlate and forward immediately.
                    val serviceIntent = Intent(context, GatewayForegroundService::class.java)
                        .setAction(GatewayForegroundService.ACTION_PROCESS_INBOUND_REPLY)
                    runCatching { ContextCompat.startForegroundService(context, serviceIntent) }
                }
            }
        } finally {
            store.close()
        }
    }
}
