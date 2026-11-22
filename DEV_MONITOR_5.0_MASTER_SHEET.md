# DevMonitor 5.0 — Master Development Sheet

**Last updated:** 22 November 2026  
**Project status:** Four-app implementation and signed Android CI validation achieved; physical acceptance, Firebase/OAuth registration and live controller/3030 integration remain outstanding.  
**Primary repository:** `Busayocode/DevMonitor-Windows`

## 1. Purpose and release boundary

DevMonitor 5.0 is one ecosystem with two user-selected editions:

- **DevMonitor Full:** preserves the existing direct-SMS implementation and established business features.
- **DevMonitor Gateway:** ordinary client edition has no native SMS send/receive permissions; it submits checks through dedicated Gateway phones and receives verified results.

The dedicated Gateway phone is a separate worker role/app installation. It is not the same thing as the ordinary Gateway client.

**Protection rule:** do not change the production Full edition, its SMS flow, payment/MOM rules, Google Drive integration, or the main branch as part of this isolated Gateway work. Do not merge or deploy without explicit approval.

## 2. Branch and package map

| Location | Purpose | Current role |
|---|---|---|
| `devmonitor-5.0-foundation` | Architecture, 3030 protocol findings, Kotlin reference core, PostgreSQL migrations, OpenAPI and FastAPI controller reference service | Main Gateway engineering/foundation branch |
| `devmonitor-5.0-gateway-android-download` | Separate Android Gateway authentication/client prototype and GitHub Actions APK build | Current Android prototype package branch |
| Main / production branch | Existing DevMonitor Full app and release workflow | Must remain untouched by Gateway experiments |

The Android prototype ZIP does not contain the complete controller or the future SMS worker. The controller source and its tests remain on `devmonitor-5.0-foundation`.

## 3. Verified progress

| Workstream | Status | Evidence / boundary |
|---|---|---|
| Two-edition architecture | **Completed — design** | Foundation and architecture documents define Full vs Gateway separation |
| 3030 protocol/source audit | **Completed — source/protocol review** | v340 source audit; user-supplied real reply evidence confirms replies do not echo the queried device/partner code |
| Safe reply-correlation design | **Defined; live validation pending** | One unresolved transaction per physical phone/SIM; timeout creates an ambiguous/quarantined channel; no automatic attribution of late/unsolicited replies |
| Kotlin Gateway core | **Prototype smoke-tested** | Phase 2B scheduler covers leases/cache/idempotency/ambiguity/personal priority/fairness; not integrated into a release app |
| Durable controller foundation | **Implemented in source; CI validated** | PostgreSQL migrations V001–V013, OpenAPI contract, FastAPI reference service, scheduler/queue/cancellation/analytics work; workflow run #43511984083 passed as recorded in Phase 3 notes |
| Firebase token verification | **Implemented in reference service** | Controller verifies Firebase ID-token claims against configured project; production identity integration still pending |
| Gateway Android auth/client prototype | **Build passed** | Run #43681725883 succeeded on 15 Nov 2026; Firebase config check, unit tests, APK build and artifact upload passed |
| Firebase app registration/config | **Configured in prototype branch** | Separate package `com.aziitech.devmonitor.gateway`, app-specific config and matching signing fingerprint were checked by CI; real-device sign-in still needs explicit confirmation |
| APK build artifact | **Available** | `DevMonitor-Gateway-5.0-debug`, approximately 4.33 MB, Actions artifact expires 29 Nov 2026 |
| Gateway worker-core CI | **Passed** | Run #43682711793: `:gateway-worker-core:test` and APK build job succeeded; source ZIP packaging also succeeded |

### What the successful APK build proves

It proves that the current authentication/client prototype compiles, its included unit tests pass, the configured Firebase file identifies the expected Android package, and GitHub uploaded the debug APK.

It does **not** prove live Google/Firebase sign-in, a successful request to a deployed controller, real SMS transmission to 3030, a working Gateway worker, multi-phone scheduling, or production reliability.

## 4. Remaining implementation work

### A. Authentication and client connection
- [ ] Install and test the current debug APK on a real device.
- [ ] Verify Google sign-in for the distinct Gateway package.
- [ ] Confirm a Firebase ID token is obtained without displaying, persisting or logging it.
- [ ] Deploy nothing yet; first complete the controller configuration and identity integration tests.
- [ ] Verify authenticated client calls against a controlled HTTPS test controller when one is approved and available.

### B. Dedicated Android Gateway phone worker
- [x] Add isolated Kotlin transaction-safety core with tests; GitHub CI passed in run #43682711793.
- [x] Implement a durable Android SQLite adapter for the worker-core snapshot contract (single-row atomic snapshot, transaction metadata, drain/quarantine state and duplicate-message fingerprints); compile validation pending.
- [x] Add durable SQLite records for controller job leases and attempt lifecycle, including tenant/client/gateway ownership, lease expiry, attempt state, send timestamps, response deadline, terminal outcome and normalized result payload; claim + first-attempt persistence is atomic.
- [ ] Create the actual worker app/service; the current APK is only an ordinary client/auth prototype.
- [ ] Register a dedicated phone installation and securely store its revocable credential.
- [ ] Implement controller-assigned job receipt and health heartbeats.
- [ ] Implement SMS permissions, SIM/subscription readiness and SMS send/receive handling on the dedicated worker only.
- [ ] Reuse the audited request builder, parser and normalized result model rather than copying the Full edition's MainActivity SMS loop.
- [ ] Enforce one unresolved 3030 transaction per physical phone/SIM.
- [ ] Persist transaction state and submit results idempotently.

### C. 3030 response safety
- [ ] Implement the confirmed no-device-code response rule.
- [ ] Quarantine a phone after an ambiguous timeout; do not attach late or unsolicited messages to the next job.
- [ ] Implement a deliberate operator/recovery procedure and test its quiet-period assumptions.
- [ ] Test duplicate broadcasts, duplicate replies, late replies, process death and reboot.
- [ ] Preserve existing Standard 120-second and Partner 180-second wait profiles and the existing retry-after-first-pass intent.

### D. Controller hardening and deployment
- [ ] Apply V001–V013 to a clean, dedicated PostgreSQL test database.
- [ ] Run cross-process/concurrent claim tests, controller restart/recovery tests and full authorization/isolation tests.
- [ ] Complete Firebase identity-provider integration tests.
- [ ] Review rate limits, secret handling, database roles, backups, monitoring and operational runbooks.
- [ ] Select a hosting provider and estimate costs.
- [ ] Obtain explicit approval before provisioning paid infrastructure or deploying a public service.

### E. Multi-Gateway, queue and personal Gateway
- [ ] Test two and then three or more physical Gateway phones.
- [ ] Verify request-level FIFO allocation across healthy gateways, dynamic assignment and safe failover.
- [ ] Verify one phone waiting for a 3030 reply does not block other healthy phones.
- [ ] Test queue position, estimates, cancellation, analytics and privacy.
- [ ] Implement pairing/owner controls and Personal Only / Personal + Shared Pool modes in the app.
- [ ] Verify personal work priority, fair shared-pool scheduling and owner-only access on real devices.

### F. Android availability and reliability
- [x] Add a user-started Android foreground-service foundation with persistent notification and Pause/Resume/Stop actions; it currently runs the heartbeat loop only (no SMS or job claiming).
- [x] Add a persistent notification with truthful heartbeat-only state and Pause/Resume/Stop controls.
- [x] Extend durable persistence from the SMS channel snapshot to controller job, attempt, lease and send lifecycle records (initial local schema/API implemented; CI and recovery tests pending).
- [ ] Wire durable job/attempt transitions into the controller polling/claim client and the eventual foreground worker service.
- [x] Review Android 14+ foreground-service type/permission requirements and Android 15 dataSync timeout/boot restrictions. `specialUse` is used provisionally for the long-running dedicated SMS Gateway relay; Google Play declaration/review remains pending. No BOOT_COMPLETED auto-start is declared.
- [x] Add a battery-optimization status check and user-guided shortcut to Android battery-optimization settings on the dedicated Gateway phone screen. It opens the system settings list; the operator chooses whether to exempt the app. No direct exemption request or automatic grant is performed.
- [ ] Validate battery-optimization status and OEM-specific background controls on physical Gateway phones.
- [ ] Test screen-off, Doze, Wi-Fi/mobile transitions, process kill, swipe-away, reboot and force-stop.
- [ ] Never promise uninterrupted operation when Android/OEM restrictions prevent it.

### G. Gateway Edition integration and release
- [ ] Integrate the controller transport into the actual DevMonitor app codebase.
- [ ] Preserve Device Monitor, My Partners, SMS Checker history, Loaded Reports, MOM, Conversion, Google Drive and established business rules.
- [ ] Verify the final merged Gateway client manifest has no SMS send/receive/read permissions.
- [ ] Keep the Full edition direct-SMS path intact and regression-test it.
- [ ] Prepare separate, clearly named Full and Gateway release artifacts only after acceptance tests pass.

## 5. Architecture rules that must not be weakened

1. One central durable controller queue; Gateway phones claim work and never choose another user's jobs.
2. One unresolved 3030 transaction per physical Gateway phone/SIM unless future protocol evidence proves safe correlation.
3. A timeout is ambiguous, not an ordinary retryable failure. Quarantine the affected phone until safely resolved.
4. Different healthy phones may work in parallel.
5. Personal Gateway ownership and shared-pool participation are explicit and server-enforced.
6. Cached history and fresh-check requests are separate operations. Cached data must show its original check time.
7. One latest accepted daily result per tenant/device/business date; older delayed results cannot overwrite newer values.
8. Full and Gateway editions share business logic where practical, but use separate SMS transports.
9. No paid backend or public deployment without cost review and explicit approval.

## 6. Existing DevMonitor rules to preserve

- Full edition continues its direct SMS implementation.
- Standard Device Monitor wait: 120 seconds.
- Partner menu wait: 180 seconds.
- Timed-out devices are retried only after the first pass, according to existing behavior.
- Existing daily history, two-month retention, reports, MOM, Conversion, payments and Google Drive behavior remain unchanged.
- Do not alter finalized payment/MOM formulas or business rules under the Gateway workstream.

## 7. Immediate next sequence

