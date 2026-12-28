#!/usr/bin/env python3
"""Static guard for the Full Android 3030-only SMS service boundary."""
from pathlib import Path

source = Path("app/src/main/java/com/aziitech/simregmonitor/MainActivity.kt").read_text(encoding="utf-8")
gradle = Path("app/build.gradle.kts").read_text(encoding="utf-8")
manifest = Path("app/src/main/AndroidManifest.xml").read_text(encoding="utf-8")
inbox = Path("app/src/main/java/com/aziitech/simregmonitor/SmsReceiver.kt").read_text(encoding="utf-8")
thread = Path("app/src/main/java/com/aziitech/simregmonitor/SmsThreadViewer.kt").read_text(encoding="utf-8")

required = [
    'private const val DEFAULT_SMS_DESTINATION = "3030"',
    'if (destination.trim() != DEFAULT_SMS_DESTINATION) return false',
    'if (destination.trim() != DEFAULT_SMS_DESTINATION) return@withContext SmsDeliverySendResult(false, false, false, false, 0, false)',
    'val destination = DEFAULT_SMS_DESTINATION',
    'Text("SMS service: 3030")',
]
for token in required:
    if token not in source:
        raise SystemExit(f"Missing required 3030-only invariant: {token}")

for forbidden in [
    "SETTING_DESTINATIONS",
    "sms_destinations",
    "loadDestinations(",
    'Text("Add destination code")',
    "destinationInput",
]:
    if forbidden in source:
        raise SystemExit(f"Legacy configurable SMS destination path remains: {forbidden}")

import re
version_code = re.search(r"\bversionCode\s*=\s*(\d+)", gradle)
version_name = re.search(r'\bversionName\s*=\s*"([^"]+)"', gradle)
if not version_code or not version_name:
    raise SystemExit("Full Android versionCode/versionName metadata is missing.")
if "SMS-3030-ONLY" not in version_name.group(1) or not version_name.group(1).endswith(f"V{version_code.group(1)}"):
    raise SystemExit("Full Android version metadata is inconsistent or not marked SMS-3030-ONLY.")

if "minSdk = 23" not in gradle or "isCoreLibraryDesugaringEnabled = true" not in gradle:
    raise SystemExit("Full Android API 23 compatibility/desugaring configuration is missing.")

for permission in [
    "android.permission.SEND_SMS",
    "android.permission.RECEIVE_SMS",
    "android.permission.READ_SMS",
]:
    if permission not in manifest:
        raise SystemExit(f"Required Full Android SMS permission is missing: {permission}")

if "android.permission.GET_ACCOUNTS" in manifest:
    raise SystemExit("Unused GET_ACCOUNTS permission must not be requested.")

diagnostics = [
    'private const val TAG = "DevMonitorSmsInbox"',
    'Inbox recovery query failed: ContentResolver returned a null cursor',
    'Inbox recovery query failed: $detail',
    'Inbox recovery query succeeded: rows=${out.size}, serviceSenderRows=$serviceCount',
    'Inbox recovery: rows=${queried.size}, serviceMessages=${serviceMessages.size}, imported=$imported, duplicates=$duplicates',
    'Inbox recovery skipped: READ_SMS permission is not granted',
]
for token in diagnostics:
    if token not in inbox:
        raise SystemExit(f"Missing SMS inbox recovery diagnostic: {token}")
if "fun systemInbox(context: Context, since: Long): List<ReceivedSms>?" not in inbox:
    raise SystemExit("Inbox query must distinguish provider failure (null) from a successful empty result.")

thread_requirements = [
    "Telephony.Sms.CONTENT_URI",
    "Telephony.Sms.MESSAGE_TYPE_INBOX",
    "Telephony.Sms.MESSAGE_TYPE_SENT",
    "SmsResponseCorrelationEngine.isServiceSender(address)",
    "Busayo's Perspective",
    "Read-only view of Android's SMS database",
]
for token in thread_requirements:
    if token not in thread:
        raise SystemExit(f"Missing Busayo's Perspective thread-view invariant: {token}")

if "Busayo's Perspective" not in source:
    raise SystemExit("Busayo's Perspective is not connected to the Full app navigation.")

comparison = Path("app/src/main/java/com/aziitech/simregmonitor/SmsHistoricalComparison.kt").read_text(encoding="utf-8")
for token in ["SmsParser.parse", "median(prior.map", "MTD is shown but not scored", "must never auto-assign"]:
    if token not in comparison:
        raise SystemExit(f"Missing historical comparison safeguard: {token}")
if "Historical performance comparison" not in thread or "Compare received responses with history" not in thread:
    raise SystemExit("Busayo's Perspective historical comparison UI is missing.")

print("Full Android is 3030-only, exposes inbox recovery diagnostics, and includes the read-only sent/received 3030 thread inspector and manual historical comparison.")
