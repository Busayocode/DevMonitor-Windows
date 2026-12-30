package com.aziitech.simregmonitor

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Complete, versioned DevMonitor data backup in the user's Google Drive. */
object GoogleDriveBackup {
    private const val API = "https://www.googleapis.com/drive/v3/files"
    private const val UPLOAD = "https://www.googleapis.com/upload/drive/v3/files"
    private const val FOLDER = "DevMonitor Backups"
    private const val NAME = "DevMonitorBackup.zip"
    private const val LEGACY_NAME = "DevMonitorBackup.db"
    private const val FOLDER_MIME = "application/vnd.google-apps.folder"

    private fun report(progress: ((String, Float) -> Unit)?, phase: String, value: Float) {
        progress?.invoke(phase, value.coerceIn(0f, 1f))
    }

    suspend fun backup(context: Context, accessToken: String, progress: ((String, Float) -> Unit)? = null): String = withContext(Dispatchers.IO) {
        val token = accessToken.takeIf { it.isNotBlank() } ?: throw IllegalStateException("Google Drive authorisation returned an empty access token")
        val dbDir = context.getDatabasePath("placeholder.db").parentFile ?: throw IllegalStateException("Database directory unavailable")
        dbDir.mkdirs()
        val files = dbDir.listFiles().orEmpty().filter { f ->
            f.isFile && f.extension.equals("db", true) &&
                (f.name == "simreg_monitor.db" || f.name.startsWith("device_monitor_profile_") ||
                 f.name.startsWith("partner_checker_profile_") || f.name.startsWith("sms_checker_") ||
                 f.name.startsWith("fieldpulse_company_") || f.name == "fieldpulse_company_activations.db" ||
                 f.name in setOf("my_devices.db", "my_partner.db", "partner_activation_circle_history.db"))
        }.sortedBy { it.name }
        val mainFiles = files.filter { it.name.startsWith("device_monitor_profile_") || it.name == "simreg_monitor.db" }
        if (mainFiles.isEmpty()) throw IllegalStateException("No DevMonitor profile database was found to back up")
        files.forEach { validateDatabase(it, allowProfileDatabase = true) }
        report(progress, "Preparing complete data backup", 0.05f)
        val archive = File(context.cacheDir, "devmonitor-complete-backup.tmp.zip")
        val prefsDir = File(context.applicationInfo.dataDir, "shared_prefs")
        val prefFiles = listOf("fieldpulse_profiles.xml", "devmonitor_my_partner.xml", "devmonitor_onboarding_state.xml")
            .map { File(prefsDir, it) }.filter { it.isFile }
        ZipOutputStream(archive.outputStream().buffered()).use { zip ->
            zip.putNextEntry(ZipEntry("manifest.json"))
            zip.write(JSONObject().put("format", "devmonitor-complete-backup").put("version", 2)
                .put("databaseFiles", JSONArray(files.map { it.name })).put("preferenceFiles", JSONArray(prefFiles.map { it.name }))
                .toString().toByteArray(Charsets.UTF_8))
            zip.closeEntry()
            val total = (files.sumOf { it.length() } + prefFiles.sumOf { it.length() }).coerceAtLeast(1L)
            var copied = 0L
            (files + prefFiles).forEach { file ->
                val entry = if (file.parentFile == dbDir) "databases/${file.name}" else "preferences/${file.name}"
                zip.putNextEntry(ZipEntry(entry))
                file.inputStream().use { input ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buffer); if (n < 0) break
                        zip.write(buffer, 0, n); copied += n
                        report(progress, "Collecting DevMonitor data", 0.08f + 0.42f * copied.toFloat() / total)
                    }
                }
                zip.closeEntry()
            }
        }
        report(progress, "Uploading complete backup", 0.52f)
        val folderId = findOrCreateFolder(token, progress)
        val existing = findBackup(token, folderId, NAME)
        val boundary = "DevMonitor-${System.currentTimeMillis()}"
        val metadata = JSONObject().put("name", NAME).put("parents", JSONArray().put(folderId))
        val destination = if (existing == null) "$UPLOAD?uploadType=multipart&fields=id,name,modifiedTime" else "$UPLOAD/${existing.first}?uploadType=multipart&fields=id,name,modifiedTime"
        val conn = URL(destination).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 20_000; conn.readTimeout = 120_000
            conn.requestMethod = if (existing == null) "POST" else "PATCH"
            conn.doOutput = true; conn.useCaches = false
            conn.setRequestProperty("Authorization", "Bearer $token")
            conn.setRequestProperty("Content-Type", "multipart/related; boundary=$boundary")
            val prefix = "--$boundary\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n$metadata\r\n--$boundary\r\nContent-Type: application/zip\r\n\r\n".toByteArray(Charsets.UTF_8)
            val suffix = "\r\n--$boundary--\r\n".toByteArray(Charsets.UTF_8)
            conn.setFixedLengthStreamingMode(prefix.size.toLong() + archive.length() + suffix.size)
            conn.outputStream.use { out ->
                out.write(prefix)
                archive.inputStream().use { input ->
                    val buffer = ByteArray(64 * 1024); var sent = 0L
                    while (true) { val n = input.read(buffer); if (n < 0) break; out.write(buffer, 0, n); sent += n
                        report(progress, "Uploading complete backup", 0.52f + 0.46f * sent.toFloat() / archive.length().coerceAtLeast(1L)) }
                }
                out.write(suffix)
            }
            if (conn.responseCode !in 200..299) throw IllegalStateException("Google Drive backup failed (${conn.responseCode}): ${readError(conn)}")
            val response = conn.inputStream.bufferedReader().use { it.readText() }
            if (JSONObject(response).optString("id").isBlank()) throw IllegalStateException("Google Drive returned no backup file ID")
        } finally { conn.disconnect(); archive.delete() }
        report(progress, "Backup complete", 1f)
        "Complete DevMonitor backup updated in your Google Drive ‘$FOLDER’ folder (${files.size} databases and ${prefFiles.size} settings files)"
    }

    /** Downloads a complete archive; legacy single-database backups remain supported. */
    suspend fun restore(accessToken: String, target: File, progress: ((String, Float) -> Unit)? = null): String = withContext(Dispatchers.IO) {
        val token = accessToken.takeIf { it.isNotBlank() } ?: throw IllegalStateException("Google Drive authorisation returned an empty access token")
        report(progress, "Finding your backup", 0.05f)
        val folderId = findFolder(token) ?: throw IllegalStateException("The ‘$FOLDER’ folder was not found in this Google account")
        val archiveBackup = findBackup(token, folderId, NAME)
        val legacyBackup = if (archiveBackup == null) findBackup(token, folderId, LEGACY_NAME) else null
        val chosen = archiveBackup ?: legacyBackup ?: throw IllegalStateException("No DevMonitor backup was found in your Google Drive ‘$FOLDER’ folder")
        val download = URL("$API/${chosen.first}?alt=media").openConnection() as HttpURLConnection
        val staged = File(target.parentFile ?: target.absoluteFile.parentFile, target.name + ".download.tmp")
        try {
            download.connectTimeout = 20_000; download.readTimeout = 120_000
            download.setRequestProperty("Authorization", "Bearer $token")
            if (download.responseCode !in 200..299) throw IllegalStateException("Google Drive restore failed (${download.responseCode}): ${readError(download)}")
            staged.outputStream().use { out -> download.inputStream.use { it.copyTo(out, 64 * 1024) } }
            report(progress, "Validating backup", 0.88f)
            if (archiveBackup != null) validateArchive(staged) else validateDatabase(staged)
            if (target.exists()) target.delete()
            if (!staged.renameTo(target)) staged.copyTo(target, overwrite = true).also { staged.delete() }
            report(progress, "Restore download complete", 1f)
            if (archiveBackup != null) "Complete DevMonitor backup downloaded and validated" else "Older single-database backup downloaded and validated"
        } catch (e: Exception) { staged.delete(); throw e } finally { download.disconnect() }
    }

    /** Extract only safe, allow-listed files into an isolated staging directory. */
    fun extractCompleteBackup(archive: File, staging: File): List<File> {
        validateArchive(archive)
        if (staging.exists()) staging.deleteRecursively()
        staging.mkdirs()
        ZipInputStream(archive.inputStream().buffered()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val name = entry.name
                if (name.startsWith("/") || name.contains("..") || (!name.startsWith("databases/") && !name.startsWith("preferences/") && name != "manifest.json")) {
                    throw IllegalStateException("Backup contains an unsafe file path")
                }
                if (!entry.isDirectory) {
                    val out = File(staging, name)
                    out.parentFile?.mkdirs()
                    out.outputStream().use { zip.copyTo(it, 64 * 1024) }
                }
                zip.closeEntry()
            }
        }
        return File(staging, "databases").listFiles().orEmpty().filter { it.isFile }
    }

    private fun validateArchive(file: File) {
        if (!file.isFile || file.length() < 100L) throw IllegalStateException("The complete backup archive is empty or incomplete")
        val names = mutableSetOf<String>()
        ZipInputStream(file.inputStream().buffered()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.name.startsWith("/") || entry.name.contains("..")) throw IllegalStateException("Backup contains an unsafe path")
                names += entry.name
                if (entry.name.startsWith("databases/") && !entry.isDirectory) {
                    val temp = File.createTempFile("dm-validate-", ".db")
                    try { temp.outputStream().use { zip.copyTo(it) }; validateDatabase(temp, true) } finally { temp.delete() }
                } else { while (zip.read(ByteArray(8192)) != -1) Unit }
                zip.closeEntry()
            }
        }
        if ("manifest.json" !in names || names.none { it.startsWith("databases/") }) throw IllegalStateException("This is not a complete DevMonitor backup")
    }

    private fun validateDatabase(file: File, allowProfileDatabase: Boolean = false) {
        if (!file.isFile || file.length() < 1000L) throw IllegalStateException("A database in the backup is empty or incomplete")
        val header = ByteArray(16)
        file.inputStream().use { if (it.read(header) != header.size || !header.contentEquals("SQLite format 3\u0000".toByteArray(Charsets.US_ASCII))) throw IllegalStateException("A backup file is not a valid SQLite database") }
        val db = SQLiteDatabase.openDatabase(file.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
        try {
            db.rawQuery("PRAGMA quick_check", null).use { if (!it.moveToFirst() || !it.getString(0).equals("ok", true)) throw IllegalStateException("A backup database failed its integrity check") }
            if (!allowProfileDatabase) {
                val found = mutableSetOf<String>()
                db.rawQuery("SELECT name FROM sqlite_master WHERE type='table'", null).use { while (it.moveToNext()) found += it.getString(0) }
                if (!found.containsAll(setOf("codes", "records", "settings"))) throw IllegalStateException("This file is not a DevMonitor database backup")
            }
        } finally { db.close() }
    }

    private fun findOrCreateFolder(token: String, progress: ((String, Float) -> Unit)?): String {
        report(progress, "Finding backup folder", 0.10f)
        findFolder(token)?.let { return it }
        report(progress, "Creating ‘$FOLDER’ folder", 0.16f)
        val response = request("$API?fields=id,name,mimeType", token, "POST", JSONObject().put("name", FOLDER).put("mimeType", FOLDER_MIME).toString())
        return JSONObject(response).optString("id").takeIf { it.isNotBlank() } ?: throw IllegalStateException("Google Drive did not return the new backup folder ID")
    }
    private fun findFolder(token: String): String? {
        val q = URLEncoder.encode("name='$FOLDER' and mimeType='$FOLDER_MIME' and trashed=false", "UTF-8")
        val files = JSONObject(request("$API?q=$q&spaces=drive&fields=files(id)&pageSize=100", token)).optJSONArray("files") ?: JSONArray()
        return (0 until files.length()).mapNotNull { files.optJSONObject(it)?.optString("id")?.takeIf(String::isNotBlank) }.firstOrNull()
    }
    private fun findBackup(token: String, folderId: String, name: String): Pair<String, String>? {
        val q = URLEncoder.encode("name='$name' and '$folderId' in parents and trashed=false", "UTF-8")
        val files = JSONObject(request("$API?q=$q&spaces=drive&fields=files(id,modifiedTime)&pageSize=100", token)).optJSONArray("files") ?: JSONArray()
        var best: Pair<String, String>? = null
        for (i in 0 until files.length()) {
            val item = files.optJSONObject(i) ?: continue
            val id = item.optString("id").takeIf(String::isNotBlank) ?: continue
            val time = item.optString("modifiedTime")
            if (best == null || time > best.second) best = id to time
        }
        return best
    }
    private fun request(url: String, token: String, method: String = "GET", body: String? = null): String {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 20_000; c.readTimeout = 30_000; c.requestMethod = method
            c.setRequestProperty("Authorization", "Bearer $token")
            if (body != null) { c.doOutput = true; c.setRequestProperty("Content-Type", "application/json; charset=UTF-8"); c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) } }
            if (c.responseCode !in 200..299) throw IllegalStateException("Google Drive request failed (${c.responseCode}): ${readError(c)}")
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally { c.disconnect() }
    }
    private fun readError(c: HttpURLConnection): String = runCatching { (c.errorStream ?: return@runCatching "no error details").bufferedReader().use { it.readText() }.replace(Regex("\\s+"), " ").take(240) }.getOrDefault("no error details")
}
