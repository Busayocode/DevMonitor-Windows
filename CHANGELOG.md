## 2026-12-31 — Gateway Edition v383 dashboard reorganization

- Removed only the dashboard shortcut/summary tiles marked for removal: Load Report, Earnings, MTD Sales, Activation, Company, Partner, Visual Trends, Batch Control, and My Devices. Their underlying screens and functions remain available through the app's existing navigation.
- Renamed the SMS Checker dashboard tile to **3030 SMS Device Operations** and expanded it to full width.
- Renamed the My Partners dashboard tile to **3030 SMS Partner Operation**. Its partner workspace and saved data remain unchanged.
- Gateway Edition release version advanced to v383. Build and release verification pending.

## 2026-12-31 — Gateway Edition v382 and DevMonitor PC v4.7.0.368 parity pass

- Gateway Edition now uses the Full app's approved SMS conversion definitions: MTD is SIM sales, Activation Value = MTD − Bar 48, and conversion loss = Bar 48 only. Updated its MOM evidence selection, payment progression, Excel export and share-card metrics while retaining remote-only SMS operation.
- Gateway Edition Loaded SIMReg Report now releases orientation control to Android while open, allowing the native system rotation suggestion; fresh launch and closing the report return to portrait.
- PC Month-on-Month now includes the current/previous month SMS conversion panel from the latest successful phone snapshots for the active device profile. PC remains receiver-only for SMS.
- Added CI checks for PC activation/conversion semantics and enabled the Gateway Edition workflow on the parity branch. No native SMS transport was added to Gateway Edition or PC.
- Gateway Edition build: v382 is undergoing final CI verification. PC v4.7.0.368 passed all CI checks and its installer, portable executable and checksums were published in the GitHub release.

## 2026-12-31 — DevMonitor Full Android 5.1 (v397): native orientation support

- Set the app's fresh-launch orientation to portrait, regardless of the orientation used in a previous session.
- The Loaded Report viewer temporarily releases the Activity's fixed portrait request so Android can apply its own rotation policy and native rotation suggestion UI when auto-rotate is locked. No app-drawn rotation icon or switch is added.
- The Activity handles orientation and screen-size configuration changes without recreation, preserving the open report and its in-memory viewer state while Android rotates the display.
- Closing the Loaded Report viewer restores the portrait request. Other app screens remain portrait.
- Advanced Full Android to versionCode 397 / versionName 5.1.0. Source change recorded; release build and device behaviour verification are pending.

## 2026-12-26 — Android SMS Checker History MTD cumulative correction

- Replaced MONTH CUMULATIVE's sum of daily Today values with an as-of-date sum of each filtered device's latest available MTD snapshot within that calendar month. Earlier snapshots are carried forward until a newer result is saved; MTD values from different dates are never added together.
- Included questionable-result records in MONTH CUMULATIVE. In Full Android, the Useful Summary's Latest MTD total now also includes those records so it reconciles with the cumulative total for the same devices and date scope. DAILY TOTAL and Active calculations are unchanged.
- Applied the same MONTH CUMULATIVE calculation to Full Android and Gateway Edition, including Partner History's filtered device scope.
- Advanced Full Android to v384 and Gateway Edition to v378. Build and release verification is pending; this entry records the source change, not a claim that either APK has passed.

## 2026-12-26 — Month cumulative row added to Partner history

- Extended the **MONTH CUMULATIVE** row to the Partner history menu in both Full Android and Gateway Edition, in addition to Device Monitor all-devices history.
- Partner history calculates the running total from the partner's own filtered history rows and selected date scope; it restarts at each calendar-month boundary.
- The row remains immediately below **DAILY TOTAL**. Existing daily-total logic and the My Partners list itself are unchanged.
- Updated the history footer explanation to cover all filtered history rows, including rows not yet rendered by Show More.

## 2026-12-26 — SMS Checker History monthly cumulative totals

- Added a second summary row beneath the existing DAILY TOTAL row in the all-devices SMS Checker History table for Full Android and Gateway Edition. It is limited to the Device Monitor all-devices history view, not My Partners history.
- The new MONTH CUMULATIVE row shows the running sum of each day's all-device total as the month progresses. It resets at each calendar-month boundary, including when both retained months are visible.
- Totals include all filtered devices, including devices beyond the currently rendered page, and follow each edition's existing DAILY TOTAL inclusion rules. Existing per-day totals are unchanged.

## 2026-12-26 — DevMonitor PC v4.7.0.365 partner performance UI correction

- Corrected the Partner dashboard and My Partners preview metric line breaks. The source also includes the repaired Promo Target declaration and cross-month ORSC aggregation. Build and installer verification pending.

## 2026-12-26 — DevMonitor PC v4.7.0.364 build correction

