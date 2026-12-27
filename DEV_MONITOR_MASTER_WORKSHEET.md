## Agents database upgrade — next approved work (2026-10-22)

Tracked in GitHub issue #1: https://github.com/Busayocode/DevMonitor-Windows/issues/1

Scope: editable contact import including name, all phone numbers, email addresses, postal address, and existing thumbnail/photo; reviewable duplicate detection/merge; all agent fields editable after import; and a real map location picker that persists coordinates to the agent record. The picker must support place/address search and manual map-pin selection with explicit confirmation/save. Current-device location is optional and permission-dependent. Keep postal address distinct from saved coordinates.

Implementation order:
1. Confirm the latest Android and Windows ZIPs and inspect actual Agents screens, data model/schema, and map integration.
2. Plan safe schema migration for multiple phones/emails and photo storage/reference without data loss.
3. Implement contact selection/import preview, duplicate review, and complete editable agent detail form.
4. Implement the saveable map picker and edit/reopen/clear flows.
5. Compare Android/Windows behavior and update the parity register/change log.
6. Build each affected platform and report compile/build evidence separately from device/runtime tests.

Guardrails: do not change finalized payment/MOM logic, cycle/snapshot rules, targets, or reach rules. Preserve profile-specific operational data. Current repository ZIP references must be refreshed before implementation; the documentation baseline does not prove they are still the newest packages.

# DevMonitor Master Development Worksheet

Last updated: 2026-12-20

## Permanent release rules

1. Use `ANDROID_WINDOWS_PARITY_MATRIX.md` before and after every platform change.
2. Follow `DEVELOPMENT_PARITY_AND_VERSION_NAMING.md` for platform-prefixed source ZIP filenames:
   - Android: `DevMonitor-An-v<android-build>-<version>-<change>.zip`
   - PC: `DevMonitor-PC-v<windows-build>-<version>-<change>.zip`
3. Compare each new platform source against the latest available source for the other platform before packaging.
4. Update the parity register and change log with implementation status and evidence.
5. Do not claim compile/build/runtime success based only on source inspection or ZIP integrity.
6. Do not alter finalized payment/MOM formulas or protected business rules without explicit user authorization.
7. Keep Android-only permissions and Android AdMob behavior platform-specific unless an approved equivalent is designed for Windows.
8. Inspect GitHub Actions logs to confirm the selected Android and Windows ZIP paths whenever more than one ZIP could be selected.

## Current context references (verify before release)

These are the latest package references in the development context at the time this worksheet was created, not proof of successful builds:

- Android: `DevMonitor-4.7.0-TARGET-v292-AD-FREQUENCY-CORRECTION.zip` — not confirmed pushed or built.
- Windows: `DevMonitor-Windows-Native-v279-ANDROID-PARITY-SHARE-CARD-LEGIBILITY.zip` — ZIP integrity passed; Windows compile/runtime not confirmed; not confirmed pushed.
- Workflow: `.github/workflows/build-devmonitor.yml` — detects project types by ZIP contents. It does not require a particular platform prefix.

## Trend requirement — corrected 2026-10-21

- The trend section used by the app is **month-on-month only**. Remove/avoid 7-day, 30-day, and 7/30-day trend UI or options on both Android and Windows/PC.
- Preserve the existing monthly comparison/data logic. This is a display/scope correction, not authorization to change payment formulas or MOM snapshot behavior.
- Verify the actual screen in each platform source and record build/runtime evidence before marking parity complete.

## Next packaging actions

- [ ] Inspect the actual latest Android source package and choose its next unused Android build number.
- [ ] Inspect the actual latest Windows source package and choose its next unused PC build number.
- [ ] Use the new filename convention for the next package of each platform.
- [ ] Compare source changes against the other platform and update the parity register.
- [ ] Include the parity register, naming procedure, change log and master worksheet in source packages where these project documents are maintained.
- [ ] Build each intended platform and report the selected ZIP, workflow run, compile status, and runtime test status separately.


## Gateway Worker — backend registration validation after Factory Reset (2026-12-20)

**Target branch:** `feature/device-partner-code-rules-all-apps`  
**Worker package:** `com.aziitech.devmonitor.gateway`  
**Previous baseline:** v388  
**Implementation target:** v390

### Required registration lifecycle

