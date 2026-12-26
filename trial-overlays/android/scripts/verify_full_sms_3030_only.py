#!/usr/bin/env python3
"""Static guard for the Full Android 3030-only SMS service boundary."""
from pathlib import Path

source = Path("app/src/main/java/com/aziitech/simregmonitor/MainActivity.kt").read_text(encoding="utf-8")
gradle = Path("app/build.gradle.kts").read_text(encoding="utf-8")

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

if "versionCode = 385" not in gradle or "SMS-3030-ONLY" not in gradle:
    raise SystemExit("Full Android experiment version metadata is not v385 / SMS-3030-ONLY")

print("Full Android SMS destination is fixed to 3030; configurable alternate destinations are absent.")
