package com.aziitech.simregmonitor

import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.activity.compose.BackHandler
import kotlinx.coroutines.flow.collectLatest
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale
import kotlin.math.sqrt

private data class SmsDailyRow(val code: String, val byDate: Map<String, SmsCheckerHistoryEvent>)
private data class SmsHistoryColumn(val key: String, val label: String, val width: Dp)

@Composable
fun SmsCheckerHistoryScreen(
    store: SmsCheckerDailyHistoryStore,
    title: String,
    initialDeviceCode: String? = null,
    onDismiss: () -> Unit
) {
    var refreshNonce by remember { mutableIntStateOf(0) }
    val events = remember(store, refreshNonce) { store.allDailySnapshots() }
    val allDates = remember(events) { events.map { it.activityDate }.distinct().sorted() }
    val currentMonth = YearMonth.now().toString()
    val previousMonth = YearMonth.now().minusMonths(1).toString()

    var query by remember(initialDeviceCode) { mutableStateOf(initialDeviceCode.orEmpty()) }
    var statusFilter by remember { mutableStateOf("All") }
    var dateScope by remember { mutableStateOf("All retained") }
    var dateMenu by remember { mutableStateOf(false) }
    var rowView by remember { mutableStateOf("All") }
    var selectedCode by remember { mutableStateOf<String?>(null) }
    var tableZoom by remember { mutableFloatStateOf(1f) }
    var showViewOptions by remember { mutableStateOf(false) }
    var showSummary by remember { mutableStateOf(false) }
    var showHierarchy by remember { mutableStateOf(false) }
    var showDeviceDetails by remember { mutableStateOf(false) }
    var additionalRowsToShow by remember { mutableIntStateOf(0) }

    val visibleDates = remember(allDates, dateScope, currentMonth, previousMonth) {
        when (dateScope) {
            "This month" -> allDates.filter { it.startsWith(currentMonth) }
            "Previous month" -> allDates.filter { it.startsWith(previousMonth) }
            else -> allDates
        }
    }
    val rows = remember(events) {
        events.groupBy { canonicalDeviceCode(it.record.code) }
            .map { (code, entries) -> SmsDailyRow(code, entries.associateBy { it.activityDate }) }
            .sortedBy { it.code.uppercase(Locale.US) }
    }

    val fixedColumns = listOf(
        SmsHistoryColumn("DEVICE", "DEVICE / TRADE CODE", 178.dp),
        SmsHistoryColumn("STATUS", "LATEST STATUS", 116.dp),
        SmsHistoryColumn("TYPE", "TYPE", 86.dp),
        SmsHistoryColumn("LAST_CHECK", "LAST CHECK", 128.dp)
    )
    val summaryColumns = listOf(
        SmsHistoryColumn("TODAY_TOTAL", "TODAY TOTAL", 100.dp),
        SmsHistoryColumn("MTD", "MTD", 82.dp),
        SmsHistoryColumn("ACTIVATION", "ACTIVATION", 96.dp),
        SmsHistoryColumn("BAR48_LOSS", "BAR 48 LOSS", 100.dp),
        SmsHistoryColumn("ACTIVE_STATUS", "ACTIVE STATUS", 104.dp),
        SmsHistoryColumn("BAR96", "BAR 96", 82.dp),
        SmsHistoryColumn("ATTEMPT", "ATTEMPT", 82.dp),
        SmsHistoryColumn("RESPONSES", "RESPONSES", 92.dp),
        SmsHistoryColumn("ERROR", "ERROR", 210.dp)
    )
    val dateColumns = visibleDates.map { date ->
        SmsHistoryColumn("DATE:$date", runCatching {
            LocalDate.parse(date).format(DateTimeFormatter.ofPattern("MMM dd", Locale.getDefault()))
        }.getOrDefault(date), 78.dp)
    }
    val allColumns = fixedColumns + dateColumns + summaryColumns
    val defaultVisibility = remember(allColumns) { allColumns.associate { it.key to true } }
    var columnVisibility by remember(allColumns) { mutableStateOf(defaultVisibility) }
    val visibleFixed = fixedColumns.filter { columnVisibility[it.key] != false }
    val visibleDaily = dateColumns.filter { columnVisibility[it.key] != false }
    val visibleSummary = summaryColumns.filter { columnVisibility[it.key] != false }

    fun latestInScope(row: SmsDailyRow): SmsCheckerHistoryEvent? =
        row.byDate.filterKeys { it in visibleDates }.values.maxByOrNull { it.completedAt }
    fun todayTotal(row: SmsDailyRow): Int =
        row.byDate.filterKeys { it in visibleDates }.values
            .filter { it.record.qualityWarning == null }
            .sumOf { it.record.result?.today ?: 0 }

    val filteredRows = remember(rows, visibleDates, query, statusFilter, rowView) {
        rows.mapNotNull { row ->
            val scoped = row.byDate.filterKeys { it in visibleDates }.values
            val latest = scoped.maxByOrNull { it.completedAt } ?: return@mapNotNull null
            val total = scoped.filter { it.record.qualityWarning == null }.sumOf { it.record.result?.today ?: 0 }
            val searchable = listOf(row.code, latest.record.status.name, latest.record.type.name,
                if (latest.record.qualityWarning != null) "QUESTIONABLE" else "",
                latest.record.error.orEmpty(), latest.record.qualityWarning.orEmpty(), latest.record.result?.raw.orEmpty()).any { it.contains(query.trim(), ignoreCase = true) } ||
                row.byDate.values.any { it.record.code.contains(query.trim(), ignoreCase = true) }
            val statusOk = when (statusFilter) {
                "Success" -> latest.record.status == AttemptStatus.SUCCESS && latest.record.qualityWarning == null
                "Questionable" -> latest.record.qualityWarning != null
                "Not found" -> latest.record.status == AttemptStatus.NOT_FOUND
                "Failed" -> latest.record.status in setOf(AttemptStatus.TIMEOUT, AttemptStatus.SEND_FAILED, AttemptStatus.UNRECOGNIZED)
                else -> true
            }
            val activityOk = when (rowView) { "Activity" -> total > 0; "Zero" -> total == 0; else -> true }
            if (searchable && statusOk && activityOk) row else null
        }.sortedBy { it.code.uppercase(Locale.US) }
    }

    val listState = rememberLazyListState()
    val tableScroll = rememberScrollState()
    val showShortCode by remember { derivedStateOf { tableScroll.value > 8 } }
    var tableHeaderIndex by remember { mutableIntStateOf(-1) }
    LaunchedEffect(listState) {
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == "sms_history_table_header" }?.index }
            .collectLatest { if (it != null) tableHeaderIndex = it }
    }
    val renderedRows = filteredRows.take((100 + additionalRowsToShow).coerceAtMost(filteredRows.size))
    val successes = filteredRows.count { latestInScope(it)?.record?.let { record -> record.status == AttemptStatus.SUCCESS && record.qualityWarning == null } == true }
    val questionable = filteredRows.count { latestInScope(it)?.record?.qualityWarning != null }
    val notFound = filteredRows.count { latestInScope(it)?.record?.status == AttemptStatus.NOT_FOUND }
    val failed = filteredRows.count { latestInScope(it)?.record?.status in setOf(AttemptStatus.TIMEOUT, AttemptStatus.SEND_FAILED, AttemptStatus.UNRECOGNIZED) }
    val totalToday = filteredRows.sumOf(::todayTotal)
    // MONTH CUMULATIVE is an as-of-date MTD snapshot across every filtered device.
    // Carry each device's latest MTD forward within the same calendar month; do not add
    // MTD snapshots from different days together. Questionable flags are included because
    // current flags can be caused by device-code mismatches against SMS returns.
    val cumulativeTotalsByDate = remember(filteredRows, visibleDates) {
        visibleDates.associateWith { date ->
            val monthKey = date.take(7)
            filteredRows.sumOf { row ->
                row.byDate.entries.asSequence()
                    .filter { (snapshotDate, _) -> snapshotDate.take(7) == monthKey && snapshotDate <= date }
                    .maxByOrNull { it.key }
                    ?.value?.record?.result?.mtd ?: 0
            }
        }
    }
    val latestMtd = filteredRows.sumOf { latestInScope(it)?.record?.result?.mtd ?: 0 }
    val latestActivation = filteredRows.sumOf { row -> latestInScope(row)?.record?.takeIf { record -> record.qualityWarning == null }?.result?.let { simActivationValue(it.mtd, it.bar48) } ?: 0 }
    val latestBar48Loss = filteredRows.sumOf { latestInScope(it)?.record?.takeIf { record -> record.qualityWarning == null }?.result?.bar48 ?: 0 }
    val latestActive = filteredRows.sumOf { latestInScope(it)?.record?.takeIf { record -> record.qualityWarning == null }?.result?.active ?: 0 }

    val tableGesture = Modifier.pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false)
            var previousDistance = 0f
            while (true) {
                val event = awaitPointerEvent()
                val pressed = event.changes.filter { it.pressed }
                if (pressed.size >= 2) {
                    val a = pressed[0].position
                    val b = pressed[1].position
                    val dx = b.x - a.x
                    val dy = b.y - a.y
                    val distance = sqrt(dx * dx + dy * dy)
                    if (previousDistance > 0f && distance > 0f) {
                        val scale = distance / previousDistance
                        if (scale.isFinite() && scale != 1f) tableZoom = (tableZoom * scale).coerceIn(0.6f, 2f)
                    }
                    previousDistance = distance
                    pressed.forEach { it.consume() }
                } else previousDistance = 0f
                if (event.changes.none { it.pressed }) break
            }
        }
    }

    if (showViewOptions) {
        AlertDialog(
            onDismissRequest = { showViewOptions = false },
            title = { Text("Customize history table") },
            text = {
                Column(Modifier.heightIn(max = 540.dp)) {
                    Column(Modifier.weight(1f, false).verticalScroll(rememberScrollState())) {
                        Text("Columns", fontWeight = FontWeight.Bold)
                        allColumns.forEach { column ->
                            Row(Modifier.fillMaxWidth().clickable {
                                columnVisibility = columnVisibility.toMutableMap().apply { put(column.key, !(this[column.key] ?: true)) }
                            }.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(columnVisibility[column.key] != false, { checked ->
                                    columnVisibility = columnVisibility.toMutableMap().apply { put(column.key, checked) }
                                })
                                Text(column.label)
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Text("Rows", fontWeight = FontWeight.Bold)
                        listOf("All", "Activity", "Zero").forEach { option ->
                            Row(Modifier.fillMaxWidth().clickable { rowView = option }.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                                RadioButton(rowView == option, { rowView = option; additionalRowsToShow = 0 })
                                Text(when (option) { "Activity" -> "Only rows with Today activity"; "Zero" -> "Only zero-activity rows"; else -> "All rows" })
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showViewOptions = false }) { Text("Done") } },
            dismissButton = { TextButton(onClick = {
                columnVisibility = defaultVisibility
                rowView = "All"
                showViewOptions = false
            }) { Text("Reset view") } }
        )
    }

    if (showSummary) {
        AlertDialog(
            onDismissRequest = { showSummary = false },
            title = { Text("SMS Checker history summary") },
            text = {
                Column(Modifier.heightIn(max = 520.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Scope: $dateScope • ${filteredRows.size} device(s)", fontWeight = FontWeight.Bold)
                    Text("Trusted success: $successes")
                    Text("Highly questionable: $questionable")
                    Text("Not found: $notFound")
                    Text("Failed / timed out: $failed")
                    Divider()
                    Text("Sum of saved daily Today values: $totalToday")
                    Text("Latest MTD values: $latestMtd")
                    Text("Latest activation values (MTD − Bar 48): $latestActivation")
                    Text("Conversion loss (Bar 48 only): $latestBar48Loss")
                    Text("Daily columns contain each day's saved Today value. MTD and Active are latest snapshots, not added across days.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            confirmButton = { TextButton(onClick = { showSummary = false }) { Text("Done") } }
        )
    }

    if (showHierarchy) {
        AlertDialog(
            onDismissRequest = { showHierarchy = false },
            title = { Text("History breakdown") },
            text = {
                Column(Modifier.heightIn(max = 560.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Scope: $dateScope • ${filteredRows.size} device(s)", style = MaterialTheme.typography.bodySmall)
                    Text("Latest status", fontWeight = FontWeight.Bold)
                    filteredRows.groupBy { latestInScope(it)?.record?.status?.name?.replace('_', ' ') ?: "Unknown" }
                        .entries.sortedByDescending { it.value.size }.forEach { (label, entries) ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(label, Modifier.weight(1f)); Text("${entries.size} device(s)")
                            }
                        }
                    Text("Query type", fontWeight = FontWeight.Bold)
                    filteredRows.groupBy { latestInScope(it)?.record?.type?.name ?: "Unknown" }
                        .entries.sortedByDescending { it.value.size }.forEach { (label, entries) ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(label, Modifier.weight(1f)); Text("${entries.size} device(s)")
                            }
                        }
                }
            },
            confirmButton = { TextButton(onClick = { showHierarchy = false }) { Text("Done") } }
        )
    }

    if (showDeviceDetails && selectedCode != null) {
        val detailEvents = events.filter { canonicalDeviceCode(it.record.code) == selectedCode }
            .sortedByDescending { it.completedAt }
        AlertDialog(
            onDismissRequest = { showDeviceDetails = false },
            title = { Text("History for $selectedCode") },
            text = {
                Column(Modifier.heightIn(max = 560.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (detailEvents.isEmpty()) {
                        Text("No saved daily results are available for this code.")
                    } else {
                        detailEvents.forEach { event ->
                            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                                Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text(event.activityDate, fontWeight = FontWeight.Bold)
                                        Text(event.record.status.name.replace('_', ' '), fontWeight = FontWeight.Bold)
                                    }
                                    Text(SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(event.completedAt)) + " • Attempt " + event.record.attempt,
                                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    event.record.result?.let { result ->
                                        Text(listOfNotNull(
                                            result.today?.let { "Today $it" }, result.mtd?.let { "MTD $it" },
                                            result.active?.let { "Active $it" }, result.bar48?.let { "Bar48 $it" },
                                            result.bar96?.let { "Bar96 $it" }, result.duplicates?.let { "Duplicates $it" },
                                            result.monthlyTarget?.let { "Target $it" }
                                        ).joinToString(" • "), style = MaterialTheme.typography.bodySmall)
                                    }
                                    event.record.qualityWarning?.let {
                                        Text("⚠ HIGHLY QUESTIONABLE RESULT", fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.error)
                                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                                    }
                                    event.record.error?.takeIf { it.isNotBlank() }?.let {
                                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showDeviceDetails = false }) { Text("Done") } }
        )
    }

    BackHandler(enabled = true, onBack = onDismiss)
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Column(Modifier.weight(1f)) {
                        Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold)
                        Text("Two-month daily SMS report • one latest result per device per day • ${allDates.size} date(s)", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    TextButton(onClick = onDismiss) { Text("Back") }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = query, onValueChange = { query = it; additionalRowsToShow = 0 },
                        modifier = Modifier.weight(1f), singleLine = true,
                        label = { Text("Search device ID, trade code, status or error") },
                        trailingIcon = { if (query.isNotBlank()) TextButton(onClick = { query = ""; additionalRowsToShow = 0 }) { Text("Clear") } }
                    )
                    TextButton(onClick = { refreshNonce++ }) { Text("Refresh") }
                }
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                    listOf("All", "Success", "Questionable", "Not found", "Failed").forEach { option ->
                        FilterChip(statusFilter == option, { statusFilter = option; additionalRowsToShow = 0 }, label = { Text(option, style = MaterialTheme.typography.labelSmall) })
                    }
                    Box {
                        TextButton(onClick = { dateMenu = true }) { Text(dateScope) }
                        DropdownMenu(dateMenu, { dateMenu = false }) {
                            listOf("All retained", "This month", "Previous month").forEach { option ->
                                DropdownMenuItem(text = { Text(option) }, onClick = { dateScope = option; dateMenu = false; additionalRowsToShow = 0 })
                            }
                        }
                    }
                }
                Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column(Modifier.weight(1f)) {
                            Text("${filteredRows.size} devices", fontWeight = FontWeight.Bold)
                            Text("Success $successes • Questionable $questionable • Not found $notFound • Failed $failed", style = MaterialTheme.typography.labelSmall)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("Today $totalToday", fontWeight = FontWeight.Bold)
                            Text("MTD $latestMtd • Activation $latestActivation • Bar 48 loss $latestBar48Loss", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = { showSummary = true }, modifier = Modifier.weight(1f)) { Text("Summary") }
                    OutlinedButton(onClick = { showHierarchy = true }, modifier = Modifier.weight(1f)) { Text("Breakdown") }
                    OutlinedButton(onClick = { showViewOptions = true }, modifier = Modifier.weight(1f)) { Text("Customize View") }
                }
                if (selectedCode != null) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Selected: $selectedCode", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TextButton(onClick = { showDeviceDetails = true }) { Text("View details") }
                            TextButton(onClick = { selectedCode = null }) { Text("Clear selection") }
                        }
                    }
                }
                if (initialDeviceCode != null && query.isNotBlank()) {
                    TextButton(onClick = { query = ""; selectedCode = null }) { Text("Show all devices") }
                }

                Box(Modifier.weight(1f).fillMaxWidth().then(tableGesture)) {
                    LazyColumn(
                        Modifier.fillMaxSize(), state = listState,
                        contentPadding = PaddingValues(bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(0.dp)
                    ) {
                        item(key = "sms_history_table_intro") {
                            Text("Excel-style history table. Device / trade code stays pinned while the rest scrolls horizontally. Pinch with two fingers to zoom; tap a row to select it.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        item(key = "sms_history_table_header") {
                            SmsHistoryTableHeader(visibleFixed, visibleDaily, visibleSummary, tableScroll, tableZoom)
                        }
                        items(renderedRows, key = { it.code }) { row ->
                            val dailyEvents = row.byDate.filterKeys { it in visibleDates }.values
                            val latest = dailyEvents.maxByOrNull { it.completedAt }
                            val focused = selectedCode == row.code
                            Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)) {
                                visibleFixed.firstOrNull { it.key == "DEVICE" }?.let { deviceColumn ->
                                    SmsHistoryTableCell(if (showShortCode) canonicalDeviceCode(latest?.record?.code ?: row.code) else (latest?.record?.code ?: row.code), deviceColumn.width, focused, tableZoom, bold = true) { selectedCode = row.code; showDeviceDetails = true }
                                }
                                Row(Modifier.weight(1f).horizontalScroll(tableScroll).clickable { selectedCode = row.code }) {
                                    visibleFixed.filterNot { it.key == "DEVICE" }.forEach { column ->
                                        val value = when (column.key) {
                                            "STATUS" -> when {
                                                latest == null -> "—"
                                                latest.record.qualityWarning != null -> "QUESTIONABLE"
                                                else -> latest.record.status.name.replace('_', ' ')
                                            }
                                            "TYPE" -> latest?.record?.type?.name ?: "—"
                                            "LAST_CHECK" -> latest?.let { SimpleDateFormat("dd MMM HH:mm", Locale.getDefault()).format(Date(it.completedAt)) } ?: "—"
                                            else -> "—"
                                        }
                                        SmsHistoryTableCell(value, column.width, focused, tableZoom)
                                    }
                                    visibleDaily.forEach { column ->
                                        val date = column.key.removePrefix("DATE:")
                                        val month = runCatching { LocalDate.parse(date).monthValue }.getOrDefault(1)
                                        SmsHistoryTableCell(
                                            row.byDate[date]?.record?.result?.today?.toString() ?: "—",
                                            column.width, focused, tableZoom,
                                            tint = smsHistoryMonthTint(month, isSystemInDarkTheme())
                                        )
                                    }
                                    visibleSummary.forEach { column ->
                                        val result = latest?.record?.result
                                        val value = when (column.key) {
                                            "TODAY_TOTAL" -> dailyEvents.filter { it.record.qualityWarning == null }.sumOf { it.record.result?.today ?: 0 }.toString()
                                            "MTD" -> result?.mtd?.toString() ?: "—"
                                            "ACTIVATION" -> simActivationValue(result?.mtd, result?.bar48)?.toString() ?: "—"
                                            "BAR48_LOSS" -> result?.bar48?.toString() ?: "—"
                                            "ACTIVE_STATUS" -> result?.active?.toString() ?: "—"
                                            "BAR96" -> result?.bar96?.toString() ?: "—"
                                            "ATTEMPT" -> latest?.record?.attempt?.toString() ?: "—"
                                            "RESPONSES" -> latest?.record?.responseCount?.toString() ?: "—"
                                            "ERROR" -> latest?.record?.qualityWarning?.takeIf { it.isNotBlank() }
                                                ?: latest?.record?.error?.takeIf { it.isNotBlank() } ?: "—"
                                            else -> "—"
                                        }
                                        SmsHistoryTableCell(value, column.width, focused, tableZoom)
                                    }
                                }
                            }
                        }
                        if (renderedRows.size < filteredRows.size) {
                            item(key = "sms_history_show_more") {
                                Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text("${filteredRows.size - renderedRows.size} more devices available", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Button(onClick = { additionalRowsToShow = (additionalRowsToShow + 100).coerceAtMost(filteredRows.size) }) { Text("Show more") }
                                }
                            }
                        }
                        item(key = "sms_history_daily_totals") {
                            Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)) {
                                visibleFixed.firstOrNull { it.key == "DEVICE" }?.let { column ->
                                    SmsHistoryTableCell("DAILY TOTAL", column.width, false, tableZoom, bold = true, footer = true)
                                }
                                Row(Modifier.weight(1f).horizontalScroll(tableScroll)) {
                                    visibleFixed.filterNot { it.key == "DEVICE" }.forEach { column ->
                                        SmsHistoryTableCell("", column.width, false, tableZoom, footer = true)
                                    }
                                    visibleDaily.forEach { column ->
                                        val date = column.key.removePrefix("DATE:")
                                        val total = filteredRows.sumOf { row ->
                                            row.byDate[date]?.takeIf { it.record.qualityWarning == null }?.record?.result?.today ?: 0
                                        }
                                        val month = runCatching { LocalDate.parse(date).monthValue }.getOrDefault(1)
                                        SmsHistoryTableCell(total.toString(), column.width, false, tableZoom, bold = true, footer = true,
                                            tint = smsHistoryMonthTint(month, isSystemInDarkTheme()))
                                    }
                                    visibleSummary.forEach { column ->
                                        SmsHistoryTableCell("", column.width, false, tableZoom, footer = true)
                                    }
                                }
                            }
                        }
                        item(key = "sms_history_month_cumulative_totals") {
                            Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)) {
                                visibleFixed.firstOrNull { it.key == "DEVICE" }?.let { column ->
                                    SmsHistoryTableCell("MONTH CUMULATIVE", column.width, false, tableZoom, bold = true, footer = true)
                                }
                                Row(Modifier.weight(1f).horizontalScroll(tableScroll)) {
                                    visibleFixed.filterNot { it.key == "DEVICE" }.forEach { column ->
                                        SmsHistoryTableCell("", column.width, false, tableZoom, footer = true)
                                    }
                                    visibleDaily.forEach { column ->
                                        val date = column.key.removePrefix("DATE:")
                                        val total = cumulativeTotalsByDate[date] ?: 0
                                        val month = runCatching { LocalDate.parse(date).monthValue }.getOrDefault(1)
                                        SmsHistoryTableCell(total.toString(), column.width, false, tableZoom, bold = true, footer = true,
                                            tint = smsHistoryMonthTint(month, isSystemInDarkTheme()))
                                    }
                                    visibleSummary.forEach { column ->
                                        SmsHistoryTableCell("", column.width, false, tableZoom, footer = true)
                                    }
                                }
                            }
                        }
                        item(key = "sms_history_footer") {
                            Text("${renderedRows.size} of ${filteredRows.size} device(s) • daily and cumulative totals include all filtered history rows, including rows not yet rendered • MTD / Active / bars show the latest return in the selected date scope • same-day rechecks replace that day's snapshot • cumulative totals reset at each calendar month", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    if (tableHeaderIndex >= 0 && listState.firstVisibleItemIndex > tableHeaderIndex) {
                        Box(Modifier.align(Alignment.TopCenter).fillMaxWidth().background(MaterialTheme.colorScheme.background)) {
                            SmsHistoryTableHeader(visibleFixed, visibleDaily, visibleSummary, tableScroll, tableZoom)
                        }
                    }
                }
            }
    }
}