- On every fresh app opening/resume, load the encrypted local Gateway identity only as a credential candidate; never treat local storage as proof of registration.
- Verify the credential against the controller before showing **Gateway Registered** or allowing Worker startup. The current controller's authenticated `GET /v1/gateway/queue` response supplies the server-confirmed Gateway ID; the ID must match the locally saved ID.
- A successful verification is the only path to **Gateway Registered**.
- HTTP 401/403/404 means the backend no longer recognises the registration (including a Gateway deleted by Factory Reset): clear the stale encrypted Gateway credential, disable outbound SMS, stop the service, show **Not Registered**, and offer **Register Gateway**. Never silently recreate registration.
- Network failures, 5xx responses, malformed responses, missing pinned controller URL, or credential-unlock failures are **Unable to Verify Registration**. Keep the registration candidate but block all Worker activity and offer **Retry**. Do not misclassify uncertainty as registration loss.
- The foreground service independently revalidates before each heartbeat cycle and before immediate inbound-reply processing. It must not send heartbeats, answer readiness challenges, forward replies, claim jobs, or dispatch SMS until validation succeeds.
- A backend revocation discovered while the service is active must clear local registration and be reflected in the open app UI.
- Preserve the existing hybrid dispatch, heartbeat cadence, lease/reply recovery, SMS safety, and readiness challenge behavior after successful verification.

### v389 source changes (carried into v390)

- Added authenticated registration verification using the controller's existing queue identity response; no new backend route or database migration is required.
- Added automatic app-open verification, a retry state for unavailable verification, explicit re-registration UI for deleted identities, and service-side fail-closed checks.
- Added service gating for immediate inbound 3030 reply handling as well as heartbeat/queue processing.
- Worker version code/name and dedicated release workflow advanced to v389, then v390 for installability validation. The workflow runs regression tests, builds the Worker APK, verifies package ID/version/signature, checks ZIP integrity and zipalign, and installs/launches the APK on Android API 28 and API 35 emulators before publishing.

### Verification status

- Source changes committed on the selected branch.
- GitHub Actions build/test and signed APK publication: **Pending verification** until the v390 workflow completes successfully, including both emulator install/launch checks.
- Factory Reset end-to-end runtime test on a device: **Not yet performed**. A successful CI build alone does not prove live backend behavior.


## Partner device-performance sharing — corrected scope (2026-12-27)

This is **two separate, on-demand partner reports**, not one combined report and not automatically a new historical database.

### A. Current partner device-performance report

Purpose: give a partner a view of how each device is performing in the **current** reporting periods and how the devices contribute to the partner's current business results.

For each device that has recorded figures, show:
- Device code.
- Current activation-circle performance, using the existing **26th–25th** activation circle.
- Device SIM-sales contribution to the current ORSC period, using the separate **21st–20th** ORSC window.
- Device contribution to the partner's current Promo Target achievement. The partner-level target remains the denominator; do not invent a separate per-device target.

The report must also make the partner-level Promo Target and achievement context clear, so device contributions can be understood against the actual target.

### B. Historical activation-circle device-performance report

Purpose: on demand, when a partner asks, show how their individual devices performed in a **selected completed activation circle**.

- Staff selects the completed 26th–25th activation circle.
- Show each qualifying device's activation performance for that exact circle.
- Do not mix in current activation, current ORSC, or Promo Target metrics.
- Retrieve from existing retained/report data where that data genuinely covers the selected dates. First inspect retention and coverage; do not assume a historical store exists or invent missing values.
- Only introduce additional historical persistence if existing retained data cannot reliably answer this request. If required, persist the completed circle's final per-device value at rollover, idempotently, without overwriting prior circles.

### Format selection for both reports

Choose the format based on the number of devices **with recorded figures in that specific report**:
- 1–9 qualifying devices: use the existing polished, shareable partner-card visual direction, expanded to include every qualifying device.
- 10 or more qualifying devices: generate an Excel workbook containing every qualifying device.
- Excel partner-facing data is limited to device code and the relevant performance values/period columns. Do not expose staff names, device status, hierarchy, registration details, or other internal fields.
- Sort devices from highest to lowest for the principal performance measure.
- Include the exact reporting dates.
- Do not include devices with no recorded figures or treat missing data as zero.
- These are user-triggered exports/shares; do not send automatically.

### Cross-platform and calculation guardrails

- Implement equivalent behavior in Full Android, Gateway Edition, and DevMonitor PC.
- Reuse the existing authoritative calculations and source records; do not create a second calculation that can disagree with the app.
- Current Report A uses current activation/ORSC/Promo Target data. Historical Report B is activation-circle-only.
- Keep the 26th–25th activation/payment cycle separate from the 21st–20th ORSC cycle.
- Do not change payment, MOM, activation, ORSC, Promo Target, SMS, or HQ snapshot business rules as part of presentation/export work.
- Add regression coverage for period boundaries, devices with missing values, 1/9/10-device format thresholds, large Excel exports, partner isolation, and historical source coverage.
- Record actual build and runtime evidence per platform; source inspection alone is not release verification.