- Corrected a PC compile issue found during the v4.7.0.363 build and fixed ORSC aggregation to merge each partner device's daily HQ rows across the previous/current report months before summing the 21st–20th window.
- Advanced the PC release to v4.7.0.364; build and installer verification pending. The v4.7.0.363 attempt did not publish.

## 2026-12-26 — DevMonitor PC v4.7.0.363 Partner Promo Targets and ORSC SIM Sales

- Ported the partner Promo Target and ORSC SIM Sales experience to DevMonitor PC. My Partners lists Active achieved, local Promo Target, achievement percentage, ORSC sales, reporting period and completeness for every saved partner.
- Partner-profile Dashboard shows its own partner performance and allows local target entry. Targets are stored only on that Windows installation and are shared between its local profiles; no phone/PC or cloud sync is added.
- ORSC uses retained HQ daily activation rows and Trade Code-to-device mapping for the previous month's 21st through current month's 20th. Existing 26th–25th payment-cycle logic remains unchanged.
- PC release version advanced to 4.7.0.363 with a dedicated pre-build verification script. Build and installer verification pending.

## 2026-12-23 — Partner Promo Targets and ORSC SIM Sales (Full Android + Gateway Edition)

- Added per-Trade-Code Promo Targets stored only in the app's local SharedPreferences. No cloud synchronization or cross-installation target sharing is introduced.
- Added target editing to each Partner Menu report card. Achievement is calculated from the partner's returned **Active** value divided by the locally entered target, multiplied by 100.
- Added the same Promo Target and achievement view to the dashboard when the active profile is a Partner; it reads that Partner profile's own Trade Code and Partner Checker result.
- Added **ORSC SIM SALES** to every Partner Menu report card and to the Partner dashboard. It reuses retained HQ activation-day records and the existing Trade Code-to-device mapping, with the separate previous-month 21st through current-month 20th period. Completeness requires all mapped devices to have values through the period end.
- Existing 26th–25th payment-cycle rules and calculations were not changed. Staff profiles continue to see the partner report cards in My Partners; the dashboard additions are Partner-profile-only.
- Source commits: Full Android `500c412`, `4e8f306`, `74192f2`, `9fba657`, `0a6d38d`, `2e6d74f`, `9df3783`; Gateway Edition `88ac489`, `cb31cb2`, `1a7aafb`, `f392d56`, `41be437`.
- Build verification is pending; no new APK is being declared ready in this entry.

## Gateway Worker v389 — backend registration validation (2026-12-20)

- Automatically verify saved Gateway registration against the backend on every app opening/resume.
- After Factory Reset or revocation, clear the stale local credential, stop Worker activity and show **Not Registered** with an explicit **Register Gateway** action.
- If the backend cannot be reached or its response cannot be verified, show **Unable to Verify Registration** and **Retry**; do not start heartbeat, inbox forwarding or task assignment.
- Independently gate service heartbeat, readiness, task claims and immediate inbound 3030 reply processing on backend verification.
- Preserve existing hybrid dispatch and SMS transaction safety behavior.

## 2026-12-14 — Gateway Edition v373 startup isolation and Firebase auto-initialization

- Compared Gateway Edition v372 startup with Full Android v380. The Activity startup sequence is materially the same; the Gateway-only startup difference was its custom `GatewayEditionApplication`, which manually initialized Firebase/Crashlytics despite the Google Services Gradle plugin and matching `google-services.json` already being present.
- Removed that custom Application registration and now rely on the standard Firebase `FirebaseInitProvider` / generated Google Services resources. This removes manual Firebase startup code from the app's critical launch path while retaining the registered Gateway Edition Firebase app, Crashlytics SDK/plugin and manifest collection flag.
- Advanced Gateway Edition to v373. Updated the permanent startup invariant checks and release workflow to verify the package-specific Firebase registration and Crashlytics source integration without pretending that source checks prove Firebase Console activation or event delivery.
- Updated emulator steps to opt into Android Emulator software TCG on runners without hardware acceleration, retaining the 4-minute boot limit. Emulator failure remains non-blocking for APK compilation but is explicitly NOT a launch-test pass.
- This is a targeted startup-isolation change, not a proven root-cause diagnosis. The previous v372 emulator never reached install/launch. v373 must pass the new device-level launch smoke test before it can be described as runtime-verified.
- Main Android, Gateway Worker and PC versions are unchanged. Development remains on this branch; `main` remains untouched.

## 2026-12-14 — Exact source commits locked for the four published builds

