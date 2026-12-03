package com.aziitech.simregmonitor

import android.app.Application
import android.util.Log
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions

/**
 * Firebase is initialised explicitly for this separate package. The project
 * app ID below belongs to the separately registered Gateway Edition package.
 * Google Sign-In uses the existing project Web OAuth client as its server client ID.
 */
class GatewayEditionApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        try {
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
        } catch (error: Exception) {
            Log.e("GatewayEditionApp", "Firebase initialization failed during startup", error)
        }
    }
}
