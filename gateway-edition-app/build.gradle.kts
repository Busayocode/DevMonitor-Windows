import java.io.File

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.gms.google-services")
    id("com.google.firebase.crashlytics")
}
val releaseStoreFile = providers.gradleProperty("RELEASE_STORE_FILE").orNull
val releaseStorePassword = providers.gradleProperty("RELEASE_STORE_PASSWORD").orNull
val releaseKeyAlias = providers.gradleProperty("RELEASE_KEY_ALIAS").orNull
val releaseKeyPassword = providers.gradleProperty("RELEASE_KEY_PASSWORD").orNull
val releaseSigningAvailable = listOf(releaseStoreFile, releaseStorePassword, releaseKeyAlias, releaseKeyPassword).all { !it.isNullOrBlank() }
if (gradle.startParameter.taskNames.any { it.contains("Release", ignoreCase = true) } && !releaseSigningAvailable) {
    throw GradleException("Gateway Edition release signing requires the existing DevMonitor release keystore properties.")
}
// Gateway Edition owns its complete MainActivity source. No Full-app source copying or
// build-time source rewriting is permitted.
val verifyGatewayEditionSmsBoundary by tasks.registering {
    val gatewaySources = fileTree("src/main/java") { include("**/*.kt") } +
        fileTree("src/gatewayEdition") { include("**/*.kt") }
    val gatewayManifest = file("src/main/AndroidManifest.xml")
    inputs.files(gatewaySources, gatewayManifest)
    doLast {
        val forbidden = listOf(
            "android.telephony.SmsManager",
            "android.telephony.SmsMessage",
            "Manifest.permission.SEND_SMS",
            "Manifest.permission.RECEIVE_SMS",
            "Manifest.permission.READ_SMS",
            "android.permission.SEND_SMS",
            "android.permission.RECEIVE_SMS",
            "android.permission.READ_SMS",
            "SmsDeliveryTracker",
            "SmsDeliveryReceiver",
            "SmsReceiver",
            "sendTextMessage"
        )
        val files = gatewaySources.files + gatewayManifest
        files.filter { it.isFile }.forEach { source ->
            val content = source.readText()
            forbidden.forEach { token ->
                require(!content.contains(token)) {
                    "Gateway Edition contains a prohibited native SMS transport reference: $token in ${source.path}"
                }
            }
        }
        val main = file("src/gatewayEdition/MainActivity.kt").readText()
        require(main.contains("remoteOnly = BuildConfig.GATEWAY_EDITION || runHybridFullHandover")) {
            "Gateway Edition dispatch is not strict remote-only."
        }
        require(main.contains("var hybridFullHandover by remember(activeProfileId) { mutableStateOf(BuildConfig.GATEWAY_EDITION || deviceCheckerStore.getSetting(\"gateway_hybrid_full_handover\") == \"true\") }")) {
            "Gateway Edition must force full Gateway handover."
        }
        require(main.contains("var hybridMode by remember(activeProfileId) { mutableStateOf(BuildConfig.GATEWAY_EDITION || deviceCheckerStore.getSetting(\"gateway_hybrid_enabled\") != \"false\") }")) {
            "Gateway Edition must never default to local-only."
        }
    }
}

android {
    namespace = "com.aziitech.simregmonitor"
    compileSdk = 36
    buildFeatures { buildConfig = true; compose = true }
    // Run instrumentation against the signed release APK, not only the debug variant.
    testBuildType = "release"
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
        versionCode = 372
        versionName = "5.0.0-GATEWAY-EDITION-REQUESTER-CHALLENGE-V372"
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
        buildConfigField("String", "DRIVE_REPORT_FOLDER_ID", "\"${project.findProperty("DRIVE_REPORT_FOLDER_ID") ?: "1d2mCmBiFgQXoIYHAvgjXAD_JgSvITbwI"}\"")
        buildConfigField("String", "DRIVE_REPORT_API_KEY", "\"${project.findProperty("DRIVE_REPORT_API_KEY") ?: ""}\"")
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
            java.srcDir("src/gatewayEdition")
        }
    }
}
tasks.named("preBuild").configure { dependsOn(verifyGatewayEditionSmsBoundary) }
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
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:core:1.6.1")
}
