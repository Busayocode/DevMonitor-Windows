## 2026-12-26 — SMS Checker History MONTH CUMULATIVE uses MTD snapshots

- Replaced the previous sum of daily Today values with an as-of-date sum of each filtered device's latest MTD snapshot within the same calendar month. The latest available snapshot is carried forward across dates without adding repeated MTD snapshots together.
- Questionable-result records are included because the current warning can be caused by a device-code mismatch against SMS returns. Full Android's Useful Summary Latest MTD total now includes those records too; DAILY TOTAL and Active calculations remain unchanged.
- Applied the same history calculation to Full Android and Gateway Edition, including Partner History's device-filtered view.
- Full Android advanced to v384; Gateway Edition advanced to v378. Source and workflow changes are committed on `feature/device-partner-code-rules-all-apps`; `main` is untouched.
- GitHub Actions runs: Full #51954864569 and Gateway Edition #51954867885. Both were queued/pending at the time of this log entry. APK build, signature, installation and publication are not yet verified.

## 2026-12-21 — Gateway Worker v390 installation validation hardening

- Investigated the v389 report that Android rejected the APK as an invalid file. The v389 workflow had checked package/version/signing but did not perform an emulator installation.
- The v390 pipeline adds ZIP archive integrity, 4-byte zip alignment, manifest/SDK checks, and install-and-launch validation on Android API 28 and API 35 before publishing the APK.
- The first v390 run passed unit tests, APK build, package/version/signature checks, archive integrity and alignment. Its API 23 emulator failed to boot (ADB could not find emulator-5554); this was an emulator startup failure, not an APK install failure. API 35 was skipped because the earlier emulator step failed.
- Updated the legacy-compatible emulator check to API 28 x86_64 Google APIs with a 240-second boot timeout, retaining the API 35 check. The corrected workflow must pass both emulator install/launch steps before publishing.
- This change does not claim that the corrected v390 run has passed; await the new Actions result. Do not treat the v389 APK as install-verified.

## 2026-12-20 — Gateway Worker registration validation after backend Factory Reset

- Selected the source branch that produced the user's confirmed Full DevMonitor v381 build: `feature/device-partner-code-rules-all-apps`. The same branch contains the dedicated Gateway Worker app module and v388 release workflow.
- Confirmed the controller's `authGateway` rejects deleted/revoked registrations with HTTP 401; the Factory Reset endpoint deletes `dm_gateways`. The Worker now verifies the stored Gateway ID against the authenticated controller response before treating the local credential as registered.
- MainActivity rechecks on each resume/open. Valid backend identity displays **Gateway Registered**; 401/403/404 clears the stale encrypted credential and displays **Not Registered** with **Register Gateway**; connectivity/server/response errors display **Unable to Verify Registration** with **Retry**.
- GatewayForegroundService independently validates before heartbeat/readiness/task operations and before immediate inbound-reply processing. Invalid registration stops the service and disables outbound SMS; unverifiable registration pauses Worker operations and retries.
- Preserved the existing heartbeat interval, adaptive/hybrid dispatch, lease/reply recovery and SMS safety logic after successful verification.
- Advanced Gateway Worker from v388 to v389. Updated the dedicated Worker workflow to run regression tests, build only `com.aziitech.devmonitor.gateway`, and verify version code 389 and the existing signing certificate.
- This source update does not claim CI success or device-level Factory Reset validation. Those remain pending until the v389 workflow and a live reset/re-registration test complete.

## 2026-10-22 — Agents database: editable contact import and saveable map picker requirements

- User approved upgrading the bottom-navigation Agents database, explicitly not an individual-agent dashboard.
- Contact import must support selecting one or multiple phone contacts and importing contact name as agent name, every phone number (preserving labels when available), all available email addresses, postal/address data, and existing thumbnail/profile picture when present.
- Every agent field must remain editable after import: name, phone numbers, email addresses, address, photo, device/partner association, and saved map location/coordinates. Repeatable values need add/remove controls; photo can be replaced or cleared.
- Prevent duplicate creation on repeat imports. Existing matches require a reviewable merge/update path; do not silently overwrite values or photos. Never invent device associations or partner codes.
- Replace the current launch-only Google Maps behavior with an actual location-picker flow: search or tap/move a pin, explicitly confirm/save coordinates to the correct agent, optionally use current-device location when permitted, and reopen/view/edit/clear saved coordinates. Keep postal address distinct from picked/verified coordinates.
- Preserve profile-specific operational data and the finalized payment/MOM formulas, snapshots, cycles, targets, and reach rules.
- Cross-platform parity and test status: **Needs verification**. This is a requirements record, not evidence of source implementation, compilation, or runtime success.
- GitHub tracking issue: #1 — https://github.com/Busayocode/DevMonitor-Windows/issues/1

# DevMonitor Development Change Log

## 2026-10-21 — Trend scope corrected to month-on-month only

- User clarified that the trend section actually used is month-on-month only.
- 7-day, 30-day, and 7/30-day trend views/selectors are not part of the intended app experience and must not be added or shown.
- Apply the same requirement to Android and Windows/PC. Keep existing monthly comparisons and data rules intact; do not alter finalized payment logic or MOM snapshot behavior.
- This documentation update records the requirement only. The actual app screen still needs to be updated/verified against the latest source ZIPs before claiming implementation or build success.

## 2026-10-21 — Permanent cross-platform parity tracking and platform-prefixed source ZIP names

- Added `ANDROID_WINDOWS_PARITY_MATRIX.md` as a persistent register for tracking features originating on Android or Windows, porting direction, intentional platform-specific behavior, blockers, and build/runtime verification evidence.
- Added `DEVELOPMENT_PARITY_AND_VERSION_NAMING.md` with mandatory source ZIP naming and pre-package parity review procedures.
- New source ZIP naming format:
  - Android: `DevMonitor-An-v<android-build>-<version>-<change>.zip`
  - Windows/PC: `DevMonitor-PC-v<windows-build>-<version>-<change>.zip`
- The current GitHub workflow `.github/workflows/build-devmonitor.yml` identifies projects by inspecting ZIP contents. The platform marker alone does not break Android/Windows detection.
- Caution: when multiple ZIPs for the same platform are candidates in one push, workflow selection uses natural filename sorting. Prefer one intended ZIP per platform in each build-triggering commit and verify the selected source paths in the Actions logs.
- No application source, payment logic, project version fields, workflow code, signing configuration, or Drive configuration was changed in this documentation-only commit.
- This documentation commit does not itself trigger the ZIP-based build workflow.
- Commits:
  - `643ea1001afbfe72cdb31883b4ec908f39898fc8` — naming and procedure document
  - `e79a9f2f23a977a613445e08012f462470d1ac09` — parity register

## Release verification status

This entry documents process changes only. It does not claim that Android or Windows has been built or tested by this commit.


## 2026-12-30 — Activation formula correction

Business rule applied: MTD is SIM sales; activation value = MTD − Bar 48; conversion loss = Bar 48. Bar 96 remains a separate status and is excluded from conversion loss. Updated SMS conversion metrics, SMS Checker history presentation, Device Monitor payment progression, dashboard activation totals, and partner Promo Target calculations. Regression tests cover the formula and missing Bar 48 values.
