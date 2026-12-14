package com.aziitech.simregmonitor

import android.app.Application
import android.util.Log
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.crashlytics.FirebaseCrashlytics

/**
 * Firebase is initialised explicitly for this separately registered package.
 * Optional Firebase startup failures must not crash the Gateway Edition UI.
 */
class GatewayEditionApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        runCatching {
            if (FirebaseApp.getApps(this).isEmpty()) {
                val options = FirebaseOptions.Builder()
                    .setApplicationId(BuildConfig.FIREBASE_APP_ID)
                    .setApiKey(BuildConfig.FIREBASE_API_KEY)
                    .setGcmSenderId(BuildConfig.FIREBASE_MESSAGING_SENDER_ID)
                    .setProjectId(BuildConfig.FIREBASE_PROJECT_ID)
                    .setStorageBucket(BuildConfig.FIREBASE_STORAGE_BUCKET)
                    .build()
                FirebaseApp.initializeApp(this, options)
            }
            FirebaseCrashlytics.getInstance().setCrashlyticsCollectionEnabled(true)
        }.onFailure { error ->
            Log.e("DevMonitorGateway", "Optional Firebase/Crashlytics startup failed; continuing without remote crash reporting.", error)
            runCatching { FirebaseCrashlytics.getInstance().recordException(error) }
        }
    }
}
