#!/usr/bin/env python3
"""Generate the Gateway Edition's shared DevMonitor source without native SMS code."""
from pathlib import Path
import shutil
import sys

source_root = Path(sys.argv[1]).resolve()
output_root = Path(sys.argv[2]).resolve()
if output_root.exists():
    shutil.rmtree(output_root)
output_root.mkdir(parents=True)

excluded = {
    "com/aziitech/simregmonitor/MainActivity.kt",
    "com/aziitech/simregmonitor/SmsReceiver.kt",
    "com/aziitech/simregmonitor/SmsDeliveryTracker.kt",
}
for source in source_root.rglob("*.kt"):
    relative = source.relative_to(source_root).as_posix()
    if relative in excluded:
        continue
    target = output_root / relative
    target.parent.mkdir(parents=True, exist_ok=True)
    shutil.copy2(source, target)

main_path = source_root / "com/aziitech/simregmonitor/MainActivity.kt"
main = main_path.read_text(encoding="utf-8")

def replace_block(source: str, start_marker: str, end_marker: str, replacement: str) -> str:
    start = source.find(start_marker)
    if start < 0:
        raise RuntimeError(f"Gateway Edition transform: missing start marker: {start_marker}")
    end = source.find(end_marker, start)
    if end <= start:
        raise RuntimeError(f"Gateway Edition transform: missing end marker: {end_marker}")
    return source[:start] + replacement + source[end:]

main = main.replace("import android.telephony.SmsManager\n", "")

# Remove the native SMS formatting and submission methods.
main = replace_block(
    main,
    "    private fun smsCodeForDestination(",
    "    private fun importSimRegWorkbookFile(",
    "",
)

# Keep only a non-sending result stub for a local-only helper that is unreachable
# in this remote-only target. There is no SmsManager or delivery receiver code.
main = replace_block(
    main,
    "    private suspend fun sendSmsWithDeliveryMonitoring(",
    "    @OptIn(ExperimentalMaterial3Api::class)",
    """    private suspend fun sendSmsWithDeliveryMonitoring(
        code: String, subscriptionId: Int?, destination: String, maxImmediateRetries: Int = 2
    ): SmsDeliverySendResult = SmsDeliverySendResult(false, false, false, false, 0, false)

    private data class SmsDeliverySendResult(
        val apiAccepted: Boolean,
        val reportObserved: Boolean,
        val sentReportKnown: Boolean,
        val deliveredReportKnown: Boolean,
        val attempts: Int,
        val deliveryFailure: Boolean
    )

""",
)
main = replace_block(
    main,
    "    private fun smsManagerForSubscription(",
    "    private fun simLabel(",
    "",
)

# Remove the SMS permission launcher and all SMS permission prompts.
main = replace_block(
    main,
    "        val smsPermissionLauncher = rememberLauncherForActivityResult(",
    "        val phonePermissionLauncher =",
    "",
)
main = replace_block(
    main,
    "        fun requestSmsPermissions(",
    "        fun requestPhoneStatePermission()",
    """        fun requestSmsPermissions(
            resumeCodes: List<String>? = null,
            resumeRetryOnly: Boolean = false
        ) {
            if (!resumeCodes.isNullOrEmpty()) beginRun(resumeCodes, resumeRetryOnly)
        }

""",
)
main = replace_block(
    main,
    "        fun requestPhoneStatePermission()",
    "        /**\n         * Build a temporary Zero Devices target list",
    """        fun requestPhoneStatePermission() {
            // Gateway Edition has no local SIM dependency; worker phones supply SMS connectivity.
        }

""",
)

