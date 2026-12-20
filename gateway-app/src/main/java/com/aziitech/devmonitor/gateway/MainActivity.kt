package com.aziitech.devmonitor.gateway

import android.os.Bundle
import android.view.View
import android.os.Build
import android.content.Intent
import android.content.BroadcastReceiver
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.PowerManager
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toArgb
import androidx.lifecycle.lifecycleScope
import com.aziitech.devmonitor.gateway.auth.FirebaseAuthIdTokenProvider
import com.aziitech.devmonitor.gateway.auth.FirebaseBearerRequestSigner
import com.aziitech.devmonitor.gateway.ui.GatewayAuroraTheme
import com.aziitech.devmonitor.gateway.worker.AndroidGatewayCredentialStore
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.common.api.ApiException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.tasks.await

class MainActivity : ComponentActivity() {
    private var status by mutableStateOf("Sign in with Google to authenticate this dedicated Gateway phone.")
    private val defaultControllerUrl = "https://devmonitor-windows.isaiahoyegun.workers.dev"
    private var controllerUrl by mutableStateOf(defaultControllerUrl)
    private var gatewayDisplayName by mutableStateOf(Build.MODEL.orEmpty().take(80).ifBlank { "DevMonitor Gateway phone" })
    private var gatewayId by mutableStateOf<String?>(null)
    private var registrationState by mutableStateOf("VERIFYING")
    private var pairingCode by mutableStateOf<String?>(null)
    private var pairingExpiresAt by mutableStateOf<String?>(null)
    private var busy by mutableStateOf(false)
    private var signedIn by mutableStateOf(false)
    private var workerState by mutableStateOf("STOPPED")
    private var workerMessage by mutableStateOf("No operator action has been requested.")
    private var batteryOptimizationIgnored by mutableStateOf(false)
    private var smsPermissionsGranted by mutableStateOf(false)
    private var phoneStatePermissionGranted by mutableStateOf(false)
    private var activeSimCount by mutableStateOf(0)
    private var readySimCount by mutableStateOf(0)
    private var availableGatewaySims by mutableStateOf<List<GatewaySimOption>>(emptyList())
    private var selectedSimSubscriptionId by mutableStateOf<Int?>(null)
    private var outboundSmsEnabled by mutableStateOf(false)
    private var queueSnapshot by mutableStateOf<org.json.JSONObject?>(null)
    private var queueLoading by mutableStateOf(false)
    private var operatorAdminAllowed by mutableStateOf(false)
    private var operatorAdminOverview by mutableStateOf<org.json.JSONObject?>(null)
    private var operatorAdminMessage by mutableStateOf("Administrator access has not been checked.")
    private var operatorAdminBusy by mutableStateOf(false)

