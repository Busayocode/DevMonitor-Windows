package com.aziitech.simregmonitor

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import java.security.MessageDigest

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Divider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URLEncoder
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** A read-only public Google Drive report entry. */
data class OnlineReportFile(
    val id: String,
    val name: String,
    val modifiedTime: String?,
    val size: Long?,
    val mimeType: String = ""
)

/**
 * Public-folder Google Drive access for company reports.
 *
 * The folder and API key are BuildConfig values so the production folder can be
 * configured without changing the importer. The API key is not treated as a secret;
 * it should be restricted in Google Cloud to the Drive API and the app's intended use.
 */
object OnlineReportStore {
    /** Identity headers required when the Drive API key is restricted to this Android app. */
    private fun androidKeyIdentityHeaders(context: Context): Map<String, String> {
        @Suppress("DEPRECATION")
        val packageInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        } else {
            context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES)
        }
        @Suppress("DEPRECATION")
        val signature = (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            packageInfo.signingInfo?.apkContentsSigners?.firstOrNull()
        } else {
            packageInfo.signatures?.firstOrNull()
        }) ?: throw IllegalStateException("The app signing certificate could not be read for Google Drive authorization")
        val certificateSha1 = MessageDigest.getInstance("SHA-1")
            .digest(signature.toByteArray())
            .joinToString("") { byte -> "%02X".format(byte) }
        return mapOf(
            "X-Android-Package" to context.packageName,
            "X-Android-Cert" to certificateSha1
        )
    }
    private const val DRIVE_API = "https://www.googleapis.com/drive/v3/files"
    private const val XLSX_MIME = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
    private const val GOOGLE_SHEETS_MIME = "application/vnd.google-apps.spreadsheet"
    private val SUPPORTED_EXTENSIONS = setOf(".xlsx", ".xlsm", ".xls", ".csv")

    fun configured(): Boolean =
        BuildConfig.DRIVE_REPORT_FOLDER_ID.isNotBlank() && BuildConfig.DRIVE_REPORT_API_KEY.isNotBlank()

    fun listReports(context: Context): List<OnlineReportFile> {
        check(configured()) { "Online reports are not configured yet." }
        val folderId = BuildConfig.DRIVE_REPORT_FOLDER_ID.trim()
        val apiKey = BuildConfig.DRIVE_REPORT_API_KEY.trim()
        val query = "'$folderId' in parents and trashed = false"
        val fields = "nextPageToken,files(id,name,modifiedTime,size,mimeType)"
        val reports = mutableListOf<OnlineReportFile>()
        var pageToken: String? = null
        var discoveredFiles = 0
        val unsupportedFiles = mutableListOf<String>()

        // Google documents listing public-folder files directly with files.list + API key.
        // Do not perform a separate files/{folderId} validation request: that extra request
        // can stall on some Android/network/API-key configurations even when files.list works.
        // Shared-drive support is retained through the documented all-drives parameters.
        val requestDeadlineNanos = System.nanoTime() + 30_000_000_000L
        var pageCount = 0
        while (pageCount < 20) {
            val remainingMs = ((requestDeadlineNanos - System.nanoTime()) / 1_000_000L).toInt()
            if (remainingMs <= 0) error("Google Drive report listing timed out after 30 seconds. Please check your connection and retry.")
            pageCount++
            val queryParams = buildString {
                append("q=").append(URLEncoder.encode(query, "UTF-8"))
                append("&spaces=drive&pageSize=1000")
                append("&supportsAllDrives=true&includeItemsFromAllDrives=true")
                append("&orderBy=modifiedTime%20desc")
                append("&fields=").append(URLEncoder.encode(fields, "UTF-8"))
                append("&key=").append(URLEncoder.encode(apiKey, "UTF-8"))
                if (!pageToken.isNullOrBlank()) {
                    append("&pageToken=").append(URLEncoder.encode(pageToken, "UTF-8"))
                }
            }
            val connection = (URL("$DRIVE_API?$queryParams").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = remainingMs.coerceAtMost(8_000).coerceAtLeast(1)
                readTimeout = remainingMs.coerceAtMost(12_000).coerceAtLeast(1)
                setRequestProperty("Accept", "application/json")
                androidKeyIdentityHeaders(context).forEach { (name, value) -> setRequestProperty(name, value) }
            }
            try {
                val code = connection.responseCode
                val body = (if (code in 200..299) connection.inputStream else connection.errorStream)
                    ?.bufferedReader()?.use { it.readText() }.orEmpty()
                if (code !in 200..299) {
                    error("Google Drive returned HTTP $code${body.takeIf { it.isNotBlank() }?.let { ": $it" } ?: ""}")
                }
                val payload = JSONObject(body)
                val files = payload.optJSONArray("files")
                if (files != null) {
                    for (i in 0 until files.length()) {
                        val item = files.optJSONObject(i) ?: continue
                        val id = item.optString("id").trim()
                        val name = item.optString("name").trim()
                        val lowerName = name.lowercase(Locale.US)
                        val mimeType = item.optString("mimeType").trim()
                        if (id.isNotBlank() && name.isNotBlank()) discoveredFiles++
                        val supported = mimeType == XLSX_MIME || mimeType == GOOGLE_SHEETS_MIME || SUPPORTED_EXTENSIONS.any { lowerName.endsWith(it) }
                        if (id.isNotBlank() && name.isNotBlank() && supported) {
                            reports.add(
                                OnlineReportFile(
                                    id,
                                    name,
                                    item.optString("modifiedTime").takeIf { it.isNotBlank() },
                                    item.optLong("size").takeIf { it > 0 },
                                    mimeType
                                )
                            )
                        } else if (id.isNotBlank() && name.isNotBlank()) {
                            unsupportedFiles.add("$name ($mimeType)")
                        }
                    }
                }
                pageToken = payload.optString("nextPageToken").takeIf { it.isNotBlank() }
                if (pageToken == null) break
            } finally {
                connection.disconnect()
            }
        }
        if (!pageToken.isNullOrBlank()) {
            error("Google Drive returned more than 20 pages of reports. Narrow the shared folder or retry.")
        }

        if (reports.isEmpty()) {
            if (discoveredFiles == 0) {
                error("Google Drive returned no files for the configured company reports folder. Check that the folder contains reports and that its sharing permissions allow this app to view it.")
            } else {
                val examples = unsupportedFiles.take(3).joinToString()
                error("Google Drive returned $discoveredFiles file(s), but none are supported Excel/CSV reports. Supported: XLSX, XLSM, XLS, CSV and Google Sheets. Found: $examples")
            }
        }

        return reports
            .distinctBy { it.id }
            .sortedWith(compareByDescending<OnlineReportFile> { it.modifiedTime.orEmpty() }.thenBy { it.name.lowercase(Locale.US) })
    }

    fun downloadToCache(context: android.content.Context, file: OnlineReportFile): java.io.File {
        check(NetworkUtils.hasActiveInternet(context)) { NetworkUtils.OFFLINE_MESSAGE }
        check(configured()) { "Online reports are not configured yet." }
        val safeName = file.name.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "report.xlsx" }
        val target = java.io.File.createTempFile("fieldpulse_report_", "_$safeName", context.cacheDir)
        val encodedId = URLEncoder.encode(file.id, "UTF-8")
        val encodedKey = URLEncoder.encode(BuildConfig.DRIVE_REPORT_API_KEY.trim(), "UTF-8")
        val downloadUrl = if (file.mimeType == GOOGLE_SHEETS_MIME) {
            "$DRIVE_API/$encodedId/export?mimeType=$XLSX_MIME&key=$encodedKey"
        } else {
            "$DRIVE_API/$encodedId?alt=media&supportsAllDrives=true&key=$encodedKey"
        }
        val url = URL(downloadUrl)
        val connection = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 10_000
            readTimeout = 45_000
            setRequestProperty("Accept", XLSX_MIME)
            androidKeyIdentityHeaders(context).forEach { (name, value) -> setRequestProperty(name, value) }
        }
        try {
            val code = connection.responseCode
            if (code !in 200..299) {
                val detail = connection.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                target.delete()
                error("Unable to download report (HTTP $code${detail.takeIf { it.isNotBlank() }?.let { ": $it" } ?: ""})")
            }
            connection.inputStream.use { input -> target.outputStream().use { output -> input.copyTo(output, 64 * 1024) } }
            return target
        } catch (t: Throwable) {
            target.delete()
            throw t
        } finally {
            connection.disconnect()
        }
    }

    fun formatModified(value: String?): String {
        if (value.isNullOrBlank()) return ""
        return runCatching {
            val source = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)
            source.timeZone = java.util.TimeZone.getTimeZone("UTC")
            val date = source.parse(value) ?: return value
            SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.getDefault()).format(date)
        }.getOrElse { value }
    }
}