main = main.replace(
    """        val permissionOk = hasPermission(Manifest.permission.SEND_SMS) &&
            hasPermission(Manifest.permission.RECEIVE_SMS)
        val smsRecoveryPermissionOk = hasPermission(Manifest.permission.READ_SMS)
        val phonePermissionOk = hasPermission(Manifest.permission.READ_PHONE_STATE)""",
    """        val permissionOk = true
        val smsRecoveryPermissionOk = false
        val phonePermissionOk = false""",
)
main = main.replace(
    """                    if (hasPermission(Manifest.permission.SEND_SMS) && hasPermission(Manifest.permission.RECEIVE_SMS)) {
                        beginRun(queuedCodes, queuedRetry)
                    } else {
                        requestSmsPermissions(queuedCodes, queuedRetry)
                    }""",
    """                    beginRun(queuedCodes, queuedRetry)""",
)
main = main.replace(
    """                        val needed = listOf(
                            Manifest.permission.SEND_SMS,
                            Manifest.permission.RECEIVE_SMS,
                            Manifest.permission.READ_SMS
                        ).filterNot(::hasPermission)
                        if (needed.isNotEmpty()) smsPermissionLauncher.launch(needed.toTypedArray())""",
    """                        val needed = emptyList<String>()""",
)
main = main.replace(
    """                    setupTitle = "SMS device monitoring"
                    setupDescription = "Allows DevMonitor to send the 3030 monitoring queries you start, receive their replies, and optionally reconcile relevant SMS already in your inbox after interruptions. SMS inbox access is used only for monitoring recovery."
                    setupPermissions = listOf(
                        Manifest.permission.SEND_SMS,
                        Manifest.permission.RECEIVE_SMS,
                        Manifest.permission.READ_SMS
                    )""",
    """                    setupTitle = "Gateway device monitoring"
                    setupDescription = "This client does not send or receive SMS. Your selected, authorised Gateway worker phones perform 3030 SMS operations and return results securely."
                    setupPermissions = emptyList()""",
)
main = main.replace(
    """                    setupTitle = "Phone and SIM information"
                    setupDescription = "Allows DevMonitor to discover active SIM subscriptions and let you choose the SIM used for SMS monitoring. Without it, SIM selection and related controls may be unavailable."
                    setupPermissions = listOf(Manifest.permission.READ_PHONE_STATE)""",
    """                    setupTitle = "Gateway worker connection"
                    setupDescription = "This client phone does not need a SIM. SMS connectivity is provided by the Gateway worker phones registered to your workspace."
                    setupPermissions = emptyList()""",
)

main = main.replace(
    """        var hybridMode by remember { mutableStateOf(store.getSetting("gateway_hybrid_enabled") == "true") }""",
    """        var hybridMode by remember { mutableStateOf(true) }""",
)
main = main.replace(
    """                        if (hybridControllerUrl.isBlank() || hybridTenantId.isBlank() || hybridSelectedGatewayIds.isEmpty()) {
                            throw IllegalStateException("Complete Hybrid setup, authorise this device list and select at least one Gateway worker first.")
                        }""",
    """                        if (hybridControllerUrl.isBlank() || hybridTenantId.isBlank()) {
                            throw IllegalStateException("Connect a Gateway workspace and authorise this device list first.")
                        }""",
)
main = main.replace(
    """                            selectedGatewayIds = hybridSelectedGatewayIds.toSet()
                        )""",
    """                            selectedGatewayIds = if (hybridSelectedGatewayIds.isEmpty()) null else hybridSelectedGatewayIds.toSet(),
                            remoteOnly = BuildConfig.GATEWAY_EDITION
                        )""",
)
main = main.replace(
    """                                            Text(if (hybridMode) "HYBRID MODE ENABLED" else "LOCAL-ONLY MODE", fontWeight = FontWeight.ExtraBold)""",
    """                                            Text(if (BuildConfig.GATEWAY_EDITION) "GATEWAY MODE ENABLED" else if (hybridMode) "HYBRID MODE ENABLED" else "LOCAL-ONLY MODE", fontWeight = FontWeight.ExtraBold)""",
)
main = main.replace(
    """                                            if (hybridMode) "This run will split work between this phone and your selected Gateway phones."
                                            else "The existing direct-SMS workflow remains the default.",""",
    """                                            if (BuildConfig.GATEWAY_EDITION) "All checks run through authorised Gateway workers. This phone never sends SMS."
                                            else if (hybridMode) "This run will split work between this phone and your selected Gateway phones."
                                            else "The existing direct-SMS workflow remains the default.",""",
)
# Gateway Edition must never open the local SIM selector or wait for a local SIM.
main = main.replace(
    """            if (!savedDefaultSimIsActive) {""",
    """            if (!BuildConfig.GATEWAY_EDITION && !savedDefaultSimIsActive) {""",
)
main = main.replace("if (showSimMenu) {", "if (showSimMenu && !BuildConfig.GATEWAY_EDITION) {")
main, partner_count = re.subn(
    r'if \\(partnerActionMode == "SUMMARY"\\) \\{\\s*selectedTab = 1\\s*val sims = refreshSims\\(\\)\\s*if \\(sims.isEmpty\\(\\)\\) requestPhoneStatePermission\\(\\)\\s*pendingPartnerSummaryCodeAfterSim = resolved\\s*showSimMenu = true\\s*\\} else \\{',
    """if (partnerActionMode == "SUMMARY") {
                selectedTab = 1
                if (BuildConfig.GATEWAY_EDITION) {
                    beginPartnerSummary(resolved)
                } else {
                    val sims = refreshSims()
                    if (sims.isEmpty()) requestPhoneStatePermission()
                    pendingPartnerSummaryCodeAfterSim = resolved
                    showSimMenu = true
                }
            } else {""",
    main,
    count=1,
)
if partner_count != 1:
    raise RuntimeError("Gateway Edition could not reroute the partner summary action away from SIM selection.")