@Composable
private fun SmsHistoryTableHeader(
    fixed: List<SmsHistoryColumn>,
    daily: List<SmsHistoryColumn>,
    summary: List<SmsHistoryColumn>,
    tableScroll: androidx.compose.foundation.ScrollState,
    zoom: Float
) {
    Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)) {
        fixed.firstOrNull { it.key == "DEVICE" }?.let { SmsHistoryTableCell(it.label, it.width, false, zoom, header = true) }
        Row(Modifier.weight(1f).horizontalScroll(tableScroll)) {
            fixed.filterNot { it.key == "DEVICE" }.forEach { SmsHistoryTableCell(it.label, it.width, false, zoom, header = true) }
            daily.forEach { column ->
                val month = runCatching { LocalDate.parse(column.key.removePrefix("DATE:")).monthValue }.getOrDefault(1)
                SmsHistoryTableCell(column.label, column.width, false, zoom, header = true,
                    tint = smsHistoryMonthHeaderTint(month, isSystemInDarkTheme()))
            }
            summary.forEach { SmsHistoryTableCell(it.label, it.width, false, zoom, header = true) }
        }
    }
}

@Composable
private fun SmsHistoryTableCell(
    value: String,
    width: Dp,
    focused: Boolean,
    zoom: Float,
    header: Boolean = false,
    bold: Boolean = false,
    footer: Boolean = false,
    tint: Color? = null,
    onClick: (() -> Unit)? = null
) {
    Box(
        Modifier
            .width(width * zoom)
            .heightIn(min = 44.dp * zoom)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .background(when {
                footer -> MaterialTheme.colorScheme.primaryContainer
                focused && header -> MaterialTheme.colorScheme.primaryContainer
                focused -> MaterialTheme.colorScheme.secondaryContainer
                tint != null -> tint
                header -> MaterialTheme.colorScheme.surfaceVariant
                else -> MaterialTheme.colorScheme.surface
            })
            .padding(horizontal = 8.dp, vertical = 6.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        Text(
            value,
            color = if (footer) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
            fontWeight = if (header || bold || footer) FontWeight.Bold else FontWeight.Normal,
            fontSize = (14f * zoom).sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private fun smsHistoryMonthTint(month: Int, dark: Boolean): Color = when ((month - 1) % 3) {
    0 -> if (dark) Color(0xFF203A28) else Color(0xFFEAF6ED)
    1 -> if (dark) Color(0xFF3B351F) else Color(0xFFFFF7DE)
    else -> if (dark) Color(0xFF1D3740) else Color(0xFFE8F8FC)
}

private fun smsHistoryMonthHeaderTint(month: Int, dark: Boolean): Color = when ((month - 1) % 3) {
    0 -> if (dark) Color(0xFF31553C) else Color(0xFFD5EBDD)
    1 -> if (dark) Color(0xFF5A512D) else Color(0xFFFFEDB5)
    else -> if (dark) Color(0xFF315764) else Color(0xFFD3F1F7)
}
