package com.aziitech.simregmonitor

import android.content.Context
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.Source
import com.google.firebase.Timestamp
import kotlinx.coroutines.tasks.await
import org.json.JSONObject
import java.util.Date

/** Cloud broadcast delivery and per-release What's New tracking. Public reads; writes are guarded by Firestore rules. */
data class DevMonitorBroadcast(
    val message: String,
    val placement: String,
    val active: Boolean,
    val expiresAtMillis: Long,
    val updatedAtMillis: Long
)

data class BroadcastDiagnostic(val broadcast: DevMonitorBroadcast?, val status: String)

class BroadcastReleaseManager(private val context: Context) {
    private val db get() = FirebaseFirestore.getInstance()

    /** Sole administrator Firebase Authentication UID configured for this release. */
    companion object {
        const val ADMIN_FIREBASE_UID = "ybRtiiwBqCgkoYRSKV1UuziNjgh1"
        const val BROADCAST_DURATION_MILLIS = 48L * 60L * 60L * 1000L
    }

    fun isCurrentUserBroadcastAdmin(): Boolean {
        val uid = com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.uid ?: return false
        return uid == ADMIN_FIREBASE_UID
    }

    /** Forces a server read and returns a user-visible diagnostic instead of swallowing errors. */
    suspend fun checkBroadcastFromServer(): BroadcastDiagnostic {
        return try {
            val snap = db.collection("devmonitor_version").document("devmonitor_broadcast").get(Source.SERVER).await()
            if (!snap.exists()) return BroadcastDiagnostic(null, "Firestore server read succeeded, but devmonitor_version/devmonitor_broadcast does not exist.")
            val data = snap.data.orEmpty()
            val message = data["message"]?.toString().orEmpty().trim()
            val active = data["active"] as? Boolean ?: false
            val expiry = (data["expiresAt"] as? Timestamp)?.toDate()?.time ?: 0L
            val placement = data["placement"]?.toString()?.uppercase() ?: "TOP"
            val fieldSummary = "Document found; active=$active; messageCharacters=${message.length}; placement=$placement; expiresAtPresent=${data["expiresAt"] is Timestamp}."
            when {
                !active -> BroadcastDiagnostic(null, "Firestore read succeeded. Broadcast is disabled. $fieldSummary")
                message.isBlank() -> BroadcastDiagnostic(null, "Firestore read succeeded, but the message field is empty. $fieldSummary")
                expiry > 0L && expiry <= System.currentTimeMillis() -> BroadcastDiagnostic(null, "Firestore read succeeded, but the broadcast has expired. $fieldSummary")
                else -> BroadcastDiagnostic(DevMonitorBroadcast(message, placement, true, expiry,
                    (data["updatedAt"] as? Timestamp)?.toDate()?.time ?: 0L), "Firestore read succeeded and the broadcast is eligible to display. $fieldSummary")
            }
        } catch (e: Exception) {
            val detail = e.message?.take(240).orEmpty().ifBlank { e.javaClass.simpleName }
            BroadcastDiagnostic(null, "Firestore server read FAILED (${e.javaClass.simpleName}): $detail")
        }
    }

    suspend fun activeBroadcast(): DevMonitorBroadcast? = runCatching {
        val snap = db.collection("devmonitor_version").document("devmonitor_broadcast").get().await()
        val data = snap.data ?: return@runCatching null
        val message = data["message"]?.toString().orEmpty().trim()
        val active = data["active"] as? Boolean ?: false
        val expiry = (data["expiresAt"] as? Timestamp)?.toDate()?.time ?: 0L
        if (!active || message.isBlank() || (expiry > 0L && expiry <= System.currentTimeMillis())) return@runCatching null
        DevMonitorBroadcast(message, data["placement"]?.toString()?.uppercase() ?: "TOP", true, expiry,
            (data["updatedAt"] as? Timestamp)?.toDate()?.time ?: 0L)
    }.getOrNull()

    suspend fun publishBroadcast(message: String, placement: String, expiryDays: Int) {
        require(message.trim().isNotEmpty()) { "Enter a message first." }
        require(message.trim().length <= 500) { "Messages must be 500 characters or fewer." }
        require(isCurrentUserBroadcastAdmin()) { "Only the configured DevMonitor administrator can publish broadcasts." }
        val now = System.currentTimeMillis()
        val expiry = Timestamp(Date(now + BROADCAST_DURATION_MILLIS))
        db.collection("devmonitor_version").document("devmonitor_broadcast").set(mapOf(
            "message" to message.trim(), "placement" to placement.uppercase(), "active" to true,
            "publishedAt" to Timestamp(Date(now)), "expiresAt" to expiry, "updatedAt" to FieldValue.serverTimestamp(),
            "updatedBy" to (com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.uid ?: "")
        ), SetOptions.merge()).await()
    }

    suspend fun stopBroadcast() {
        require(isCurrentUserBroadcastAdmin()) { "Only the configured DevMonitor administrator can stop broadcasts." }
        db.collection("devmonitor_version").document("devmonitor_broadcast").set(mapOf(
            "active" to false, "updatedAt" to FieldValue.serverTimestamp()
        ), SetOptions.merge()).await()
    }

    /** Release notes are generated from version/change documentation during the build. */
    fun bundledReleaseNotes(): List<String> = runCatching {
        val raw = context.assets.open("release_notes.json").bufferedReader().use { it.readText() }
        val root = JSONObject(raw)
        if (root.optLong("versionCode") != BuildConfig.VERSION_CODE.toLong()) return@runCatching emptyList()
        val items = root.optJSONArray("highlights") ?: return@runCatching emptyList()
        (0 until items.length()).map { items.optString(it).trim() }.filter { it.isNotBlank() }.take(12)
    }.getOrDefault(emptyList())

    suspend fun remoteReleaseNotes(versionCode: Long): List<String> = runCatching {
        val snap = db.collection("app_releases").document(versionCode.toString()).get().await()
        val data = snap.data ?: return@runCatching emptyList()
        val items = data["highlights"] as? List<*> ?: return@runCatching emptyList()
        items.mapNotNull { it?.toString()?.trim()?.takeIf(String::isNotBlank) }.take(12)
    }.getOrDefault(emptyList())

    suspend fun publishReleaseNotes(versionCode: Long, versionName: String, highlights: List<String>) {
        db.collection("app_releases").document(versionCode.toString()).set(mapOf(
            "versionCode" to versionCode, "versionName" to versionName,
            "highlights" to highlights.take(12), "publishedAt" to FieldValue.serverTimestamp(),
            "publishedBy" to (com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.uid ?: "")
        ), SetOptions.merge()).await()
    }
}
