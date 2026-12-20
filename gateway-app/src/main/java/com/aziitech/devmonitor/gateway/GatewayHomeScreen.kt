package com.aziitech.devmonitor.gateway

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import android.graphics.Bitmap
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.rememberDrawerState
import com.aziitech.devmonitor.gateway.ui.AuroraBlue
import com.aziitech.devmonitor.gateway.ui.AuroraCyan
import com.aziitech.devmonitor.gateway.ui.AuroraEmerald
import com.aziitech.devmonitor.gateway.ui.AuroraFloatingWaitOverlay
import com.aziitech.devmonitor.gateway.ui.AuroraGlassCard
import com.aziitech.devmonitor.gateway.ui.AuroraHero
import com.aziitech.devmonitor.gateway.ui.AuroraMetricCard
import com.aziitech.devmonitor.gateway.ui.AuroraNavy
import com.aziitech.devmonitor.gateway.ui.AuroraNavy2
import com.aziitech.devmonitor.gateway.ui.AuroraSectionHeader
import com.aziitech.devmonitor.gateway.ui.AuroraStatusPill
import com.aziitech.devmonitor.gateway.ui.AuroraViolet
import com.aziitech.devmonitor.gateway.ui.DevMonitorButton
import com.aziitech.devmonitor.gateway.ui.DevMonitorNavGlyph
import com.aziitech.devmonitor.gateway.ui.DevMonitorOutlinedButton
import com.aziitech.devmonitor.gateway.ui.fieldPulseBackground
import kotlinx.coroutines.launch
import org.json.JSONObject

private data class GatewayNavigationItem(val label: String, val glyph: String, val tab: Int)

