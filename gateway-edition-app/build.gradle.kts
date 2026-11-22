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
val generateGatewayEditionSources by tasks.registering(Exec::class) {
    val appJava = file("../app/src/main/java")
    inputs.dir(appJava)
    outputs.dir(generatedGatewaySources)
    commandLine("python3", file("generate_gateway_edition.py").absolutePath, appJava.absolutePath, generatedGatewaySources.get().asFile.absolutePath)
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
        versionCode = 354
        versionName = "5.0.0-GATEWAY-EDITION-V354"
        buildConfigField("Boolean", "GATEWAY_EDITION", "true")
        buildConfigField("String", "FIREBASE_APP_ID", "\"1:276884313547:android:6e3b35256b82b6d304d24e\"")
        buildConfigField("String", "FIREBASE_API_KEY", "\"AIzaSyBqnnXrXuIj5JJBNvQqReLWMfbCtCli7Rw\"")
        buildConfigField("String", "FIREBASE_PROJECT_ID", "\"fieldpulse-b3eb3\"")
        buildConfigField("String", "FIREBASE_STORAGE_BUCKET", "\"fieldpulse-b3eb3.firebasestorage.app\"")
        buildConfigField("String", "ADMOB_APP_ID", "\"ca-app-pub-4714577695045180~3822025586\"")
        buildConfigField("String", "ADMOB_BANNER_AD_UNIT_ID", "\"ca-app-pub-4714577695045180/2678615670\"")
        buildConfigField("String", "ADMOB_INTERSTITIAL_AD_UNIT_ID", "\"ca-app-pub-4714577695045180/7739370665\"")
        buildConfigField("String", "ADMOB_REWARDED_AD_UNIT_ID", "\"ca-app-pub-4714577695045180/9511512135\"")
        buildConfigField("Boolean", "MONETIZED_BUILD", "true")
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
}