1. Verify real Google/Firebase sign-in on the current Gateway APK.
2. Build and inspect the new registration UI/identity integration, then complete a live registration round-trip only after an approved HTTPS controller endpoint is configured.
3. Complete controller integration/security tests on an isolated test database; no paid deployment yet.
4. Worker-core CI passed (run #43682711793). The Android branch now contains SQLite persistence for the SMS channel snapshot plus controller job/lease and attempt lifecycle records. Validate the integrated Android build, then wire the ledger to controller claim and worker state transitions before selecting the compliant foreground-service type.
4. Connect one worker to a test controller and run one controlled 3030 transaction with ambiguity protection.
5. Add a second worker and validate queue assignment, isolation and recovery.
6. Integrate the Gateway transport into the separate Gateway edition and run permission/regression checks.
7. Expand to three or more workers, then review release readiness and infrastructure cost.

## 8. Latest Gateway worker-core CI evidence

- Workflow run: [#11 — 43682711793](https://github.com/Busayocode/DevMonitor-Windows/actions/runs/43682711793)
- Branch: `devmonitor-5.0-gateway-android-download`
- Commit: `d03e44b09e472c7ec72fe2e54ac3e204b7e48f78`
- Result: **success**. The build job ran `:gateway-auth-android:testDebugUnitTest`, `:gateway-worker-core:test`, `:gateway-auth-android:assembleDebug`, and `:gateway-app:assembleDebug`; the source ZIP packaging job also succeeded.
- Artifacts: `DevMonitor-Gateway-5.0-debug` (~4.33 MB) and `DevMonitor-Gateway-5.0-Source` (~82.6 KB). Both are temporary Actions artifacts, expiring 29 Nov 2026.
- Scope: automated compile/unit-test/package validation only. No live-device SMS or controller test is implied.

## 10. Gateway registration UI and encrypted identity integration — 15 Nov 2026

- [x] Wire the existing controller registration call into the Android Gateway app's setup screen.
- [x] Add an editable installation display name (defaults to the Android device model).
- [x] Obtain a fresh Firebase ID token only for the client registration request; never display, log or persist it.
- [x] Save the controller-issued opaque Gateway bearer credential and Gateway ID through the Android Keystore AES-256-GCM credential store.
- [x] Load and display the registered Gateway ID after app restart without exposing the credential.
- [x] Prevent a second registration from the same installation once a stored Gateway ID is available.
- [x] Keep the Firebase user token and Gateway worker credential as separate authentication domains.
- [ ] Run the updated Gateway Android build and inspect compiler/test results.
- [ ] Configure an approved HTTPS controller endpoint and complete a real registration round-trip. The controller has not been deployed or configured in this app yet; no successful live registration is claimed.
- [ ] Add a safe operator recovery/revocation path for an inaccessible or invalidated Android Keystore credential. Do not silently create a replacement Gateway identity.
- [ ] Persist the controller URL and verify it belongs to the intended environment before enabling unattended worker operations.

**Implementation boundary:** registration wiring is present in the app source, but it does not make the phone a running SMS worker. Heartbeats, worker foreground service, SMS permission/SIM checks, claim loop, SMS send/receive, and result submission remain separate unfinished work.

## 9. Gateway visual parity work

- Reference inspected: v337 Android source archive retrieved and inspected internally.
- Design system: Aurora / Jetpack Compose / Material 3.
- Implemented in source: Gateway-owned copies of FieldPulseUi.kt, StateComponents.kt and GatewayAuroraTheme.kt; Compose enabled in Gateway build; bare diagnostic layout replaced by an Aurora-based four-section Gateway shell.
- Visual components reused: Aurora palette/background, gradient and outlined buttons, glass cards, hero, metric cards, section headers, status pills, custom navigation glyphs and loading/empty/error/offline state components.
- CI: new Gateway Compose build validation is pending. Do not ask the user to install this intermediate build until the run passes.
- Implemented in source: branded modal navigation drawer, four workspace destinations, animated fade/slide screen transitions, floating Aurora wait overlay with animated indeterminate progress rail, and original DevMonitor toolbar/drawer icon.
- Not yet complete: verify launcher branding, dialogs, screenshot comparisons, responsive QA, full interaction polish and CI validation.
- Acceptance: do not claim 100% parity until all those areas are compared against the main app at matching device sizes.

## 10. Evidence and status discipline

Use these labels consistently:

- **Design approved:** requirements documented; no implementation implied.
- **Implemented in source:** code/schema exists; not necessarily tested.
- **CI validated:** automated checks passed in GitHub; not equivalent to live service/device tests.
- **Device tested:** explicitly exercised on a physical device.
- **Deployed:** running in a selected environment with operational evidence.
- **Release accepted:** all agreed acceptance tests passed and the user approved promotion.

Never describe the current Gateway APK as the completed Gateway 5.0 product. It is an authentication/client prototype only.


## 10. Gateway visual baseline and latest implementation

- Reference: DevMonitor v337 Aurora Compose/Material 3 source, inspected as a design reference only.
- Gateway now has the shared Aurora palette, dark/light theme definitions, original reusable Aurora component set, branded toolbar and modal drawer, four navigation destinations, animated screen transitions, floating indeterminate wait overlay, and loading/empty/error/offline states.
- Original DevMonitor launcher icon is now assigned in the Gateway manifest.
- Latest visual CI run #43684136038 exposed missing Compose imports in the waiting-state file. The imports have been corrected in commit `8671a7cb84de5649b19686e93d6aa25a8b2ca520`; the launcher icon was applied in commit `fe0110efab534040be8b9e625957f2bb71221fd5`. A fresh CI pass is still required.
- Visual parity is the continuing baseline: device screenshot comparisons, interaction QA, dialogs, accessibility and responsive refinements will be done as each feature is developed. No claim of pixel-perfect parity or release readiness is made yet.

## 11. Durable Android worker state — first implementation

- Added `gateway-app/.../worker/SqliteSmsChannelStateStore.kt`, an Android-only SQLiteOpenHelper adapter implementing the pure Kotlin `SmsChannelStateStore` interface.
- Persists the channel state, active transaction identity and timing, drain deadline, duplicate-message fingerprints and operator resolution note in a single JSON snapshot row.
- Snapshot replacement is enclosed in a SQLite transaction; the worker-core module remains Android-free.
- This is the first durable persistence layer only. It is not yet wired to a live SMS receiver/service and does not yet persist controller job leases or outbound send lifecycle records.
- Validation pending the next Gateway CI run; process-death/reboot recovery tests remain required.


## 12. Gateway SQLite job and attempt ledger — implementation update

- The Android app now explicitly depends on the Android-free `:gateway-worker-core` module, so the SQLite adapter can implement `SmsChannelStateStore`.
- Fixed the prior CI integration errors: missing Compose layout-size/Color imports, missing worker-core project dependency, and Java time desugaring required by the app's minSdk 23.
- Expanded `SqliteSmsChannelStateStore` database schema to version 2 with `gateway_jobs` and `gateway_attempts` tables and an indexed job-to-attempt lookup.
- Job records preserve tenant/client/gateway identity, lease ID/expiry, request payload, lifecycle state and update time.
- Attempt records preserve attempt number/state, transaction identity, send-start/sent timestamps, response deadline, completion time, error details and normalized result payload.
- `saveClaim` commits a claimed job and its first attempt in one SQLite transaction; `saveJobAndAttempt` commits subsequent paired lifecycle updates atomically.
- CI run #43696679196 is the first run for the complete dependency/import/persistence integration; result is pending at the time of this update.
- Not yet wired to a live controller or SMS service. Controller protocol validation, process-death recovery, lease-expiry reconciliation, and device-level SQLite tests remain outstanding.


## 13. Controller claim contract alignment and lease-secret handling

- The local job record was aligned to the actual reference controller claim function fields: job ID, gateway ID, canonical device ID, query profile, attempt number and lease expiry. It does not invent tenant/client/payload fields that the claim endpoint does not return.
- Local job and attempt lifecycle enums now match the controller's reference states (including LEASED, SENDING, AWAITING_REPLY, AMBIGUOUS, COMPLETED, SEND_FAILED and TIMED_OUT).
- The raw `lease_token` is a secret. It is deliberately excluded from the SQLite JSON records. Added `AndroidGatewayLeaseTokenStore`, which encrypts per-attempt tokens using an AES-256-GCM key held by Android Keystore; encrypted values are kept in private app preferences and can be retrieved/removed by attempt ID.
- Controller claim contract confirmed against the foundation branch: `POST /v1/gateway/jobs/claim` returns a `job` object with `job_id`, `attempt_id`, `lease_token`, `canonical_device_id`, `query_profile`, `attempt_number`, and `lease_expires_at`. The existing reference API also defines `/sending`, `/awaiting-reply`, `/result`, `/send-failed`, `/ambiguous`, heartbeat and active-attempt recovery.
- Next implementation: build an authenticated worker transport around these exact routes; after claim, persist job+attempt atomically and persist the lease token in Android Keystore before acknowledging work locally. Do not start SMS transmission until the server has accepted the SENDING transition.
- The latest complete Android build run for the job-ledger and Keystore changes is still queued/pending at the time of this update. No APK build success is claimed for these newest changes.


## 14. Authenticated Gateway worker transport — first integration slice

- Added `GatewayWorkerControllerClient.kt` using the dedicated opaque Gateway bearer credential over HTTPS; it does not reuse Firebase user-token signing.
- Implemented the exact reference-controller `POST /v1/gateway/jobs/claim` contract, including its nested `job` response and returned job/attempt/device/profile/lease-expiry fields.
- A successful claim stores the raw lease token in `AndroidGatewayLeaseTokenStore` (Android Keystore AES-GCM encryption) and atomically stores the job + attempt in SQLite. The token is not copied into the SQLite record or returned in the claimed-work model.
- Implemented server-acknowledged state operations for `/sending`, `/awaiting-reply`, `/ambiguous` and `/result`. Local lifecycle state is updated only after the controller accepts the transition.
- Result submission is bound to the job, attempt and lease token; on accepted completion the local records are marked COMPLETED and the encrypted lease token is removed.
- This is a transport/integration slice only. No SMS is transmitted by this client. The caller must still wait for a successful SENDING acknowledgement and the dedicated worker service must enforce transaction-safety rules before any future SMS operation.
- Still required: real controller integration tests, active-attempt restart recovery, heartbeat, definitive pre-send failure response reconciliation, controller registration/credential provisioning, and wiring to a foreground worker service.
- Latest Gateway CI run for this code: [#43696953884](https://github.com/Busayocode/DevMonitor-Windows/actions/runs/43696953884). Source packaging succeeded; APK compilation is still in progress as last checked.

## 15. Gateway registration, health heartbeat and restart reconciliation — implementation slice

- Added an Android Keystore-backed AndroidGatewayCredentialStore. The Gateway's opaque bearer credential is encrypted with AES-256-GCM and is not stored in plaintext preferences, SQLite or logs.
- Added the exact reference-controller registration call: signed-in Firebase user token -> POST /v1/client/gateways with display_name; the returned gateway_id and one-time gateway_token are stored encrypted locally.
- Added the Gateway-authenticated POST /v1/gateway/heartbeat request using the controller's exact fields: app version, SMS permission readiness, telephony readiness, network readiness and optional last successful 3030 timestamp.
- Added GET /v1/gateway/active-attempt recovery inspection. The controller intentionally does not return a lease token. The client reports whether the matching encrypted local lease token still exists; it must not fabricate or reacquire a missing token. Missing token means safe server-side expiry/reconciliation and operator visibility are required.
- Strengthened atomic SQLite job/attempt updates: matching job ID, Gateway ID, attempt number and lease expiry are now required before a paired lifecycle update is accepted.
- Moved blocking SQLite and Android Keystore operations in the suspend transport methods onto Dispatchers.IO.
- Implemented transport and secure storage only. The registration screen/onboarding, persisted credential-provider wiring, periodic heartbeat scheduler, active-attempt state reconciliation UI, and foreground worker service remain outstanding.
- SMS readiness must remain false until runtime permission and SIM/subscription readiness checks are actually implemented. No SMS send/receive capability is implied by these APIs.
- CI must validate the complete integrated Android build before this slice is considered CI validated. No physical-device or live-controller test is implied.


## 16. Gateway heartbeat and foreground-service foundation — 15 Nov 2026

- Added `GatewayForegroundService` as a dedicated Android Service, not an Activity-owned coroutine.
- The service is started only by an explicit user action after the app has a registered Gateway identity and an HTTPS controller URL. It is not auto-started at boot.
- Added a persistent low-priority notification with Pause, Resume and Stop actions, plus a notification tap target back into the Gateway app.
- Added controller endpoint pinning inside the encrypted Gateway identity record. The registered endpoint is restored on launch, locked in the UI after registration, and checked again before the heartbeat service can use the bearer credential. Older credential records without a pinned endpoint are blocked from service startup rather than sending the credential to an unverified host.
- Added a controller heartbeat loop using the encrypted Gateway bearer credential. The heartbeat reports the app version, validated network readiness, and deliberately reports both SMS permission readiness and telephony readiness as **false** until those checks are implemented.
- Added a Gateway phone screen with service status and Start/Stop controls. The persistent notification also exposes Pause/Resume/Stop while active.
- Persisted the controller URL locally as non-secret configuration; the bearer credential remains encrypted by Android Keystore.
- **Foreground-service classification:** Android 14+ requires a declared service type and corresponding permission. The app targets API 35, so `dataSync` is unsuitable for an always-on worker because Android 15 imposes a six-hour-per-24-hour limit and restricts boot-start. This prototype declares `specialUse` with a narrow subtype description for the dedicated user-started SMS Gateway relay. Google Play declaration/review is still required before Play distribution; this is not a policy approval claim.
- No boot receiver, automatic battery-optimization exemption request, SMS permissions, SMS send/receive, controller job claim, or job execution was added. The Gateway screen now checks `PowerManager.isIgnoringBatteryOptimizations()` and provides a user-controlled shortcut to Android's battery-optimization settings; this does not override OEM background restrictions. The heartbeat cadence is currently 60 seconds and should be tuned against the deployed controller's operational limits before production. The app also checks whether its service is actually running before displaying a persisted RUNNING/PAUSED state.
- CI validation and real-device notification/action/heartbeat tests remain pending.


## 17. User-guided battery optimisation controls — 15 Nov 2026

- Added a live Android battery-optimisation exemption status check using `PowerManager.isIgnoringBatteryOptimizations(packageName)`.
- Added a dedicated Gateway status card with a system-settings shortcut using `Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS`.
- The operator must choose the app and approve any change inside Android Settings. The app does not request the restricted direct-exemption permission and does not silently change device settings.
- The UI explains that exemption from standard Android battery optimisation does not guarantee immunity from OEM background limits, Doze edge cases, force-stop or network loss.
- Physical-device verification and manufacturer-specific guidance remain pending. Heartbeat-only operation remains unchanged; no SMS permission, job claiming or SMS processing is enabled.


## 18. SMS permission and SIM-readiness foundation — 15 Nov 2026

- Added optional telephony hardware declaration so the app can still install on devices without a modem; a Gateway phone without a usable SIM cannot become an SMS worker.
- Declared Android SEND_SMS, RECEIVE_SMS and READ_PHONE_STATE permissions for the dedicated Gateway role. No READ_SMS permission was added.
- Added an explicit operator action on the Gateway phone screen to request only missing runtime permissions. The app does not prompt on first launch or automatically request permissions when starting the heartbeat service.
- Added live permission status and active subscription/SIM state checks. On multi-SIM Android devices, each active subscription is checked for SIM_STATE_READY; on API 23 the available single-SIM state is checked.
- Denials and missing/locked SIMs are surfaced as not-ready states. Permission grant alone does not mark a SIM ready.
- IMPORTANT BOUNDARY: this is readiness discovery only. No SMS sender, receiver, inbox access, sender verification, message correlation or transaction execution is implemented. The controller heartbeat deliberately continues reporting sms_permission_ready=false and telephony_ready=false until the complete SMS transport is implemented and validated.
- SMS permissions are restricted/sensitive in distribution policy. Before any public Play release, verify current Google Play SMS/Call Log policy and declaration eligibility for the app's core dedicated Gateway use case. This branch is not being promoted for public release at this stage.
- Physical-device tests still required: permission grant/denial, no SIM, SIM absent/locked/ready, dual SIM, SIM removed while app is running, and permission revoked in Settings.


## 19. Explicit multi-SIM selection foundation — 15 Nov 2026

- Added a Gateway SIM selector that lists each active Android subscription separately by SIM slot and carrier name; it does not request or display the phone number.
- The operator must explicitly choose a SIM. The app does not silently select the default subscription or switch lines when multiple SIMs are present.
- The selected subscription ID is persisted locally so the choice survives an app restart. On each readiness refresh, the saved selection is checked against the currently active subscriptions; if the SIM is removed, replaced or no longer visible, the selection is cleared and must be made again.
- SIMs not reporting READY are visible but disabled in the selector. A selected SIM is accepted only while it remains present and READY.
- This is selection and readiness groundwork only. The selected subscription is not yet passed to SmsManager, no SMS is sent or received, and controller heartbeat readiness remains false. Before enabling SMS, the sender must revalidate the selected subscription immediately before every send and pause rather than fall back if it is unavailable.
- Physical-device validation still required on single-SIM, dual-SIM and multi-SIM devices, including SIM swap/removal, disabled SIM, locked SIM, reboot and subscription-ID changes.

- CI verification note: the first SIM-selector APK compile exposed a missing Compose `mutableStateOf` import in `GatewayHomeScreen.kt`; this was corrected in commit `0575912`. A fresh build is required before treating this milestone as build-verified.


## 20. Globacom-first SIM selection — 15 Nov 2026

- [x] Detect a Nigerian Globacom SIM by home-operator MCC/MNC 621/50, using the carrier label only when the operator code is unavailable.
- [x] Automatically select a READY Glo subscription only when exactly one is available; if multiple READY Glo SIMs are present, require the operator to choose rather than guessing by slot order.
- [x] Persist selection mode separately from the selected subscription: AUTO_GLO or MANUAL.
- [x] Preserve an explicit manual override; never replace a manually selected SIM silently.
- [x] Add an Auto-select Glo control to return to preferred automatic selection.
- [x] Show Glo identity and readiness in the Gateway SIM selector, including an explicit multiple-Glo choice prompt.
- [ ] Connect the selected subscription to SmsManager.createForSubscriptionId() in the eventual worker sender; revalidate active + READY immediately before each send.
- [ ] If a manually selected subscription disappears or becomes unavailable, pause SMS work and require operator action; never fall back to Android's default SMS subscription.
- [ ] Add unit/instrumentation coverage for multiple Glo SIMs, mixed carriers, no Glo SIM, SIM lock/removal, and manual override.
- [x] Build and verify the current Gateway branch after this UI/state update — Gateway workflow run #91 (`43711966513`) passed on 15 Nov 2026; APK and source package uploaded. No real-device SIM/SMS test is implied.
- **Selection ambiguity safeguard:** automatic mode selects only a single READY Glo subscription. Two or more READY Glo subscriptions leave selection empty until the operator chooses one; manual selection remains pinned.
- **Current boundary:** this remains selection/readiness groundwork. No SMS is sent or received; heartbeat SMS/telephony readiness remains false.


## 21. Guarded Android 3030 SMS intake — 15 Nov 2026

- Added `GatewaySmsReceiver`, registered for Android `SMS_RECEIVED` broadcasts and protected by the platform `BROADCAST_SMS` permission.
- Added a strict pure-Kotlin sender policy: the complete normalized originating address must equal `3030`; arbitrary phone numbers and partial matches are rejected.
- Multipart messages from one originating address are assembled in timestamp order.
- Only verified 3030 messages are stored in a private, bounded SQLite inbox; unrelated personal SMS are ignored. Inbox rows retain a duplicate fingerprint, receive timestamp, available Android subscription ID, body and `RECEIVED_UNASSIGNED` processing state.
- Inbox storage is capped at the newest 200 rows. Message bodies are not logged.
- Added unit coverage for exact short-code matching and rejection of prefix/suffix/ordinary-number lookalikes.
- This is intake only: no parsing, device/partner attribution, transaction completion, controller result submission, retry or outbound SMS is enabled. All received messages remain unassigned until the transaction gate and parser are integrated.
- Documentation: `docs/DevMonitor-5.0-Gateway-SMS-Intake.md`.
- CI run for this slice is pending. Physical-device and live 3030 validation remain outstanding.


## 22. 3030 result parser and gated inbox processor — 15 Nov 2026

- Added Android-free `Gateway3030ResponseParser` and parser tests. It requires the seven documented numeric metrics and rejects incomplete, duplicate, negative or non-numeric values.
- Added `Gateway3030InboxProcessor`: verified 3030 inbox rows are evaluated against the existing per-Gateway transaction gate; duplicates, unsolicited, late, drain-window and quarantined messages are not attributed to a new job.
- Inbox decisions are persisted. A matched result is staged as `ACCEPTED_PENDING_CONTROLLER`, not submitted to the controller.
- Processing remains an explicit worker-stage API and is not automatically invoked by the broadcast receiver. No outbound SMS, controller result submission, retry or queue advancement is enabled.
- CI run is pending. Actual 3030 message formatting must still be checked against a redacted live sample; exact carrier date formatting remains unnormalized.


## 23. Subscription-pinned SMS sender and durable send-result callback — 15 Nov 2026

- Added a subscription-specific `SmsManager` sender primitive targeting only short code `3030`; it requires explicit controller `SENDING` acceptance, an explicit selected subscription ID, SEND_SMS + READ_PHONE_STATE permissions, active-subscription membership and SIM READY checks immediately before submission. There is no default-SIM fallback.
- Added attempt-specific, package-bound `SMS_SENT` PendingIntent creation and a private, non-exported result receiver.
- The callback atomically updates the durable SQLite job + attempt: Android success moves SENDING to AWAITING_REPLY; failure moves the attempt to SEND_FAILED and job to FAILED. Stale/duplicate callbacks are ignored. No automatic retry occurs.
- Android's successful SMS_SENT result is not proof of 3030 receipt or processing.
- The sender/callback are still not wired into a live controller-authorized worker flow. Controller protocol integration, durable pre-send SENDING transition, worker recovery, reply correlation, response timeout and measured drain period remain prerequisites.
- Integrated Gateway workflow run #117 (`43717000034`) passed on 15 Nov 2026, including Android build and source packaging. This is CI compile/package validation only; no physical SIM/SMS test is implied. No physical SIM/SMS test is claimed.


## 24. Gateway sender/callback CI verification and integration gate — 15 Nov 2026

- [x] Integrated Gateway workflow #117 (`43717000034`) passed on branch `devmonitor-5.0-gateway-android-download`, commit `638744dd995726a6dfe91cb6f54a308bf1b0ee39`.
- [x] Android build and source-package job completed successfully; the prior superseded run #116 was cancelled by the newer push and is not a failure.
- [x] Source review confirms the foreground service remains heartbeat-only; no claim/send loop is active.
- [x] Source review confirms `GatewayWorkerControllerClient.markSending` first receives controller acceptance, then persists the local job/attempt as SENDING. The sender independently blocks unless its caller supplies that acceptance.
- [x] The SMS_SENT callback persists only the local Android platform outcome. It does not yet notify the controller or establish 3030 receipt.
- [ ] Implement a controller-aware worker coordinator that calls markSending, persists/revalidates the selected SIM, creates the attempt-specific PendingIntent, and submits exactly one SMS.
- [ ] Reconcile callback outcomes with controller state using only endpoints/actions actually supported by the deployed controller; do not invent a send-failed endpoint.
- [ ] Restore active transaction/inbox state after process death before accepting any 3030 message.
- [ ] Configure a measured response timeout and post-reply quiet period. The 10-second unit-test fixture is not a production value.
- [ ] Add deterministic tests for send success/failure, duplicate/stale callback, process restart, lease expiry and controller/local-state disagreement.
- [ ] Run controlled physical-device tests with the selected Glo SIM and a redacted real 3030 response before enabling queue execution.

**Current operational boundary:** sender and callback primitives compile, but the foreground service still reports SMS/telephony readiness as false and does not claim or execute jobs. No live SMS capability is claimed.


## 25. Controller-authorised dispatch coordinator — 15 Nov 2026

- Added an explicit `GatewaySmsDispatchCoordinator` API; it is not yet invoked by the foreground service or a background queue loop.
- The coordinator requires a previously claimed job, an explicit selected subscription ID, encrypted lease-token store, durable SQLite ledger, transaction gate and a positive caller-supplied response timeout.
- It first asks the controller to accept `SENDING`. If acceptance is uncertain, it attempts the existing `ambiguous` transition and never transmits.
- After controller acceptance, it opens the one-at-a-time durable transaction gate, persists transaction ID/send start/response deadline, creates the attempt-specific SMS_SENT PendingIntent and calls the subscription-pinned sender exactly once.
- Missing/unready SIM, permission loss, persistence failure or Android submission rejection causes safety quarantine and an attempt to use the existing controller `ambiguous` transition. No default SIM fallback and no automatic retry.
- Added restart-replay API for the durable SMS_SENT callback: successful platform callback is reported through the existing `awaiting-reply` endpoint; failed callback uses the existing `ambiguous` endpoint. No unsupported send-failed controller route is assumed.
- Added explicit transaction-gate quarantine operation and a unit test proving new work remains blocked until operator resolution.
- **Not yet operational:** foreground service still does not claim or dispatch jobs; callback reconciliation is not scheduled; active transaction/inbox restoration and controller result submission are not integrated. The caller-supplied response timeout and post-reply quiet period require measured carrier evidence.
- CI for this commit sequence is pending. No physical SIM or real 3030 exchange is claimed.

## 26. Restart recovery policy and identity hardening — 15 Nov 2026

- [x] Gateway workflow #130 (`43718884534`) passed on commit `5c360283e1e9e3b17b1e409aeb6554f200f78c18`. Both Android test/build and source-package jobs completed successfully.
- [x] Added a pure worker-core recovery assessment for controller/local state after process restart. It distinguishes no work, eligible leased work, successful-send callback reconciliation, reply-wait resumption and quarantine.
- [x] Recovery never retransmits an uncertain `SENDING` attempt. A matching durable Android success callback can be reconciled without resending; reply intake can resume only when controller, local ledger and active transaction agree.
- [x] Hardened identity checks to verify the local attempt's owning job as well as controller job/attempt IDs; added a regression test for a mismatched attempt owner.
- [ ] Build and verify the identity-hardening follow-up commit now queued by this change.
- [ ] Add a production adapter that snapshots controller state, local SQLite job/attempt state, encrypted lease-token availability and restored channel state, then invokes this policy before any worker action.
- [ ] Restore and reconcile the persisted channel transaction and inbox after process death; prove the restore sequence is atomic and fail-closed.
- [ ] Keep foreground service heartbeat-only until the recovery adapter, controller reconciliation and controlled physical-device tests are complete.

**Current operational boundary:** recovery assessment is tested as a pure policy, but it is not yet wired into service startup or a live dispatch loop. No live SMS execution, automatic retry, 3030 correlation or process-restart recovery is claimed. Physical SIM testing and a redacted real 3030 response sample remain outstanding.


## 27. Android Gateway restart-recovery adapter — 15 Nov 2026

- Added a production Android recovery adapter around the pure worker-core recovery policy.
- Added a durable SQLite query for all unresolved local attempts, so recovery can detect orphaned or conflicting work instead of inspecting only the server's active attempt.
- Recovery compares controller and local job/attempt IDs, Gateway ownership, device ID, query profile, lease identity, encrypted lease-token availability and the persisted SMS channel transaction.
- A successful Android `SMS_SENT` callback is reconciled with the controller's existing `awaiting-reply` endpoint without resending.
- A matching active reply wait can resume intake only when its persisted response deadline remains valid.
- An expired lease, expired/missing response deadline, missing lease token, orphaned local attempt, identity mismatch or multiple unresolved attempts is quarantined. The adapter never sends SMS, claims work or retries.
- A leased attempt is marked eligible only while its lease is live and the persisted quiet/drain window has elapsed.
- **Not yet operational:** this adapter is not wired into foreground-service startup. The service remains heartbeat-only; no job claim, SMS send, or automatic reply/result processing is enabled.
- CI build and source package verification are required for this commit. Physical Glo SIM and live 3030 testing remain outstanding.


## 11. Durable Android worker persistence verification — 16 Nov 2026

- [x] Added Robolectric/JUnit coverage for the Android SQLite job/attempt ledger.
- [x] Added a store-recreation test proving claimed job and attempt records survive adapter recreation.
- [x] Added exactly-once SMS_SENT callback tests for success and failure, including duplicate/out-of-order callback rejection.
- [x] Added unknown-attempt and non-SENDING callback rejection coverage.
- [ ] Await Gateway Android workflow validation of these tests and the integrated APK build.
- [ ] Expand tests to restart recovery reconciliation and channel snapshot restoration before enabling any claim/send loop.

**Next implementation slice:** after these persistence tests pass, connect the restart-recovery adapter and dispatch coordinator to a worker lifecycle in a controlled, user-started foreground service. Keep the service heartbeat-only until controller claim/recovery, SIM readiness, transaction restore, reply processing and result submission are all wired and tested. Do not enable unattended SMS dispatch or select production response/drain timing from test fixtures.


## 28. 3030 reply correlation and guarded controller result pipeline — 16 Nov 2026

- [x] Extended the private 3030 inbox schema to retain the correlated controller job ID, attempt ID and canonical parsed payload. Added SQLite v3 migration for existing installs.
- [x] Valid 3030 replies are staged only after the single-active-transaction gate accepts them. A failed durable stage quarantines the channel rather than treating the reply as accepted.
- [x] Added an explicit processor API to validate a staged response against its original body and matching durable `AWAITING_REPLY` attempt before constructing the controller result payload.
- [x] Added controller submission of all parsed report metrics with business date, send/check timestamp, received timestamp and parser version.
- [x] Added a write-ahead `SUBMISSION_IN_PROGRESS` state before the network request. If the process dies during submission, the row is not automatically replayed; it remains an operator-reconciliation case.
- [x] HTTP/transport uncertainty, missing attempt identity, changed payload or attempt-state mismatch is marked `SUBMISSION_UNCERTAIN` and quarantines the channel. No automatic duplicate result POST is attempted.
- [x] Added Robolectric tests for exact attempt correlation, durable inbox staging, duplicate broadcast suppression and uncertain-submission non-replay.
- [x] Gateway workflow #156 (`43835984615`) passed on commit `4b5c67af74cfac2ee394d465633121f8e49c143e`; Android unit tests/build and source ZIP packaging both succeeded.
- [ ] Wire inbox processing and guarded result submission into the foreground worker only after durable gate restoration and an approved production response/drain timing configuration.
- [ ] Add controller-side idempotency/reconciliation for `SUBMISSION_IN_PROGRESS` rows before any automatic recovery from an interrupted result POST.
- [ ] Run controlled physical-device tests using the selected Globacom SIM and a redacted real 3030 response.

**Current operational boundary:** the correlation, durable staging and guarded submission APIs are implemented and CI-verified, but they are not yet called by the foreground service. The service remains heartbeat-only; live SMS dispatch and automatic queue execution remain disabled. A successful CI build is not evidence of a real SIM/3030 transaction.


## 29. Gateway live phone-readiness heartbeat — 16 Nov 2026

- [x] Added `GatewayPhoneReadiness` to inspect the actual Android `SEND_SMS`, `RECEIVE_SMS` and `READ_PHONE_STATE` permissions.
- [x] Reuses the exact SIM-picker preference namespace/key (`devmonitor_gateway_sim` / `selected_subscription_id`) rather than selecting a different SIM in the service.
- [x] Validates that the chosen subscription is still active and its subscription-specific SIM state is `SIM_STATE_READY`.
- [x] Gateway heartbeat now reports the actual SMS-permission and selected-SIM readiness flags instead of hardcoded false values.
- [x] Foreground notification reports the permission/SIM readiness summary. It continues to state that queue dispatch and SMS sending remain disabled.
- [x] Added Robolectric tests for missing permissions, permissions granted without a selected SIM, and a selected but inactive SIM.
- [ ] CI validation for this change is pending.
- [ ] Physical-device validation across single-SIM and multi-SIM phones, including one and multiple Globacom SIMs, remains pending.

**Safety boundary:** this is readiness reporting only. It does not auto-select a SIM, claim controller work, transmit SMS, or wire the 3030 result-submission API into the foreground worker. Restart recovery remains reconciliation-only and must be connected to a safely configured transaction gate before any queue execution is enabled. The post-reply quiet period must not be guessed from the separate four-minute cancellation cooldown.


## 30. Immediate next-query policy after accepted 3030 reply — 16 Nov 2026

- [x] User explicitly selected **zero seconds** for the post-reply quiet period. This is a distinct policy from the four-minute cancellation cooldown.
- [x] Updated the worker-core transaction gate to accept a zero-duration post-reply interval while still rejecting negative durations.
- [x] Added a deterministic test proving that, after a valid reply is accepted and staged by the gate, the next transaction may begin at the same timestamp.
- [ ] Wire the zero-duration configuration into the Android foreground worker together with durable transaction restoration, restart recovery, inbox processing and guarded controller result submission.
- [ ] Run the combined Android/worker-core CI suite before publishing an updated APK.
- [ ] Validate on a physical Globacom SIM with duplicate, delayed and out-of-order 3030 messages.

**Important protocol risk:** 3030 replies do not echo the requested device/partner identifier. With a zero-second drain, a delayed duplicate that arrives only after the next transaction starts may be indistinguishable from that next transaction's reply. Exact fingerprint duplicates, response deadlines, durable attempt matching and quarantine remain mandatory, but they cannot eliminate this protocol-level ambiguity. Live dispatch remains disabled until the integrated flow and physical-device tests pass.

## 31. Controlled 3030 reply processing wired into Gateway service — 16 Nov 2026

- [x] Foreground service now restores controller/local attempt state through the production recovery adapter before reading unassigned 3030 inbox rows.
- [x] Reply processing runs only when recovery confirms the exact controller attempt is waiting for its reply.
- [x] Valid replies are correlated and durably staged, revalidated against the original SMS body and exact local AWAITING_REPLY attempt, then submitted through the write-ahead guarded controller result path.
- [x] Interrupted or uncertain result POSTs remain non-replayable and quarantine the channel.
- [x] Foreground service uses a zero-second post-reply interval. The separate four-minute cancellation cooldown is unchanged.
- [x] Recovery checks the gate's effective state, so an elapsed zero-second interval is treated as idle after the controller has completed the prior attempt.
- [x] This integration does not claim jobs, send SMS, retry, or advance the queue.
- [ ] Verify the combined recovery, inbox, controller submission, and Android build in CI.
- [ ] Add focused tests for adapter restart recovery and the completed-attempt/zero-interval path.
- [ ] Validate real 3030 delivery and duplicate/late-message behavior on a physical Globacom SIM.

**Operational boundary:** the user-started service now performs controlled reply intake and guarded result submission for an already-active attempt. Outbound SMS and automatic queue execution remain disabled. CI and physical-device verification are still required; no live carrier transaction is claimed.


## 32. Readiness-gated controller job claim and durable lease — 16 Nov 2026

- [x] Foreground worker first reconciles any persisted Android SMS_SENT callback (success or failure), then processes the durable 3030 inbox, then performs a fresh controller/local recovery check before attempting a claim.
- [x] Claims only when the controller reports no active attempt, the local durable ledger/channel are idle, the selected SIM is active and ready, SMS permissions are granted, and Android reports a validated network.
- [x] Uses the registered Gateway identity and controller-authorised claim endpoint; the opaque lease token is encrypted in Android Keystore-backed storage and the job/attempt are persisted in SQLite.
- [x] The heartbeat loop can retain only one unresolved claimed attempt; later iterations recover that lease rather than claim another job.
- [x] Claim/persist failure does not fall through to SMS transmission. An orphaned server lease is detected by recovery and quarantined if local persistence is missing.
- [x] Callback reconciliation remains ahead of inbox processing; successful callbacks are recorded with the controller and failed callbacks are marked for manual reconciliation without retry.
- [x] No SENDING transition is made, and the dispatch coordinator/SmsManager sender are not invoked. Actual outbound SMS remains disabled.
- [ ] Run the full Android unit-test/build workflow and inspect the resulting APK/source ZIP.
- [ ] Add deterministic tests for claim eligibility, no-claim states, readiness gating and one-claim-only lifecycle behavior.
- [ ] Physical multi-SIM/Globacom validation remains outstanding.

**Operational boundary:** Gateway may reserve and durably record one controller-authorised job when the phone is ready. It does not transmit SMS, retry, or advance a queue. The four-minute cancellation cooldown remains separate; accepted replies retain the user-selected zero-second post-reply interval.


## 33. Side-effect-free dispatch preflight policy — 16 Nov 2026

- [x] Added a pure Gateway dispatch-preparation policy in the shared worker-core module.
- [x] Requires durable job/attempt identity, valid canonical device code and query profile, unexpired controller lease, explicit non-negative selected SIM subscription, SMS permission readiness, selected-SIM readiness, validated network, and a positive 3030 response timeout.
- [x] Rejects an active transaction, an unelapsed persisted drain interval, and a quarantined channel.
- [x] Added focused unit tests for the ready path and each major rejection path, including SIM absence/no fallback, lease expiry, permissions, telephony, network, malformed device ID, active transaction, drain deadline, and quarantine.
- [x] The policy is side-effect-free: it does not claim work, transition server/local attempt state, invoke the dispatch coordinator, or send SMS.
- [ ] Run worker-core and Android CI tests/build; inspect results.
- [ ] Integrate the preflight result into a controlled operator-visible preparation stage without enabling outbound SMS.
- [ ] Implement and test the separate four-minute cancellation cooldown for Gateway before any real dispatch path is enabled. This is distinct from the zero-second post-reply interval and from the response timeout.
- [ ] Physical multi-SIM/Globacom carrier validation remains outstanding.

**Boundary:** a preflight pass means only that deterministic prerequisites look ready at the time of assessment. It is not a send authorization and does not prove live carrier delivery.


## 34. Persistent four-minute cancellation cooldown — core implementation slice — 16 Nov 2026

- [x] Added a distinct `CANCELLATION_COOLDOWN` channel state and persisted `cancellationCooldownUntil` deadline. This is separate from `DRAINING` and the 3030 response deadline.
- [x] Added an explicit gate operation that starts the four-minute window only for the exact active attempt when the caller confirms a successful Android `SMS_SENT` callback. A cancel action alone, failed send callback, mismatched attempt ID, or uncertain submission does not start this cooldown.
- [x] During cooldown, the channel rejects new transactions and records arriving 3030 message fingerprints as unassigned; it does not attach an old reply to a later job.
- [x] The cooldown deadline is stored in the existing atomic SQLite snapshot and survives store/service recreation. Expiry is calculated from the persisted absolute deadline, not an in-memory timer.
- [x] Dispatch preflight and recovery now recognize cooldown independently from the normal post-reply drain interval. The foreground-service status text can show `Cooldown · m:ss remaining` and does not claim or dispatch another job while active.
- [x] Added worker-core tests for confirmed-vs-unconfirmed submission, exact-attempt matching, 239-second blocking, exact four-minute expiry, delayed reply handling, restart persistence, and preflight blocking/expiry. Added a Robolectric SQLite restart-persistence test.
- [ ] Run the complete worker-core tests and Android APK build; inspect all workflow steps and the published APK.
- [ ] Wire the gate operation to a real operator cancellation action only after the outbound dispatch lifecycle is explicitly enabled and tested. At present there is no live send/cancel UI path, and outbound SMS remains disabled.
- [ ] Add an integration test proving a cancelled controller attempt is safely closed server-side before the next job can be claimed.
- [ ] Validate on a physical Globacom SIM, including delayed/duplicate 3030 replies and process death during cooldown.

**Boundary:** this is durable cooldown policy, storage, recovery and status groundwork. It is not a live cancellation feature yet because Gateway outbound sending and operator cancellation remain disconnected. The user-selected zero-second post-reply interval is unchanged; the four-minute cooldown applies only after a confirmed submitted query is cancelled. No physical carrier test is claimed.


## 35. Cancellation-to-controller safety boundary — 16 Nov 2026

- [x] Audited the Android controller client and architecture contract before wiring cancellation.
- [x] Confirmed the existing controller client supports `LEASED`, `SENDING`, `AWAITING_REPLY`, result submission and an `AMBIGUOUS` transition, but contains no documented cancel/close endpoint.
- [x] Added pure `GatewayCancellationPolicy` to distinguish: safe pre-send cancellation eligibility; confirmed-sent cancellation requiring server closure plus the four-minute cooldown; and uncertain/mismatched states that must block and quarantine.
- [x] Added five tests covering pre-send lease, confirmed sent attempt, uncertain SENDING, mismatched server/local state and already ambiguous work.
- [x] Documented the required atomic/idempotent controller cancellation contract, including terminal closure, audit, server-side no-new-assignment barrier, late-reply rejection, retry after lost response and persistence-failure recovery.
- [ ] Implement the contract in the actual Gateway Controller backend. The backend implementation is not present in this Android repository, so no endpoint has been guessed or called.
- [ ] Add controller integration/contract tests for cancellation racing with SENDING, duplicate cancellation, lost HTTP response, post-send closure and cooldown claim barrier.
- [ ] Only then wire the operator Cancel control and allow a new assignment after both server closure and local cooldown expiry.

**Boundary:** no live cancellation control was added. An `AMBIGUOUS` acknowledgement is not cancellation and must not free a gateway. SMS sending remains disabled. This slice adds tested decision policy and documents the backend dependency; it does not claim server-side cancellation is implemented.


## 36. Operator cancellation control and controller-enforced closure — 16 Nov 2026

- [x] Added an in-app **Cancel active job** control on the Gateway phone screen. The control is available only while the user-started Gateway service is active and the installation has a pinned HTTPS controller identity.
- [x] Cancellation pauses the heartbeat/claim loop while the operator action is processed, then resumes it if it was running.
- [x] Before calling the cancellation endpoint, the service requires exactly one unresolved local attempt and exact agreement between the authenticated Gateway identity, controller job/attempt, local SQLite job/attempt and encrypted lease-token availability.
- [x] The pure cancellation policy distinguishes a pre-send lease, a confirmed-sent reply wait and uncertain states. The controller remains authoritative for the final outcome; uncertain SENDING/mismatched cases must be quarantined, never freed.
- [x] The UI and persistent notification receive a durable operator-facing status. A transport failure is reported as **not confirmed** and locally quarantines the channel; it is never shown as a successful cancellation.
- [x] A confirmed post-send cancellation persists the exact server-supplied four-minute deadline before success is displayed. Pre-send cancellation does not create a cooldown.
- [ ] Run Gateway Android CI for the service/UI integration and inspect APK publication.
- [ ] Deploy the separate controller branch and configure a production HTTPS endpoint/database before the app can use the cancellation API outside CI.
- [ ] Keep outbound SMS transmission disabled until deployment, multi-SIM checks, and controlled physical Globacom/3030 tests pass.

**Operational boundary:** operator cancellation is now wired in source, but is not yet CI-verified in this slice. The backend cancellation contract is CI-verified on its separate branch, not deployed. This does not enable SMS sending or establish carrier-level readiness.

## 38. Full v353 + Gateway 5.0 integration branch — 22 Nov 2026

**Integration branch:** `devmonitor-5.0-integration-work`  
**Protected source baseline:** `devmonitor-v353-source-baseline`  
**Production boundary:** `main` and the installed Full v353 release remain untouched.

### Source recovery and module assembly
- [x] Recovered the original v353 Android source archive from `inspection/v353-source-extraction`.
- [x] Materialized the actual Android project tree on the integration branch. GitHub Actions run `44980505188` completed successfully.
- [x] Added the dedicated Gateway Android application module, Gateway auth library and Gateway worker-core module from `devmonitor-5.0-gateway-android-download`.
- [x] Added the Cloudflare Worker controller source and its adaptive reliability/cancellation tests from `gateway-5.0-cloudflare-adaptation`.
- [x] Updated the root Gradle settings to include `:app`, `:gateway-app`, `:gateway-auth-android` and `:gateway-worker-core`.
- [x] Added isolated CI for Full Android, Gateway Android, shared Kotlin modules and the Cloudflare Worker.

### Validation status
- [x] Cloudflare Worker dependency install, TypeScript type-check, Vitest tests and Wrangler dry-run build passed in integration validation run `44980681659`. No deployment occurred.
- [ ] Android combined build and unit tests in run `44980681659` — pending at the time of this update.
- [ ] Full DevMonitor Hybrid Mode orchestration is not yet wired into the existing SMS Checker. The modules are assembled, but there is not yet a production-ready bridge that splits work between local SMS and Gateway workers, merges results, exposes per-worker cancel/move controls, and safely reconciles in-flight transactions.
- [ ] Windows v353 source is not present in the repository history checked for this integration. The latest Windows source tag inspected is `devmonitor-windows-latest`, which contains PC v340. Do not treat it as v353 or overwrite a newer Windows project with it.
- [ ] No live D1 migration, Worker deployment, paid infrastructure provisioning, live 3030 SMS test or signed release has been performed.

### Required next gates
1. Complete the Android build and test matrix; resolve compile/test failures before adding Hybrid orchestration.
2. Implement a dedicated Full-app Gateway transport client and Hybrid Mode UI using the authenticated `/v1/client` API. Keep direct-SMS local-only behavior unchanged.
3. Add safe device-list partitioning, one operation ID/progress model, adaptive redistribution of unstarted work, local/Gateway/whole-operation cancellation, per-worker move/cancel controls, cache provenance and stale markers.
4. Verify the 120-second response window, 2-minute inter-user quiet interval, 4-minute cancellation safety rule, 3030 ambiguous-response quarantine, and per-user multi-phone behavior in tests.
5. Obtain the latest Windows source package before attempting Windows parity work.
6. Only after CI and controlled tests pass, request approval for a test D1 migration/deployment and real SMS validation. No production deployment without explicit approval.

### Credential restoration — 22 Nov 2026
- At the user's explicit request, the original v353 `gradle.properties` was restored from the preserved source archive on this integration branch.
- The original release-signing password properties and Drive API key property were verified as populated; values are intentionally not displayed in logs or this worksheet.
- Preserve these original working settings exactly. Do not blank, rename, rotate, or migrate them unless the user explicitly authorizes that change.
- The restoration workflow completed successfully: [run #44991756550](https://github.com/Busayocode/DevMonitor-Windows/actions/runs/44991756550).
- Production `main` was not changed.


## 39. Integration audit and next implementation slice — 22 Nov 2026

### Current verified state
- [x] Repository is private; connected GitHub account retains admin/push access.
- [x] Cloudflare GitHub App repository access was confirmed by the user as **All repositories**. This confirms installation scope, not a successful project deployment.
- [x] Combined integration workflow run #44980698770 completed with both `android` and `cloudflare-controller` jobs successful.
- [x] The original v353 Gradle properties were restored on this branch and verified populated; see Credential restoration above.
- [ ] No current CI check is attached to the latest credentials-restoration commit itself; rerun validation after the integration source changes.

### Full-app integration audit
- Existing v353 `MainActivity` still runs the original local SMS path directly through `sendSmsWithDeliveryMonitoring` and the local SMS inbox listener.
- No Hybrid orchestration layer is currently connected to that loop. The Full app does not yet partition a run between local and Gateway workers, merge remote results into the existing `QueryRecord`/daily history stores, or expose worker-level move/cancel controls.
- The Cloudflare Worker already defines authenticated client batch creation, personal Gateway listing, Gateway pool participation, latest-result/history reads, and batch cancellation. The batch contract requires a tenant ID and server-authorized device grants; the Full app currently has no tenant/device-grant discovery and selection flow. Do not guess a tenant ID or submit devices without those grants.
- The Gateway worker API and the Full-app client API are distinct authentication domains: Firebase ID token for user/client requests; encrypted opaque Gateway credential for worker requests.
- The existing Gateway worker Android package contains SMS permissions and worker service code. Keep it treated as the dedicated worker installation; do not copy those permissions into the ordinary Full/Gateway client.
- Full-app local-only mode must remain the existing direct-SMS behavior and must not inherit Gateway inter-user cooldown.
- No live SMS, controller request, D1 migration, Cloudflare deployment, paid infrastructure provisioning, or signed release was performed during this audit.

### Next implementation gates
1. Add a user-authenticated client transport in the Full app without changing the existing direct-SMS path.
2. Complete the missing tenant/device-access discovery and safe enrollment contract before enabling batch submission from real app data.
3. Add explicit Local / Hybrid mode selection; keep Local as default and preserve the existing Full app flow.
4. Implement one operation ID, local/Gateway partitioning, combined progress/results, provenance and stale-cache labels, plus safe per-worker/whole-operation cancellation and reassignment of unstarted work only.
5. Test the approved 120-second reply windows, two-minute inter-user quiet interval, separate four-minute cancellation safety barrier, ambiguous late replies, and multiple Gateway phones.
6. Obtain the latest Windows source package before Windows parity work.
7. Only after CI and controlled tests pass, request approval for test-environment D1 migration/deployment and controlled real-SMS validation.


## 40. Hybrid orchestration core — 22 Nov 2026

- [x] Added a pure Kotlin `:hybrid-core` module and attached it as a dependency of the v353 Full Android app on the integration branch.
- [x] Initial planning distributes the supplied device order evenly across enabled local and Gateway workers; the planner preserves device ordering.
- [x] Added latency-aware reassignment for unstarted work, preferring the lowest estimated outstanding workload. Missing latency data uses a conservative 120-second estimate.
- [x] Added per-worker move/cancel and whole-operation cancellation policies that affect only unstarted work. In-flight, completed and failed work is never silently moved or freed.
- [x] Added aggregate operation progress across local and Gateway assignments.
- [x] Added unit tests for even distribution, ordering, move semantics, worker-failure reassignment, latency preference, cancellation safety and combined progress.
- [x] Android/Hybrid module CI validation passed in run `44997342472`.
- [ ] This is the tested-policy foundation only. It is not yet connected to the MainActivity SMS loop, controller transport, tenant/device grants, UI progress or remote result persistence.


## 41. Full-app Gateway API transport — 22 Nov 2026

- [x] Added `GatewayHybridApiClient` to the v353 Full app. It uses Firebase user bearer authentication and HTTPS-only controller URLs; it never uses or stores dedicated Gateway worker credentials.
- [x] Implemented typed batch creation with an idempotency key, personal Gateway listing, batch/queue reads, whole-batch cancellation, per-worker cancel/move, and latest/history cache reads.
- [x] Added canonical UUID checks for controller/tenant/Gateway IDs, device request validation, bounded request sizes and no automatic HTTP redirect following.
- [x] Added the direct OkHttp dependency and kept the existing local SMS sender/listener unchanged.
- [x] Android compile/test validation passed in run `44997342472`.
- [ ] The client is not yet invoked from MainActivity. Tenant selection/provisioning and authorized device grants remain a prerequisite; no remote batch is submitted automatically.


## 42. Tenant/device discovery contract — 22 Nov 2026

- [x] Added authenticated read-only `GET /v1/client/tenants`; it returns only tenants for which the Firebase-authenticated user has membership.
- [x] Added authenticated read-only `GET /v1/client/tenants/{tenant_id}/devices`; it requires tenant membership and returns only active device grants.
- [x] Added matching Full-app API client methods. No tenant or device grant is inferred from a local profile ID.
- [x] Cloudflare Worker type-check/test/dry-run passed in run `44997342472`.
- [ ] Tenant creation, membership provisioning and the initial authorized-device grant process are not yet exposed in the app. Existing controller batch submission remains blocked until a tenant and its explicit grants exist.


## 43. Tenant onboarding and explicit device grants — 22 Nov 2026

- [x] Added authenticated tenant creation: the signed-in Firebase account becomes the tenant OWNER; the caller cannot assign another user as owner.
- [x] Added owner/admin-only activation of explicit device grants, limited to 1–500 validated device IDs per request.
- [x] Added matching Full-app client methods for tenant creation and granting selected devices.
- [x] Existing batch creation independently rechecks tenant membership and every active device grant; client-side checks are not treated as authority.
- [x] Cloudflare Worker type-check/test/dry-run and Android compile/test passed in run `44997342472`.
- [ ] MainActivity Hybrid Mode selection, tenant setup UI, Gateway selection, remote batch launch/polling and merged local/remote results are still not wired. No remote jobs are submitted automatically.
- [ ] Tenant onboarding endpoint is source-only until the Worker is deployed with the required D1 schema/migration; no live schema or deployment has been changed.


### Validation update

- [x] Cloudflare Worker type-check, test suite and Wrangler dry-run build passed in run `44997199080`; this did not deploy the Worker or apply D1 migrations.
- [ ] Android Full/Gateway/Hybrid build and unit tests are still running in the same workflow.


## 44. Hybrid remote dispatch coordinator — 22 Nov 2026

- [x] Added an app-side coordinator that checks the signed-in user's owned Gateway phones and filters to healthy, recently heartbeating workers with SMS, telephony and network readiness.
- [x] Coordinator builds one ordered local/Gateway assignment plan and submits only Gateway-assigned devices in one idempotent controller batch; local device IDs are returned to the caller for the existing local SMS loop.
- [x] Controller Gateway listing now exposes 30-day observed average reply latency for future latency-aware reassignment.
- [ ] This coordinator is not yet invoked by MainActivity; local/remote results are not yet presented as one SMS Checker operation.
- [x] Latest CI run `44997342472` passed both Cloudflare Worker and Android jobs.


## 45. Fail-closed Gateway queue leasing — 22 Nov 2026

- [x] Removed the automatic fresh-job lease/claim path while outbound SMS dispatch remains disabled.
- [x] Existing active attempts still pass through durable recovery, exact-attempt reconciliation and correlated 3030 reply intake before the no-new-claims guard.
- [x] A fresh queue item is left unclaimed in the controller; the phone no longer reserves work it cannot execute.
- [x] Superseded the disabled-only claim guard with a dedicated, explicit, default-OFF operator opt-in and guarded sender; no physical SMS test was performed.
- [x] Added the guarded, operator-opt-in SMS dispatch stage with durable send callback and late-reply correlation; the setting is default-OFF.
- [ ] Add automated service-level regression coverage proving that no new lease is claimed while dispatch is disabled.
- [ ] Wire Hybrid Mode into MainActivity only after the worker execution path and tests are complete.
- [ ] No Worker deployment, D1 migration, live SMS, production merge or signed release was performed.


## 46. Fresh-lease authorization policy — 22 Nov 2026

- [x] Extracted the no-new-lease decision into pure GatewayDispatchPermissionPolicy in gateway-worker-core.
- [x] Added unit tests proving disabled outbound SMS cannot claim fresh queue work and that the policy only permits claims when explicitly enabled.
- [x] Wired the Gateway foreground service to the tested policy and persisted operator setting; the setting defaults false and is rechecked immediately before the SMS API call.
- [x] The guard is applied after recovery/reconciliation, so it blocks fresh queue leases without bypassing existing-attempt safety handling.
- [ ] Re-run and verify the full Android/Worker integration workflow after the latest service/UI wiring; do not mark this slice CI-passed until the new run is confirmed.
- [x] Added a dedicated Gateway UI control with a confirmation dialog; it is disabled by default and requires SMS permissions, a registered HTTPS identity, a selected READY SIM and a running service.


## 47. Guarded Gateway SMS execution and operator control — 22 Nov 2026

- [x] Connected GatewayForegroundService to GatewaySmsDispatchCoordinator. It now handles a fresh controller lease only when the local operator opt-in is true and the phone remains ready.
- [x] The opt-in is persisted in Gateway runtime preferences and defaults to false on every existing/new installation unless the operator explicitly enables it.
- [x] Added a dedicated Gateway screen control with a confirmation dialog that explains real SMS to 3030 will be sent from the selected SIM. The control is enabled only when the service is active, Gateway identity/HTTPS are configured, SMS permissions are granted and a ready SIM is selected.
- [x] The service rechecks the opt-in immediately before dispatch; when disabled it does not claim fresh work.
- [x] Dispatch reuses the existing controller-authorised SENDING transition, durable SQLite transaction record, attempt-specific SMS_SENT PendingIntent, selected-subscription revalidation and two-minute reply deadline.
- [x] The existing inbox processor still accepts only strictly parsed, fingerprinted replies correlated to the exact durable active attempt. Controller submission uncertainty quarantines the channel instead of automatically replaying a potentially committed result.
- [x] Disabling dispatch prevents new claims but does not pretend to recall an already-submitted SMS; existing attempts continue through safe callback/reply reconciliation.
- [ ] Run and inspect the full Android/Gateway/Hybrid and Cloudflare CI after this wiring. Latest source edits have not yet been verified by a confirmed green run.
- [ ] Physical SIM/3030 validation remains pending. No SMS was sent during source implementation.
- [ ] The Full app's Hybrid Mode screen, tenant selection/onboarding, device grants, combined operation progress, remote result mapping and per-worker controls remain to be integrated.
- [ ] The controller Worker and D1 schema remain undeployed; tenant onboarding/batch API features are source-only until a separately approved deployment/migration.
- [ ] Windows v353 source is still missing; do not claim Windows parity.


## 47. Guarded Gateway SMS execution — 22 Nov 2026

- [x] Connected the dedicated Gateway foreground service to GatewaySmsDispatchCoordinator. Fresh queue work is claimed only when the persisted operator opt-in is true.
- [x] Added an explicit confirmation step in the Gateway app. The control is OFF by default and can only be enabled after the phone has a registered identity, pinned HTTPS controller, SMS permissions, a manually selected ready SIM and an active service.
- [x] Rechecks the opt-in before dispatch and again at the Android SMS API boundary. If it is switched OFF after SENDING was accepted, no Android SMS call is made and the uncertain controller attempt is conservatively protected for operator reconciliation. Switching OFF never pretends to recall an SMS already submitted.
- [x] Recovered leases are checked against the exact durable local job/attempt and Gateway identity before dispatch.
- [x] The coordinator requires controller acceptance of SENDING, persists the transaction and response deadline before calling Android SMS, and correlates the attempt-specific Android send callback and 3030 reply.
- [x] Keeps same-user work moving immediately after a valid reply; no per-reply quiet pause is imposed on a Gateway SIM. The controller alone enforces the two-minute quiet interval after a requester turn ends. Device queries use a two-minute response window; Partner queries use a three-minute response window.
- [x] Added unit tests for the default-OFF fresh-lease permission and device/partner response-timeout policy.
- [ ] No physical 3030 SMS was sent during source validation. Operator opt-in remains a deliberate action on the dedicated Gateway phone.

## 48. Full-app Hybrid Mode integration — 22 Nov 2026

- [x] Added a Hybrid setup screen for HTTPS controller URL, tenant workspace creation/verification, explicit device grants and selection of owned Gateway phones.
- [x] Local-only remains the default. A run in Hybrid mode partitions the requested device IDs between this phone and the selected healthy Gateway workers; local assignments continue through the existing direct-SMS loop.
- [x] Submits remote assignments as one idempotent controller batch under the same operation ID used by the local run.
- [x] Polls remote batch state while local checks continue and merges successful, failed, ambiguous and cancelled outcomes into the same SMS Checker records/history.
- [x] Remote results are accepted only when the cache timestamp is not older than the batch and the cache row's job_id matches the exact job in that batch. Older or unrelated cached results are never substituted.
- [x] Stores Gateway ID/time provenance with merged records and restores the provenance label with saved SMS Checker devices.
- [x] Combines local and Gateway progress in the foreground operation display and final success/warning outcome.
- [x] Whole-operation Stop requests controller cancellation; the controller stops unstarted work while preserving already-sent or uncertain SMS attempts.
- [x] Added per-Gateway controls to stop future claims or move unstarted work to another selected Gateway. In-flight attempts remain with their original Gateway.
- [ ] Validate the newly integrated UI, worker manager and exact-job cache matching together in the latest Android/Cloudflare CI run.
- [ ] No Worker deployment or D1 migration was performed. The newly added tenant, device-grant, queue and batch endpoints are source-validated only until the user authorizes deployment.

## 49. Cache provenance contract — 22 Nov 2026

- [x] Latest and history cache responses now include source job_id and attempt_id in addition to Gateway ID and timestamps.
- [x] Full-app result merge checks exact job identity and a fresh checked_at timestamp before accepting a cached row.
- [x] The active SMS Checker run path and saved-batch recovery both require the cache row's job_id to match the exact batch job before merging.
- [ ] Latest Worker type-check/test/dry-run and Full/Gateway Android build/tests must pass on the current integration head before this slice is marked validated.


## 50. Same-user Gateway throughput alignment — 22 Nov 2026

- [x] Removed per-reply two-minute delays from the Gateway SIM transaction gate. Multiple device queries within the same requester's turn can proceed without an artificial inter-user pause.
- [x] Preserved the controller's two-minute inter-user quiet interval after the requester's full turn ends.
- [x] Preserved the separate four-minute cancellation safety barrier and the original in-flight/late-reply correlation protections.


## 51. Last-moment Gateway opt-out guard — 22 Nov 2026

- [x] Added a second persisted opt-in check inside GatewaySmsDispatchCoordinator immediately before calling Android's SMS sender.
- [x] If the operator disables dispatch after the controller has accepted SENDING but before Android submission, the sender is not called. The attempt is conservatively marked ambiguous/quarantined because the controller has already crossed the SENDING boundary.
- [x] The controller's inter-user quiet period remains server-side only; no per-reply pause is imposed between same-user device jobs.
- [ ] Validate the final Gateway sender guard and same-user timing changes in the latest Android/Worker CI run.


## 48. Full-app Hybrid Mode and Gateway queue integration — 22 Nov 2026

- [x] Added a Local-only / Hybrid Mode setup surface in the existing SMS Checker. Local-only remains the default and retains the existing direct-SMS path.
- [x] Added Firebase-authenticated controller connection, owner-created tenant workspace, explicit grant of the current SMS Checker device list, and selection of up to ten owned Gateway phones.
- [x] Connected HybridRemoteDispatcher to the real SMS Checker run path. It partitions the selected operation between this phone and selected, healthy, recently heartbeating Gateway workers; if none are ready, the operation safely falls back to local execution.
- [x] A remote controller batch ID is reused as the operation ID for local query records, so the combined run has one operation identity.
- [x] Added remote batch polling and mapping of fresh controller cache results into the existing QueryRecord / SimRegResult / SMS history / daily-observation pipeline.
- [x] Added a strict freshness check: cached rows older than the batch creation time, or rows without verifiable timestamps, are not merged as fresh results.
- [x] Added visible Gateway source/timestamp provenance on device cards and a read-only shared-cache panel with latest result, stale label and 30-day shared history.
- [x] Added recovery of a saved remote batch after app restart, preserving batch tracking while ambiguous or freshness-unverified results remain.
- [x] Connected combined cancellation to the controller batch cancellation endpoint; unstarted work is stopped while already-sent/uncertain attempts remain protected. Batch identity is retained while in-flight work remains.
- [x] Existing per-Gateway stop/move controls remain available through the dedicated worker manager; server-side policy moves only unstarted jobs and preserves in-flight SMS.
- [x] Replaced the Gateway app's static queue placeholder with a live authenticated queue view, including active attempt, eligible waiting jobs, heartbeat and requester-turn state.
- [x] Added an authenticated read-only /v1/gateway/queue endpoint scoped to the Gateway owner's personal jobs and explicitly opted-in tenant pool.
- [ ] Run and inspect full Android Full/Gateway/Hybrid and Cloudflare CI after the latest integration edits. Do not call the implementation build-verified until both jobs pass.
- [ ] Physical SIM/3030 test remains pending. Operator SMS control is default-OFF; no real SMS was sent during source work.
- [ ] Worker deployment and D1 schema migrations remain pending separate approval; app Hybrid mode requires the controller deployment and matching schema to be available.
- [ ] Windows v353 source remains missing, so Windows parity is not yet complete.


## 52. Four-minute cancellation safety barrier — 22 Nov 2026

- [x] Controller starts the shared four-minute cancellation safety deadline only when the exact active attempt is in AWAITING_REPLY with both send_started_at and sms_sent_at confirmed.
- [x] The deadline is persisted in dm_gateway_attempt_cancellations and extends the global dispatch quiet_until using the later expiry; the separate two-minute inter-user quiet interval cannot shorten it.
- [x] Pre-send cancellation does not start the four-minute timer. SENDING/AMBIGUOUS uncertainty is quarantined instead of being misclassified as a confirmed-sent cancellation.
- [x] GatewayWorkerControllerClient requires and persists the controller's absolute cooldown_until in the phone's SQLite channel snapshot.
- [x] GatewaySmsTransactionGate enters CANCELLATION_COOLDOWN while retaining the exact original transaction. 3030 replies received during that interval are recorded as unassigned and are not submitted as results.
- [x] The absolute expiry survives worker process recreation; new transactions remain blocked until the expiry, while the ordinary post-reply quiet period remains zero.
- [x] Added regression tests for four-minute expiry, process restart persistence, unassigned late replies, pre-send cancellation and uncertain-send quarantine.
- [ ] Latest CI must confirm the new cancellation tests and controller cooldown changes.


## 49. Shared cancellation safety cooldown — 22 Nov 2026

- [x] Added a controller-wide four-minute cancellation safety deadline for cancellation of an already-sent SMS attempt.
- [x] The single-attempt Gateway cancel endpoint persists the deadline with the cancellation record and extends the shared dispatch quiet-until state.
- [x] Full Hybrid batch cancellation and per-Gateway stop-with-in-flight-work also extend the same shared deadline. Repeated cancellation requests do not keep restarting the timer.
- [x] The requester-turn scheduler now preserves the longer of the existing shared cancellation deadline and the normal two-minute inter-user quiet period. Work within the same user's active turn can continue; the next requester cannot start before the shared deadline.
- [x] The Gateway's durable local SMS gate retains the original in-flight transaction and correlates its delayed reply. After that reply is submitted, the local channel remains in Cooldown until the controller-issued deadline.
- [x] Gateway recovery/status surfaces show a visible Cooldown countdown while still listening for the original reply; no new SMS is sent during the safety window.
- [x] Updated unit tests to verify that cancellation does not discard the original reply and that the four-minute deadline survives until it expires.
- [ ] Re-run and inspect Android/Hybrid and Cloudflare CI after these latest changes. The source is not yet marked build-verified.
- [ ] No live SMS, Worker deployment, D1 migration or production merge was performed.


## 53. Whole-Hybrid-operation cancellation propagation — 22 Nov 2026

- [x] Full-app batch cancellation now creates durable per-attempt cancellation notices for Gateway leases in LEASED, SENDING, AWAITING_REPLY and AMBIGUOUS states instead of silently clearing active local leases.
- [x] The controller starts the shared four-minute cooldown only for attempts with a confirmed AWAITING_REPLY state and sms_sent_at. SENDING/AMBIGUOUS attempts are quarantined without being misclassified as confirmed sends; LEASED attempts are released before send.
- [x] Gateway active-attempt responses expose the parent batch cancellation flag, cancellation outcome and persisted deadline.
- [x] Gateway recovery observes parent-batch cancellation and invokes the same exact-attempt cancellation contract before claiming or sending more work.
- [x] The mark-SENDING endpoint rejects transitions for a batch already marked cancelled.
- [x] The SMS coordinator rechecks exact controller attempt identity and parent-batch cancellation immediately before Android SMS submission.
- [x] During the four-minute safety interval, Gateway inbox replies are processed as unassigned and are never submitted against a later operation.
- [ ] Validate the full-batch cancellation race, Gateway recovery and cooldown behavior in Android and Worker CI.


## 50. Cancellation-state precision and cooldown presentation — 22 Nov 2026

- [x] Confirmed-sent cancellation (AWAITING_REPLY with durable send timestamps) starts the shared four-minute cooldown. Repeated cancellation requests preserve the original deadline rather than restarting it.
- [x] Uncertain SENDING/AMBIGUOUS cancellation quarantines the affected Gateway and keeps its original attempt protected; it does not falsely label an unconfirmed send as confirmed.
- [x] Per-Gateway stop/move and whole-batch cancellation now report confirmed-sent, uncertain and pre-send counts separately.
- [x] Local-only DevMonitor starts its four-minute timer only when the cancelled local request may still produce a late reply; cancellation before any send does not impose an unnecessary delay.
- [x] Gateway durable state keeps the old transaction correlated while the four-minute deadline drains; the service continues listening and shows the Cooldown countdown.
- [x] Added pure Worker policy tests for the two-minute requester interval, four-minute cancellation interval and preservation of the longer existing deadline.
- [ ] Full integration CI after the latest edits is still awaiting a confirmed result.


## 51. Gateway quality-aware Hybrid selection — 22 Nov 2026

- [x] Full-app Gateway discovery now reads controller quality state and suspension deadline.
- [x] Hybrid dispatch excludes suspended Gateways and any Gateway whose suspension deadline is still in the future, in addition to health, heartbeat, SMS permission, selected SIM and network checks.
- [x] The Hybrid setup list displays both operational health and reliability quality state before the operator selects workers.
- [ ] Confirm through the full integration CI run that the updated Android selection logic and Worker changes compile and pass tests.


## 52. Explicit Gateway tenant-pool participation — 22 Nov 2026

- [x] Added a Full-app API method for the authenticated owner-only Gateway pool-participation endpoint.
- [x] Hybrid setup now displays each Gateway's current pool setting and allows its owner to opt in or out.
- [x] Pool participation remains OFF by default; the owner must explicitly allow a Gateway to process other tenant users' authorised requests.
- [x] Controller claim logic remains authoritative and independently checks pool opt-in, tenant membership and active device grants.
- [ ] Confirm this UI/API addition in the next Android/Worker CI run.


## 53. Tenant-scoped Gateway pool discovery — 22 Nov 2026

- [x] Added authenticated tenant-scoped Gateway discovery. It returns the signed-in user's own Gateways plus only those owned by members of the same tenant who explicitly opted into pool participation.
- [x] Hybrid setup now lists owned and shared-pool Gateways; pool settings can be changed only by the Gateway owner.
- [x] Hybrid dispatch uses tenant-scoped discovery rather than personal-only Gateway discovery.
- [x] Batch creation independently validates each selected Gateway as either owned by the requester or explicitly opted into the same tenant by its owner.
- [ ] Confirm the tenant pool endpoint and shared-Gateway batch validation in Cloudflare CI, then confirm Android integration CI.


## 54. v354-preserved four-app development line and permanent source archive — 22 Nov 2026

### Source lineage and protected baseline
- [x] Recovered the protected Android v353 source ZIP and confirmed its baseline commit lineage.
- [x] Compared the v354 integration source against the protected v353 baseline: v354 is a direct descendant, 189 commits ahead and 0 behind. The v353 baseline branch remains untouched.
- [x] Created `devmonitor-four-app-v354-preserved-work` from the v354 integration commit so new work starts with the complete v354 advancement, including the latest Hybrid, tenant-pool, quality-aware Gateway selection and cancellation safety work.
- [x] Kept this development branch separate from `main` and the protected v353 baseline.

### DevMonitor Full — v354
- [x] Full remains the complete existing DevMonitor app with direct-SMS operation preserved as the default local-only mode.
- [x] Hybrid Mode is optional and user-enabled. It splits a requested run between the existing local SMS path and selected, eligible Gateway workers.
- [x] Hybrid discovery is tenant-scoped and respects Gateway health, recent heartbeat, selected SIM/network readiness, quality/suspension state, ownership and explicit shared-pool opt-in.
- [x] Whole-batch cancellation propagates to the exact leased Gateway attempts. The shared four-minute cancellation safety barrier is retained for confirmed-sent attempts; uncertain sends remain quarantined.
- [x] Four-app branch Android CI passed in run #45025161628; physical-device acceptance remains pending.

### Dedicated Gateway worker app
- [x] The v354 integration source contains a separate `:gateway-app` worker application with SMS send/receive permissions; this is the dedicated worker phone app, not the ordinary Gateway client edition.
- [x] Worker foreground service performs authenticated heartbeat, durable attempt recovery, inbox reconciliation, controller job claiming and guarded dispatch.
- [x] New outbound work is opt-in and defaults OFF. Claim/send requires runtime SMS permission, a ready explicitly selected SIM, validated network and a matching encrypted Gateway identity.
- [x] Worker dispatch persists the controller lease and attempt, waits for the controller's SENDING acknowledgement, then uses the dedicated Android SMS coordinator and send-result callback.
- [x] 3030 replies are processed only against the exact durable unresolved attempt. Late/unassigned replies are not attributed to a later job.
- [x] The shared four-minute cancellation deadline survives process recreation and blocks new transactions while the original reply intake remains active.
- [ ] Physical-device validation is still required for SIM selection, SMS send callback, real 3030 response parsing, delayed replies, process death/reboot and OEM background restrictions.
- [ ] A live worker-to-controller-to-3030 round-trip has not yet been demonstrated. No production worker deployment is claimed.

### Ordinary DevMonitor Gateway Edition — still outstanding
- [ ] Build the separate full-featured Gateway client edition, preserving the common DevMonitor business features while routing every SMS check through the controller.
- [x] Release manifest and DEX checks passed: no native SMS send/receive/read permissions, SmsManager/SmsMessage APIs, sendTextMessage or SMS receiver classes.
- [ ] The existing `:gateway-app` is the worker app and must not be mislabeled as the Gateway client edition. The earlier auth/client prototype is not the completed full-featured Gateway edition.

### DevMonitor PC — still outstanding
- [x] Recovered the last confirmed PC source ZIP, v340, into the permanent archive.
- [x] PC v340 baseline source was materialized into `pc/dmpc`, built and published successfully with .NET 8 on Windows in workflow run [#45018744064](https://github.com/Busayocode/DevMonitor-Windows/actions/runs/45018744064). The uploaded release folder is a baseline build only; it does not yet include Gateway controller client integration.
- [x] Integrated the PC client with authenticated Gateway controller transport and worker queue UI. PC has no direct SMS implementation.
- [x] Windows PC controller client compiles and self-contained win-x64 publish passed in run #45025770826; physical acceptance remains pending.

### Permanent source ZIP archive
- [x] Created permanent branch `devmonitor-source-archive`, separate from production and active development.
- [x] Organized the source packages under `Android/`, `Gateway/`, `PC/` and `Manifests/`.
- [x] Archived protected Android v353, v354 Full project + companion media ZIPs, Gateway worker source, Gateway controller source and PC v340.
- [x] Recorded exact source refs/commits and SHA-256 checksums in `Manifests/source-archive-index.json`.
- [x] Added a daily archive workflow that reads the active development branch and preserves versioned ZIPs without overwriting earlier versions.
- [ ] Confirm the latest scheduled/archive workflow run after the source-ref update; any individual ZIP must remain below GitHub's 100 MB file limit.

### Current validation boundary
- Cloudflare controller type-check, tests and dry-run build passed in the current four-app validation run; **no deployment** was performed.
- Android unit tests and signed release APK build are still pending the current run result.
- No APK should be described as a completed four-product release until Full, Gateway Edition, standalone Gateway worker and Windows PC each have their own validated output and acceptance evidence.


## 55. v354 Android and PC baseline build evidence — 22 Nov 2026

- [x] Android Full release APK built from the v354-preserved line in [workflow run #45018289369](https://github.com/Busayocode/DevMonitor-Windows/actions/runs/45018289369).
- [x] Dedicated Standalone Gateway worker release APK built in the same run.
- [x] All unit tests for Full, Gateway app/auth, worker-core and hybrid-core passed.
- [x] Both Android release APK signatures were verified by CI against the existing FieldPulse release signing identity (SHA-1 ending `88:5D:F5:36`); no signing keys or passwords were changed.
- [x] Signed APK artifact: `DevMonitor-5.0-signed-release-apks` (artifact ID `14753255787`).
- [x] Windows PC v340 source baseline restored, built and published successfully on Windows with .NET 8 in [workflow run #45018744064](https://github.com/Busayocode/DevMonitor-Windows/actions/runs/45018744064); artifact `DevMonitor-PC-v340-Release` (ID `14753090698`).
- [ ] These are build-verified outputs, not physical-device acceptance. No real 3030 SMS round-trip or production Cloudflare deployment is claimed.
- [x] Separate full-featured Gateway Edition APK built and verified in run #45025161628. It is distinct from the `gateway-app` standalone worker APK.
- [x] PC Gateway workspace now includes secure Google Desktop OAuth/PKCE-to-Firebase token exchange, DPAPI-protected refresh token, tenant/Gateway/device-grant UI, batch submission/status/cancel, exact-job result matching and per-device history. Physical auth/controller acceptance remains pending.

## 13. Four-app delivery map and current continuation — 22 Nov 2026

The delivery targets are four separately identifiable applications:

1. **DevMonitor Full (Android):** retains the existing direct-SMS implementation; optional Hybrid Mode can send selected work through eligible Gateway workers.
2. **DevMonitor Gateway Edition (Android):** full DevMonitor client/business feature set with controller-backed SMS Checker and no native SMS send/receive permissions or sender/receiver implementation.
3. **Standalone Gateway Worker (Android):** dedicated phone role with SMS permissions, controller-assigned jobs, 3030 send/receive and verified result submission.
4. **DevMonitor PC (Windows):** full desktop client; no direct SMS; authenticated Gateway controller transport.

Do not count the worker app as the Gateway Edition. The current `:gateway-app` module is the worker-role app: its manifest deliberately contains SEND_SMS/RECEIVE_SMS and its screens/service are worker setup and dispatch. It is not the SMS-free Gateway Edition.

### Current active source and safety boundary
- Active development branch: `devmonitor-four-app-v354-preserved-work`.
- v354 integration is preserved as the base; do not reset to v353 or replace it with a baseline ZIP.
- Protected baseline: `devmonitor-v353-source-baseline`.
- Production Full business/payment/MOM/Drive/SMS behavior remains protected.
- No Cloudflare deployment, paid infrastructure provisioning, production endpoint switch, or merge to main is authorized by this work.

### Work added during this continuation
- Added `pc/dmpc/GatewayControllerClient.cs`: authenticated HTTPS transport for tenant, Gateway, device-grant, batch, queue/status, cancellation, latest-result and history endpoints. It uses an injected short-lived Firebase ID-token provider; it does not persist or log tokens and contains no SMS APIs.
- Added `.github/workflows/build-pc-gateway-client.yml` to restore, compile and publish the Windows PC project on PC-source changes.
- Initial PC build run #1 (45020716362) failed because the new file lacked `using System.Net.Http;`. This was corrected in commit `fc64816fd89c57300d43d1b9d675a734f7d6e408`; rerun #2 (45020802171) is the current validation.
- PC validation run #2 (45020802171) passed restore, compile, self-contained win-x64 publish and artifact upload. Artifact `DevMonitor-PC-Gateway-Client-Validation` (ID 14754285089; expires 6 Dec 2026). This remains a transport layer only: it is not yet wired into a PC sign-in flow or the PC navigation/UI. A secure Windows Firebase sign-in/token-refresh provider and user-facing Gateway workspace remain required.

### Remaining app work
- [x] Built a separate SMS-free Gateway Edition Android release target. Reuses established business logic/UI and daily history/report/payment rules; remote-only dispatch prevents local-SIM fallback.
- [ ] Complete secure Gateway Edition Firebase sign-in and controller connection.
- [ ] Wire the PC controller client to a secure Firebase sign-in/token-refresh flow and a user-facing Gateway workspace.
- [ ] Preserve PC offline functionality and Android↔PC direct LAN pairing; do not add a mandatory relay app.
- [ ] Build and test each app separately, including manifest/permission inspection for Gateway Edition.
- [ ] Run controller/worker integration tests and controlled physical 3030 send/reply tests before release claims.

### Archive retention verification note
- Permanent archive workflow run #17 (45020238263) completed successfully after the 15-snapshot retention changes.
- The run exercised archive packaging and the retention scan without errors. Its current archive population did not emit any deletion messages, so an over-limit deletion case has not yet been observed in a live run.
- The protected v353 baseline is exempt; each configured app/package variant has its own latest-15 stream.

## 14. Four-app implementation continuation — 22 Nov 2026

### Windows PC Gateway workspace
- [x] Added authenticated HTTPS controller client in `pc/dmpc/GatewayControllerClient.cs` for tenants, Gateway discovery, device grants, batch submission/status, cancellation, latest result and history.
- [x] Added Google Desktop OAuth loopback + PKCE sign-in and Firebase token exchange in `GoogleFirebaseTokenProvider.cs`.
- [x] Firebase refresh token is encrypted with Windows DPAPI for the current Windows user; short-lived ID tokens are refreshed and are not written to logs or disk.
- [x] Added Gateway Workspace navigation/UI for account connection, tenant selection/creation, worker readiness, explicit device grants, queue submission, status polling and cancellation.
- [x] Windows self-contained build, publish and artifact upload passed in [run #45022744994](https://github.com/Busayocode/DevMonitor-Windows/actions/runs/45022744994). Artifact `DevMonitor-PC-Gateway-Client-Validation`, ID `14754285089`.
- [ ] Create a Google OAuth **Desktop app** client in project `fieldpulse-b3eb3` and enter its client ID in PC Gateway Workspace before sign-in can be tested.
- [ ] Physical Windows UI/auth test and result-value/history display still remain; current UI is a first controller workspace integration, not a complete acceptance-tested PC release.

### Separate Gateway Edition Android target
- [x] Added distinct Gradle module `:gateway-edition-app`, application ID `com.aziitech.devmonitor.gatewayedition`, versionCode 354.
- [x] It reuses the existing Full app business screens, data/report/payment logic and daily history stores through generated shared sources.
- [x] Added strict remote-only dispatch to `HybridRemoteDispatcher`; Full retains its existing local+optional-Gateway behavior because `remoteOnly` defaults to false. Gateway Edition cannot fall back to this phone's SIM if no worker is eligible.
- [x] The generated Gateway Edition source excludes the native SMS receiver/delivery-tracker files, strips the SmsManager sender methods and SMS permission prompts, and substitutes an empty inbox adapter. The module manifest omits SEND_SMS, RECEIVE_SMS, READ_SMS and READ_PHONE_STATE.
- [x] CI source generation checks reject native SMS sender/receiver references. The release workflow now builds the APK and performs manifest/DEX checks for SMS permissions and APIs.
- [x] Android validation [run #45025161628](https://github.com/Busayocode/DevMonitor-Windows/actions/runs/45025161628) completed successfully: Full/Gateway/worker unit tests passed; signed Full, standalone worker and Gateway Edition APKs built and uploaded; all signature checks passed; Gateway Edition manifest/DEX inspection confirmed no native SMS permissions or sender/receiver APIs. Artifact `DevMonitor-5.0-Android-Full-GatewayEdition-Worker-release-apks`, ID `14756390273`.
- [ ] Firebase must register the new Android package and release SHA-1 before Google sign-in can be accepted. See [Gateway Edition Firebase registration](docs/GATEWAY-EDITION-FIREBASE-REGISTRATION.md). The current Firebase app ID in the new module is explicitly temporary and copied from Full for CI compilation only; replace it with the new app ID after registration.
- [ ] Physical Android sign-in, worker discovery, device grants, remote-only check, cancellation/cooldown, results/history and no-SMS runtime acceptance remain required.

### Security and preservation
- No production Full SMS/payment/MOM/Drive logic was removed or rewritten. The only shared dispatcher change is an optional remote-only parameter whose default preserves Full's existing behavior.
- No keystore, alias, password or signing certificate was changed.
- No Cloudflare deployment or production endpoint switch was performed.
- Active base remains `devmonitor-four-app-v354-preserved-work`; protected v353 baseline remains untouched.

### Permanent source archive update — 22 Nov 2026
- [x] Archive workflow run [#45024934270](https://github.com/Busayocode/DevMonitor-Windows/actions/runs/45024934270) completed successfully.
- [x] Created separate Gateway Edition project and companion media ZIPs, tied to active source commit `4674c819b5e0124b707e2fdb9d1671120bf513ee`, with SHA-256 entries in the manifest.
- [x] Created the updated PC v340 source snapshot including the Gateway controller workspace code.
- [x] Exercised the 15-per-variant retention policy against an over-limit PC stream; the old PC v322 ZIP was removed from the archive candidate set and the archive commit completed.
- [x] Archive run [#45026010346](https://github.com/Busayocode/DevMonitor-Windows/actions/runs/45026010346) completed successfully and refreshed the Gateway Edition project/media and PC source ZIPs from active commit `5138c51ecb581b461ca396026b6b0652a4e0b635`. The latest Gateway Edition package uses the portable Gradle Kotlin source task and does not require Python. Root-level duplicate PC ZIPs were removed from the archive; all PC ZIPs now live under `PC/`.

### Windows PC result/history completion — 22 Nov 2026
- [x] Added explicit "Load completed results" UI. It retrieves each completed job's latest result and displays it only if the returned `job_id` exactly matches the job in the active batch; newer/delayed results are not attributed to the wrong batch.
- [x] Added selected-device history UI with date range validation capped at 63 calendar days, consistent with the two-month history boundary.
- [x] PC source compiles, self-contained Windows x64 publish succeeds and artifact upload completed in [run #45025770826](https://github.com/Busayocode/DevMonitor-Windows/actions/runs/45025770826). Artifact ID `14755517480`, `DevMonitor-PC-Gateway-Client-Validation`.
- [ ] The PC still requires a Google OAuth Desktop app client ID in Firebase project `fieldpulse-b3eb3` before sign-in can be tested. The current artifact is a validation build, not yet a physical acceptance release.

## 15. Four-app signed Android validation and current acceptance boundary — 22 Nov 2026

### Android signed release validation
- [x] Workflow [#45025161628](https://github.com/Busayocode/DevMonitor-Windows/actions/runs/45025161628) completed successfully on `devmonitor-four-app-v354-preserved-work`.
- [x] Unit tests passed for Full, Gateway and shared modules.
- [x] Signed release APKs produced for DevMonitor Full, standalone Gateway worker and Gateway Edition.
- [x] Full and standalone worker APKs verified against the established FieldPulse release certificate SHA-1: `8A:C3:1B:96:52:7D:F8:96:83:D5:84:A6:D5:99:10:0D:88:5D:F5:36`.
- [x] Gateway Edition APK signature independently verified against the same certificate.
- [x] Gateway Edition manifest and DEX scan passed: no SEND_SMS, RECEIVE_SMS, READ_SMS or READ_PHONE_STATE permissions; no SmsManager/SmsMessage, sendTextMessage or SMS receiver references.
- [x] Artifact: `DevMonitor-5.0-Android-Full-GatewayEdition-Worker-release-apks`, ID `14756390273`, SHA-256 `d3df066a92f83e37b38b09c47d1d346dc6ed612d85d5b146382977191f54867e`, expires 22 Dec 2026.
- [x] Cloudflare controller type-check, tests and dry-run passed in the same workflow. No production deployment occurred.

### Remaining acceptance work — do not overstate CI evidence
- [ ] Register Firebase Android app package `com.aziitech.devmonitor.gatewayedition` in project `fieldpulse-b3eb3`, replace the temporary app ID/options, and test Google sign-in on a physical device.
- [ ] Create a Google OAuth Desktop app client ID in project `fieldpulse-b3eb3` and complete PC sign-in/refresh testing.
- [ ] Complete physical-device tests for Full direct-SMS and Hybrid split routing; Gateway Edition remote-only dispatch; worker SIM readiness, 3030 send/reply, late-reply quarantine, cancellation and four-minute cooldown.
- [ ] Complete a controlled end-to-end client → controller → worker → 3030 → result/history round-trip against an approved HTTPS test controller.
- [ ] Complete Windows physical UI/auth/result/history acceptance.
- [ ] Complete separate Gateway Edition AdMob app/ad-unit and Play Billing product setup before public distribution.
- [ ] Keep Cloudflare production deployment, paid infrastructure, production endpoint switch and merge to main gated on explicit user approval.

**Current conclusion:** all three Android release APKs have passed CI build/signature checks, and Gateway Edition has passed the automated native-SMS exclusion check. The PC Gateway client has passed Windows compile/publish validation. This is a strong implementation/build milestone, not yet physical acceptance or production release approval.
