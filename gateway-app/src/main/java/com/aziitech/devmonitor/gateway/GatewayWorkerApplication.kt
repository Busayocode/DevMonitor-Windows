package com.aziitech.devmonitor.gateway

import android.app.Application
import android.util.Log
import com.google.firebase.crashlytics.FirebaseCrashlytics

/** Explicit, fail-safe Crashlytics activation for the Gateway Worker process. */
class GatewayWorkerApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        runCatching {
            FirebaseCrashlytics.getInstance().setCrashlyticsCollectionEnabled(true)
            FirebaseCrashlytics.getInstance().log("Gateway Worker process started")
        }.onFailure { error ->
            Log.e("DevMonitorGateway", "Crashlytics startup unavailable; continuing with Gateway Worker startup.", error)
            runCatching { FirebaseCrashlytics.getInstance().recordException(error) }
        }
    }
}