**Status:** Approved specification recorded. Implementation and platform verification are pending until code changes and tests are completed.


### Historical source-retention finding (2026-12-27)

Source inspection confirms the Android company activation store's normal active-month lookup is limited to the current and immediately previous calendar month. That is not a durable archive for a completed 26th–25th circle: once the calendar month advances, the first days of that circle can fall outside the active lookup window. Therefore Report B cannot promise retrieval at any later time by simply recalculating from the live monthly store.

Implement a **separate historical activation-circle snapshot path for Report B only**. It must not be a dependency of Report A:
- Snapshot the completed 26th–25th circle's per-device activation totals once the full circle is closed and the source report coverage is complete.
- Retry capture on subsequent app/data refreshes if the circle has closed but complete source coverage was not yet available.
- Use an idempotent key of partner Trade Code + canonical device code + circle start + circle end; a retry must update/complete the same period record, never duplicate it.
- Store only devices with actual recorded figures. Missing coverage is not zero and must not be turned into a report row.
- Retain snapshots across calendar-month changes so a staff member can request the last completed circle later.
- Current Report A continues to read current live calculations and is not sourced from this history table.


### Implementation progress (2026-12-27)
Initial Android Full and Gateway Edition historical storage is now implemented in `PartnerActivationCircleHistoryStore.kt` for each app. It stores completed 26th–25th per-device activation values by Trade Code + canonical device code + exact circle dates; omits devices without positive recorded figures; supports available-circle listing and selected-circle retrieval; and transactionally replaces the circle if recaptured after corrected HQ data. Opening/refreshing My Partners attempts to capture the immediately previous circle, but only when complete HQ report coverage is available. This is a foundational backend step, not a finished feature. Remaining work: current per-device activation/ORSC/Promo contribution report; card vs Excel output selection; historical report selection/share UI; automatic capture on relevant data import/startup paths (not only My Partners refresh); PC historical persistence and reports; tests; version bumps and verified builds.

## Partner device-performance report scope correction — 2026-12-27

- Retain **only the immediately previous completed activation circle** (26th–25th). Do not build a multi-month archive or a historical circle picker.
- Current partner device report remains live-data based: current activation circle (26th–25th), current ORSC contribution (21st–20th), and each device's contribution to the partner-level Promo Target achievement.
- Previous-circle report is activation-only and uses the actual saved per-device values for the immediately preceding completed 26th–25th circle.
- When a newly completed circle has full HQ report coverage, replace the retained previous-circle snapshot and prune all older circle rows. Never prune the last valid snapshot when coverage for the replacement circle is incomplete.
- Capture must be attempted after every successful HQ report import (local and online) and when My Partners is opened/refreshed. It must remain idempotent and must not alter payment, MOM, activation, ORSC, Promo Target, SMS, or HQ snapshot calculations.
- Both reports remain on-demand. Only devices with positive recorded values are included; sort by the report's primary performance value descending. 1–9 devices: partner-facing share card. 10+ devices: Excel export. Partner-facing exports expose only device code and report figures, not staff/hierarchy/internal fields.
- Full Android, Gateway Edition and PC must follow the same scope, dates, threshold and privacy rules. Validate 26th/25th and 21st/20th boundaries, source coverage gaps, rollover replacement, partner isolation, and 1/9/10-device thresholds before release.

## Partner device-report implementation update — 2026-12-27

- Android Full and Gateway Edition now have a read-only per-device report aggregator. It keeps Loaded Report activation-circle performance separate from Device Monitor Promo Active contribution, and calculates ORSC per device from the 21st–20th window.
- Android partner exports use a dedicated device-only PNG card for 1–9 positive-value devices and a generated XLSX workbook for 10+ devices. Historical XLSX/card is activation-only.
- Previous-circle Android capture now attributes each daily figure to the Trade Code on the report row that supplied that figure. It waits for complete 26th–25th HQ coverage, then replaces the previous-circle snapshot and prunes older circles. Capture is attempted after local/online HQ imports and when My Partners opens.
- PC now has the same current per-device fields, one-circle SQLite archive, 1–9 PNG / 10+ XLSX export threshold, and import/open capture hooks. Partner-facing exports contain device codes and performance figures only.
- PC release build v4.7.0.367 completed successfully on 2026-12-27. Android Full v387 and Gateway Edition v381 test/build workflows are running; do not mark Android complete until their unit tests, APK builds and signature checks finish.
- Remaining release checks: confirm Android workflows pass, validate Android XLSX opens as a workbook, and test partner isolation, 1/9/10-device thresholds, missing/zero values, date boundaries and rollover snapshot replacement. No changes to payment, MOM, activation, ORSC, Promo Target or SMS calculation rules are intended.
