import java.io.File

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}
val releaseStoreFile = providers.gradleProperty("RELEASE_STORE_FILE").orNull
val releaseStorePassword = providers.gradleProperty("RELEASE_STORE_PASSWORD").orNull
val releaseKeyAlias = providers.gradleProperty("RELEASE_KEY_ALIAS").orNull
val releaseKeyPassword = providers.gradleProperty("RELEASE_KEY_PASSWORD").orNull
val releaseSigningAvailable = listOf(releaseStoreFile, releaseStorePassword, releaseKeyAlias, releaseKeyPassword).all { !it.isNullOrBlank() }
if (gradle.startParameter.taskNames.any { it.contains("Release", ignoreCase = true) } && !releaseSigningAvailable) {
    throw GradleException("Gateway Edition release signing requires the existing DevMonitor release keystore properties.")
}
val generatedGatewaySources = layout.buildDirectory.dir("generated/gatewayEdition/sources")
val generateGatewayEditionSources by tasks.registering {
    val appJava = file("../app/src/main/java")
    inputs.dir(appJava)
    outputs.dir(generatedGatewaySources)
    doLast {
        val output = generatedGatewaySources.get().asFile
        output.deleteRecursively()
        output.mkdirs()
        val excluded = setOf(
            "com/aziitech/simregmonitor/MainActivity.kt",
            "com/aziitech/simregmonitor/SmsReceiver.kt",
            "com/aziitech/simregmonitor/SmsDeliveryTracker.kt"
        )
        appJava.walkTopDown().filter { it.isFile && it.extension == "kt" }.forEach { source ->
            val relative = source.relativeTo(appJava).invariantSeparatorsPath
            if (relative in excluded) return@forEach
            val target = File(output, relative)
            target.parentFile.mkdirs()
            source.copyTo(target, overwrite = true)
        }

        var main = file("../app/src/main/java/com/aziitech/simregmonitor/MainActivity.kt").readText()
        main = main.replace("import android.telephony.SmsManager\n", "")

        fun replaceBlock(source: String, startMarker: String, endMarker: String, replacement: String): String {
            val startIndex = source.indexOf(startMarker)
            require(startIndex >= 0) { "Missing Gateway Edition source start marker." }
            val endIndex = source.indexOf(endMarker, startIndex)
            require(endIndex > startIndex) { "Missing Gateway Edition source end marker." }
            return source.substring(0, startIndex) + replacement + source.substring(endIndex)
        }

        main = replaceBlock(main, "    private fun smsCodeForDestination(", "    private fun importSimRegWorkbookFile(", "")
        main = replaceBlock(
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

"""
        )
        main = replaceBlock(main, "    private fun smsManagerForSubscription(", "    private fun simLabel(", "")
        main = replaceBlock(
            main,
            "        val smsPermissionLauncher = rememberLauncherForActivityResult(",
            "        val phonePermissionLauncher =",
            ""
        )
        main = replaceBlock(
            main,
            "        fun requestSmsPermissions(",
            "        fun requestPhoneStatePermission()",
            """        fun requestSmsPermissions(
            resumeCodes: List<String>? = null,
            resumeRetryOnly: Boolean = false
        ) {
            if (!resumeCodes.isNullOrEmpty()) beginRun(resumeCodes, resumeRetryOnly)
        }

"""
        )
        main = replaceBlock(
            main,
            "        fun requestPhoneStatePermission()",
            "        /**\n         * Build a temporary Zero Devices target list",
            """        fun requestPhoneStatePermission() {
            // Gateway Edition has no local SIM dependency; worker phones supply SMS connectivity.
        }

"""
        )

        main = main.replace(
            """        val permissionOk = hasPermission(Manifest.permission.SEND_SMS) &&
            hasPermission(Manifest.permission.RECEIVE_SMS)
        val smsRecoveryPermissionOk = hasPermission(Manifest.permission.READ_SMS)
        val phonePermissionOk = hasPermission(Manifest.permission.READ_PHONE_STATE)""",
            """        val permissionOk = true
        val smsRecoveryPermissionOk = false
        val phonePermissionOk = false"""
        )
        main = main.replace(
            """                    if (hasPermission(Manifest.permission.SEND_SMS) && hasPermission(Manifest.permission.RECEIVE_SMS)) {
                        beginRun(queuedCodes, queuedRetry)
                    } else {
                        requestSmsPermissions(queuedCodes, queuedRetry)
                    }""",
            """                    beginRun(queuedCodes, queuedRetry)"""
        )
        main = main.replace(
            """                        val needed = listOf(
                            Manifest.permission.SEND_SMS,
                            Manifest.permission.RECEIVE_SMS,
                            Manifest.permission.READ_SMS
                        ).filterNot(::hasPermission)
                        if (needed.isNotEmpty()) smsPermissionLauncher.launch(needed.toTypedArray())""",
            """                        val needed = emptyList<String>()"""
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
                    setupPermissions = emptyList()"""
        )
        main = main.replace(
            """                    setupTitle = "Phone and SIM information"
                    setupDescription = "Allows DevMonitor to discover active SIM subscriptions and let you choose the SIM used for SMS monitoring. Without it, SIM selection and related controls may be unavailable."
                    setupPermissions = listOf(Manifest.permission.READ_PHONE_STATE)""",
            """                    setupTitle = "Gateway worker connection"
                    setupDescription = "This client phone does not need a SIM. SMS connectivity is provided by the Gateway worker phones registered to your workspace."
                    setupPermissions = emptyList()"""
        )

        main = main.replace(
            """        var hybridMode by remember { mutableStateOf(store.getSetting("gateway_hybrid_enabled") != "false") }""",
            """        var hybridMode by remember { mutableStateOf(true) }"""
        )

        // Gateway Edition is permanently remote-only. It must not inherit the
        // Full app's optional local-SIM fallback setting or expose that switch.
        main = main.replace(
            """        var hybridFullHandover by remember { mutableStateOf(store.getSetting("gateway_hybrid_full_handover") == "true") }""",
            """        var hybridFullHandover by remember { mutableStateOf(true) }"""
        )
        main = main.replace(
            """                            remoteOnly = hybridFullHandover""",
            """                            remoteOnly = BuildConfig.GATEWAY_EDITION || hybridFullHandover"""
        )
        main = main.replace(
            """                            Switch(checked = hybridFullHandover, onCheckedChange = { hybridFullHandover = it }, enabled = !hybridSetupBusy)
                        }
                        Text(if (hybridFullHandover) "Selected mode: Gateway-only dispatch" else "Selected mode: Hybrid dispatch with local-SIM fallback", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)""",
            """                            if (!BuildConfig.GATEWAY_EDITION) {
                                Switch(checked = hybridFullHandover, onCheckedChange = { hybridFullHandover = it }, enabled = !hybridSetupBusy)
                            }
                        }
                        Text(if (BuildConfig.GATEWAY_EDITION || hybridFullHandover) "Selected mode: Gateway-only dispatch" else "Selected mode: Hybrid dispatch with local-SIM fallback", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)"""
        )
        main = main.replace(
            """store.setSetting("gateway_hybrid_full_handover", hybridFullHandover.toString())""",
            """store.setSetting("gateway_hybrid_full_handover", (BuildConfig.GATEWAY_EDITION || hybridFullHandover).toString())"""
        )
        main = main.replace(
            """                        if (hybridControllerUrl.isBlank() || hybridTenantId.isBlank() || hybridSelectedGatewayIds.isEmpty()) {
                            throw IllegalStateException("Complete Hybrid setup, authorise this device list and select at least one Gateway worker first.")
                        }""",
            """                        if (hybridControllerUrl.isBlank() || hybridTenantId.isBlank()) {
                            throw IllegalStateException("Connect a Gateway workspace and authorise this device list first.")
                        }"""
        )
        main = main.replace(
            """                            selectedGatewayIds = null
                        )""",
            """                            selectedGatewayIds = null,
                            remoteOnly = BuildConfig.GATEWAY_EDITION
                        )"""
        )
        main = main.replace(
            """Text(if (hybridMode) "HYBRID MODE ENABLED" else "LOCAL-ONLY MODE", fontWeight = FontWeight.ExtraBold)""",
            """Text(if (BuildConfig.GATEWAY_EDITION) "GATEWAY MODE ENABLED" else if (hybridMode) "HYBRID MODE ENABLED" else "LOCAL-ONLY MODE", fontWeight = FontWeight.ExtraBold)"""
        )
        main = main.replace(
            """if (hybridMode) "This run will split work between this phone and your selected Gateway phones."
                                            else "The existing direct-SMS workflow remains the default.",""",
            """if (BuildConfig.GATEWAY_EDITION) "All checks run through authorised Gateway workers. This phone never sends SMS."
                                            else if (hybridMode) "This run will split work between this phone and your selected Gateway phones."
                                            else "The existing direct-SMS workflow remains the default.","""
        )
        main = main.replace("if (showSimMenu) {", "if (showSimMenu && !BuildConfig.GATEWAY_EDITION) {")
        main = main.replace(
            """            if (!savedDefaultSimIsActive) {""",
            """            if (!BuildConfig.GATEWAY_EDITION && !savedDefaultSimIsActive) {"""
        )

        val partnerPattern = Regex("""if \(partnerActionMode == "SUMMARY"\) \{\s*selectedTab = 1\s*val sims = refreshSims\(\)\s*if \(sims.isEmpty\(\)\) requestPhoneStatePermission\(\)\s*pendingPartnerSummaryCodeAfterSim = resolved\s*showSimMenu = true\s*\} else \{""")
        require(partnerPattern.findAll(main).count() == 1) { "Could not isolate the local SIM-dependent partner summary path." }
        main = partnerPattern.replace(
            main,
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
            } else {"""
        )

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
                                    }"""
        )
        main = main.replace(
            """                title = { Text("DevMonitor Hybrid Mode") },""",
            """                title = { Text(if (BuildConfig.GATEWAY_EDITION) "DevMonitor Gateway Mode" else "DevMonitor Hybrid Mode") },"""
        )
        main = main.replace(
            """                        Text("Local-only remains the default. Hybrid Mode uses your signed-in Firebase account to authorise your devices and dispatch part of a run to Gateway phones.")""",
            """                        Text(if (BuildConfig.GATEWAY_EDITION) "Gateway Edition routes every SMS Checker operation through your authorised Gateway worker phones. This client has no native SMS send/receive capability." else "Local-only remains the default. Hybrid Mode uses your signed-in Firebase account to authorise your devices and dispatch part of a run to Gateway phones.")"""
        )
        main = main.replace(
            """Text("Enable Hybrid Mode")""",
            """Text(if (BuildConfig.GATEWAY_EDITION) "Enable Gateway Mode" else "Enable Hybrid Mode")"""
        )
        main = main.replace(
            """message = "Hybrid Mode enabled. New runs will use local and selected Gateway workers." """.trimEnd(),
            """message = if (BuildConfig.GATEWAY_EDITION) "Gateway Mode enabled. All new checks will run through authorised Gateway workers." else "Hybrid Mode enabled. New runs will use local and selected Gateway workers." """.trimEnd()
        )
        main = main.replace(
            """                            hybridTenantId.isNotBlank() && hybridDevicesGranted && hybridSelectedGatewayIds.isNotEmpty()""",
            """                            hybridTenantId.isNotBlank() && hybridDevicesGranted && (BuildConfig.GATEWAY_EDITION || hybridSelectedGatewayIds.isNotEmpty())"""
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
                    }"""
        )
        main = main.replace(
            """Text(if (permissionOk) "SMS access ready" else "SMS permission required", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold)""",
            """Text(if (BuildConfig.GATEWAY_EDITION) "Gateway access mode" else if (permissionOk) "SMS access ready" else "SMS permission required", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold)"""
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
            if (!permissionOk) {"""
        )

        val forbidden = listOf(
            "android.telephony.SmsManager",
            "android.telephony.SmsMessage",
            "Manifest.permission.SEND_SMS",
            "Manifest.permission.RECEIVE_SMS",
            "Manifest.permission.READ_SMS",
            "SmsDeliveryTracker",
            "SmsDeliveryReceiver",
            "SmsReceiver",
            "sendTextMessage"
        )
        forbidden.forEach { token ->
            require(!main.contains(token)) { "Gateway Edition still contains a forbidden native SMS reference." }
        }
        require(main.contains("remoteOnly = BuildConfig.GATEWAY_EDITION || hybridFullHandover")) { "Gateway Edition dispatch is not strict remote-only." }
        require(main.contains("var hybridFullHandover by remember { mutableStateOf(true) }")) { "Gateway Edition must force full Gateway handover." }
        require(main.contains("var hybridMode by remember { mutableStateOf(true) }")) { "Gateway Edition must never default to local-only." }
        require(!main.contains("if (!savedDefaultSimIsActive) {")) { "Gateway Edition still blocks checks on a local SIM." }
        require(!main.contains("if (showSimMenu) {")) { "Gateway Edition still exposes the local SIM chooser." }

        val outputMain = File(output, "com/aziitech/simregmonitor/MainActivity.kt")
        outputMain.parentFile.mkdirs()
        outputMain.writeText(main)

        val inboxStub = """package com.aziitech.simregmonitor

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
        val inboxFile = File(output, "com/aziitech/simregmonitor/GatewayEditionSmsInbox.kt")
        inboxFile.parentFile.mkdirs()
        inboxFile.writeText(inboxStub)

        output.walkTopDown().filter { it.isFile && it.extension == "kt" }.forEach { generated ->
            val content = generated.readText()
            forbidden.forEach { token ->
                require(!content.contains(token)) { "Gateway Edition generated source contains a forbidden native SMS reference." }
            }
        }
    }
}

android {
    namespace = "com.aziitech.simregmonitor"
    compileSdk = 36
    buildFeatures { buildConfig = true; compose = true }
    val releaseStoreFile = project.findProperty("RELEASE_STORE_FILE")?.toString()
    val releaseStorePassword = project.findProperty("RELEASE_STORE_PASSWORD")?.toString()
    val releaseKeyAlias = project.findProperty("RELEASE_KEY_ALIAS")?.toString()
    val releaseKeyPassword = project.findProperty("RELEASE_KEY_PASSWORD")?.toString()
    signingConfigs {
        create("release") {
            if (!releaseStoreFile.isNullOrBlank() && !releaseStorePassword.isNullOrBlank() && !releaseKeyAlias.isNullOrBlank() && !releaseKeyPassword.isNullOrBlank()) {
                storeFile = file(releaseStoreFile)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                this.keyPassword = releaseKeyPassword
            }
        }
    }
    defaultConfig {
        applicationId = "com.aziitech.devmonitor.gatewayedition"
        minSdk = 26
        targetSdk = 36
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        versionCode = 361
        versionName = "5.0.0-GATEWAY-EDITION-STARTUP-DIAGNOSTIC-V361"
        buildConfigField("Boolean", "GATEWAY_EDITION", "true")
        buildConfigField("String", "FIREBASE_APP_ID", "\"1:276884313547:android:d9fb924e6fecb10c04d24e\"")
        buildConfigField("String", "FIREBASE_MESSAGING_SENDER_ID", "\"276884313547\"")
        buildConfigField("String", "FIREBASE_API_KEY", "\"AIzaSyBqnnXrXuIj5JJBNvQqReLWMfbCtCli7Rw\"")
        buildConfigField("String", "FIREBASE_PROJECT_ID", "\"fieldpulse-b3eb3\"")
        buildConfigField("String", "FIREBASE_STORAGE_BUCKET", "\"fieldpulse-b3eb3.firebasestorage.app\"")
        buildConfigField("String", "ADMOB_APP_ID", "\"ca-app-pub-4714577695045180~3822025586\"")
        buildConfigField("String", "ADMOB_BANNER_AD_UNIT_ID", "\"ca-app-pub-4714577695045180/2678615670\"")
        buildConfigField("String", "ADMOB_INTERSTITIAL_AD_UNIT_ID", "\"ca-app-pub-4714577695045180/7739370665\"")
        buildConfigField("String", "ADMOB_REWARDED_AD_UNIT_ID", "\"ca-app-pub-4714577695045180/9511512135\"")
        buildConfigField("Boolean", "MONETIZED_BUILD", "false")
        buildConfigField("String", "BILLING_MONTHLY_PRODUCT_ID", "\"fieldpulse_remove_ads_monthly\"")
        buildConfigField("String", "BILLING_YEARLY_PRODUCT_ID", "\"fieldpulse_remove_ads_yearly\"")
        buildConfigField("String", "FEEDBACK_WEB_APP_URL", "\"\"")
        buildConfigField("String", "DRIVE_REPORT_FOLDER_ID", "\"1d2mCmBiFgQXjIYHAvgjXAD_JgSvITbwI\"")
        buildConfigField("String", "DRIVE_REPORT_API_KEY", "\"\"")
        manifestPlaceholders["ADMOB_APP_ID"] = "ca-app-pub-4714577695045180~3822025586"
    }
    buildTypes {
        release {
            if (releaseSigningAvailable) signingConfig = signingConfigs.getByName("release")
            isMinifyEnabled = false
        }
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    // Keep release creation bounded; CI performs its own manifest, signature and DEX checks.
    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }

    sourceSets {
        getByName("main") {
            res.srcDir("../app/src/main/res")
            assets.srcDir("../app/src/main/assets")
            java.srcDir(generatedGatewaySources)
        }
    }
}
tasks.named("preBuild").configure { dependsOn(generateGatewayEditionSources) }
dependencies {
    // The shared MainActivity uses Google Play services Code Scanner for QR pairing.
    implementation("com.google.android.gms:play-services-code-scanner:16.1.0")
    implementation(project(":hybrid-core"))
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.activity:activity-compose:1.10.0")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.9.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("androidx.datastore:datastore-preferences:1.1.1")
    implementation("com.google.android.gms:play-services-ads:23.6.0")
    implementation("com.google.android.gms:play-services-auth:21.3.0")
    implementation("org.osmdroid:osmdroid-android:6.1.20")
    implementation(platform("com.google.firebase:firebase-bom:33.16.0"))
    implementation("com.google.firebase:firebase-auth")
    implementation("com.google.firebase:firebase-firestore")
    implementation("com.google.firebase:firebase-analytics")
    implementation("com.google.firebase:firebase-crashlytics")
    implementation("com.journeyapps:zxing-android-embedded:4.3.0")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("com.xiaomi.billingclient:billing:1.1.9")
    debugImplementation("androidx.compose.ui:ui-tooling")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:core:1.6.1")
}
