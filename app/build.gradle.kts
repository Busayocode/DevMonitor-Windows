plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.gms.google-services")
    id("com.google.firebase.crashlytics")
}

android { namespace = "com.aziitech.simregmonitor"; compileSdk = 36
    buildFeatures { buildConfig = true }

    val releaseStoreFile = project.findProperty("RELEASE_STORE_FILE")?.toString()
    val releaseStorePassword = project.findProperty("RELEASE_STORE_PASSWORD")?.toString()
    val releaseKeyAlias = project.findProperty("RELEASE_KEY_ALIAS")?.toString()
    val releaseKeyPassword = project.findProperty("RELEASE_KEY_PASSWORD")?.toString()

    signingConfigs {
        create("release") {
            if (!releaseStoreFile.isNullOrBlank() && !releaseStorePassword.isNullOrBlank() &&
                !releaseKeyAlias.isNullOrBlank() && !releaseKeyPassword.isNullOrBlank()) {
                storeFile = file(releaseStoreFile)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                this.keyPassword = releaseKeyPassword
            }
        }
    }
    defaultConfig {
        applicationId = "com.aziitech.simregmonitor"
        minSdk = 23
        targetSdk = 36
        versionCode = 389
        versionName = "5.0.0-FULL-SMS-3030-ONLY-INDEPENDENT-RECONCILIATION-DIAGNOSTICS-V389"
        buildConfigField("String", "ADMOB_APP_ID", "\"${project.findProperty("ADMOB_APP_ID") ?: "ca-app-pub-4714577695045180~3822025586"}\"")
        buildConfigField("String", "ADMOB_BANNER_AD_UNIT_ID", "\"${project.findProperty("ADMOB_BANNER_AD_UNIT_ID") ?: "ca-app-pub-4714577695045180/2678615670"}\"")
        buildConfigField("String", "ADMOB_INTERSTITIAL_AD_UNIT_ID", "\"${project.findProperty("ADMOB_INTERSTITIAL_AD_UNIT_ID") ?: "ca-app-pub-4714577695045180/7739370665"}\"")
        buildConfigField("String", "ADMOB_REWARDED_AD_UNIT_ID", "\"${project.findProperty("ADMOB_REWARDED_AD_UNIT_ID") ?: "ca-app-pub-4714577695045180/9511512135"}\"")
        buildConfigField("Boolean", "MONETIZED_BUILD", "${project.findProperty("MONETIZED_BUILD") ?: "true"}")
        buildConfigField("String", "BILLING_MONTHLY_PRODUCT_ID", "\"${project.findProperty("BILLING_MONTHLY_PRODUCT_ID") ?: "fieldpulse_remove_ads_monthly"}\"")
        buildConfigField("String", "BILLING_YEARLY_PRODUCT_ID", "\"${project.findProperty("BILLING_YEARLY_PRODUCT_ID") ?: "fieldpulse_remove_ads_yearly"}\"")
        buildConfigField("String", "FEEDBACK_WEB_APP_URL", "\"${project.findProperty("FEEDBACK_WEB_APP_URL") ?: ""}\"")
        buildConfigField("String", "DRIVE_REPORT_FOLDER_ID", "\"${project.findProperty("DRIVE_REPORT_FOLDER_ID") ?: "1d2mCmBiFgQXoIYHAvgjXAD_JgSvITbwI"}\"")
        buildConfigField("String", "DRIVE_REPORT_API_KEY", "\"${project.findProperty("DRIVE_REPORT_API_KEY") ?: ""}\"")
        manifestPlaceholders["ADMOB_APP_ID"] = project.findProperty("ADMOB_APP_ID") ?: "ca-app-pub-4714577695045180~3822025586"
    }
    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.getByName("release")
            isMinifyEnabled = false
        }
    }

    // Phone/Android-IDE release builds can spend an unbounded amount of time in
    // lintVitalAnalyzeRelease after compilation has already succeeded. Lint is
    // advisory here; do not let it block creation of the signed release APK.
    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }

}

dependencies {
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.4")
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
    implementation("com.journeyapps:zxing-android-embedded:4.3.0")
    implementation("com.google.firebase:firebase-crashlytics")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("com.xiaomi.billingclient:billing:1.1.9")
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:core:1.6.1")
    debugImplementation("androidx.compose.ui:ui-tooling")
}

// v376 release build: promote OperationForegroundService immediately in onCreate.
