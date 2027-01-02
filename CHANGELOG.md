## 2027-01-02 — Full Android v401 Staff target achievement alignment

- Corrected the Staff Profile target achievement shown inside Live Monitor to use the established Performance Tracker expected-to-date calculation: actual activations divided by the prorated monthly target through the reporting date, rounded up.
- The displayed count now uses actual activations / expected-to-date activations (rather than actual / full-month target), so the percentage matches Performance Tracker. Conversion continues to use the existing Performance Tracker conversion calculation.
- Advanced Full Android to versionCode 401 / v401 for an in-place update over v400.

## 2027-01-02 — Full Android v400 integrated Staff performance hero

- Moved Staff Profile Target Achievement and Conversion Achievement into the existing Live Monitor hero tile; removed the separate My Performance tile so the dashboard has no additional performance card.
- Preserved the existing reporting-date selection, target calculation and Performance Tracker conversion formula. The two performance figures now appear within the Live Monitor card below today's operations.
- Advanced Full Android to versionCode 400 / v400 for an in-place update over v399.

## 2027-01-01 — Full Android v399 dashboard reorganization and PC v4.7.0.369 installer fix

- Applied the previously agreed Full Android dashboard reorganization: replaced the dashboard shortcut grid with one full-width **3030 SMS Device Operations** entry; removed the duplicate MTD Sales, Activation, Company, Partner, Visual Trends, Batch Control and My Devices dashboard cards while retaining Attention Centre and HQ Report Intelligence.
- Renamed the My Partners entry to **3030 SMS Partner Operation** in the drawer and dashboard.
- Added Staff Profile Target Achievement and Conversion Achievement cards. Both use the same latest eligible successful SMS operating date: yesterday until after 6:00 PM, then today only when a successful SMS operation exists today. Conversion uses the same calculation as Performance Tracker.
- Advanced Full Android to versionCode 399 / v399 so the corrected APK installs as an update over v398.
- Corrected the PC Inno Setup installer metadata to 4.7.0.369 so it matches the project and portable executable version.

## 2026-12-31 — Performance Tracker update releases

- Full Android versionCode/versionName advanced to 398 for in-place installation over v397.
- Gateway Edition versionCode/versionName advanced to 385 for in-place installation over v384.
- DevMonitor PC version advanced to 4.7.0.369.
- No package IDs or signing configuration changed; Android upgrades require the existing release signing certificate.
- Build and release verification pending.

## 2026-12-31 — Gateway Edition v384 Staff performance dashboard

