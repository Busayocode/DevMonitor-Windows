# Next-build requirements — 2026-12-14

**Scope:** Requirements to implement in the next build after the currently running build completes. Do not alter, cancel, or restart the in-flight build for these items. Work on the existing development branch only; do not create a new branch unless the user explicitly asks.

## 1. Finite expiry for quarantined Gateway jobs

The requester must not wait indefinitely for a job held in quarantine.

- Make the maximum quarantine window configurable, with a default of **10 minutes**.
- Start the expiry clock when the job enters the relevant quarantine state. Preserve the original timestamps and attempt identity.
- During the window, continue safe reconciliation and retry only transport-level result submission using the exact same job ID, attempt ID, payload/fingerprint, and lease token.
- If the controller confirms the result, complete the job and clear only the matching quarantine immediately.
- If the SMS is definitely unsent, allow safe reassignment/retry without waiting for the uncertainty window.
- If the SMS may have been sent but its outcome is still unconfirmed when the window expires, close the requester-facing job as **EXPIRED_UNRESOLVED** (or the equivalent canonical terminal state), remove it from active queues, and notify the requester that the SMS outcome could not be confirmed.
- Expiry is not permission to resend an ambiguous SMS. Do not automatically dispatch another attempt merely because the quarantine timer elapsed.
- Retain a compact audit/tombstone record with job/attempt identity and expiry outcome so duplicate or stale replies are rejected safely. Late results must not reopen or silently complete a new job.
- Apply the same expiry semantics across the Gateway Worker, Cloudflare controller, Full app/requester status, and any relevant Gateway Edition surfaces. Ensure all components agree on terminal status and timestamps.
- Surface quarantine reason, age, and expiry/terminal outcome to administrators.

## 2. Daily reset of “highly questionable result” alerts

Applies in both **SMS Checker** and **Partner Menu**.

- Every active “highly questionable result” alert must be cleared at the end of the calendar day and must not be carried into the next day.
- Use the app's local calendar date/time consistently for the daily boundary.
- On the next day, the previous day's alert presentation/state must be absent. A new alert may be raised only from a new result evaluated for the new day.
- This is a reset of the alert/notification state, not deletion of underlying SMS results, MTD baselines, accepted values, or audit/history records.
- Ensure both menus use the same daily-reset rule and do not rehydrate yesterday's active alert from persisted UI state after app restart.

## 3. Correct activation and payment circle dates on shareable cards

- Update every shareable card/template/export that displays either the activation circle or payment circle so it shows **26th of the previous month through 25th of the current month**.
- Both the **activation circle and payment circle follow the same 26th–25th cycle**. Update the app's calculations and operational logic to this cycle, then ensure shareable cards match.
- The previous **21st–20th** cycle wording is obsolete for both activation and payment circles. Remove it from all current shareable-card labels, captions and generated summaries where it describes either circle.
- Check all shareable-card variants and exports, not only the main card, for stale 21st–20th wording.
- Add regression coverage or a release verification check confirming both circles are labelled 26th–25th.


## 4. Preserve user-added devices when saving an edited profile (Full Android v379 regression)

**Observed in the user's daily-driven Full Android v379 build:** after changing the target figure in Edit Profile and saving, devices that had been added by the user but were absent from the skeletal company device data disappeared from the SMS Checker device list. Re-adding the same device codes through the SMS Checker's **Add List** option makes the devices visible again with their historical data, but they disappear again after the app is closed and reopened.

- Treat this as a profile-save/device-persistence regression to investigate and fix in the next build only. Do not modify or interrupt the current in-flight build.
- Audit the Edit Profile save path, profile/device repository synchronization, skeletal company-data seeding, and SMS Checker device-list loading. Confirm whether profile save is replacing the persisted device collection with the skeletal company defaults or otherwise dropping user-added device associations; do not assume the cause until the code path is verified.
- Saving an unrelated profile field such as the target figure must not remove, reset, or silently detach any existing user-added devices.
- Treat skeletal company device data as seed/default data, not as the authoritative replacement for the user's persisted device list. Preserve the union of valid seeded devices and user-added devices according to the app's existing profile/ownership rules; avoid duplicate device entries.
- Ensure user-added devices and their profile associations are durably persisted and restored after process/app restart. An Add List action must not be only a temporary in-memory addition.
- Preserve each device's existing historical SMS/result data, MTD baseline and related history when reconciling the device list. Do not recreate devices in a way that disconnects their historical records.
- If a device is intentionally removed by an explicit user action, retain the app's existing removal semantics; do not interpret an ordinary profile edit or skeletal-data refresh as permission to remove it.
- Add regression tests in both apps covering: (a) a user-added device absent from skeletal company data; (b) editing and saving only the profile's target figure; (c) navigating away and reopening SMS Checker; (d) force-closing/restarting the app; and (e) confirming the device remains listed with its original historical data. Include a case where seeded and user-added device lists overlap to verify deduplication without loss.
- Apply the same profile/device-persistence correction to both the **Full Android app and Gateway Edition** in their next releases. The target figure is a field within the user's profile; saving that profile field must preserve user-added devices in both apps. Verify each app's actual APK independently. Do not claim resolution based only on a successful compile; run the persistence/restart regression checks and record their outcomes.

## Release acceptance checks

1. A quarantined uncertain job reaches a requester-visible terminal outcome no later than the configured expiry; default is 10 minutes.
2. Expiry releases active queue/requester wait resources but never causes an ambiguous SMS to be resent.
3. Retryable result-submission recovery preserves exact attempt/lease identity and duplicate protection.
4. Both SMS Checker and Partner Menu clear yesterday's questionable-result alerts at the local day boundary while retaining underlying records and baselines.
5. Every shareable card reports both activation and payment circles as 26th previous month–25th current month; no 21st–20th circle wording remains.
6. Record implementation, tests, version changes and build verification in CHANGELOG.md.
## 5. Firebase Crashlytics coverage for Android releases