data class GatewaySimOption(
    val subscriptionId: Int,
    val slotIndex: Int,
    val carrierName: String,
    val ready: Boolean,
    val isGlobacom: Boolean
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GatewayHomeScreen(
    signedIn: Boolean,
    status: String,
    controllerUrl: String,
    gatewayDisplayName: String,
    gatewayId: String?,
    registrationState: String,
    onRetryRegistration: () -> Unit,
    pairingCode: String?,
    pairingExpiresAt: String?,
    busy: Boolean,
    onControllerUrlChange: (String) -> Unit,
    onGatewayDisplayNameChange: (String) -> Unit,
    onSignIn: () -> Unit,
    onVerifyToken: () -> Unit,
    onTestController: () -> Unit,
    onRegisterGateway: () -> Unit,
    onCreatePairingCode: () -> Unit,
    workerState: String,
    workerMessage: String,
    batteryOptimizationIgnored: Boolean,
    smsPermissionsGranted: Boolean,
    phoneStatePermissionGranted: Boolean,
    activeSimCount: Int,
    readySimCount: Int,
    availableGatewaySims: List<GatewaySimOption>,
    selectedSimSubscriptionId: Int?,
    onSelectGatewaySim: (Int) -> Unit,
    onAutoSelectGlo: () -> Unit,
    onRequestSmsReadiness: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onStartWorker: () -> Unit,
    onSaveAndStartGateway: () -> Unit,
    onStopWorker: () -> Unit,
    onCancelActiveJob: () -> Unit,
    outboundSmsEnabled: Boolean,
    onOutboundSmsEnabledChange: (Boolean) -> Unit,
    queueSnapshot: JSONObject?,
    queueLoading: Boolean,
    onRefreshQueue: () -> Unit,
    onResolveQuarantine: () -> Unit,
    operatorAdminAllowed: Boolean,
    operatorAdminOverview: JSONObject?,
    operatorAdminMessage: String,
    operatorAdminBusy: Boolean,
    onRefreshOperatorAdmin: () -> Unit,
    onClearOperatorQueue: () -> Unit,
    onPruneStaleGateways: () -> Unit,
    onFactoryReset: () -> Unit
) {
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    // Keep the active device card moving with controller lease changes; this is a
    // display refresh only and never claims work or sends SMS.
    LaunchedEffect(selectedTab) {
        if (selectedTab == 1) {
            while (true) {
                onRefreshQueue()
                kotlinx.coroutines.delay(1_500L)
            }
        }
    }
    val navLabels = remember { listOf("Dashboard", "Activity", "Setup", "Claim") }
    val drawerItems = remember(operatorAdminAllowed) {
        val base = listOf(
            GatewayNavigationItem("Dashboard", "home", 0),
            GatewayNavigationItem("Activity & queue", "devices", 1),
            GatewayNavigationItem("Phone setup & controls", "agents", 2),
            GatewayNavigationItem("Claim this Gateway", "settings", 3),
            GatewayNavigationItem("Settings", "settings", 4)
        )
        if (operatorAdminAllowed) base + GatewayNavigationItem("Admin Controls", "settings", 5) else base
    }
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()

    ModalNavigationDrawer(
        drawerState = drawerState,
        gesturesEnabled = true,
        scrimColor = Color.Black.copy(alpha = .62f),
        drawerContent = {
            ModalDrawerSheet(
                drawerContainerColor = AuroraNavy2,
                drawerContentColor = Color.White
            ) {
                Column(
                    Modifier.fillMaxWidth().background(
                        Brush.linearGradient(listOf(AuroraNavy, Color(0xFF0B3560), Color(0xFF123D3A)))
                    ).padding(horizontal = 18.dp, vertical = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Surface(
                            modifier = Modifier.size(48.dp),
                            shape = RoundedCornerShape(15.dp),
                            color = Color.White.copy(alpha = .10f)
                        ) {
                            Image(
                                painter = painterResource(com.aziitech.devmonitor.gateway.R.drawable.devmonitor_icon),
                                contentDescription = "DevMonitor",
                                modifier = Modifier.padding(6.dp)
                            )
                        }
                        Column {
                            Text("DevMonitor", color = Color.White, fontWeight = FontWeight.ExtraBold, style = MaterialTheme.typography.titleLarge)
                            Text("GATEWAY EDITION", color = AuroraCyan, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelSmall, letterSpacing = 1.1.sp)
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    AuroraStatusPill("COMMUNITY GATEWAY", AuroraEmerald)
                    Text("No personal account is needed for the intended community mode.", color = Color.White.copy(alpha = .65f), style = MaterialTheme.typography.bodySmall)
                }
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text("WORKSPACE", color = AuroraCyan, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.3.sp, modifier = Modifier.padding(start = 14.dp, bottom = 5.dp))
                    drawerItems.forEach { item ->
                        NavigationDrawerItem(
                            label = { Text(item.label, fontWeight = if (selectedTab == item.tab) FontWeight.Bold else FontWeight.Medium) },
                            selected = selectedTab == item.tab,
                            onClick = {
                                selectedTab = item.tab
                                scope.launch { drawerState.close() }
                            },
                            icon = { DevMonitorNavGlyph(item.glyph, selectedTab == item.tab) },
                            colors = NavigationDrawerItemDefaults.colors(
                                selectedContainerColor = AuroraBlue.copy(alpha = .20f),
                                selectedIconColor = AuroraCyan,
                                selectedTextColor = Color.White,
                                unselectedContainerColor = Color.Transparent,
                                unselectedIconColor = Color(0xFF9FB0C7),
                                unselectedTextColor = Color(0xFFD5E0ED)
                            )
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("DEVMonitor 5.0", color = AuroraCyan, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                    Text("Community pool participant", color = Color.White.copy(alpha = .62f), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    ) {
        Scaffold(
            containerColor = Color.Transparent,
            topBar = {
                TopAppBar(
                    title = {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Surface(
                                modifier = Modifier.size(38.dp),
                                shape = RoundedCornerShape(12.dp),
                                color = Color.Transparent
                            ) {
                                Box(
                                    Modifier.background(Brush.linearGradient(listOf(AuroraBlue, AuroraCyan))),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Image(
                                        painter = painterResource(com.aziitech.devmonitor.gateway.R.drawable.devmonitor_icon),
                                        contentDescription = "DevMonitor",
                                        modifier = Modifier.size(30.dp)
                                    )
                                }
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
                                Text("DevMonitor", color = Color.White, fontWeight = FontWeight.ExtraBold)
                                Text("GATEWAY EDITION", color = AuroraCyan, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                            }
                        }
                    },
                    navigationIcon = {
                        TextButton(onClick = { scope.launch { drawerState.open() } }) {
                            Text("☰", color = Color.White, style = MaterialTheme.typography.titleLarge)
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = AuroraNavy.copy(alpha = .98f),
                        titleContentColor = Color.White,
                        navigationIconContentColor = Color.White
                    )
                )
            },
            bottomBar = {
                NavigationBar(containerColor = AuroraNavy, contentColor = Color.White, tonalElevation = 0.dp) {
                    navLabels.forEachIndexed { index, label ->
                        NavigationBarItem(
                            selected = selectedTab == index,
                            onClick = { selectedTab = index },
                            icon = {
                                val glyph = when (index) {
                                    0 -> "home"
                                    1 -> "devices"
                                    2 -> "agents"
                                    else -> "settings"
                                }
                                DevMonitorNavGlyph(glyph, selectedTab == index)
                            },
                            label = { Text(label) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = Color.White,
                                selectedTextColor = Color.White,
                                indicatorColor = AuroraBlue.copy(alpha = .24f),
                                unselectedIconColor = Color(0xFF9FB0C7),
                                unselectedTextColor = Color(0xFF9FB0C7)
                            )
                        )
                    }
                }
            }
        ) { padding ->
            Box(
                Modifier.fillMaxSize()
                    .background(fieldPulseBackground(dark = true))
                    .padding(padding)
            ) {
                AnimatedContent(
                    targetState = selectedTab,
                    label = "gateway-screen-transition",
                    transitionSpec = {
                        (fadeIn() + slideInHorizontally { it / 12 }) togetherWith
                            (fadeOut() + slideOutHorizontally { -it / 12 })
                    }
                ) { tab ->
                    Column(
                        Modifier.fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        when (tab) {
                            0 -> GatewayOverviewContent(
                                signedIn, status, controllerUrl, gatewayDisplayName, gatewayId, registrationState, onRetryRegistration, busy,
                                onControllerUrlChange, onGatewayDisplayNameChange, onSignIn,
                                onVerifyToken, onTestController, onRegisterGateway, workerState, workerMessage, onSaveAndStartGateway, onStopWorker, { selectedTab = 2 }
                            )
                            1 -> GatewayQueueContent(queueSnapshot, queueLoading, onRefreshQueue)
                            2 -> GatewayPhoneContent(busy, workerState, workerMessage, gatewayId, controllerUrl, smsPermissionsGranted, phoneStatePermissionGranted, activeSimCount, readySimCount, availableGatewaySims, selectedSimSubscriptionId, onSelectGatewaySim, onAutoSelectGlo, onRequestSmsReadiness, onSaveAndStartGateway, onStopWorker, onCancelActiveJob, outboundSmsEnabled)
                            3 -> GatewayAccountContent(
                                signedIn, status, controllerUrl, gatewayDisplayName, gatewayId,
                                pairingCode, pairingExpiresAt, busy,
                                onControllerUrlChange, onGatewayDisplayNameChange, onSignIn,
                                onVerifyToken, onTestController, onRegisterGateway, onCreatePairingCode
                            )
                            4 -> GatewaySettingsContent(batteryOptimizationIgnored, onOpenBatterySettings, onResolveQuarantine)
                            5 -> GatewayOperatorAdminContent(
                                operatorAdminOverview, operatorAdminMessage, operatorAdminBusy,
                                onRefreshOperatorAdmin, onClearOperatorQueue, onPruneStaleGateways, onFactoryReset
                            )
                            else -> GatewaySettingsContent(batteryOptimizationIgnored, onOpenBatterySettings, onResolveQuarantine)
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                }
                if (busy) {
                    Box(
                        Modifier.align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp)
                    ) {
                        AuroraFloatingWaitOverlay(
                            title = "Working securely…",
                            message = "DevMonitor is completing your requested operation."
                        )
                    }
                }
            }
        }
    }
}


@Composable
private fun GatewayOperatorAdminContent(
    overview: JSONObject?,
    message: String,
    busy: Boolean,
    onRefresh: () -> Unit,
    onClearQueue: () -> Unit,
    onPruneGateways: () -> Unit,
    onFactoryReset: () -> Unit
) {
    var confirmAction by rememberSaveable { mutableStateOf("") }
    val batches = overview?.optJSONArray("batches")
    val gateways = overview?.optJSONArray("gateways")
    val uncertain = overview?.optJSONArray("ambiguous_attempts")
    if (confirmAction.isNotBlank()) {
        val action = confirmAction
        AlertDialog(
            onDismissRequest = { if (!busy) confirmAction = "" },
            title = { Text(when (action) { "queue" -> "Clear all unsent queue work?"; "factory" -> "Factory reset DevMonitor database?"; else -> "Remove stale gateways?" }) },
            text = { Text(when (action) { "queue" -> "Unsent queued work will be cancelled and requesting senders notified. Submitted or uncertain SMS attempts remain protected and must be resolved safely."; "factory" -> "This permanently clears controller operational data, gateway registrations, tenants, queue and SMS history. Only the active administrator account and role are preserved."; else -> "Gateways offline or stale for 24 hours will be revoked only when they have no active or uncertain SMS attempt. Historical records remain." }) },
            confirmButton = {
                TextButton(enabled = !busy, onClick = {
                    confirmAction = ""
                    when (action) { "queue" -> onClearQueue(); "factory" -> onFactoryReset(); else -> onPruneGateways() }
                }) { Text("Confirm") }
            },
            dismissButton = { TextButton(enabled = !busy, onClick = { confirmAction = "" }) { Text("Cancel") } }
        )
    }
    AuroraSectionHeader("Verified controller operator", "Admin Controls", "Administrative controls are shown only after the controller confirms the signed-in Firebase account has the operator role.")
    AuroraGlassCard(Modifier.fillMaxWidth(), AuroraViolet) {
        AuroraStatusPill(if (overview != null) "OPERATOR VERIFIED" else "ACCESS NOT VERIFIED", if (overview != null) AuroraEmerald else AuroraCyan)
        Text(message, color = MaterialTheme.colorScheme.onSurfaceVariant)
        DevMonitorOutlinedButton(onClick = onRefresh, modifier = Modifier.fillMaxWidth(), enabled = !busy) { Text("Refresh operator status and queue") }
        DevMonitorButton(onClick = { confirmAction = "queue" }, modifier = Modifier.fillMaxWidth(), enabled = overview != null && !busy) { Text("Clear all unsent queue work") }
        DevMonitorOutlinedButton(onClick = { confirmAction = "gateways" }, modifier = Modifier.fillMaxWidth(), enabled = overview != null && !busy) { Text("Remove stale / inactive gateways") }
        DevMonitorOutlinedButton(onClick = { confirmAction = "factory" }, modifier = Modifier.fillMaxWidth(), enabled = overview != null && !busy) { Text("Factory reset database") }
    }
    AuroraGlassCard(Modifier.fillMaxWidth(), AuroraBlue) {
        Text("Queue and controller overview", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Text("Batches: ${batches?.length() ?: 0} • Gateways: ${gateways?.length() ?: 0} • Uncertain SMS attempts: ${uncertain?.length() ?: 0}", color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (batches != null) for (i in 0 until batches.length()) {
            val batch = batches.optJSONObject(i) ?: continue
            Text("${batch.optString("status")} • ${batch.optInt("total_jobs")} devices", fontWeight = FontWeight.SemiBold)
            Text("Pending ${batch.optInt("pending_jobs")} • Active/uncertain ${batch.optInt("active_jobs")} • Failed ${batch.optInt("failed_jobs")} • Cancelled ${batch.optInt("cancelled_jobs")}", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            Text("Batch ${batch.optString("id")}", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
            HorizontalDivider()
        }
        if (gateways != null) for (i in 0 until gateways.length()) {
            val gateway = gateways.optJSONObject(i) ?: continue
            Text("${gateway.optString("display_name")} • ${gateway.optString("health_state")}", fontWeight = FontWeight.SemiBold)
            Text("SMS ${gateway.optBoolean("sms_permission_ready")} • Inbox ${gateway.optBoolean("inbox_read_ready")} • Telephony ${gateway.optBoolean("telephony_ready")} • Network ${gateway.optBoolean("network_ready")}", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            if (gateway.optString("quarantined_reason").isNotBlank()) Text(gateway.optString("quarantined_reason"), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            HorizontalDivider()
        }
        if (uncertain != null) for (i in 0 until uncertain.length()) {
            val attempt = uncertain.optJSONObject(i) ?: continue
            Text("Review required • ${attempt.optString("state")} • ${attempt.optString("id")}", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun GatewayOverviewContent(
    signedIn: Boolean,
    status: String,
    controllerUrl: String,
    gatewayDisplayName: String,
    gatewayId: String?,
    registrationState: String,
    onRetryRegistration: () -> Unit,
    busy: Boolean,
    onControllerUrlChange: (String) -> Unit,
    onGatewayDisplayNameChange: (String) -> Unit,
    onSignIn: () -> Unit,
    onVerifyToken: () -> Unit,
    onTestController: () -> Unit,
    onRegisterGateway: () -> Unit,
    workerState: String,
    workerMessage: String,
    onSaveAndStartGateway: () -> Unit,
    onStopWorker: () -> Unit,
    onOpenSetup: () -> Unit
) {
    val workerActive = workerState == "RUNNING" || workerState == "PAUSED" || workerState == "STARTING" || workerState == "DEGRADED" || workerState == "VERIFYING_REGISTRATION" || workerState == "VERIFY_UNAVAILABLE"
    val canStart = registrationState == "REGISTERED" && gatewayId != null && controllerUrl.startsWith("https://", ignoreCase = true) && !workerActive && !busy
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        AuroraHero(
            title = "Community gateway",
            value = when (registrationState) {
                "REGISTERED" -> "Registered"
                "VERIFYING" -> "Verifying…"
                "UNABLE_TO_VERIFY" -> "Unable to verify"
                else -> "Not Registered"
            },
            subtitle = "This phone can help process authorised DevMonitor jobs for the shared gateway pool.",
            meta = "Community mode is the default • Personal account is optional",
            modifier = Modifier.fillMaxWidth()
        )
        AuroraGlassCard(Modifier.fillMaxWidth(), AuroraEmerald) {
            Text("Get this gateway started", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(
                "Save this phone as a community Gateway. Android will ask for SMS and phone permissions the first time; after that, registration and Gateway startup happen automatically. No personal account is required.",
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            when (registrationState) {
                "REGISTERED" -> DevMonitorButton(
                    onClick = onSaveAndStartGateway,
                    modifier = Modifier.fillMaxWidth(),
                    enabled = canStart
                ) { Text(if (workerActive) "Gateway service active" else "Start Gateway") }
                "VERIFYING" -> Text("Checking registration with the backend. Worker activity is paused.")
                "UNABLE_TO_VERIFY" -> DevMonitorOutlinedButton(
                    onClick = onRetryRegistration,
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !busy
                ) { Text("Retry registration check") }
                else -> DevMonitorButton(
                    onClick = onRegisterGateway,
                    modifier = Modifier.fillMaxWidth(),
                    enabled = controllerUrl.startsWith("https://", ignoreCase = true) && !busy
                ) { Text("Register Gateway") }
            }
            DevMonitorOutlinedButton(
                onClick = onStopWorker,
                modifier = Modifier.fillMaxWidth(),
                enabled = workerActive && !busy
            ) { Text("Stop Gateway") }
            DevMonitorOutlinedButton(
                onClick = onOpenSetup,
                modifier = Modifier.fillMaxWidth(),
                enabled = !busy
            ) { Text("Configure phone and SIM") }
        }
        AuroraGlassCard(Modifier.fillMaxWidth(), AuroraCyan) {
            Text("Current status", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            AuroraStatusPill(
                when (registrationState) {
                    "REGISTERED" -> "GATEWAY REGISTERED"
                    "VERIFYING" -> "VERIFYING REGISTRATION"
                    "UNABLE_TO_VERIFY" -> "UNABLE TO VERIFY"
                    else -> "NOT REGISTERED"
                },
                if (registrationState == "REGISTERED") AuroraEmerald else AuroraCyan
            )
            Text("Gateway ID: ${gatewayId ?: "Not assigned"}", color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("Service state: $workerState", color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (workerState == "DEGRADED") {
                Text(workerMessage, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            Text(status, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
        AuroraGlassCard(Modifier.fillMaxWidth(), AuroraBlue) {
            Text("Help the community. Keep priority for your own jobs.", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(
                "While this Gateway is available, it may send and receive SMS messages for other DevMonitor users' checks. You may therefore see SMS activity even when you have not started a check yourself. When you start your own SMS check, your jobs get priority on this Gateway. Any SMS already in progress is safely resolved first.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}

@Composable
private fun GatewayQueueContent(
    snapshot: JSONObject?,
    loading: Boolean,
    onRefresh: () -> Unit
) {
    val active = snapshot?.optJSONObject("active_attempt")
    val waiting = snapshot?.optJSONArray("waiting_jobs")
    val waitingCount = snapshot?.optInt("waiting_count") ?: 0
    val dispatch = snapshot?.optJSONObject("dispatch_state")
    AuroraSectionHeader("Processing queue", "Gateway queue", "Live view of this phone's active lease and globally shared jobs that remain individually authorised by each requesting account.")
    AuroraGlassCard(Modifier.fillMaxWidth(), AuroraBlue) {
        AuroraStatusPill(
            snapshot?.optString("worker_health") ?: "NOT REFRESHED",
            if (snapshot?.optString("worker_health") == "READY") AuroraEmerald else AuroraCyan
        )
        Text("Waiting jobs visible to this Gateway: $waitingCount", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Text("Requester turn: ${dispatch?.optString("state") ?: "Unknown"}", color = MaterialTheme.colorScheme.onSurfaceVariant)
        val cooldownSeconds = dispatch?.optInt("retry_after_seconds") ?: 0
        if (cooldownSeconds > 0) {
            Text(
                "Cooldown · %d:%02d remaining before the next requester can start.".format(cooldownSeconds / 60, cooldownSeconds % 60),
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
        }
        Text("Heartbeat: ${snapshot?.optString("heartbeat_at") ?: "Not available"}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        DevMonitorButton(onClick = onRefresh, modifier = Modifier.fillMaxWidth(), enabled = !loading) {
            Text(if (loading) "Refreshing queue…" else "Refresh queue")
        }
        if (active != null) {
            AuroraSectionHeader("Active transaction", "Current job", "An already leased or sent SMS remains tied to this attempt until it is safely resolved.")
            AnimatedContent(
                targetState = active.optString("canonical_device_id") to active.optString("state"),
                transitionSpec = {
                    (slideInHorizontally { it / 3 } + fadeIn()) togetherWith
                        (slideOutHorizontally { -it / 3 } + fadeOut())
                },
                label = "gateway-current-device"
            ) { (deviceCode, attemptState) ->
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("NOW SENDING", color = AuroraCyan, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.ExtraBold)
                    Text(deviceCode, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.ExtraBold)
                    Text(
                        when (attemptState.uppercase()) {
                            "AWAITING_REPLY" -> "SMS sent • Waiting for 3030 reply"
                            "SENDING" -> "Sending SMS request…"
                            "LEASED" -> "Preparing SMS request…"
                            "COMPLETED" -> "Result received • Advancing to next device"
                            else -> attemptState.replace('_', ' ').lowercase().replaceFirstChar { it.uppercase() }
                        },
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Text("Lease expires: ${active.optString("lease_expires_at")}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            Text("No active job is currently leased to this phone.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        AuroraSectionHeader("Waiting work", "Available jobs", "The controller remains authoritative for global pool fairness, requester turns, Gateway eligibility and lease assignment.")
        if (waiting == null || waiting.length() == 0) {
            Text("No waiting jobs are currently visible to this Gateway.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            for (index in 0 until waiting.length()) {
                val job = waiting.optJSONObject(index) ?: continue
                Column(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(job.optString("canonical_device_id"), fontWeight = FontWeight.SemiBold)
                    Text("${job.optString("query_profile")} • ${job.optString("state")} • Attempt ${job.optInt("attempt_count")}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        Text(
            snapshot?.optString("note") ?: "Start the Gateway service and refresh to load the authenticated queue snapshot.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun GatewayPhoneContent(
    busy: Boolean,
    workerState: String,
    workerMessage: String,
    gatewayId: String?,
    controllerUrl: String,
    smsPermissionsGranted: Boolean,
    phoneStatePermissionGranted: Boolean,
    activeSimCount: Int,
    readySimCount: Int,
    availableGatewaySims: List<GatewaySimOption>,
    selectedSimSubscriptionId: Int?,
    onSelectGatewaySim: (Int) -> Unit,
    onAutoSelectGlo: () -> Unit,
    onRequestSmsReadiness: () -> Unit,
    onSaveAndStartGateway: () -> Unit,
    onStopWorker: () -> Unit,
    onCancelActiveJob: () -> Unit,
    outboundSmsEnabled: Boolean
) {
    var confirmEnableDispatch by rememberSaveable { mutableStateOf(false) }
    val active = workerState == "RUNNING" || workerState == "PAUSED" || workerState == "STARTING" || workerState == "DEGRADED"
    AuroraSectionHeader("Phone availability", "Gateway status", "Save once to grant SMS access, enrol this phone and start receiving authorised requests.")
    AuroraGlassCard(Modifier.fillMaxWidth(), AuroraEmerald) {
        Text("One-step Gateway setup", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Text("Tap Start Gateway. Android will request SMS and phone permissions the first time. The app then enrols this phone, selects an available SIM when unambiguous, enables authorised queue processing and starts the Gateway service.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        DevMonitorButton(onClick = onSaveAndStartGateway, modifier = Modifier.fillMaxWidth(), enabled = !active && !busy) {
            Text(if (active) "Gateway service active" else if (busy) "Saving Gateway setup…" else "Start Gateway")
        }
    }
    AuroraGlassCard(Modifier.fillMaxWidth(), AuroraEmerald) {
        AuroraStatusPill(
            when (workerState) {
                "RUNNING" -> "SERVICE ACTIVE"
                "PAUSED" -> "HEARTBEAT PAUSED"
                "STARTING" -> "STARTING"
                "DEGRADED" -> "CONTROLLER RECONNECTING"
                else -> "WORKER STOPPED"
            },
            if (workerState == "RUNNING") AuroraEmerald else AuroraCyan
        )
        Text("Service state: $workerState", color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            "When this phone is online and READY, it automatically receives authorised jobs from the shared queue. If it is stopped, offline or reconnecting, it cannot process jobs until its heartbeat returns.",
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        DevMonitorOutlinedButton(
            onClick = onStopWorker,
            modifier = Modifier.fillMaxWidth(),
            enabled = active
        ) { Text("Stop Gateway service") }
        DevMonitorOutlinedButton(
            onClick = onCancelActiveJob,
            modifier = Modifier.fillMaxWidth(),
            enabled = active && gatewayId != null && controllerUrl.startsWith("https://", ignoreCase = true)
        ) { Text("Cancel active job") }
        Text(
            workerMessage,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall
        )
        Text(
            "Pause, resume and stop controls are also available in the persistent notification while the service is active.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall
        )
    }
    AuroraGlassCard(Modifier.fillMaxWidth(), AuroraCyan) {
        Text("SMS and SIM readiness", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        AuroraStatusPill(
            when {
                !smsPermissionsGranted -> "SMS PERMISSIONS NEEDED"
                !phoneStatePermissionGranted -> "PHONE STATE PERMISSION NEEDED"
                activeSimCount == 0 -> "NO ACTIVE SIM DETECTED"
                readySimCount == 0 -> "SIM NOT READY"
                else -> "PERMISSIONS + SIM READY"
            },
            if (smsPermissionsGranted && phoneStatePermissionGranted && activeSimCount > 0 && readySimCount > 0) AuroraEmerald else AuroraCyan
        )
        Text("SMS send/receive permissions: ${if (smsPermissionsGranted) "granted" else "not granted"}", color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text("Phone-state permission: ${if (phoneStatePermissionGranted) "granted" else "not granted"}", color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text("Active SIM subscriptions: $activeSimCount • SIMs reporting READY: $readySimCount", color = MaterialTheme.colorScheme.onSurfaceVariant)
        var simMenuExpanded by remember { mutableStateOf(false) }
        val selectedSim = availableGatewaySims.firstOrNull { it.subscriptionId == selectedSimSubscriptionId }
        val readyGloCount = availableGatewaySims.count { it.ready && it.isGlobacom }
        Text("SIM for Gateway SMS", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        Box(Modifier.fillMaxWidth()) {
            DevMonitorOutlinedButton(
                onClick = { simMenuExpanded = true },
                modifier = Modifier.fillMaxWidth(),
                enabled = availableGatewaySims.any { it.ready }
            ) {
                Text(selectedSim?.let { "SIM ${it.slotIndex + 1} • ${it.carrierName}${if (it.isGlobacom) " • Glo" else ""}" } ?: "Choose a SIM")
            }
            androidx.compose.material3.DropdownMenu(
                expanded = simMenuExpanded,
                onDismissRequest = { simMenuExpanded = false }
            ) {
                availableGatewaySims.forEach { sim ->
                    androidx.compose.material3.DropdownMenuItem(
                        text = {
                            Text("SIM ${sim.slotIndex + 1} • ${sim.carrierName}${if (sim.isGlobacom) " • GLO" else ""}${if (sim.ready) " • READY" else " • NOT READY"}")
                        },
                        onClick = {
                            simMenuExpanded = false
                            if (sim.ready) onSelectGatewaySim(sim.subscriptionId)
                        },
                        enabled = sim.ready
                    )
                }
            }
        }
        if (selectedSim == null) {
            Text(when {
                readyGloCount > 1 -> "More than one READY Glo SIM was detected. Choose the intended line manually; Gateway will not guess between Glo subscriptions."
                readyGloCount == 1 -> "One READY Glo SIM is detected and will be selected automatically. You can still choose another SIM manually."
                else -> "No READY Glo SIM is detected. Choose a SIM manually if you want to use another network, or insert/enable a Glo SIM."
            }, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        } else {
            AuroraStatusPill("SELECTED • SIM ${selectedSim.slotIndex + 1}", if (selectedSim.ready) AuroraEmerald else AuroraCyan)
            Text("${selectedSim.carrierName} is selected${if (selectedSim.isGlobacom) " as the preferred Glo line" else " by manual override"}. If this subscription becomes unavailable, Gateway SMS work must pause; the phone's default Messaging-app SIM is never used as a fallback.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
        DevMonitorOutlinedButton(onClick = onAutoSelectGlo, modifier = Modifier.fillMaxWidth()) {
            Text("Auto-select Glo")
        }
        Text(
            "SMS permissions are requested by the Start Gateway button above. No SMS is sent during setup; actual messages are sent only for authorised jobs from the DevMonitor queue.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall
        )
    }
    AuroraGlassCard(Modifier.fillMaxWidth(), AuroraEmerald) {
        Text("SMS request processing", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        AuroraStatusPill(
            if (outboundSmsEnabled) "ENABLED" else "NOT SAVED",
            if (outboundSmsEnabled) AuroraEmerald else AuroraCyan
        )
        Text(
            if (outboundSmsEnabled)
                "This Gateway is enabled to claim authorised jobs from the other DevMonitor app versions and send the required 3030 SMS through the selected SIM. It still waits for the controller's lease and checks SIM, permissions and network readiness before each send."
            else
                "Tap Start Gateway above to enable authorised SMS request processing.",
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }

}


// Optional device-level controls are kept out of first-use setup.
@Composable
private fun GatewaySettingsContent(
    batteryOptimizationIgnored: Boolean,
    onOpenBatterySettings: () -> Unit,
    onResolveQuarantine: () -> Unit
) {
    var showQuarantineConfirmation by rememberSaveable { mutableStateOf(false) }
    var inboxReviewed by rememberSaveable { mutableStateOf(false) }
    if (showQuarantineConfirmation) {
        AlertDialog(
            onDismissRequest = { showQuarantineConfirmation = false; inboxReviewed = false },
            title = { Text("Resolve SMS channel quarantine?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("This action is only safe after checking the 3030 inbox and confirming that no reply from the previous request is still outstanding. The app will independently verify that the controller has no active attempt and that no local result is awaiting submission.")
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = inboxReviewed, onCheckedChange = { inboxReviewed = it })
                        Text("I reviewed the 3030 inbox and confirmed it is drained.")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showQuarantineConfirmation = false; onResolveQuarantine(); inboxReviewed = false }, enabled = inboxReviewed) { Text("Verify and resolve") }
            },
            dismissButton = { TextButton(onClick = { showQuarantineConfirmation = false; inboxReviewed = false }) { Text("Cancel") } }
        )
    }
    AuroraSectionHeader(
        "Gateway preferences",
        "Settings",
        "Optional device controls live here. They are not part of first-time Gateway setup."
    )
    AuroraGlassCard(Modifier.fillMaxWidth(), AuroraBlue) {
        Text("SMS channel recovery", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Text("If an uncertain 3030 transaction quarantines this phone, use this control only after reviewing the inbox. The app will refuse to clear quarantine while the controller or local database still shows an active or unsubmitted transaction.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        DevMonitorOutlinedButton(onClick = { showQuarantineConfirmation = true }, modifier = Modifier.fillMaxWidth()) { Text("Review and resolve quarantine") }
    }
    AuroraGlassCard(Modifier.fillMaxWidth(), AuroraBlue) {
        Text("Background operation", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Text("Battery optimisation", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        AuroraStatusPill(
            if (batteryOptimizationIgnored) "UNRESTRICTED" else "ANDROID MAY RESTRICT BACKGROUND WORK",
            if (batteryOptimizationIgnored) AuroraEmerald else AuroraCyan
        )
        Text(
            if (batteryOptimizationIgnored)
                "Android is currently allowing Gateway to run without its standard battery-optimisation restriction."
            else
                "Android battery optimisation may delay Gateway background work on some phones. This does not replace SMS permissions or a working network connection.",
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        DevMonitorOutlinedButton(
            onClick = onOpenBatterySettings,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(if (batteryOptimizationIgnored) "Review Android battery settings" else "Open battery optimisation settings")
        }
        Text(
            "Optional: you can leave this unchanged and use Gateway normally. If your phone regularly stops Gateway in the background, review Android's setting here. The exact wording is controlled by your phone manufacturer.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall
        )
    }
}

@Composable
private fun GatewayAccountContent(
    signedIn: Boolean,
    status: String,
    controllerUrl: String,
    gatewayDisplayName: String,
    gatewayId: String?,
    pairingCode: String?,
    pairingExpiresAt: String?,
    busy: Boolean,
    onControllerUrlChange: (String) -> Unit,
    onGatewayDisplayNameChange: (String) -> Unit,
    onSignIn: () -> Unit,
    onVerifyToken: () -> Unit,
    onTestController: () -> Unit,
    onRegisterGateway: () -> Unit,
    onCreatePairingCode: () -> Unit
) {
    AuroraSectionHeader(
        "Optional personal ownership",
        "Claim this Gateway",
        "Community mode is the intended default. Use these account controls only when you want to attach this phone to your personal DevMonitor account."
    )
    AuroraGlassCard(Modifier.fillMaxWidth(), AuroraViolet) {
        AuroraStatusPill(
            if (gatewayId != null) "REGISTERED" else "NOT CLAIMED",
            if (gatewayId != null) AuroraEmerald else AuroraCyan
        )
        Text("Gateway ID", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
        Text(gatewayId ?: "No Gateway identity assigned", color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            "Create a temporary code on this phone, then enter it from the signed-in Full DevMonitor account. The code proves physical access and transfers this same Gateway ID; it never exposes the permanent Gateway credential.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall
        )
        Text(
            "Give your jobs priority",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = AuroraCyan
        )
        Text(
            "Claiming links this Gateway to your account. It can keep helping the community, but when you start your own SMS check, your jobs get priority on this Gateway before it returns to community work. Community SMS activity may happen automatically while the Gateway is available, even when you have not started a check.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall
        )
        Text(
            "Contribute a spare phone and keep priority when you need it.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.SemiBold
        )
        DevMonitorButton(
            onClick = onCreatePairingCode,
            modifier = Modifier.fillMaxWidth(),
            enabled = gatewayId != null && !busy
        ) { Text(if (pairingCode == null) "Generate pairing code + QR" else "Generate a new pairing code") }
        if (pairingCode != null) {
            Text("PAIRING CODE", color = AuroraCyan, fontWeight = FontWeight.Bold)
            Text(pairingCode, style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.ExtraBold)
            GatewayPairingQr("devmonitor-gateway-claim:" + pairingCode)
            Text("Expires: " + (pairingExpiresAt ?: "in five minutes"), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            Text("This code is single-use. Generating another code invalidates the previous one.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
    }
    AuroraGlassCard(Modifier.fillMaxWidth(), AuroraBlue) {
        Text("Account", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        AuroraStatusPill(if (signedIn) "SIGNED IN" else "NOT SIGNED IN", if (signedIn) AuroraEmerald else AuroraCyan)
        DevMonitorButton(onClick = onSignIn, modifier = Modifier.fillMaxWidth(), enabled = !busy) {
            Text(if (signedIn) "Switch account" else "Sign in / Create account")
        }
        DevMonitorOutlinedButton(onClick = onVerifyToken, modifier = Modifier.fillMaxWidth(), enabled = signedIn && !busy) {
            Text("Verify secure account session")
        }
    }
    AuroraGlassCard(Modifier.fillMaxWidth(), AuroraCyan) {
        Text("Community gateway enrolment", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Text(
            "Register this phone directly into the shared community pool. No DevMonitor sign-in or personal Google account is required. Account claiming with physical phone verification is a separate optional feature; community operation does not depend on it.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall
        )
        androidx.compose.material3.OutlinedTextField(
            value = controllerUrl,
            onValueChange = onControllerUrlChange,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text("HTTPS controller URL") },
            enabled = gatewayId == null && !busy
        )
        androidx.compose.material3.OutlinedTextField(
            value = gatewayDisplayName,
            onValueChange = onGatewayDisplayNameChange,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text("Gateway name") },
            enabled = gatewayId == null && !busy
        )
        DevMonitorButton(
            onClick = onRegisterGateway,
            modifier = Modifier.fillMaxWidth(),
            enabled = gatewayId == null && controllerUrl.startsWith("https://", ignoreCase = true) && gatewayDisplayName.isNotBlank() && !busy
        ) { Text("Register community Gateway") }
        DevMonitorOutlinedButton(
            onClick = onTestController,
            modifier = Modifier.fillMaxWidth(),
            enabled = signedIn && controllerUrl.isNotBlank() && !busy
        ) { Text("Test authenticated controller connection") }
    }
    AuroraGlassCard(Modifier.fillMaxWidth(), AuroraEmerald) {
        Text("Security", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Text(
            "The private controller credential is encrypted on this phone. A gateway may only be claimed by one account at a time, with fresh physical pairing proof.",
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(status, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun GatewayPairingQr(payload: String) {
    val bitmap = remember(payload) {
        val size = 512
        val matrix = QRCodeWriter().encode(payload, BarcodeFormat.QR_CODE, size, size)
        Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).also { image ->
            for (x in 0 until size) {
                for (y in 0 until size) {
                    image.setPixel(
                        x,
                        y,
                        if (matrix.get(x, y)) android.graphics.Color.BLACK else android.graphics.Color.WHITE
                    )
                }
            }
        }
    }
    Image(
        bitmap = bitmap.asImageBitmap(),
        contentDescription = "One-time Gateway account pairing QR code",
        modifier = Modifier.fillMaxWidth().height(240.dp)
    )
}