    private val firebaseTokens by lazy { FirebaseAuthIdTokenProvider() }
    private val credentialStore by lazy { AndroidGatewayCredentialStore(applicationContext) }
    private val notificationPermissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) status = "Notification permission was not granted. Android may limit where the foreground notification appears; the worker will still show its status in system task controls."
        launchGatewayWorkerService()
    }

    private val smsPermissionLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
        refreshSmsReadiness()
        if (results.values.any { !it }) {
            status = "Android permissions were not fully granted. Gateway has not started; tap Start Gateway again after allowing SMS and phone access."
        } else {
            completeGatewaySetup()
        }
    }

    private val signInLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode != RESULT_OK) {
            status = "Google sign-in was cancelled."
            busy = false
            return@registerForActivityResult
        }

        try {
            val account = GoogleSignIn.getSignedInAccountFromIntent(result.data)
                .getResult(ApiException::class.java)
            val idToken = account.idToken
            if (idToken.isNullOrBlank()) {
                status = "Google did not return an ID token. Check the Firebase Web OAuth client configuration."
                busy = false
                return@registerForActivityResult
            }

            val credential = GoogleAuthProvider.getCredential(idToken, null)
            lifecycleScope.launch {
                busy = true
                status = "Completing secure Firebase sign-in…"
                try {
                    FirebaseAuth.getInstance().signInWithCredential(credential).await()
                    firebaseTokens.getIdToken(forceRefresh = true)
                    signedIn = FirebaseAuth.getInstance().currentUser != null
                    refreshOperatorAdmin()
                    status = "Google sign-in successful. Firebase identity is ready; its token is not displayed or stored."
                } catch (error: Exception) {
                    status = "Firebase sign-in failed: ${error.localizedMessage ?: "Unknown error"}"
                } finally {
                    busy = false
                }
            }
        } catch (error: Exception) {
            status = "Google sign-in failed: ${error.localizedMessage ?: "Unknown error"}"
            busy = false
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        signedIn = FirebaseAuth.getInstance().currentUser != null
        val gatewayPreferences = getSharedPreferences(GatewayForegroundService.PREFERENCES, MODE_PRIVATE)
        controllerUrl = gatewayPreferences
            .getString(GatewayForegroundService.KEY_CONTROLLER_URL, defaultControllerUrl)
            .orEmpty()
            .ifBlank { defaultControllerUrl }
        // Seed the known production controller only when no endpoint has been saved.
        // A previously registered Gateway's encrypted pinned endpoint still takes precedence below.
        gatewayPreferences.edit()
            .putString(GatewayForegroundService.KEY_CONTROLLER_URL, controllerUrl)
            .apply()
        workerState = GatewayForegroundService.readState(this)
        val gatewayPrefs = getSharedPreferences(GatewayForegroundService.PREFERENCES, MODE_PRIVATE)
        outboundSmsEnabled = gatewayPrefs.getBoolean(GatewayForegroundService.KEY_OUTBOUND_SMS_ENABLED, false)
        if (!gatewayPrefs.getBoolean(GatewayForegroundService.KEY_OUTBOUND_SMS_OPT_IN_CONFIRMED, false)) {
            // Older builds silently persisted the default ON state. Treat that legacy value as unconfirmed.
            // The operator must explicitly press Start Gateway once after this upgrade.
            outboundSmsEnabled = false
            gatewayPrefs.edit().putBoolean(GatewayForegroundService.KEY_OUTBOUND_SMS_ENABLED, false).apply()
        }
        workerMessage = getSharedPreferences(GatewayForegroundService.PREFERENCES, MODE_PRIVATE)
            .getString(GatewayForegroundService.KEY_WORKER_MESSAGE, "No operator action has been requested.")
            .orEmpty()
        // Registration is revalidated against the backend in onResume; local credentials
        // are never treated as proof that the backend registration still exists.
        if (signedIn) refreshOperatorAdmin()
        if (signedIn && status.startsWith("Sign in")) {
            status = "A Firebase account is already signed in. Verify the session or register this phone."
        }

        setContent {
            val darkTheme = androidx.compose.foundation.isSystemInDarkTheme()
            GatewayAuroraTheme(darkTheme = darkTheme) {
                val statusBarColor = MaterialTheme.colorScheme.background.toArgb()
                val navigationBarColor = MaterialTheme.colorScheme.surface.toArgb()
                SideEffect {
                    window.statusBarColor = statusBarColor
                    window.navigationBarColor = navigationBarColor
                    window.decorView.systemUiVisibility = if (darkTheme) 0 else
                        (View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR)
                }
                GatewayHomeScreen(
                    signedIn = signedIn,
                    status = status,
                    controllerUrl = controllerUrl,
                    gatewayDisplayName = gatewayDisplayName,
                    gatewayId = gatewayId,
                    registrationState = registrationState,
                    onRetryRegistration = { verifySavedRegistration() },
                    pairingCode = pairingCode,
                    pairingExpiresAt = pairingExpiresAt,
                    busy = busy,
                    workerState = workerState,
                    workerMessage = workerMessage,
                    batteryOptimizationIgnored = batteryOptimizationIgnored,
                    smsPermissionsGranted = smsPermissionsGranted,
                    phoneStatePermissionGranted = phoneStatePermissionGranted,
                    activeSimCount = activeSimCount,
                    readySimCount = readySimCount,
                    availableGatewaySims = availableGatewaySims,
                    selectedSimSubscriptionId = selectedSimSubscriptionId,
                    onSelectGatewaySim = { subscriptionId -> selectGatewaySim(subscriptionId) },
                    onAutoSelectGlo = { enableAutomaticGloSelection() },
                    onRequestSmsReadiness = { requestSmsReadiness() },
                    onOpenBatterySettings = { openBatteryOptimizationSettings() },
                    onStartWorker = { requestGatewayWorkerStart() },
                    onSaveAndStartGateway = { saveAndStartGateway() },
                    onStopWorker = { stopGatewayWorker() },
                    onCancelActiveJob = { requestActiveJobCancellation() },
                    outboundSmsEnabled = outboundSmsEnabled,
                    onOutboundSmsEnabledChange = { enabled -> setOutboundSmsDispatchEnabled(enabled) },
                    queueSnapshot = queueSnapshot,
                    queueLoading = queueLoading,
                    onRefreshQueue = { refreshGatewayQueue() },
                    onResolveQuarantine = { requestGatewayQuarantineResolution() },
                    operatorAdminAllowed = operatorAdminAllowed,
                    operatorAdminOverview = operatorAdminOverview,
                    operatorAdminMessage = operatorAdminMessage,
                    operatorAdminBusy = operatorAdminBusy,
                    onRefreshOperatorAdmin = { refreshOperatorAdmin() },
                    onClearOperatorQueue = { performOperatorAdminAction("queue") },
                    onPruneStaleGateways = { performOperatorAdminAction("gateways") },
                    onFactoryReset = { performOperatorAdminAction("factory") },

                    onControllerUrlChange = {
                        controllerUrl = it
                        getSharedPreferences(GatewayForegroundService.PREFERENCES, MODE_PRIVATE).edit()
                            .putString(GatewayForegroundService.KEY_CONTROLLER_URL, it.trim()).apply()
                    },
                    onGatewayDisplayNameChange = { gatewayDisplayName = it.take(80) },
                    onSignIn = { beginGoogleSignIn() },
                    onVerifyToken = { verifyFirebaseToken() },
                    onTestController = { testControllerConnection() },
                    onRegisterGateway = { registerGateway() },
                    onCreatePairingCode = { createGatewayPairingCode() }
                )
            }
        }
    }

    private val workerStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: android.content.Context?, intent: Intent?) {
            if (intent?.action == GatewayForegroundService.ACTION_STATE_CHANGED) {
                workerState = intent.getStringExtra(GatewayForegroundService.EXTRA_STATE)
                    ?: GatewayForegroundService.readState(this@MainActivity)
                workerMessage = intent.getStringExtra(GatewayForegroundService.EXTRA_STATUS)
                    ?: getSharedPreferences(GatewayForegroundService.PREFERENCES, MODE_PRIVATE)
                        .getString(GatewayForegroundService.KEY_WORKER_MESSAGE, workerMessage).orEmpty()
                if (workerState == GatewayForegroundService.STATE_NOT_REGISTERED) {
                    gatewayId = null
                    registrationState = "NOT_REGISTERED"
                    status = "Not Registered. The backend no longer recognises this Gateway. Tap Register Gateway to enrol it again."
                } else if (workerState == GatewayForegroundService.STATE_VERIFY_UNAVAILABLE) {
                    registrationState = "UNABLE_TO_VERIFY"
                    status = "Unable to Verify Registration. The Worker is paused until the backend can be checked. Tap Retry."
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        val filter = IntentFilter(GatewayForegroundService.ACTION_STATE_CHANGED)
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(workerStateReceiver, filter, android.content.Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(workerStateReceiver, filter)
        }
    }

    override fun onStop() {
        runCatching { unregisterReceiver(workerStateReceiver) }
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        workerState = GatewayForegroundService.readState(this)
        workerMessage = getSharedPreferences(GatewayForegroundService.PREFERENCES, MODE_PRIVATE)
            .getString(GatewayForegroundService.KEY_WORKER_MESSAGE, workerMessage).orEmpty()
        refreshBatteryOptimizationStatus()
        if (signedIn) refreshOperatorAdmin()
        refreshSmsReadiness()
        verifySavedRegistration()
    }

    private fun verifySavedRegistration() {
        lifecycleScope.launch {
            registrationState = "VERIFYING"
            status = "Verifying Gateway registration with the controller…"
            val saved = try {
                withContext(Dispatchers.IO) { credentialStore.load() }
            } catch (error: Exception) {
                stopService(Intent(this@MainActivity, GatewayForegroundService::class.java))
                gatewayId = null
                registrationState = "UNABLE_TO_VERIFY"
                status = "Unable to Verify Registration. The saved Gateway identity could not be unlocked. Retry the check; do not register again yet."
                return@launch
            }
            if (saved == null) {
                stopService(Intent(this@MainActivity, GatewayForegroundService::class.java))
                getSharedPreferences(GatewayForegroundService.PREFERENCES, MODE_PRIVATE).edit()
                    .putBoolean(GatewayForegroundService.KEY_OUTBOUND_SMS_ENABLED, false).apply()
                gatewayId = null
                registrationState = "NOT_REGISTERED"
                status = "Not Registered. This phone has no saved Gateway credential. Use Register Gateway to enrol it."
                return@launch
            }
            val pinnedUrl = saved.controllerBaseUrl?.takeIf { it.startsWith("https://", ignoreCase = true) }
            if (pinnedUrl == null) {
                stopService(Intent(this@MainActivity, GatewayForegroundService::class.java))
                gatewayId = saved.gatewayId
                registrationState = "UNABLE_TO_VERIFY"
                status = "Unable to Verify Registration. The saved controller address is missing; retry after restoring the original HTTPS endpoint."
                return@launch
            }
            controllerUrl = pinnedUrl
            getSharedPreferences(GatewayForegroundService.PREFERENCES, MODE_PRIVATE).edit()
                .putString(GatewayForegroundService.KEY_CONTROLLER_URL, pinnedUrl).apply()
            try {
                val client = GatewayWorkerControllerClient(
                    baseUrl = pinnedUrl,
                    gatewayTokenProvider = {
                        withContext(Dispatchers.IO) {
                            credentialStore.load()?.gatewayToken
                                ?: throw IllegalStateException("Saved Gateway credential is unavailable")
                        }
                    }
                )
                withContext(Dispatchers.IO) { client.verifyRegistration(saved.gatewayId) }
                gatewayId = saved.gatewayId
                registrationState = "REGISTERED"
                status = "Gateway Registered. The backend has confirmed this installation."
                if (workerState == GatewayForegroundService.STATE_VERIFY_UNAVAILABLE) {
                    workerState = GatewayForegroundService.STATE_STOPPED
                }
                refreshGatewayQueue()
            } catch (error: GatewayControllerHttpException) {
                if (error.statusCode == 401 || error.statusCode == 403 || error.statusCode == 404) {
                    withContext(Dispatchers.IO) { credentialStore.clear() }
                    getSharedPreferences(GatewayForegroundService.PREFERENCES, MODE_PRIVATE).edit()
                        .putBoolean(GatewayForegroundService.KEY_OUTBOUND_SMS_ENABLED, false).apply()
                    stopService(Intent(this@MainActivity, GatewayForegroundService::class.java))
                    gatewayId = null
                    registrationState = "NOT_REGISTERED"
                    workerState = GatewayForegroundService.STATE_NOT_REGISTERED
                    status = "Not Registered. The backend no longer recognises this Gateway (it may have been removed by Factory Reset). Tap Register Gateway to create a new registration."
                } else {
                    gatewayId = saved.gatewayId
                    registrationState = "UNABLE_TO_VERIFY"
                    status = "Unable to Verify Registration. The controller returned HTTP ${error.statusCode}. No Worker activity is permitted. Tap Retry."
                }
            } catch (error: Exception) {
                gatewayId = saved.gatewayId
                registrationState = "UNABLE_TO_VERIFY"
                status = "Unable to Verify Registration. The controller could not be reached or its response was invalid. No Worker activity is permitted. Tap Retry."
            }
        }
    }

    private fun operatorAdminClient(): GatewayOperatorAdminClient =
        GatewayOperatorAdminClient(controllerUrl, FirebaseBearerRequestSigner(firebaseTokens))

    private fun refreshOperatorAdmin() {
        if (FirebaseAuth.getInstance().currentUser == null) {
            operatorAdminAllowed = false
            operatorAdminOverview = null
            operatorAdminMessage = "Sign in with the verified administrator account to check operator access."
            return
        }
        lifecycleScope.launch {
            operatorAdminBusy = true
            try {
                val client = operatorAdminClient()
                operatorAdminAllowed = client.status()
                if (operatorAdminAllowed) {
                    operatorAdminOverview = client.overview()
                    operatorAdminMessage = "Verified controller operator access."
                } else {
                    operatorAdminOverview = null
                    operatorAdminMessage = "This signed-in account does not have controller administrator privileges."
                }
            } catch (error: Exception) {
                operatorAdminAllowed = false
                operatorAdminOverview = null
                operatorAdminMessage = error.localizedMessage ?: "Could not verify administrator access."
            } finally {
                operatorAdminBusy = false
            }
        }
    }

    private fun performOperatorAdminAction(action: String) {
        if (!operatorAdminAllowed || operatorAdminBusy) return
        lifecycleScope.launch {
            operatorAdminBusy = true
            try {
                val client = operatorAdminClient()
                val result = when (action) {
                    "queue" -> client.clearQueue()
                    "gateways" -> client.pruneStaleGateways()
                    "factory" -> client.factoryReset()
                    else -> throw IllegalArgumentException("Unknown administrator action")
                }
                operatorAdminMessage = if (action == "queue") {
                    "Queue reset complete: ${result.optInt("cancelled_unsent")} unsent jobs cancelled; ${result.optInt("protected_inflight_or_uncertain")} submitted or uncertain jobs protected. Senders notified."
                } else if (action == "gateways") {
                    "Stale gateway cleanup complete: ${result.optInt("removed")} gateway(s) removed."
                } else {
                    operatorAdminOverview = null
                    "Factory reset complete. Operational data cleared; the active administrator account and role were preserved."
                }
                operatorAdminOverview = client.overview()
            } catch (error: Exception) {
                operatorAdminMessage = "Administrator action failed: ${error.localizedMessage ?: "unknown error"}"
            } finally {
                operatorAdminBusy = false
            }
        }
    }

    private fun refreshBatteryOptimizationStatus() {
        val powerManager = getSystemService(POWER_SERVICE) as PowerManager
        batteryOptimizationIgnored = powerManager.isIgnoringBatteryOptimizations(packageName)
    }

    private fun openBatteryOptimizationSettings() {
        runCatching {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            status = "Android battery-optimization settings opened. Find DevMonitor Gateway and choose the appropriate unrestricted or not-optimized option if you approve."
        }.onFailure {
            status = "Android could not open battery-optimization settings. Open Settings and search for Battery optimization or App battery usage."
        }
    }
    /**
     * Single first-use action. Android's SMS/phone permission request is launched
     * by Save & Start; registration, SIM selection, dispatch enablement and
     * foreground-service startup then proceed automatically when ready.
     */
    private fun saveAndStartGateway() {
        if (registrationState != "REGISTERED" || gatewayId == null) {
            status = "Start blocked. Verify or register this Gateway with the backend first."
            return
        }
        val permissions = arrayOf(
            android.Manifest.permission.SEND_SMS,
            android.Manifest.permission.RECEIVE_SMS,
            android.Manifest.permission.READ_SMS,
            android.Manifest.permission.READ_PHONE_STATE
        )
        val missing = permissions.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) {
            status = "Allow the requested SMS and phone permissions to save and start this Gateway."
            smsPermissionLauncher.launch(missing.toTypedArray())
            return
        }
        completeGatewaySetup()
    }

    private fun completeGatewaySetup() {
        refreshSmsReadiness()
        if (!smsPermissionsGranted ||
            checkSelfPermission(android.Manifest.permission.READ_SMS) != PackageManager.PERMISSION_GRANTED ||
            !phoneStatePermissionGranted) {
            status = "SMS and phone permissions are required before this Gateway can process requests."
            return
        }

        // Prefer the sole READY Glo SIM. If there is only one READY SIM overall,
        // select it automatically. Multiple suitable SIMs still require a choice.
        if (selectedSimSubscriptionId == null) {
            val ready = availableGatewaySims.filter { it.ready }
            val automatic = ready.filter { it.isGlobacom }.singleOrNull() ?: ready.singleOrNull()
            if (automatic != null) {
                selectGatewaySim(automatic.subscriptionId)
                getSharedPreferences("devmonitor_gateway_sim", MODE_PRIVATE).edit()
                    .putString("selection_mode", if (automatic.isGlobacom) "AUTO_GLO" else "MANUAL")
                    .apply()
            }
        }
        if (selectedSimSubscriptionId == null) {
            status = if (readySimCount == 0) {
                "No READY SIM was detected. Insert or enable a SIM, then tap Start Gateway again."
            } else {
                "More than one suitable SIM is active. Choose the intended SIM once in Phone setup, then tap Start Gateway."
            }
            return
        }

        lifecycleScope.launch {
            busy = true
            status = "Saving Gateway setup and enrolling this phone…"
            try {
                if (gatewayId == null) {
                    val baseUrl = controllerUrl.trim()
                    val displayName = gatewayDisplayName.trim().ifBlank {
                        Build.MODEL.orEmpty().take(80).ifBlank { "DevMonitor Gateway phone" }
                    }
                    require(baseUrl.startsWith("https://", ignoreCase = true)) {
                        "The secure Gateway controller URL is missing."
                    }
                    val registered = withContext(Dispatchers.IO) {
                        val client = GatewayWorkerControllerClient(
                            baseUrl = baseUrl,
                            gatewayTokenProvider = {
                                credentialStore.load()?.gatewayToken
                                    ?: throw IllegalStateException("Gateway credential is not available")
                            }
                        )
                        client.registerCommunityGateway(
                            displayName,
                            credentialStore.loadOrCreateInstallationKey(),
                            credentialStore
                        )
                    }
                    gatewayId = registered.gatewayId
                    registrationState = "REGISTERED"
                    controllerUrl = registered.controllerBaseUrl
                    getSharedPreferences(GatewayForegroundService.PREFERENCES, MODE_PRIVATE).edit()
                        .putString(GatewayForegroundService.KEY_CONTROLLER_URL, registered.controllerBaseUrl)
                        .apply()
                }

                // Save is the explicit operator action enabling authorised queue dispatch.
                outboundSmsEnabled = true
                getSharedPreferences(GatewayForegroundService.PREFERENCES, MODE_PRIVATE).edit()
                    .putBoolean(GatewayForegroundService.KEY_OUTBOUND_SMS_ENABLED, true)
                    .putBoolean(GatewayForegroundService.KEY_OUTBOUND_SMS_OPT_IN_CONFIRMED, true)
                    .apply()
                status = "Gateway setup saved. Starting the SMS worker…"
                requestGatewayWorkerStart()
            } catch (failure: Exception) {
                status = "Gateway setup could not be saved: ${failure.localizedMessage ?: "Unknown error"}"
            } finally {
                busy = false
            }
        }
    }

    private fun requestSmsReadiness() {
        val permissions = arrayOf(
            android.Manifest.permission.SEND_SMS,
            android.Manifest.permission.RECEIVE_SMS,
            android.Manifest.permission.READ_PHONE_STATE
        )
        val missing = permissions.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isEmpty()) {
            refreshSmsReadiness()
            status = "SMS permissions are already granted. SIM status refreshed; No SMS was sent or received."
        } else {
            status = "Android will ask for the permissions needed for the dedicated Gateway role. This does not start an SMS operation."
            smsPermissionLauncher.launch(missing.toTypedArray())
        }
    }

    private fun isGlobacomSubscription(info: android.telephony.SubscriptionInfo): Boolean {
        val hasOperatorCode: Boolean
        val isGloCode: Boolean
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val mcc = info.mccString.orEmpty()
            val mnc = info.mncString.orEmpty()
            hasOperatorCode = mcc.isNotBlank() && mnc.isNotBlank() && mcc != "000" && mnc != "000"
            isGloCode = mcc == "621" && mnc == "50"
        } else {
            @Suppress("DEPRECATION")
            val mcc = info.mcc
            @Suppress("DEPRECATION")
            val mnc = info.mnc
            hasOperatorCode = mcc > 0 && mnc >= 0
            isGloCode = mcc == 621 && mnc == 50
        }
        if (isGloCode) return true
        if (hasOperatorCode) return false
        return Regex("\\b(glo|globacom)\\b", RegexOption.IGNORE_CASE)
            .containsMatchIn(info.carrierName?.toString().orEmpty())
    }

    private fun refreshSmsReadiness() {
        val sendGranted = checkSelfPermission(android.Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED
        val receiveGranted = checkSelfPermission(android.Manifest.permission.RECEIVE_SMS) == PackageManager.PERMISSION_GRANTED
        phoneStatePermissionGranted = checkSelfPermission(android.Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED
        smsPermissionsGranted = sendGranted && receiveGranted
        activeSimCount = 0
        readySimCount = 0
        availableGatewaySims = emptyList()
        if (!phoneStatePermissionGranted) {
            selectedSimSubscriptionId = null
            return
        }
        runCatching {
            val subscriptions = getSystemService(TELEPHONY_SUBSCRIPTION_SERVICE) as SubscriptionManager
            val active = subscriptions.activeSubscriptionInfoList.orEmpty()
            activeSimCount = active.size
            val telephony = getSystemService(TELEPHONY_SERVICE) as TelephonyManager
            val options = active.map { info ->
                val state = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    telephony.createForSubscriptionId(info.subscriptionId).simState
                } else {
                    telephony.simState
                }
                GatewaySimOption(
                    subscriptionId = info.subscriptionId,
                    slotIndex = info.simSlotIndex,
                    carrierName = info.carrierName?.toString()?.takeIf { it.isNotBlank() } ?: "Unknown carrier",
                    ready = state == TelephonyManager.SIM_STATE_READY,
                    isGlobacom = isGlobacomSubscription(info)
                )
            }
            availableGatewaySims = options
            readySimCount = options.count { it.ready }
            val prefs = getSharedPreferences("devmonitor_gateway_sim", MODE_PRIVATE)
            val savedId = prefs.getInt("selected_subscription_id", Int.MIN_VALUE)
                .takeIf { it != Int.MIN_VALUE }
            val mode = prefs.getString("selection_mode", null)
            val savedOption = savedId?.let { id -> options.firstOrNull { it.subscriptionId == id } }
            val readyGloSubscriptions = options.filter { it.ready && it.isGlobacom }
            // Auto-select only when exactly one ready Glo SIM exists. Multiple Glo lines require operator choice.
            val readyGlo = readyGloSubscriptions.singleOrNull()

            val chosen = when (mode) {
                "MANUAL" -> savedOption?.takeIf { it.ready }
                "AUTO_GLO" -> readyGlo
                else -> {
                    // Preserve an existing non-Glo selection as a legacy manual choice.
                    if (savedOption != null && savedOption.ready && !savedOption.isGlobacom) {
                        prefs.edit().putString("selection_mode", "MANUAL").apply()
                        savedOption
                    } else {
                        prefs.edit().putString("selection_mode", "AUTO_GLO").apply()
                        readyGlo
                    }
                }
            }
            selectedSimSubscriptionId = chosen?.subscriptionId
            prefs.edit().apply {
                if (chosen != null) putInt("selected_subscription_id", chosen.subscriptionId)
                else remove("selected_subscription_id")
                if (mode == null && chosen?.isGlobacom == true) putString("selection_mode", "AUTO_GLO")
            }.apply()
        }.onFailure {
            activeSimCount = 0
            readySimCount = 0
            availableGatewaySims = emptyList()
            selectedSimSubscriptionId = null
        }
    }

    private fun selectGatewaySim(subscriptionId: Int) {
        val option = availableGatewaySims.firstOrNull { it.subscriptionId == subscriptionId }
        if (option == null || !option.ready) {
            status = "That SIM is no longer available or is not ready. Refresh SIM status and choose an available SIM."
            refreshSmsReadiness()
            return
        }
        selectedSimSubscriptionId = subscriptionId
        getSharedPreferences("devmonitor_gateway_sim", MODE_PRIVATE).edit()
            .putInt("selected_subscription_id", subscriptionId)
            .putString("selection_mode", "MANUAL")
            .apply()
        status = "SIM ${option.slotIndex + 1} (${option.carrierName}) selected manually for future Gateway SMS operations. No SMS was sent."
    }

    private fun enableAutomaticGloSelection() {
        getSharedPreferences("devmonitor_gateway_sim", MODE_PRIVATE).edit()
            .putString("selection_mode", "AUTO_GLO")
            .remove("selected_subscription_id")
            .apply()
        selectedSimSubscriptionId = null
        refreshSmsReadiness()
        status = if (selectedSimSubscriptionId != null) {
            "A ready Glo SIM was automatically selected. Manual SIM selection remains available."
        } else {
            "No ready Glo SIM was detected. Choose a SIM manually or insert/enable a Glo SIM."
        }
    }

    private fun requestGatewayWorkerStart() {
        if (gatewayId == null || registrationState != "REGISTERED") {
            status = "Verify or register this phone with the controller before starting its heartbeat service."
            return
        }
        lifecycleScope.launch {
            val saved = runCatching { withContext(Dispatchers.IO) { credentialStore.load() } }.getOrNull()
            val pinnedUrl = saved?.controllerBaseUrl
            if (pinnedUrl.isNullOrBlank() || pinnedUrl != controllerUrl.trim()) {
                status = "The saved Gateway identity is not pinned to this controller endpoint. Service startup is blocked to protect the private credential."
                return@launch
            }
            if (Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                notificationPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
            } else {
                launchGatewayWorkerService()
            }
        }
    }

    private fun requestGatewayQuarantineResolution() {
        val intent = Intent(this, GatewayForegroundService::class.java)
            .setAction(GatewayForegroundService.ACTION_RESOLVE_QUARANTINE)
            .putExtra(GatewayForegroundService.EXTRA_OPERATOR_CONFIRMED_INBOX_DRAINED, true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(intent) else startService(intent)
    }

    private fun launchGatewayWorkerService() {
        if (registrationState != "REGISTERED") {
            status = "Worker startup blocked until backend registration is verified."
            return
        }
        val intent = Intent(this, GatewayForegroundService::class.java)
            .setAction(GatewayForegroundService.ACTION_START)
        workerState = "STARTING"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(intent) else startService(intent)
        status = if (outboundSmsEnabled) "Gateway service requested. Operator-enabled 3030 dispatch may begin after readiness checks." else "Gateway heartbeat service requested. Outbound SMS dispatch remains OFF."
    }

    private fun refreshGatewayQueue() {
        lifecycleScope.launch {
            queueLoading = true
            try {
                val saved = withContext(Dispatchers.IO) { credentialStore.load() }
                    ?: throw IllegalStateException("Register this phone as a Gateway first.")
                val baseUrl = saved.controllerBaseUrl
                    ?: throw IllegalStateException("This Gateway has no pinned HTTPS controller URL.")
                if (baseUrl != controllerUrl.trim()) {
                    throw IllegalStateException("The saved Gateway identity is pinned to a different controller URL.")
                }
                val client = GatewayWorkerControllerClient(
                    baseUrl = baseUrl,
                    gatewayTokenProvider = {
                        withContext(Dispatchers.IO) {
                            credentialStore.load()?.gatewayToken
                                ?: throw IllegalStateException("The encrypted Gateway credential is unavailable.")
                        }
                    }
                )
                queueSnapshot = client.getQueueSnapshot()
                status = "Gateway queue refreshed from the authenticated controller."
            } catch (failure: Exception) {
                status = "Gateway queue could not be refreshed: " + (failure.message ?: "Unknown controller error")
            } finally {
                queueLoading = false
            }
        }
    }

    private fun setOutboundSmsDispatchEnabled(enabled: Boolean) {
        if (enabled) {
            val readiness = GatewayPhoneReadiness.inspect(this)
            if (!readiness.smsPermissionReady || !readiness.inboxReadReady || !readiness.telephonyReady || readiness.selectedSubscriptionId == null) {
                status = "Cannot enable dispatch: SMS send/receive and inbox-read permissions plus one explicitly selected READY SIM are required."
                outboundSmsEnabled = false
                return
            }
            if (gatewayId == null || !controllerUrl.startsWith("https://", ignoreCase = true)) {
                status = "Cannot enable dispatch until this phone has a registered Gateway identity and pinned HTTPS controller."
                outboundSmsEnabled = false
                return
            }
        }
        outboundSmsEnabled = enabled
        getSharedPreferences(GatewayForegroundService.PREFERENCES, MODE_PRIVATE).edit()
            .putBoolean(GatewayForegroundService.KEY_OUTBOUND_SMS_ENABLED, enabled)
            .putBoolean(GatewayForegroundService.KEY_OUTBOUND_SMS_OPT_IN_CONFIRMED, true)
            .apply()
        status = if (enabled) {
            "Outbound 3030 dispatch enabled by operator. The running Gateway service will process authorised work after its next recovery and readiness checks."
        } else {
            "Outbound 3030 dispatch disabled. No new queue jobs will be claimed; an SMS already submitted remains in flight until safely resolved."
        }
    }

    private fun requestActiveJobCancellation() {
        if (workerState != GatewayForegroundService.STATE_RUNNING &&
            workerState != GatewayForegroundService.STATE_PAUSED
        ) {
            status = "Start the Gateway service before requesting cancellation."
            return
        }
        val intent = Intent(this, GatewayForegroundService::class.java)
            .setAction(GatewayForegroundService.ACTION_CANCEL_ACTIVE)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(intent) else startService(intent)
        workerMessage = "Cancellation requested. Gateway is verifying the exact controller and local attempt before taking action."
        status = workerMessage
    }

    private fun stopGatewayWorker() {
        stopService(Intent(this, GatewayForegroundService::class.java))
        workerState = "STOPPED"
        status = "Gateway heartbeat service stopped. No SMS operation is active."
    }

    private fun beginGoogleSignIn() {
        val generatedWebClientId = resources.getIdentifier(
            "default_web_client_id", "string", packageName
        )
        if (generatedWebClientId == 0) {
            status = "Firebase app configuration is missing. Register this Gateway package in Firebase and add its google-services.json."
            return
        }

        val options = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
            .requestEmail()
            .requestIdToken(getString(generatedWebClientId))
            .build()
        status = "Opening secure Google sign-in…"
        signInLauncher.launch(GoogleSignIn.getClient(this, options).signInIntent)
    }

    private fun verifyFirebaseToken() {
        lifecycleScope.launch {
            busy = true
            status = "Verifying secure Firebase session…"
            try {
                firebaseTokens.getIdToken(forceRefresh = true)
                signedIn = FirebaseAuth.getInstance().currentUser != null
                status = "Firebase ID token obtained successfully. It was not displayed, logged, or saved."
            } catch (error: Exception) {
                status = error.localizedMessage
                    ?: "Sign in with Google first; no Firebase user is currently available."
            } finally {
                busy = false
            }
        }
    }

    private fun testControllerConnection() {
        val baseUrl = controllerUrl.trim()
        lifecycleScope.launch {
            busy = true
            status = "Testing authenticated controller connection…"
            try {
                val client = GatewayControllerClient(
                    baseUrl,
                    FirebaseBearerRequestSigner(firebaseTokens)
                )
                client.listPersonalGateways()
                status = "Authenticated Firebase client request succeeded."
            } catch (error: Exception) {
                status = "Controller request failed: ${error.localizedMessage ?: "Unknown error"}"
            } finally {
                busy = false
            }
        }
    }

    private fun createGatewayPairingCode() {
        if (gatewayId == null) {
            status = "Enroll this phone as a community Gateway before requesting an account claim code."
            return
        }
        lifecycleScope.launch {
            busy = true
            pairingCode = null
            pairingExpiresAt = null
            status = "Creating a short-lived physical pairing code…"
            try {
                val client = GatewayWorkerControllerClient(
                    baseUrl = controllerUrl,
                    gatewayTokenProvider = {
                        withContext(Dispatchers.IO) {
                            credentialStore.load()?.gatewayToken
                                ?: throw IllegalStateException("This phone has no saved Gateway credential")
                        }
                    }
                )
                val pairing = client.createClaimPairing()
                pairingCode = pairing.code
                pairingExpiresAt = pairing.expiresAt
                status = "Pairing code created. Enter it in the signed-in Full DevMonitor app or scan the QR. It expires in five minutes and can be used once."
            } catch (error: Exception) {
                status = "Could not create pairing code: " + (error.localizedMessage ?: "Unknown error")
            } finally {
                busy = false
            }
        }
    }
    private fun registerGateway() {
        val baseUrl = controllerUrl.trim()
        val displayName = gatewayDisplayName.trim()
        if (gatewayId != null) {
            status = "This installation is already registered as Gateway $gatewayId. It will not create a duplicate registration."
            return
        }
        if (baseUrl.isBlank() || displayName.isBlank()) {
            status = "Enter the HTTPS controller URL and a name for this Gateway phone."
            return
        }
        lifecycleScope.launch {
            busy = true
            status = "Enrolling this phone in the community gateway pool…"
            try {
                val client = GatewayWorkerControllerClient(
                    baseUrl = baseUrl,
                    gatewayTokenProvider = {
                        withContext(Dispatchers.IO) {
                            credentialStore.load()?.gatewayToken
                                ?: throw IllegalStateException("This phone has no saved Gateway credential")
                        }
                    }
                )
                val registered = client.registerCommunityGateway(displayName, credentialStore.loadOrCreateInstallationKey(), credentialStore)
                gatewayId = registered.gatewayId
                registrationState = "REGISTERED"
                controllerUrl = registered.controllerBaseUrl
                getSharedPreferences(GatewayForegroundService.PREFERENCES, MODE_PRIVATE).edit()
                    .putString(GatewayForegroundService.KEY_CONTROLLER_URL, registered.controllerBaseUrl).apply()
                status = "Community Gateway enrolled. No DevMonitor or Google account is required. Its controller credential is encrypted on this phone."
            } catch (error: Exception) {
                status = "Gateway registration failed: ${error.localizedMessage ?: "Unknown error"}"
            } finally {
                busy = false
            }
        }
    }
}