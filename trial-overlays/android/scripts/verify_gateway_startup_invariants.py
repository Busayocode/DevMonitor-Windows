#!/usr/bin/env python3
"""Regression guard for Gateway Edition startup and Firebase integration."""
from pathlib import Path
import json
import re

ROOT = Path(__file__).resolve().parents[3]
MODULE = ROOT / "gateway-edition-app"
MAIN = MODULE / "src/gatewayEdition/MainActivity.kt"
SERVICE = MODULE / "src/main/java/com/aziitech/simregmonitor/OperationForegroundService.kt"
MANIFEST = MODULE / "src/main/AndroidManifest.xml"
GRADLE = MODULE / "build.gradle.kts"
FIREBASE = MODULE / "google-services.json"

for path in (MAIN, SERVICE, MANIFEST, GRADLE, FIREBASE):
    if not path.is_file():
        raise SystemExit(f"Required Gateway Edition startup file is missing: {path.relative_to(ROOT)}")

main = MAIN.read_text(encoding="utf-8")
service = SERVICE.read_text(encoding="utf-8")
manifest = MANIFEST.read_text(encoding="utf-8")
gradle = GRADLE.read_text(encoding="utf-8")
firebase = json.loads(FIREBASE.read_text(encoding="utf-8"))

clients = [
    client for client in firebase.get("client", [])
    if client.get("client_info", {}).get("android_client_info", {}).get("package_name")
       == "com.aziitech.devmonitor.gatewayedition"
]
firebase_app_id = clients[0].get("client_info", {}).get("mobilesdk_app_id") if len(clients) == 1 else None

checks = {
    "Firebase package-specific app registration exists": firebase_app_id == "1:276884313547:android:d9fb924e6fecb10c04d24e",
    "Gateway uses the standard Firebase Application startup": 'android:name=".GatewayEditionApplication"' not in manifest,
    "Google Services plugin is enabled": 'id("com.google.gms.google-services")' in gradle,
    "Crashlytics Gradle plugin is enabled": 'id("com.google.firebase.crashlytics")' in gradle,
    "Crashlytics SDK is included": 'implementation("com.google.firebase:firebase-crashlytics")' in gradle,
    "Crashlytics collection is enabled in the manifest": 'firebase_crashlytics_collection_enabled' in manifest and 'android:value="true"' in manifest,
    "third-party analytics startup is isolated": "runCatching { DevMonitorAnalytics.initialize(this) }" in main,
    "external-intent handling cannot block launch": "runCatching { handleExternalExcelIntent(intent) }" in main,
    "billing startup is isolated": "runCatching { billingManager.start() }" in main,
    "Compose app shell is installed during Activity creation": "setContent { SimRegMonitorApp() }" in main,
    "foreground service starts through startForegroundService": "ContextCompat.startForegroundService(c, intent(" in service,
    "foreground promotion uses ServiceCompat on modern Android": "ServiceCompat.startForeground(this, ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)" in service,
    "legacy foreground promotion remains available": "else startForeground(ID, n)" in service,
    "manifest registers the operation foreground service": 'android:name=".OperationForegroundService"' in manifest,
    "manifest declares data-sync foreground permission": "android.permission.FOREGROUND_SERVICE_DATA_SYNC" in manifest,
    "manifest declares data-sync service type": 'android:foregroundServiceType="dataSync"' in manifest,
    "release version code is valid": (version_match := re.search(r"versionCode\s*=\s*(\d+)\b", gradle)) is not None,
    "release version name matches version code": version_match is not None and (name_match := re.search(r'versionName\s*=\s*"([^"]+)"', gradle)) is not None and (suffix_match := re.search(r"-V(\d+)$", name_match.group(1))) is not None and int(suffix_match.group(1)) == int(version_match.group(1)),
}
failed = [name for name, passed in checks.items() if not passed]
for name, passed in checks.items():
    print(f"{'PASS' if passed else 'FAIL'}: {name}")
if failed:
    raise SystemExit("Gateway startup regression detected: " + "; ".join(failed))
print(f"All {len(checks)} permanent Gateway Edition startup checks passed.")
