#!/usr/bin/env python3
"""Regression guard for Gateway Edition startup protections introduced by v368.

This deliberately verifies the actual Android source and manifest rather than relying
on release notes. It is run before unit tests and APK assembly in CI.
"""
from pathlib import Path
import re

ROOT = Path(__file__).resolve().parents[3]
MODULE = ROOT / "gateway-edition-app"
APP = MODULE / "src/main/java/com/aziitech/simregmonitor/GatewayEditionApplication.kt"
MAIN = MODULE / "src/gatewayEdition/MainActivity.kt"
SERVICE = MODULE / "src/main/java/com/aziitech/simregmonitor/OperationForegroundService.kt"
MANIFEST = MODULE / "src/main/AndroidManifest.xml"
GRADLE = MODULE / "build.gradle.kts"

for path in (APP, MAIN, SERVICE, MANIFEST, GRADLE):
    if not path.is_file():
        raise SystemExit(f"Required Gateway Edition startup file is missing: {path.relative_to(ROOT)}")

app = APP.read_text(encoding="utf-8")
main = MAIN.read_text(encoding="utf-8")
service = SERVICE.read_text(encoding="utf-8")
manifest = MANIFEST.read_text(encoding="utf-8")
gradle = GRADLE.read_text(encoding="utf-8")

checks = {
    "explicit Firebase app existence check": "FirebaseApp.getApps(this).isEmpty()" in app,
    "Firebase options are explicitly constructed": "FirebaseOptions.Builder()" in app,
    "Firebase default app initialization is retained": "FirebaseApp.initializeApp(this, options)" in app,
    "third-party analytics startup is isolated": "runCatching { DevMonitorAnalytics.initialize(this) }" in main,
    "external-intent handling cannot block launch": "runCatching { handleExternalExcelIntent(intent) }" in main,
    "billing startup is isolated": "runCatching { billingManager.start() }" in main,
    "Compose app shell is installed during Activity creation": "setContent { SimRegMonitorApp() }" in main,
    "foreground service starts through startForegroundService": "ContextCompat.startForegroundService(c, intent(" in service,
    "foreground promotion uses ServiceCompat on modern Android": "ServiceCompat.startForeground(this, ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)" in service,
    "legacy foreground promotion remains available": "else startForeground(ID, n)" in service,
    "manifest registers the Gateway Application": 'android:name=".GatewayEditionApplication"' in manifest,
    "manifest registers the operation foreground service": 'android:name=".OperationForegroundService"' in manifest,
    "manifest declares data-sync foreground permission": "android.permission.FOREGROUND_SERVICE_DATA_SYNC" in manifest,
    "manifest declares data-sync service type": 'android:foregroundServiceType="dataSync"' in manifest,
    "release version is advanced to v372": re.search(r"versionCode\s*=\s*372\b", gradle) is not None,
    "release version name is v372": "5.0.0-GATEWAY-EDITION-REQUESTER-CHALLENGE-V372" in gradle,
}
failed = [name for name, passed in checks.items() if not passed]
for name, passed in checks.items():
    print(f"{'PASS' if passed else 'FAIL'}: {name}")
if failed:
    raise SystemExit("Gateway startup protection regression detected: " + "; ".join(failed))
print(f"All {len(checks)} permanent Gateway Edition startup protection checks passed.")