@Composable
fun OnlineReportsDialog(
    onDismiss: () -> Unit,
    onSelect: (OnlineReportFile) -> Unit,
    loadingSelection: Boolean = false,
    selectedName: String? = null
) {
    val context = LocalContext.current
    var reports by remember { mutableStateOf<List<OnlineReportFile>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var refreshing by remember { mutableStateOf(false) }
    var refreshToken by remember { mutableStateOf(0) }

    LaunchedEffect(refreshToken) {
        refreshing = true
        error = null
        try {
            when {
                !NetworkUtils.hasActiveInternet(context) -> {
                    reports = emptyList()
                    error = NetworkUtils.OFFLINE_MESSAGE
                }
                !OnlineReportStore.configured() -> {
                    reports = emptyList()
                    error = "Online reports are not configured yet. Set the Google Drive folder ID and API key in the build configuration."
                }
                else -> {
                    reports = withTimeout(35_000) {
                        withContext(Dispatchers.IO) { OnlineReportStore.listReports(context) }
                    }
                }
            }
        } catch (timeout: kotlinx.coroutines.TimeoutCancellationException) {
            reports = emptyList()
            error = "Google Drive did not respond within 35 seconds. Check your connection and tap Retry."
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (failure: Throwable) {
            reports = emptyList()
            error = failure.message?.takeIf { it.isNotBlank() } ?: failure.javaClass.simpleName
        } finally {
            refreshing = false
        }
    }

    AlertDialog(
        onDismissRequest = { if (!loadingSelection) onDismiss() },
        title = { Text("Online Company Reports") },
        text = {
            Column(Modifier.fillMaxWidth()) {
                Text(
                    "Choose any report from the shared folder. The latest report is listed first.",
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(Modifier.height(10.dp))
                if (loadingSelection) {
                    DevMonitorLoadingState("Downloading ${selectedName ?: "report"}…", "The online report is being prepared for import.")
                } else if (refreshing || reports == null) {
                    DevMonitorLoadingState("Loading online reports…", "Connecting to Google Drive and reading available reports.")
                } else if (!error.isNullOrBlank()) {
                    if (error == NetworkUtils.OFFLINE_MESSAGE) {
                        DevMonitorOfflineState(message = error!!, actionLabel = "Retry", onAction = { refreshToken++ })
                    } else {
                        DevMonitorErrorState(message = error!!, actionLabel = "Retry", onAction = { refreshToken++ })
                    }
                } else if (reports!!.isEmpty()) {
                    DevMonitorEmptyState("No online reports", "No Excel reports are currently available in the configured online folder.")
                } else {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.height(330.dp)) {
                        items(reports!!, key = { it.id }) { report ->
                            val isLatest = report == reports!!.firstOrNull()
                            Column(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                                TextButton(onClick = { if (NetworkUtils.hasActiveInternet(context)) onSelect(report) else error = NetworkUtils.OFFLINE_MESSAGE }, modifier = Modifier.fillMaxWidth()) {
                                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.Start) {
                                        Text(report.name, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                                        if (isLatest) Text("LATEST • Recommended", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelSmall)
                                        OnlineReportStore.formatModified(report.modifiedTime).takeIf { it.isNotBlank() }?.let {
                                            Text("Updated $it", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                    }
                                }
                                Divider()
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss, enabled = !loadingSelection) { Text("Close") }
        }
    )
}