This is a cross-cutting diagnostics requirement, not a fifth user-facing feature.

- Full Android already contains the Google Services and Crashlytics Gradle plugins, Crashlytics SDK, matching Firebase app configuration, and manifest collection flag. Keep these intact and verify them in release CI.
- Add the same verified Crashlytics integration to Gateway Edition and Gateway Worker, using each app's own registered Firebase Android app ID and matching package name.
- Enable Crashlytics collection in both manifests and make release CI fail if the plugin, SDK dependency, manifest flag, or Firebase package/app-ID mapping is missing.
- Preserve fail-safe startup behavior: optional Firebase/Crashlytics initialization errors must not prevent the app UI or Gateway service from starting. Record non-fatal startup errors where Crashlytics is available.
- Do not send device identifiers, staff names, phone numbers, SMS bodies, report rows, or payment values as custom crash keys or logs.
- DevMonitor PC is a .NET/WPF desktop application; Firebase Crashlytics does not provide a supported Windows WPF SDK. Retain its existing opt-in local AppTelemetry exception diagnostics rather than introducing an unsupported integration.

## Release source baselines recovered on 2026-12-14

Use these exact verified source snapshots as the recovery baseline for the next coordinated update; do not substitute the incomplete later working-tree snapshot:

| Deliverable | Source commit | Verified build run |
|---|---|---|
| Full Android v379 | `dc0904b71e7fbc84fa84d59bebb4ae47328be6ad` | [48808491351](https://github.com/Bubusoft/DevMonitor-Windows/actions/runs/48808491351) |
| Gateway Edition v371 | `eb451ea8ce283036a31ae639be26707f136c1d0c` | [48809227876](https://github.com/Bubusoft/DevMonitor-Windows/actions/runs/48809227876) |
| DevMonitor PC v4.7.0.360 | `273d8887685e2c775c2f2daeb171c9e6caaf0fe7` | [48931756182](https://github.com/Bubusoft/DevMonitor-Windows/actions/runs/48931756182) |
| Gateway Worker v386 | `89735af09b7653e32598b5e4b76e3b8cc7579caa` | [49214125900](https://github.com/Bubusoft/DevMonitor-Windows/actions/runs/49214125900) |

The source directories have been restored on the existing feature branch in commit [b9b94aa](https://github.com/Bubusoft/DevMonitor-Windows/commit/b9b94aa0b479f981d582a45fa5ff38ed88ba75e2). The PC source restoration excludes generated `bin/` and `obj/` output. Preserve the current v386 Worker source rather than downgrading it to its earlier release snapshot.

## Release acceptance additions

7. Full Android, Gateway Edition, and Gateway Worker each include a working Firebase Crashlytics runtime SDK and matching registered Firebase app configuration; CI verifies package/app-ID alignment and collection configuration.
8. Gateway Edition and Worker startup remain functional if optional Crashlytics initialization is unavailable; crash reporting must not become a new startup dependency.
9. PC retains its existing opt-in local exception diagnostics; no unsupported Windows Crashlytics integration is claimed.

## Implementation status — 2026-12-14

The following implementation work has now been applied to the restored December release sources on the existing feature branch:

| Requirement | Current implementation status |
|---|---|
| Profile/device persistence | Implemented in Full Android and Gateway Edition. Existing profile codes, saved My Devices codes and the independent SMS Checker session are merged; latest checker records are retained and the SMS Checker store is persisted. Unit and Android instrumentation tests added. Final restart/history verification still requires the APK test runs. |
| Gateway quarantine expiry | Implemented in the Cloudflare controller and deployed. Default/configurable 10-minute window, durable timestamps, requester-poll and scheduled expiry, FAILED + EXPIRED_UNRESOLVED terminal reason, requester notification, audit tombstone, active queue release, and no ambiguous SMS resend. |
| Daily questionable-result alert reset | Implemented in Full Android. Active SMS Checker and Partner Menu warnings expire at local midnight; persisted history/baseline evidence remains. A local-day regression test is included. |
| Activation/payment circle and share cards | Implemented in Full Android, Gateway Edition and DevMonitor PC. Calculations, My Devices working windows, baseline cutoffs, reminders and share-card period labels now use the 26th–25th cycle. Android boundary tests and a PC CI source guard are included. |
| Firebase Crashlytics | Full Android integration retained and verified in CI. Gateway Edition and Gateway Worker now have SDK/plugin/configuration, collection flags and fail-safe startup initialization. PC continues using local AppTelemetry diagnostics because WPF has no supported Crashlytics SDK. |

**Next release versions:** Full Android v380; Gateway Edition v372; Gateway Worker v387; DevMonitor PC v4.7.0.361.

**Build gate (corrected after log inspection):** The GitHub Actions secret `DRIVE_REPORT_API_KEY` was present and injected in both failed Android jobs. The actual blocker was that three Online Reports helper scripts had been omitted from the restored source tree. Those scripts have now been restored from the verified December Full/Gateway source snapshots. The Full v380 workflow's APK version-code guard was also corrected from 379 to 380. The Android 10 emulator boot attempts timed out; emulator tests are non-blocking and must not be reported as passed. Corrected Full v380 and Gateway Edition v372 workflow results and release assets remain subject to verification. PC v4.7.0.361 and Gateway Worker v387 remain successfully published.
