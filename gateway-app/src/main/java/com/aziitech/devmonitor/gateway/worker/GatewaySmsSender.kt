package com.aziitech.devmonitor.gateway.worker

import android.Manifest
import android.content.Context
import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import android.content.pm.PackageManager
import android.os.Build
import android.telephony.SmsManager
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager

sealed interface GatewaySmsDispatchResult {
    data object SubmittedToAndroid : GatewaySmsDispatchResult
    data class Blocked(val reason: String, val submissionMayHaveOccurred: Boolean = false) : GatewaySmsDispatchResult
}

/**
 * Subscription-pinned 3030 sender primitive.
 *
 * The foreground service invokes this only through GatewaySmsDispatchCoordinator.
 * Callers must first receive controller acceptance for the SENDING transition,
 * provide a sent-result PendingIntent, and pass the exact SIM selected by the
 * operator/automatic-Glo selector. The selected SIM is revalidated immediately
 * before SmsManager is obtained and the SMS is submitted.
 */
/** Device-only GLO normalization. Partner codes are never passed to this sender. */
private fun canonicalDeviceCodeForSms(code: String): String {
    val clean = code.trim().uppercase(java.util.Locale.US)
    val match = Regex("^(GLO-[A-Z]{2})-(?:.+)-([A-Z0-9]{4})$").matchEntire(clean)
    return if (match != null) "${match.groupValues[1]}-${match.groupValues[2]}" else clean
}

class GatewaySmsSender(private val context: Context) {
    companion object {
        /** Creates a package-scoped, attempt-specific SMS_SENT callback token. */
        fun createSendResultPendingIntent(context: Context, attemptId: String): PendingIntent {
            require(attemptId.isNotBlank()) { "Attempt ID is required" }
            val intent = Intent(context, GatewaySmsSendResultReceiver::class.java).apply {
                action = "com.aziitech.devmonitor.gateway.SMS_SENT.$attemptId"
                data = Uri.parse("devmonitor-gateway://sms-sent/$attemptId")
                putExtra(GatewaySmsSendResultReceiver.EXTRA_ATTEMPT_ID, attemptId)
            }
            return PendingIntent.getBroadcast(
                context,
                attemptId.hashCode(),
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }
    }
    fun sendQuery(
        selectedSubscriptionId: Int?,
        canonicalDeviceId: String,
        sentResultIntent: PendingIntent?,
        controllerAcceptedSending: Boolean
    ): GatewaySmsDispatchResult {
        if (!controllerAcceptedSending) {
            return GatewaySmsDispatchResult.Blocked("Controller has not accepted the SENDING transition")
        }
        if (selectedSubscriptionId == null || selectedSubscriptionId < 0) {
            return GatewaySmsDispatchResult.Blocked("No explicit Gateway SIM is selected")
        }
        // This sender is exclusively for device queries. Normalize here as a
        // final safety boundary so legacy/remote long-form device IDs are sent
        // to 3030 in the same form as the Full app. Partner codes never enter
        // this path and are not transformed by this rule.
        val outboundDeviceCode = canonicalDeviceCodeForSms(canonicalDeviceId)
        if (outboundDeviceCode.isBlank() || outboundDeviceCode.length > 40 ||
            !outboundDeviceCode.matches(Regex("""[A-Za-z0-9-]+"""))
        ) {
            return GatewaySmsDispatchResult.Blocked("Device query code is invalid")
        }
        if (sentResultIntent == null) {
            return GatewaySmsDispatchResult.Blocked("A send-result callback is required")
        }
        if (context.checkSelfPermission(Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED ||
            context.checkSelfPermission(Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED
        ) {
            return GatewaySmsDispatchResult.Blocked("SMS send and phone-state permissions are required")
        }

        val subscriptionManager = context.getSystemService(SubscriptionManager::class.java)
            ?: return GatewaySmsDispatchResult.Blocked("Subscription service is unavailable")
        val active = runCatching { subscriptionManager.activeSubscriptionInfoList.orEmpty() }
            .getOrElse { return GatewaySmsDispatchResult.Blocked("Active SIM list could not be read") }
        if (active.none { it.subscriptionId == selectedSubscriptionId }) {
            return GatewaySmsDispatchResult.Blocked("The selected SIM is no longer active; no fallback SIM will be used")
        }

        val telephony = context.getSystemService(TelephonyManager::class.java)
            ?: return GatewaySmsDispatchResult.Blocked("Telephony service is unavailable")
        val simState = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                telephony.createForSubscriptionId(selectedSubscriptionId).simState
            } else {
                telephony.simState
            }
        }.getOrElse { return GatewaySmsDispatchResult.Blocked("Selected SIM readiness could not be verified") }
        if (simState != TelephonyManager.SIM_STATE_READY) {
            return GatewaySmsDispatchResult.Blocked("Selected SIM is not READY; no SMS was sent")
        }

        // Recheck active subscription membership and READY state immediately
        // before constructing the subscription-bound SmsManager and sending.
        val stillActive = runCatching {
            subscriptionManager.activeSubscriptionInfoList.orEmpty()
                .any { it.subscriptionId == selectedSubscriptionId }
        }.getOrDefault(false)
        val stillReady = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                telephony.createForSubscriptionId(selectedSubscriptionId).simState == TelephonyManager.SIM_STATE_READY
            } else telephony.simState == TelephonyManager.SIM_STATE_READY
        }.getOrDefault(false)
        if (!stillActive || !stillReady) {
            return GatewaySmsDispatchResult.Blocked("Selected SIM changed or stopped being READY immediately before send")
        }

        val manager = runCatching {
            @Suppress("DEPRECATION")
            SmsManager.getSmsManagerForSubscriptionId(selectedSubscriptionId)
        }.getOrElse {
            return GatewaySmsDispatchResult.Blocked("Could not create an SMS manager for the selected SIM")
        }

        return runCatching {
            manager.sendTextMessage("3030", null, outboundDeviceCode, sentResultIntent, null)
            GatewaySmsDispatchResult.SubmittedToAndroid
        }.getOrElse {
            GatewaySmsDispatchResult.Blocked("Android rejected the SMS submission: ${it.javaClass.simpleName}", submissionMayHaveOccurred = true)
        }
    }
}
