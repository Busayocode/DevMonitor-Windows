package com.aziitech.simregmonitor

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Telephony
import androidx.core.content.ContextCompat
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** A read-only view of the actual Android SMS provider conversation with service 3030. */
data class SmsThreadMessage(
    val id: Long,
    val address: String,
    val body: String,
    val timestamp: Long,
    val direction: Direction,
    val providerType: Int
) {
    enum class Direction { OUTGOING, INCOMING }
}

object SmsThreadReader {
    private const val LOOKBACK_DAYS = 30L

    suspend fun read(context: Context): Result<List<SmsThreadMessage>> = withContext(Dispatchers.IO) {
        runCatching {
            require(ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED) {
                "READ_SMS permission is not granted"
            }
            val since = System.currentTimeMillis() - LOOKBACK_DAYS * 24L * 60L * 60L * 1000L
            val rows = mutableListOf<SmsThreadMessage>()
            val projection = arrayOf(
                Telephony.Sms._ID,
                Telephony.Sms.ADDRESS,
                Telephony.Sms.BODY,
                Telephony.Sms.DATE,
                Telephony.Sms.TYPE
            )
            val selection = "${Telephony.Sms.DATE} >= ? AND ${Telephony.Sms.TYPE} IN (?, ?)"
            val args = arrayOf(
                since.toString(),
                Telephony.Sms.MESSAGE_TYPE_INBOX.toString(),
                Telephony.Sms.MESSAGE_TYPE_SENT.toString()
            )
            val cursor = context.contentResolver.query(
                Telephony.Sms.CONTENT_URI, projection, selection, args, "${Telephony.Sms.DATE} ASC"
            ) ?: error("Android SMS provider returned a null cursor")
            cursor.use { c ->
                val idCol = c.getColumnIndexOrThrow(Telephony.Sms._ID)
                val addressCol = c.getColumnIndexOrThrow(Telephony.Sms.ADDRESS)
                val bodyCol = c.getColumnIndexOrThrow(Telephony.Sms.BODY)
                val dateCol = c.getColumnIndexOrThrow(Telephony.Sms.DATE)
                val typeCol = c.getColumnIndexOrThrow(Telephony.Sms.TYPE)
                while (c.moveToNext()) {
                    val address = c.getString(addressCol).orEmpty()
                    if (!SmsResponseCorrelationEngine.isServiceSender(address)) continue
                    val type = c.getInt(typeCol)
                    val direction = when (type) {
                        Telephony.Sms.MESSAGE_TYPE_SENT -> SmsThreadMessage.Direction.OUTGOING
                        Telephony.Sms.MESSAGE_TYPE_INBOX -> SmsThreadMessage.Direction.INCOMING
                        else -> continue
                    }
                    rows.add(
                        SmsThreadMessage(
                            id = c.getLong(idCol),
                            address = address,
                            body = c.getString(bodyCol).orEmpty(),
                            timestamp = c.getLong(dateCol),
                            direction = direction,
                            providerType = type
                        )
                    )
                }
            }
            rows
        }
    }
}

@Composable
fun SmsThreadViewer(
    onClose: () -> Unit,
    onRequestPermission: () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var messages by remember { mutableStateOf<List<SmsThreadMessage>>(emptyList()) }
    var error by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    var refreshCount by remember { mutableIntStateOf(0) }
    val timeFormat = remember { SimpleDateFormat("MMM d, yyyy • h:mm:ss a", Locale.getDefault()) }

    LaunchedEffect(refreshCount) {
        loading = true
        val result = SmsThreadReader.read(context.applicationContext)
        result.onSuccess {
            messages = it
            error = ""
        }.onFailure {
            error = it.message ?: it.javaClass.simpleName
        }
        loading = false
    }
    LaunchedEffect(Unit) {
        while (true) {
            delay(3_000L)
            refreshCount++
        }
    }

    Column(
        Modifier.fillMaxWidth().fillMaxHeight(0.94f).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Busayo's Perspective", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text("Actual Android SMS thread • service 3030", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TextButton(onClick = { refreshCount++ }) { Text("Refresh") }
            TextButton(onClick = onClose) { Text("Close") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AssistChip(onClick = {}, label = { Text("Sent: ${messages.count { it.direction == SmsThreadMessage.Direction.OUTGOING }}") })
            AssistChip(onClick = {}, label = { Text("Received: ${messages.count { it.direction == SmsThreadMessage.Direction.INCOMING }}") })
        }
        if (error.isNotBlank()) {
            Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            if (error.contains("READ_SMS", ignoreCase = true)) {
                Button(onClick = onRequestPermission) { Text("Grant SMS inbox access") }
            }
        }
        if (loading && messages.isEmpty()) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        if (!loading && messages.isEmpty() && error.isBlank()) {
            Text("No sent or received 3030 messages were found in the last 30 days.")
        }
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(messages, key = { "${it.direction}-${it.id}" }) { item ->
                val outgoing = item.direction == SmsThreadMessage.Direction.OUTGOING
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = if (outgoing) Arrangement.End else Arrangement.Start
                ) {
                    Column(
                        Modifier.widthIn(max = 320.dp)
                            .background(
                                if (outgoing) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                                RoundedCornerShape(18.dp)
                            )
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                    ) {
                        Text(
                            if (outgoing) "SENT TO 3030 • ${item.address}" else "RECEIVED FROM 3030 • ${item.address}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(item.body, style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.height(5.dp))
                        Text(timeFormat.format(Date(item.timestamp)), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        Text(
            "Read-only view of Android's SMS database. Messages are shown in time order; this screen does not send, delete, or modify SMS.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
