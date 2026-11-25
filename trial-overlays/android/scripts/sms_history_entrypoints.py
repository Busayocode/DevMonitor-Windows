from pathlib import Path

p = Path("MainActivity.kt")
s = p.read_text(encoding="utf-8")

# v353 already opens the full-screen history page from the menu and device cards.
# Avoid duplicating the remembered device-code state or rewriting already-correct routes.
if all(marker in s for marker in (
    "var smsHistoryDeviceCode",
    "initialDeviceCode = smsHistoryDeviceCode",
    "smsHistoryDeviceCode = code",
    "smsHistoryDeviceCode = null; showSmsHistory = true",
)):
    print("SMS Checker history entry points are already integrated; skipping overlay.")
    raise SystemExit(0)

anchor = '        var showSmsHistory by remember { mutableStateOf(false) }'
if anchor not in s:
    raise SystemExit("SMS history state anchor not found.")
s = s.replace(anchor, anchor + '\n        var smsHistoryDeviceCode by remember { mutableStateOf<String?>(null) }', 1)

old = '''                                        if (flag != null) {
                                            AssistChip(onClick = { showFlags = true }, label = { Text(flag.severity) })
                                        }'''
new = '''                                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                            if (selectedTab != 6) {
                                                TextButton(
                                                    onClick = {
                                                        smsHistoryDeviceCode = code
                                                        showSmsHistory = true
                                                    },
                                                    enabled = !running
                                                ) { Text("History", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold) }
                                            }
                                            if (flag != null) {
                                                AssistChip(onClick = { showFlags = true }, label = { Text(flag.severity) })
                                            }
                                        }'''
if old not in s:
    raise SystemExit("Device card top-right status/flag slot not found.")
s = s.replace(old, new, 1)

old_bottom = '''            SmsCheckerHistoryDialog(
                store = if (selectedTab == 6) partnerSmsHistoryStore else deviceSmsHistoryStore,
                title = if (selectedTab == 6) "My Partners SMS Checker History" else "Device Monitor SMS Checker History",
                onDismiss = { showSmsHistory = false }
            )'''
new_bottom = '''            SmsCheckerHistoryDialog(
                store = if (selectedTab == 6) partnerSmsHistoryStore else deviceSmsHistoryStore,
                title = if (selectedTab == 6) "My Partners SMS Checker History" else "Device Monitor SMS Checker History",
                initialDeviceCode = smsHistoryDeviceCode,
                onDismiss = {
                    showSmsHistory = false
                    smsHistoryDeviceCode = null
                }
            )'''
if old_bottom not in s:
    raise SystemExit("SMS history page invocation not found.")
s = s.replace(old_bottom, new_bottom, 1)

# Every bottom/global History entry point must open the unfiltered history table.
# The device-card History action above is intentionally separate and preselects that device.
global_history_click = 'onClick = { showSmsHistory = true }'
global_history_count = s.count(global_history_click)
if global_history_count < 1:
    raise SystemExit("Bottom SMS Checker History button click handler was not found.")
s = s.replace(global_history_click, 'onClick = { smsHistoryDeviceCode = null; showSmsHistory = true }')

# The separate Device Monitor screen still had a legacy History action
# opening the compact AlertDialog (the one that says "No completed results yet").
legacy_device_history = 'DevMonitorOutlinedButton(onClick = { showHistory = true }, modifier = Modifier.weight(1f)) { Text("History") }'
if legacy_device_history not in s:
    raise SystemExit("Legacy Device Monitor History button was not found; refusing to leave the old popup route active.")
s = s.replace(
    legacy_device_history,
    'DevMonitorOutlinedButton(onClick = { smsHistoryDeviceCode = null; showSmsHistory = true }, modifier = Modifier.weight(1f)) { Text("History") }',
    1
)

p.write_text(s, encoding="utf-8")
print("Added per-device History action to the device card header and wired both history entry points.")