- Staff Profile dashboard now displays Target Achievement (activation achieved against the profile's monthly target) and Conversion Achievement (the same activation-to-MTD conversion percentage used by the MOM SMS conversion panel).
- Both indicators use the latest eligible successful SMS operating date. Before 6:00 PM, today's results are held back and the reporting cutoff cannot advance beyond yesterday; after 6:00 PM, today's results may be used if an SMS operation has completed today.
- Both indicators share one reporting cutoff and are scoped to the active Staff Profile's saved devices.
- Build and release verification pending.

# v384 — Staff dashboard target and MOM conversion achievement.
name: DevMonitor Gateway Edition 5.1 — Parity Release (APK only)

on:
  push:
    branches:
      - devmonitor-menu-profile-isolation-admin-v369
      - feature/device-partner-code-rules-all-apps
      - experiment/sms-3030-independent-reconciliation
      - experiment/busayos-perspective
    paths:
      - 'gateway-edition-app/**'
      - 'hybrid-core/**'
      - 'gradle.properties'
      - 'trial-overlays/android/scripts/**'
      - 'gradle/**'
      - 'gradlew'
      - 'settings.gradle.kts'
      - 'build.gradle.kts'
      - '.github/workflows/build-cross-app-release-apks.yml'
  workflow_dispatch:

permissions:
  contents: write

concurrency:
  group: gateway-edition-release-${{ github.ref }}
  cancel-in-progress: true

jobs:
  build-gateway-edition:
    name: Test, build and verify Gateway Edition only
    runs-on: ubuntu-latest
    timeout-minutes: 30
    steps:
      - name: Checkout isolated branch
        uses: actions/checkout@v4
        with:
          ref: ${{ github.ref }}

      - name: Set up Java 17
        uses: actions/setup-java@v4
        with:
          distribution: temurin
          java-version: '17'

      - name: Set up Gradle
        uses: gradle/actions/setup-gradle@v4

      - name: Run Gateway Edition unit and SMS-boundary tests before Online Reports secrets
        run: |
          chmod +x ./gradlew
          ./gradlew --no-daemon --stacktrace \
            :hybrid-core:test \
            :gateway-edition-app:testDebugUnitTest \
            :gateway-edition-app:verifyGatewayEditionSmsBoundary

      - name: Run Gateway Edition persistence tests on Android 10 debug emulator
        continue-on-error: true
        timeout-minutes: 10
        uses: reactivecircus/android-emulator-runner@v2
        env:
          ANDROID_I_WANT_MY_TCG: "yes"
        with:
          emulator-boot-timeout: 240
          api-level: 29
          target: default
          arch: x86_64
          profile: pixel_2
          disable-animations: true
          script: timeout --signal=TERM --kill-after=10s 3m ./gradlew --no-daemon --stacktrace :gateway-edition-app:connectedDebugAndroidTest

      - name: Verify Gateway Edition installs on Android 6 (API 23)
        continue-on-error: true
        timeout-minutes: 10
        uses: reactivecircus/android-emulator-runner@v2
        with:
          emulator-boot-timeout: 240
          api-level: 23
          target: default
          arch: x86_64
          profile: pixel_2
          disable-animations: true
          script: ./gradlew --no-daemon :gateway-edition-app:installDebug && adb shell pm path com.aziitech.devmonitor.gatewayedition

      - name: Configure Gateway Edition Online Reports
        shell: bash
        env:
          DRIVE_REPORT_API_KEY: ${{ secrets.DRIVE_REPORT_API_KEY }}
        run: |
          set -euo pipefail
          [ -n "$DRIVE_REPORT_API_KEY" ] || { echo "::error::DRIVE_REPORT_API_KEY GitHub Secret is missing."; exit 1; }
          python3 trial-overlays/android/scripts/set_drive_report_folder.py
          python3 trial-overlays/android/scripts/configure_drive_api_key.py

      - name: Preflight Google Drive Online Reports listing
        continue-on-error: true
        run: python3 trial-overlays/android/scripts/verify_online_reports_live.py

      - name: Prepare existing release signing key
        shell: bash
        env:
          KEYSTORE_B64: ${{ secrets.FIELD_PULSE_RELEASE_KEYSTORE_BASE64 || secrets.RELEASE_KEYSTORE_BASE64 }}
          STORE_PASSWORD: ${{ secrets.RELEASE_STORE_PASSWORD }}
          KEY_ALIAS: ${{ secrets.RELEASE_KEY_ALIAS }}
          KEY_PASSWORD: ${{ secrets.RELEASE_KEY_PASSWORD }}
        run: |
          set -euo pipefail
          [ -n "$KEYSTORE_B64" ] || { echo "::error::Release keystore secret is missing."; exit 1; }
          [ -n "$STORE_PASSWORD" ] || { echo "::error::RELEASE_STORE_PASSWORD is missing."; exit 1; }
          [ -n "$KEY_ALIAS" ] || { echo "::error::RELEASE_KEY_ALIAS is missing."; exit 1; }
          [ -n "$KEY_PASSWORD" ] || { echo "::error::RELEASE_KEY_PASSWORD is missing."; exit 1; }
          printf '%s' "$KEYSTORE_B64" | base64 --decode > fieldpulse-release.jks
          test -s fieldpulse-release.jks
          keytool -list -keystore fieldpulse-release.jks -storepass "$STORE_PASSWORD" -alias "$KEY_ALIAS" >/dev/null
          EXPECTED_RELEASE_CERT_SHA1="$(keytool -list -v -keystore fieldpulse-release.jks -storepass "$STORE_PASSWORD" -alias "$KEY_ALIAS" | sed -nE 's/^[[:space:]]*SHA1: ([0-9A-Fa-f:]+)$/\1/p' | head -n 1 | tr -d ':' | tr '[:lower:]' '[:upper:]')"
          [ -n "$EXPECTED_RELEASE_CERT_SHA1" ] || { echo "::error::Could not read configured Gateway release certificate fingerprint."; exit 1; }
          echo "EXPECTED_RELEASE_CERT_SHA1=$EXPECTED_RELEASE_CERT_SHA1" >> "$GITHUB_ENV"
          cp fieldpulse-release.jks gateway-edition-app/fieldpulse-release.jks
          {
            echo "ORG_GRADLE_PROJECT_RELEASE_STORE_FILE=fieldpulse-release.jks"
            echo "ORG_GRADLE_PROJECT_RELEASE_STORE_PASSWORD=$STORE_PASSWORD"
            echo "ORG_GRADLE_PROJECT_RELEASE_KEY_ALIAS=$KEY_ALIAS"
            echo "ORG_GRADLE_PROJECT_RELEASE_KEY_PASSWORD=$KEY_PASSWORD"
          } >> "$GITHUB_ENV"

      - name: Verify Gateway Edition v384 release configuration
        shell: bash
        run: |
          set -euo pipefail
          python3 - <<'PY'
          from pathlib import Path
          source = Path("gateway-edition-app/build.gradle.kts").read_text(encoding="utf-8")
          import re
          code = re.search(r"\bversionCode\s*=\s*(\d+)", source)
          name = re.search(r'\bversionName\s*=\s*"([^"]+)"', source)
          if not code or not name:
              raise SystemExit("Gateway Edition versionCode/versionName metadata is missing.")
          if "GATEWAY-EDITION" not in name.group(1) or not name.group(1).endswith(f"V{code.group(1)}"):
              raise SystemExit("Gateway Edition version metadata is inconsistent.")
          required = [
              'project.findProperty("DRIVE_REPORT_FOLDER_ID")',
              "1d2mCmBiFgQXoIYHAvgjXAD_JgSvITbwI",
              'project.findProperty("DRIVE_REPORT_API_KEY")',
          ]
          missing = [item for item in required if item not in source]
          if missing:
              raise SystemExit("Gateway Edition release configuration is incomplete: " + ", ".join(missing))
          print(f"Gateway Edition v{code.group(1)} release configuration, AdMob enablement and Drive BuildConfig wiring verified.")
          import json
          config = json.loads(Path("gateway-edition-app/google-services.json").read_text(encoding="utf-8"))
          clients = config.get("client", [])
          matches = [c for c in clients if c.get("client_info", {}).get("android_client_info", {}).get("package_name") == "com.aziitech.devmonitor.gatewayedition"]
          if len(matches) != 1 or matches[0].get("client_info", {}).get("mobilesdk_app_id") != "1:276884313547:android:d9fb924e6fecb10c04d24e":
              raise SystemExit("Gateway Edition Firebase app registration does not match its package/app ID")
          if 'id("com.google.firebase.crashlytics")' not in source or 'id("com.google.gms.google-services")' not in source or 'implementation("com.google.firebase:firebase-crashlytics")' not in source:
              raise SystemExit("Gateway Edition Crashlytics Gradle integration is incomplete")
          manifest = Path("gateway-edition-app/src/main/AndroidManifest.xml").read_text(encoding="utf-8")
          if "firebase_crashlytics_collection_enabled" not in manifest:
              raise SystemExit("Gateway Edition Crashlytics collection is not enabled")
          if 'android:name=".GatewayEditionApplication"' in manifest:
              raise SystemExit("Gateway Edition must use standard Firebase provider initialization, not a custom Application class")
          print("Gateway Edition package-specific Firebase registration and Crashlytics source integration verified.")
          if 'buildConfigField("Boolean", "MONETIZED_BUILD", "true")' not in source:
              raise SystemExit("Gateway Edition AdMob monetization must be enabled for this release")
          print("Gateway Edition AdMob monetization enabled; Worker app remains untouched.")
          PY

      - name: Enforce permanent Gateway Edition startup protections
        run: python3 trial-overlays/android/scripts/verify_gateway_startup_invariants.py

      - name: Run Gateway Edition Android 10 debug startup smoke test (4-minute boot, 3-minute test limit)
        id: gateway_smoke
        continue-on-error: true
        uses: reactivecircus/android-emulator-runner@v2
        env:
          ANDROID_I_WANT_MY_TCG: "yes"
        with:
          emulator-boot-timeout: 240
          api-level: 29
          target: default
          arch: x86_64
          profile: pixel_2
          disable-animations: true
          script: timeout --signal=TERM --kill-after=10s 3m ./gradlew --no-daemon --stacktrace :gateway-edition-app:connectedDebugAndroidTest

      - name: Build Gateway Edition signed release APK only
        id: gateway_build
        run: ./gradlew --no-daemon --stacktrace :gateway-edition-app:assembleRelease

      - name: Verify package ID and release signature
        id: gateway_verify
        shell: bash
        run: |
          set -euo pipefail
          APK="gateway-edition-app/build/outputs/apk/release/gateway-edition-app-release.apk"
          test -s "$APK"
          "$ANDROID_HOME/cmdline-tools/latest/bin/apkanalyzer" manifest application-id "$APK" | grep -Fx "com.aziitech.devmonitor.gatewayedition"
          APKSIGNER="$(find "$ANDROID_HOME/build-tools" -type f -name apksigner | sort -V | tail -n 1)"
          OUTPUT="$("$APKSIGNER" verify --verbose --print-certs "$APK" 2>&1)"
          printf '%s\n' "$OUTPUT" | grep -Eiq 'Verifies'
          ACTUAL="$(printf '%s\n' "$OUTPUT" | sed -nE 's/.*certificate SHA-1 digest: ([0-9A-Fa-f:]+).*/\1/p' | head -n 1 | tr -d ':' | tr '[:lower:]' '[:upper:]')"
          [ -n "${EXPECTED_RELEASE_CERT_SHA1:-}" ] && [ -n "$ACTUAL" ] && [ "$ACTUAL" = "$EXPECTED_RELEASE_CERT_SHA1" ] || { echo "::error::Gateway Edition APK certificate does not match the configured release keystore."; printf '%s\n' "$OUTPUT"; exit 1; }
          VERSION_CODE="$("$ANDROID_HOME/cmdline-tools/latest/bin/apkanalyzer" manifest version-code "$APK")"
          VERSION_NAME="$("$ANDROID_HOME/cmdline-tools/latest/bin/apkanalyzer" manifest version-name "$APK")"
          echo "VERSION_CODE=$VERSION_CODE" >> "$GITHUB_ENV"
          echo "VERSION_NAME=$VERSION_NAME" >> "$GITHUB_ENV"
          mkdir -p release-apks
          cp "$APK" "release-apks/DevMonitor-Gateway-Edition-v${VERSION_CODE}.apk"
          sha256sum release-apks/*.apk | tee release-apks/SHA256SUMS.txt
          ls -lh release-apks/

      - name: Publish signed APK and checksum as GitHub Release assets
        if: ${{ always() && steps.gateway_build.outcome == 'success' && steps.gateway_verify.outcome == 'success' }}
        uses: softprops/action-gh-release@v2
        with:
          tag_name: gateway-edition-v${{ env.VERSION_CODE }}
          name: DevMonitor Gateway Edition v${{ env.VERSION_CODE }}
          body: |
            Gateway Edition APK with Android API 24 compatibility enabled through Java API desugaring.
            Package ID and release signing certificate are verified before publication.
            Android emulator launch smoke-test outcome: ${{ steps.gateway_smoke.outcome }}. A failed or unavailable emulator is explicitly NOT verified; it does not silently count as a pass.
            SHA-256 checksum is attached.
          draft: false
          prerelease: true
          make_latest: false
          overwrite_files: true
          files: |
            release-apks/DevMonitor-Gateway-Edition-v${{ env.VERSION_CODE }}.apk
            release-apks/SHA256SUMS.txt
        env:
          GITHUB_TOKEN: ${{ secrets.GITHUB_TOKEN }}

# Packaging trigger: rebuild this deliverable from the synchronized latest feature-branch source.

# Rebuild all release outputs from the synchronized metadata branch (2026-12-15).
# Dispatch nudge: start the v378 Gateway Edition release build from this branch.

# Dashboard naming — Performance Tracker
- Renamed the user-facing Month-on-Month section to **Performance Tracker** across Full Android, Gateway Edition, and DevMonitor PC. Updated navigation, page titles, loading states, and supporting prompts; internal storage keys and calculation logic remain unchanged.