- Verified the actual GitHub Actions `head_branch` and `head_sha` for Full v380, Gateway Edition v372, Gateway Worker v387 and DevMonitor PC v4.7.0.361. All four runs used `feature/device-partner-code-rules-all-apps`; the exact source commit for each is recorded in [docs/BUILD_SOURCE_BASELINE_2026-12-14.md](docs/BUILD_SOURCE_BASELINE_2026-12-14.md).
- Verified the current development branch contains all four build source commits and the recovery commit [b9b94aa](https://github.com/Bubusoft/DevMonitor-Windows/commit/b9b94aa0b479f981d582a45fa5ff38ed88ba75e2) in its ancestry; GitHub compare reports zero commits behind each build source SHA.
- Continue on this same branch for all routine development. No new branch was created and `main` was not changed.
- Release runtime caveat remains: Full v380's emulator boot timed out and Gateway Edition v372's emulator launch smoke test failed. Successful build/signing/publication is not being represented as a successful emulator launch.
- Permanent source map commit: [86a8024](https://github.com/Bubusoft/DevMonitor-Windows/commit/86a8024994e2a29f35900310e5715b4bdc668dd4).

## 2026-12-14 — PC v4.7.0.361 and Gateway Worker v387 published

- DevMonitor PC v4.7.0.361 build run [49231312398](https://github.com/Bubusoft/DevMonitor-Windows/actions/runs/49231312398) completed successfully and published separate installer and portable EXE assets. The release contains the 26th–25th payment-cycle calculations and share-card labels.
- Gateway Worker v387 follow-up build run [49232548113](https://github.com/Bubusoft/DevMonitor-Windows/actions/runs/49232548113) completed successfully. Regression tests, Crashlytics configuration/startup checks, signed APK build, package/version/signature verification and release publication passed. The APK is [DevMonitor-Gateway-Worker-v387.apk](https://github.com/Bubusoft/DevMonitor-Windows/releases/download/gateway-worker-v387/DevMonitor-Gateway-Worker-v387.apk).
- Full Android v380's current run [49233011990](https://github.com/Bubusoft/DevMonitor-Windows/actions/runs/49233011990) is running the updated unit and Android persistence test stages. Gateway Edition v372's latest run is queued behind the prior non-cancelling emulator run.
- Full and Gateway Edition builds still require the repository Actions secret `DRIVE_REPORT_API_KEY`. Earlier release attempts confirmed it is unavailable; do not publish APKs without it because Online Reports would be broken.

## 2026-12-14 — PaymentEngine cumulative Active baseline aligned to 26th–25th cycle

- Updated the Full Android and Gateway Edition Device Monitor payment calculators. The current-month cumulative Active baseline is now required from the 26th onward and is taken through the 25th; progression after the 26th is calculated from Active after the 25th minus the baseline at the 25th.
- Updated all associated warnings, fallback guidance and comments so no obsolete 21st–20th payment-cycle assumptions remain in the payment engine.
- Added boundary tests confirming the baseline requirement is false on the 25th and true on the 26th, with the cycle boundary at the 25th.

## 2026-12-14 — Four-fix coordinated release implementation and Crashlytics rollout

- **Profile/device persistence — Full Android and Gateway Edition:** saving an existing profile now merges company-directory/report devices with the profile's saved codes, saved My Devices codes, and the independent SMS Checker device session. It canonicalizes and deduplicates codes, preserves the device session's current result records, and saves the merged set back to both the profile and SMS Checker store. The Partner Menu session is not overwritten when a profile is edited from that menu. Unit regression tests cover user-added devices missing from skeletal data, seeded/user overlap, Partner profiles, and the Agent single-device rule. End-to-end force-stop/restart and database-history verification remains to be completed on built APKs.
- **Gateway quarantine expiry — Cloudflare controller:** added migration `0013_finite_gateway_quarantine_expiry.sql`, start/expiry timestamps, a configurable window with a 10-minute default, scheduled and requester-poll expiry checks, and an auditable terminal result. When the window expires without a confirmed result, the requester job becomes `FAILED` with `failure_code=EXPIRED_UNRESOLVED`, its active queue slot is released, the original attempt remains as a tombstone, and the requester receives an in-app notification. Late results no longer match the active attempt. The ambiguous SMS is never resent. Exact job/attempt/payload/lease identity remains in place for safe transport-only result submission retries during the window.
- Controller release and D1 migration/deployment succeeded in [run 49230851233](https://github.com/Bubusoft/DevMonitor-Windows/actions/runs/49230851233). The production controller health check passed after deployment.
- **Daily questionable-result alerts — Full Android:** active warnings now expire at local midnight in both SMS Checker and Partner Menu. The persisted warning remains in history, so suspicious historical values are still excluded from trusted baselines; only the active alert presentation is cleared. The Partner Summary alert state is also reset at the local day boundary. Added a local-date policy unit test.
- **Activation and payment circle — Full Android, Gateway Edition and PC:** replaced the old 21st–20th rules with the shared 26th-of-previous-month through 25th-of-current-month cycle. Updated cycle calculations, start-month selection, My Devices working windows, payment baseline cutoffs, reminders and shareable card captions. Android unit tests cover the 25th/26th rollover; PC release CI now checks its date rules and share-card labels.
- **Firebase Crashlytics:** Full Android's existing integration is retained and release-checked. Gateway Edition now has a matching registered Firebase app config, Crashlytics Gradle plugin, SDK, collection flag and fail-safe Application initialization. Gateway Worker now has the Crashlytics plugin/SDK, collection flag and a fail-safe Application class; release CI verifies its package/configuration. DevMonitor PC retains opt-in local AppTelemetry because there is no supported Firebase Crashlytics SDK for its .NET/WPF desktop target.
- Release versions are Full v380, Gateway Edition v372, Gateway Worker v387 and PC v4.7.0.361. PC and Worker release workflows are running against the latest share-card/Crashlytics changes. Full and Gateway Edition release workflows are currently blocked before compilation because the GitHub Actions secret `DRIVE_REPORT_API_KEY` is unavailable; those workflows deliberately fail rather than publish APKs with broken Online Reports. Restore that repository Actions secret to enable both signed Android builds.
- No APK is considered delivered until its final workflow passes tests, package/version/signature verification and publication. The PC and Worker final runs are still being checked; Full and Gateway Edition APK builds remain blocked by the missing Drive API secret.

## 2026-12-14 — Corrected payment-cycle rules to 26th–25th in both Android apps

- Replaced the old 21st–20th payment-cycle calculation with the confirmed **26th of the previous month through the 25th of the current month** rule in Full Android and Gateway Edition.
- Updated cycle start-month selection, cycle start/end dates, My Devices working windows, payment-progression baseline threshold, and payment-cycle reminder text.
- Added boundary regression tests for the 25th/26th rollover and matching working-window dates in both Android modules.
- Updated stale 20th-close wording in both apps. Further shareable-card/export audit and end-to-end verification remain part of release acceptance.

## 2026-12-14 — Restored December release source baselines; profile persistence fix and Crashlytics integration underway

- Recovered the exact source snapshots associated with the December 11/12 releases and restored the missing projects on the existing branch in [b9b94aa](https://github.com/Bubusoft/DevMonitor-Windows/commit/b9b94aa0b479f981d582a45fa5ff38ed88ba75e2): Full Android from `dc0904b`, Gateway Edition from `eb451ea`, and PC from `273d888`. Generated PC `bin/` and `obj/` files were excluded. The current Gateway Worker v386 source was preserved.
- Confirmed from the actual GitHub Actions jobs that Full v379 run [48808491351](https://github.com/Bubusoft/DevMonitor-Windows/actions/runs/48808491351), Gateway Edition v371 run [48809227876](https://github.com/Bubusoft/DevMonitor-Windows/actions/runs/48809227876), and PC v4.7.0.360 run [48931756182](https://github.com/Bubusoft/DevMonitor-Windows/actions/runs/48931756182) succeeded from those source baselines.
- Implemented the profile device merge correction in both Full Android and Gateway Edition: when editing an existing profile, merge discovered company/report devices with the profile's saved devices, the saved My Devices list, and the current SMS Checker list. Deduplicate canonical device codes, retain the user's existing checker records, and do not treat skeletal company data as an authoritative replacement. Explicit device removal remains the removal path.
- Added profile-device merge regression tests in both Android modules for missing-from-skeleton user devices, duplicate seeded/user entries, partner profiles, and the single-device Agent rule. App restart/history preservation still needs end-to-end verification.
- Full Android already had Crashlytics dependencies, plugins, Firebase config and manifest collection enabled; its release workflow verifies them. Added Crashlytics Gradle integration and matching registered Firebase configuration to Gateway Edition, with fail-safe Firebase/Crashlytics initialization. Added Crashlytics SDK/plugin and manifest collection to Gateway Worker, with a release-CI verification step.
- Advanced release versions for the coordinated next set: Full v380, Gateway Edition v372, Gateway Worker v387, and PC v4.7.0.361. Restored the Full and PC release workflows and updated Gateway Edition/Worker workflows with Crashlytics checks.
- DevMonitor PC remains on its existing opt-in local AppTelemetry exception diagnostics; Firebase Crashlytics does not provide a supported .NET/WPF Windows SDK, so no unsupported PC Crashlytics claim is made.
- The remaining quarantine-expiry, daily alert reset, and 26th–25th share-card work still requires implementation and regression tests. No four-app build has yet been accepted; builds and APK/package/signature/emulator verification remain pending.

## 2026-12-14 — Clarified profile target figure and expanded device-persistence fix to Gateway Edition

- Corrected the profile field description: the user edits the **target figure** in the profile, not a transfer figure. The target figure is a profile field.
- Confirmed the user requires the same user-added-device persistence correction in **Gateway Edition** as well as Full Android.
- Updated the next-build requirements and acceptance tests to cover both apps, including target-figure-only edits, device-list persistence across app restarts, preservation of historical SMS/MTD data, and safe deduplication with skeletal company data.
- This remains next-build-only; no in-flight build was changed or restarted. Implementation, regression tests and both APK verifications remain pending.
- Requirements correction commit: [56e4f5a](https://github.com/Bubusoft/DevMonitor-Windows/commit/56e4f5a8a3d7b8226ea87ee3100e2de3d5d5b01d).

## 2026-12-14 — Full Android v379 user-added device persistence regression queued for next build

- Recorded a newly reported v379 regression: after changing the target figure in Edit Profile and saving, user-added devices that are absent from the skeletal company device data disappear from SMS Checker. Re-adding them through Add List temporarily restores visibility and historical data, but they disappear again after app restart.
- Added next-build requirements to audit the profile-save/device-sync path and verify whether skeletal company data is incorrectly replacing the persisted user device list. The cause remains to be confirmed from source; no unverified root-cause claim is being made.
- Required behavior in both Full Android and Gateway Edition: unrelated profile edits (including changing the profile's target figure) must preserve user-added devices; skeletal company data must not overwrite the user's durable device collection; Add List additions must survive app restart; existing device history/MTD data must remain attached; duplicate seeded/user-added entries must be reconciled safely.
- Added regression acceptance checks for target-figure-only edits, SMS Checker reload, app restart, preservation of historical data, and deduplication.
- This is explicitly a **next-build-only** fix. The current in-flight build was not changed, cancelled or restarted. Implementation, tests, version advancement and APK verification remain pending.
- Requirements commit: [f5c3e11](https://github.com/Bubusoft/DevMonitor-Windows/commit/f5c3e11dfbcac694229fcba554684fb15a7a50fe).

## 2026-12-14 — Next-build requirements recorded (not applied to in-flight build)

- Documented three user-approved requirements in [docs/NEXT_BUILD_REQUIREMENTS_2026-12-14.md](docs/NEXT_BUILD_REQUIREMENTS_2026-12-14.md). These are queued for the next build only; the currently running build was not changed, cancelled, or restarted.
- Gateway quarantine: configurable finite expiry, default 10 minutes; safely retry only the exact same result submission during the window; immediately clear on verified completion; on unresolved expiry close the requester-facing job as `EXPIRED_UNRESOLVED`, release active queue/wait resources, notify the requester, and retain a tombstone/audit record. Never resend an ambiguous SMS merely because the timer expired.
- SMS Checker and Partner Menu: clear all active “highly questionable result” alert state at the end of each local calendar day. Do not carry alerts into the next day; retain underlying results, MTD baselines and history.
- Shareable cards: correct both activation and payment circle labels to **26th of the previous month through 25th of the current month**, matching the corrected app calculations. The former 21st–20th wording is obsolete for both circles and must be removed from all current card labels/captions.
- Implementation, regression tests, version advancement and build verification remain pending for the next build.

## 2026-12-14 — Gateway Worker reconnect recovery and source workspace restoration (v386)

- Reintroduced the Gateway Worker source workspace on the existing development branch from the verified v385-era source snapshot: `gateway-app/`, `gateway-worker-core/`, `gateway-auth-android/`, the Cloudflare controller source, shared Gradle modules/wrapper, and the Worker release workflow. This restores the working source location without reverting the broader approved repository cleanup or restoring unrelated removed files.
- Carried forward the Worker v385 challenge-aware dispatch and the controller's legacy heartbeat compatibility change from commit `fbd8b60`.
- Added reconnect-first inbox recovery: the Worker imports missed system-inbox replies, correlates and durably stages them, and submits them before generic recovery can quarantine an expired server-side reply window.
- Closed the offline-transport gap as well: network failures and retryable HTTP responses return the exact stored reply to `SUBMISSION_RETRY_PENDING`; interrupted `SUBMISSION_IN_PROGRESS` rows are recovered on service startup. Replays retain the same job, attempt, payload and lease token, relying on the controller's completed-attempt idempotency. Definitive HTTP rejections and local identity/token failures remain terminal and quarantined.
- After a controller-confirmed result, the Worker clears only the matching local timeout quarantine when no unresolved inbox submissions or local attempts remain. This prevents a recovered reply from completing server-side while leaving the phone permanently blocked locally.
- Added Worker inbox regression coverage for retryable transport failures and process-death recovery, plus controller boundary tests for in-window late replies, expired replies, mismatched active attempts and unconfirmed sends. The final Worker build still needs to complete against the latest source commit.

- Added controller validation for a late reply only when the original SMS send was confirmed, the same attempt remains the job's active attempt, the reply arrived after durable send-start and no later than the original reply deadline, and the exact lease token still matches. A verified late reply completes the original attempt and clears only the corresponding timeout quarantine; readiness and heartbeat determine whether the Gateway returns READY, NOT_READY, or OFFLINE.
- Unsent expired leases remain eligible for safe retry. SENDING uncertainty, replies outside the original window, mismatched attempts/tokens, and uncertain result submissions remain quarantined; no ambiguous SMS is automatically resent.
- Advanced Gateway Worker from v385 to v386. The release workflow now checks package, version, tests and signing certificate before publishing `DevMonitor-Gateway-Worker-v386.apk`.
- Security correction: the restored historical Gradle properties contained credential values. They were removed from the active file immediately; the Drive report folder ID remains. Older Git commits still retain historical values, so the affected API key and release passwords should be rotated and protected CI secrets updated.
- Cloudflare production controller deployment run [#49213280928](https://github.com/Bubusoft/DevMonitor-Windows/actions/runs/49213280928) completed successfully: dependency install, TypeScript typecheck, controller tests, build, D1 migration step, deployment, and public `/health` check all passed.
- Interim v385 run [#49213048306](https://github.com/Bubusoft/DevMonitor-Windows/actions/runs/49213048306) completed tests, APK build, signing verification and publication, but it used the pre-v386 version snapshot and is not the new release. Worker v386 run [#49213792316](https://github.com/Bubusoft/DevMonitor-Windows/actions/runs/49213792316) passed regression tests and is building the APK from the retryable inbox source. The latest source, including matching local quarantine release, is queued in run [#49214125900](https://github.com/Bubusoft/DevMonitor-Windows/actions/runs/49214125900). Final v386 package/signature/publication remains unverified.
- No branch was created; `main` was not changed.

## 2026-12-12 — Gateway Edition v368 startup protections made permanent

- Confirmed the v368 startup-hardening baseline is present in the current development branch: explicit Firebase app initialization, defensive isolation of optional startup integrations, and immediate foreground-service promotion for user-started operations.
- Added `trial-overlays/android/scripts/verify_gateway_startup_invariants.py`, a CI regression guard that checks the Application, Activity, foreground-service implementation and manifest. The Gateway build now fails before packaging if any of these protections are removed or weakened.
- Advanced Gateway Edition only from v371 to v372. Full Android, Gateway Worker and DevMonitor PC source/version numbers are unchanged.
- Corrected release reporting: the Android emulator smoke-test result is now recorded as its actual workflow outcome. An unavailable/failed emulator is not described as a successful launch test; APK build and signature verification remain separately reported.
- The v368 startup protections are now explicit release invariants for subsequent Gateway Edition versions.
- Implementation commit: [00c25ee](https://github.com/Bubusoft/DevMonitor-Windows/commit/00c25ee6989a76bfceb02c94e0228839450ecd3e).

# DevMonitor Changelog

## 2026-12-12 — Rebuild synchronized four-app release set

- User requested a fresh release set from the current working branch `feature/device-partner-code-rules-all-apps`; `main` remains untouched and no new branch was created.
- Full Android v379 build is already running from the preceding Drive-folder fix commit; its Full-app source/configuration is unchanged by the later Gateway-only corrections.
- Gateway Edition v371 build is queued from the corrected branch head, including the user-confirmed Google Drive folder ID and shared Drive API-key injection.
- Updated only the Gateway Worker and DevMonitor PC workflow trigger comments to queue their packaging workflows from this branch; no Worker or PC app source changed, so their current app versions remain Worker v385 and PC v4.7.0.360.
- Deliverables remain separate: Full APK, Gateway Edition APK, Gateway Worker APK, and PC installer plus portable executable. No combined ZIP bundle.
- Build/test/signature/package/publication status is pending for each run until verified from GitHub Actions.

## 2026-12-11 — Google Drive Online Reports configuration

- Confirmed the company reports folder ID directly from the user's Google Drive folder URL: `1d2mCmBiFgQXoIYHAvgjXAD_JgSvITbwI`.
- Corrected the Full Android root Gradle property and BuildConfig fallback to the confirmed ID. The phone release helper now rejects a mismatched folder ID before building.
- Full Android release workflow now reapplies the canonical folder ID after injecting its protected Drive API key and rebuilds as v379.
- Gateway Edition release workflow now requires the `DRIVE_REPORT_API_KEY` GitHub Secret, injects it into the build workspace, reapplies the same folder ID, and runs a non-blocking live listing preflight. Gateway Edition advances to v370.
- The tracked API-key entry was deliberately left unchanged, as requested. No API-key removal, rotation, or restriction changes were made.
- Follow-up verification found Gateway Edition's module had its own hardcoded stale folder ID, which bypassed the shared CI property. Changed it to read `DRIVE_REPORT_FOLDER_ID` from the root Gradle properties with the user-confirmed ID as fallback. The in-flight v370 workflow was already checked out before this correction; v370 is superseded and must not be treated as the corrected delivery. Gateway Edition advances to v371 for the corrected build. Follow-up commit: [34b420bda8332cbe9fb3cbefe45d2502d930c0e1](https://github.com/Bubusoft/DevMonitor-Windows/commit/34b420bda8332cbe9fb3cbefe45d2502d930c0e1).
- Updated the Gateway Edition workflow title and added a pre-build assertion that the release is v371 and its BuildConfig reads the confirmed folder ID and injected API key from Gradle properties. This change triggers the corrected v371 workflow. Follow-up workflow commit: [0b1f380781554b468437cb39f9a4869519807f18](https://github.com/Bubusoft/DevMonitor-Windows/commit/0b1f380781554b468437cb39f9a4869519807f18).
- Corrected the Kotlin DSL interpolation syntax in Gateway Edition's property-driven BuildConfig field to match the Full app's valid Gradle pattern. The release guard now checks the same expression. Commit: [2c6df77e2a149cdf93b1ecb228fce3874e5ecabb](https://github.com/Bubusoft/DevMonitor-Windows/commit/2c6df77e2a149cdf93b1ecb228fce3874e5ecabb).
- **Status at commit:** source and workflow configuration committed; GitHub Actions build/test and live preflight results are pending. The preflight is non-blocking so a listing diagnostic failure does not suppress APK compilation.
- Implementation commit: [dc0904b](https://github.com/Bubusoft/DevMonitor-Windows/commit/dc0904b71e7fbc84fa84d59bebb4ae47328be6ad).

This file records user-facing and operational changes. Git commit history is the authoritative record of the exact files and lines changed; every entry below links to its implementing commit where known.

## 2026-12-11 — Gateway readiness and requester-flow work

### Gateway protocol and dispatch
- Added challenge-aware readiness checks for Gateway dispatch, including fresh operation-bound verdicts and expiry of stale requester readiness results.
- Adjusted owner-priority and pool-fallback dispatch to account for readiness challenges.
- Kept the Worker heartbeat transport backward-compatible during the protocol rollout.
- Removed the obsolete heartbeat handler after the protocol split.
- Deployment workflow was enabled for the feature branch; the Cloudflare controller deployment and public health check were verified successful in workflow run [#48795811166](https://github.com/Bubusoft/DevMonitor-Windows/actions/runs/48795811166).

### Gateway Edition requester experience
- Put Google Sign-In directly on the Gateway Edition start screen.
- Simplified Gateway Edition to a requester-only flow: devices remain preselected, and Start initiates the operation. Worker-side SMS permissions/readiness and sending remain the Gateway Worker’s responsibility.
- Made emulator smoke-test failure non-blocking for APK publication, while retaining build, package/signature verification and publication gates.

### Build and release workflow
- Aligned the Full APK release verification workflow with the then-current v378 protocol build.
- Triggered a synchronized rebuild of Full Android, Gateway Edition, Gateway Worker and DevMonitor PC from the same source commit, `5663fef6336423780f6aabeded71ca64e7261197`. This trigger-only commit changed workflow files, not application source. See [commit](https://github.com/Bubusoft/DevMonitor-Windows/commit/5663fef6336423780f6aabeded71ca64e7261197).
- The four rebuilds are tracked separately in GitHub Actions; a trigger is not proof of a successful build or release.

### Commits recorded on 2026-12-11
- [d8c306c](https://github.com/Bubusoft/DevMonitor-Windows/commit/d8c306c45316429c0588d4f658dc614f27f618a5) — align Full APK release verification with v378 protocol build.
- [039497b](https://github.com/Bubusoft/DevMonitor-Windows/commit/039497b5fd539041fd2091b8f7ed423635b32b15) — validate the Gateway D1 migration chain locally.
- [bd3f7b0](https://github.com/Bubusoft/DevMonitor-Windows/commit/bd3f7b065a73dea8e99997a187cb9a3506af1220) — make owner priority and pool fallback challenge-aware.
- [c982ab7](https://github.com/Bubusoft/DevMonitor-Windows/commit/c982ab7b155f2c04d847f39da1ac3ccc0a4fa0ac) — initialize local D1 base schema before migration validation.
- [3316ee3](https://github.com/Bubusoft/DevMonitor-Windows/commit/3316ee3c6c52a3203aac005c6cbc103b49ae0078) — finish challenge-aware fallback and requester-only Gateway Edition flow.
- [93e320a](https://github.com/Bubusoft/DevMonitor-Windows/commit/93e320a074de546232b7e75f521bd92e85126c25) — expire requester readiness verdicts in live dispatch status.
- [d30ea76](https://github.com/Bubusoft/DevMonitor-Windows/commit/d30ea76062605be421f004d114bcfabb0c382f5f) — put Google sign-in directly on the Gateway Edition start screen.
- [a999334](https://github.com/Bubusoft/DevMonitor-Windows/commit/a99933474c2db6a76575fc9e7d343922a3d24973) — enable validated Gateway protocol branch deployment.
- [fbd8b60](https://github.com/Bubusoft/DevMonitor-Windows/commit/fbd8b60e08b69aadbaa2961faf7deb49a1fd0fce) — keep legacy Worker heartbeat transport compatible during protocol rollout.
- [aa7516c](https://github.com/Bubusoft/DevMonitor-Windows/commit/aa7516c54162835cdaedeb7ccc16ba7c68682bd4) — allow Gateway Edition APK publication even if emulator smoke fails.
- [5663fef](https://github.com/Bubusoft/DevMonitor-Windows/commit/5663fef6336423780f6aabeded71ca64e7261197) — trigger synchronized rebuilds from latest source.

## Historical note
This changelog is being established on 2026-12-11. Earlier work remains available in the repository's Git commit history, release tags, workflow runs and version-specific notes. Entries will be backfilled only when the underlying commit/file history can be checked; undocumented details will not be guessed.

## 2026-12-11 — Firebase and release-signing audit

- Verified Gateway Edition package `com.aziitech.devmonitor.gatewayedition` uses Firebase project `fieldpulse-b3eb3`, its dedicated Firebase App ID, and the existing project Web OAuth client. Its configured release SHA-1 matches the established Firebase registration fingerprint. The module intentionally initializes Firebase through explicit `FirebaseOptions`; no `google-services.json` is required for this module.
- Removed plaintext `RELEASE_STORE_PASSWORD` and `RELEASE_KEY_PASSWORD` entries from tracked `gradle.properties`. CI/local release builds must supply these at build time through protected secrets/environment variables.
- No app source, package ID, signing certificate, or version code was changed. Firebase Console state was not independently queried during this repository audit.
- Security follow-up: rotate both keystore passwords and update protected CI/local secret stores. Removing current-file values does not erase earlier Git history; history cleanup/secret revocation remains required.
- Commit: [6bb3fd8](https://github.com/Bubusoft/DevMonitor-Windows/commit/6bb3fd8847d9f58fe87dc18b245ffdf1b0c8b35d).


## 2026-12-14 — Restore Online Reports build configuration helpers

- Investigated the Full v380 and Gateway Edition v372 release failures. GitHub Actions logs showed that `DRIVE_REPORT_API_KEY` was present and masked in both jobs; the failure was caused by missing tracked helper scripts, not a missing repository secret.
- Restored `set_drive_report_folder.py`, `configure_drive_api_key.py`, and `verify_online_reports_live.py` from the verified December release source snapshots. The folder helper retains the user's confirmed Drive folder ID. The API key remains environment-injected and is never committed to source.
- Corrected the Full v380 release verification guard, which still expected APK version code 379 despite the v380 Gradle configuration.
- The Android 10 emulator boot attempts timed out; these tests are explicitly non-blocking and are not counted as passed.
- Commits: [7d0d7a3](https://github.com/Bubusoft/DevMonitor-Windows/commit/7d0d7a3891e9ce585c2ff0a809b4a41234f44378), [811d341](https://github.com/Bubusoft/DevMonitor-Windows/commit/811d3411fc9d632023cb40f9303a88b483bb84a6), [3bca579](https://github.com/Bubusoft/DevMonitor-Windows/commit/3bca5790bc7274fc662765709b21cc56634e6c97), [6d75123](https://github.com/Bubusoft/DevMonitor-Windows/commit/6d751233a46cbc137d77b383c98f535173e47af7).
- **Build status:** corrected Full v380 and Gateway Edition v372 workflow runs are being checked independently; APK publication remains pending until package/version/signature checks and release assets are verified.


## 2026-12-30 — Corrected activation and conversion calculations

- Activation value is now calculated as **MTD − Bar 48**.
- Conversion loss is **Bar 48 only**; Bar 96 is no longer added to conversion loss.
- SMS Checker current-month conversion summary and device rows use the corrected activation value and Bar 48 loss.
- SMS Checker history summary/table distinguishes activation value, Bar 48 loss, and raw Active status.
- Device Monitor payment progression uses MTD − Bar 48 for its SMS-derived current-month values and baseline.
- Dashboard activation totals and partner Promo Target achievement use the corrected activation value.
- Added regression coverage for the corrected formula and missing Bar 48 data.


### MOM menu follow-through

- The MOM conversion panel now displays current-month and previous-month SMS snapshots for the same saved device profile.
- Both months use MTD − Bar 48 as activation value, Bar 48 alone as conversion loss, and activation ÷ MTD as conversion rate.
- The comparison remains limited to the current and previous calendar months; it uses each device's latest monthly SMS snapshot rather than adding daily cumulative MTD snapshots.