main = main.replace(
    """                                    AuroraGlassCard(Modifier.fillMaxWidth(), AuroraCyan) {
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                            Column(Modifier.weight(1f)) {
                                                Text("SMS SIM", style = MaterialTheme.typography.labelMedium)
                                                Text(simLabel(activeSims, selectedSubId), fontWeight = FontWeight.Bold)
                                            }
                                            DevMonitorButton(
                                                onClick = { requestPhoneStatePermission(); refreshSims(); showSimMenu = true },
                                                enabled = !running,
                                                modifier = Modifier
                                            ) { Text("Select SIM") }
                                        }
                                    }""",
    """                                    if (!BuildConfig.GATEWAY_EDITION) {
                                        AuroraGlassCard(Modifier.fillMaxWidth(), AuroraCyan) {
                                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                                Column(Modifier.weight(1f)) {
                                                    Text("SMS SIM", style = MaterialTheme.typography.labelMedium)
                                                    Text(simLabel(activeSims, selectedSubId), fontWeight = FontWeight.Bold)
                                                }
                                                DevMonitorButton(
                                                    onClick = { requestPhoneStatePermission(); refreshSims(); showSimMenu = true },
                                                    enabled = !running,
                                                    modifier = Modifier
                                                ) { Text("Select SIM") }
                                            }
                                        }
                                    }""",
)
main = main.replace(
    """Text(if (hybridMode) "HYBRID MODE ENABLED" else "LOCAL-ONLY MODE", fontWeight = FontWeight.ExtraBold)""",
    """Text(if (BuildConfig.GATEWAY_EDITION) "GATEWAY MODE ENABLED" else if (hybridMode) "HYBRID MODE ENABLED" else "LOCAL-ONLY MODE", fontWeight = FontWeight.ExtraBold)""",
)
main = main.replace(
    """Text("Enable Hybrid Mode")""",
    """Text(if (BuildConfig.GATEWAY_EDITION) "Enable Gateway Mode" else "Enable Hybrid Mode")""",
)
main = main.replace(
    """message = "Hybrid Mode enabled. New runs will use local and selected Gateway workers." """.rstrip(),
    """message = if (BuildConfig.GATEWAY_EDITION) "Gateway Mode enabled. All new checks will run through authorised Gateway workers." else "Hybrid Mode enabled. New runs will use local and selected Gateway workers." """.rstrip(),
)

main = main.replace(
    """                title = { Text("DevMonitor Hybrid Mode") },""",
    """                title = { Text(if (BuildConfig.GATEWAY_EDITION) "DevMonitor Gateway Mode" else "DevMonitor Hybrid Mode") },""",
)
main = main.replace(
    """                        Text("Local-only remains the default. Hybrid Mode uses your signed-in Firebase account to authorise your devices and dispatch part of a run to Gateway phones.")""",
    """                        Text(if (BuildConfig.GATEWAY_EDITION) "Gateway Edition routes every SMS Checker operation through your authorised Gateway worker phones. This client has no native SMS send/receive capability." else "Local-only remains the default. Hybrid Mode uses your signed-in Firebase account to authorise your devices and dispatch part of a run to Gateway phones.")""",
)
main = main.replace(
    """                            message = "Hybrid Mode enabled. New runs will use local and selected Gateway workers." """.rstrip(),
    """                            message = if (BuildConfig.GATEWAY_EDITION) "Gateway Mode enabled. All new checks will run through authorised Gateway workers." else "Hybrid Mode enabled. New runs will use local and selected Gateway workers." """.rstrip(),
)
main = main.replace(
    """                            hybridTenantId.isNotBlank() && hybridDevicesGranted && hybridSelectedGatewayIds.isNotEmpty()""",
    """                            hybridTenantId.isNotBlank() && hybridDevicesGranted && (BuildConfig.GATEWAY_EDITION || hybridSelectedGatewayIds.isNotEmpty())""",
)
main = main.replace(
    """                    Row {
                        TextButton(onClick = {
                            hybridMode = false
                            store.setSetting("gateway_hybrid_enabled", "false")
                            showHybridSetup = false
                            message = "Local-only mode selected. Existing direct-SMS behaviour is unchanged."
                        }) { Text("Use Local Only") }
                        TextButton(onClick = { if (!hybridSetupBusy) showHybridSetup = false }) { Text("Close") }
                    }""",
    """                    Row {
                        if (!BuildConfig.GATEWAY_EDITION) {
                            TextButton(onClick = {
                                hybridMode = false
                                store.setSetting("gateway_hybrid_enabled", "false")
                                showHybridSetup = false
                                message = "Local-only mode selected. Existing direct-SMS behaviour is unchanged."
                            }) { Text("Use Local Only") }
                        }
                        TextButton(onClick = { if (!hybridSetupBusy) showHybridSetup = false }) { Text("Close") }
                    }""",
)
main = main.replace(
    """Text(if (permissionOk) "SMS access ready" else "SMS permission required", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold)""",
    """Text(if (BuildConfig.GATEWAY_EDITION) "Gateway access mode" else if (permissionOk) "SMS access ready" else "SMS permission required", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold)""",
)
main = main.replace(
    """            if (cleanTradeCode.isBlank() || partnerSummaryLoading) return
            if (!permissionOk) {""",
    """            if (cleanTradeCode.isBlank() || partnerSummaryLoading) return
            if (BuildConfig.GATEWAY_EDITION) {
                oneOffRunRequested = true
                beginRun(listOf(cleanTradeCode), false)
                message = "Partner enquiry queued through Gateway workers. Review its returned result in SMS Checker."
                return
            }
            if (!permissionOk) {""",
)

if "remoteOnly = BuildConfig.GATEWAY_EDITION" not in main:
    raise RuntimeError("Gateway Edition dispatch is not configured as remote-only.")
if "var hybridMode by remember { mutableStateOf(true) }" not in main:
    raise RuntimeError("Gateway Edition must not default to local-only mode.")

if "if (!savedDefaultSimIsActive) {" in main:
    raise RuntimeError("Gateway Edition still blocks checks on local SIM selection.")
if "if (showSimMenu) {" in main:
    raise RuntimeError("Gateway Edition still exposes the local SIM chooser.")
# Catch any future changes that accidentally reintroduce native SMS permissions/APIs.
for forbidden in (
    "android.telephony.SmsManager",
    "Manifest.permission.SEND_SMS",
    "Manifest.permission.RECEIVE_SMS",
    "Manifest.permission.READ_SMS",
    "SmsDeliveryTracker",
    "SmsDeliveryReceiver",
    "SmsReceiver",
    "android.telephony.SmsMessage",
    "sendTextMessage",
):
    if forbidden in main:
        raise RuntimeError(f"Gateway Edition still contains forbidden native SMS reference: {forbidden}")

main_target = output_root / "com/aziitech/simregmonitor/MainActivity.kt"
main_target.parent.mkdir(parents=True, exist_ok=True)
main_target.write_text(main, encoding="utf-8")

inbox_stub = """package com.aziitech.simregmonitor

import android.content.Context

/** Gateway Edition has no Android SMS inbox receiver or reader. */
object SmsInbox {
    data class ReceivedSms(val sender: String, val body: String, val receivedAt: Long, val id: Long)
    fun add(context: Context, sender: String, body: String, receivedAt: Long): ReceivedSms = ReceivedSms(sender, body, receivedAt, 0L)
    fun after(context: Context, id: Long): List<ReceivedSms> = emptyList()
    fun all(context: Context): List<ReceivedSms> = emptyList()
    fun latestId(context: Context): Long = 0L
    fun systemInbox(context: Context, since: Long = 0L): List<ReceivedSms> = emptyList()
}
"""
inbox_target = output_root / "com/aziitech/simregmonitor/GatewayEditionSmsInbox.kt"
inbox_target.parent.mkdir(parents=True, exist_ok=True)
inbox_target.write_text(inbox_stub, encoding="utf-8")

# Scan every generated Kotlin source, not only MainActivity.
for generated in output_root.rglob("*.kt"):
    content = generated.read_text(encoding="utf-8")
    for forbidden in (
        "android.telephony.SmsManager",
        "Manifest.permission.SEND_SMS",
        "Manifest.permission.RECEIVE_SMS",
        "Manifest.permission.READ_SMS",
        "SmsDeliveryTracker",
        "SmsDeliveryReceiver",
        "SmsReceiver",
        "android.telephony.SmsMessage",
        "sendTextMessage",
    ):
        if forbidden in content:
            raise RuntimeError(f"Forbidden SMS API reference {forbidden} in {generated}")
