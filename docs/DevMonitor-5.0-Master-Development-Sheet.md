# DevMonitor 5.0 — Master Development Sheet

**Last updated:** 24 November 2026
**Project status:** Active development — foundation and prototypes exist; Gateway 5.0 is not release-ready.  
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
- [ ] Implement a compliant foreground worker service (not an Activity-owned coroutine).
- [ ] Add a persistent notification with truthful states and Pause/Resume/Stop controls.
- [ ] Persist job, attempt, lease and send state across process interruption.
- [ ] Check Android 14+ foreground-service type/permission and boot-start restrictions.
- [ ] Provide user-guided battery-optimization settings for dedicated worker phones only.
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
2. Complete controller integration/security tests on an isolated test database; no paid deployment yet.
3. Build the dedicated Gateway worker foreground-service foundation.
4. Connect one worker to a test controller and run one controlled 3030 transaction with ambiguity protection.
5. Add a second worker and validate queue assignment, isolation and recovery.
6. Integrate the Gateway transport into the separate Gateway edition and run permission/regression checks.
7. Expand to three or more workers, then review release readiness and infrastructure cost.

## 8. Evidence and status discipline

Use these labels consistently:

- **Design approved:** requirements documented; no implementation implied.
- **Implemented in source:** code/schema exists; not necessarily tested.
- **CI validated:** automated checks passed in GitHub; not equivalent to live service/device tests.
- **Device tested:** explicitly exercised on a physical device.
- **Deployed:** running in a selected environment with operational evidence.
- **Release accepted:** all agreed acceptance tests passed and the user approved promotion.

Never describe the current Gateway APK as the completed Gateway 5.0 product. It is an authentication/client prototype only.


## 9. Controller identity hardening — 15 November 2026

**Implemented in source; CI validated on 15 November 2026 (run #139).**

- Firebase Authentication ID-token validation now explicitly rejects authentication timestamps that are in the future relative to token issuance or the controller clock (with a 60-second clock-skew allowance).
- Authentication time and issued-at claims must be integer timestamps; boolean values are rejected even though Python treats booleans as integers.
- Existing RS256 signature, exact issuer, exact project audience, expiry, issued-at, subject and required-claim validation remains in force.
- Added regression tests for wrong issuer, expired tokens, future authentication timestamps and authentication timestamps later than token issuance.
- No Firebase project settings, production credentials, database instances or paid infrastructure were changed.
- No SMS sending or receiving was enabled by this controller-only change.

**Validation result:** GitHub Actions run #139 passed the complete controller workflow, including PostgreSQL migrations, cache/history isolation and concurrent claim tests. This is CI evidence only; live Firebase identity-provider integration and real phone sign-in remain outstanding.


## 10. Gateway installation credential authentication tests — 15 November 2026

**Added to source; CI validation pending.**

- Added focused tests for the dedicated Gateway installation bearer credential.
- A valid 256-bit hexadecimal credential is converted to its SHA-256 digest before the database lookup; the test verifies the plaintext credential is not used as the lookup value.
- Unknown or revoked credentials are rejected with HTTP 401.
- Malformed hexadecimal and incorrectly sized credentials are rejected before any database lookup.
- These tests exercise the controller's gateway-authentication function with controlled database doubles; they do not claim a live PostgreSQL or deployed-controller authentication test.
- No credential, Firebase setting, deployment, SMS permission or SMS operation was enabled.

**Next:** verify the new tests in GitHub Actions, then extend the same controlled integration coverage to user-token authentication/dependency handling and tenant-scoped request authorization.


## 11. Firebase user authentication and tenant isolation regression tests — 15 November 2026

**Added to source; CI validation pending.**

- Added direct tests for the FastAPI Firebase user-authentication dependency: valid project-signed ID token resolves to the internal user record, missing bearer credentials return HTTP 401, missing Firebase configuration fails closed with HTTP 503, and a token signed by an untrusted key is rejected before any user database write.
- Added batch-read authorization tests confirming that membership is checked first and the batch lookup is scoped to the requested tenant and original requesting user. Non-members and users who are not the batch requester receive the same not-found response.
- These tests use controlled signing keys and database doubles. They do not replace live Firebase/JWKS integration, PostgreSQL role/row-level security review or a deployed-controller test.
- No tenant data, production Firebase settings, infrastructure or SMS behavior was changed.

**Next:** CI validation, then add tenant-boundary tests for queue snapshots, cancellation and gateway analytics, followed by a review of database constraints and runtime-role privileges.


## 12. Approved adaptive Hybrid execution and Gateway reliability requirements — 22 November 2026

**Status: Design approved; implementation not yet verified.** The following decisions are now part of the master requirements for the Full app, Gateway client, dedicated Gateway worker and controller.

### 12.1 One workload across multiple phones

- Hybrid Mode runs one operation across the user's local Full phone and eligible paired Gateway phones, with one operation ID, one combined progress view and one device-level assignment ledger.
- Full using Gateway in either Gateway or Hybrid mode follows the same controller rules. Full local-only remains unchanged and is not subject to Gateway inter-user cooldown.
- Multiple phones owned by one authenticated requester are workers for that requester's workload, not separate competing queue users.

### 12.2 Equal initial allocation + adaptive redistribution

- Start by dividing eligible unstarted devices as evenly as practical among ready workers.
- Adapt continuously using readiness, current workload, SMS reply latency, timeouts, send failures and validated result quality. HQ reply arrival time is a major factor; send speed alone is not a valid performance measure.
- An Idle worker can take unstarted work from the shared operation pool, including work initially allocated to another worker.
- Rebalance unstarted work from slow, disconnected or suspended workers. Atomic server leases prevent duplicate assignment.
- Never move an in-flight device to another worker until the original attempt is safely terminal under the 3030 ambiguity policy.

### 12.3 Worker and operation controls

- Provide per-worker Cancel, Move unstarted work to another route/worker, and Cancel entire operation.
- A worker cancellation stops new assignments immediately but cannot recall an SMS already sent.
- Preserve in-flight attempt identity, response window and state; do not send a duplicate query while the original outcome is uncertain.
- If a worker disconnects, redistribute only its unstarted work immediately; retain its in-flight attempt for safe resolution.
- Show worker-specific states and one aggregate operation status/results view.

### 12.4 Two-minute Gateway inter-user cooldown

- The controller enforces a server-authoritative 120-second quiet interval between different authenticated requester accounts' Gateway turns.
- Each SMS attempt has up to 120 seconds to receive its expected reply.
- After a successful final reply, wait 120 seconds before dispatching the next requester account.
- If the final attempt times out, its 120-second response window completes first, followed by a separate 120-second quiet interval.
- Cancellation cannot erase an already-sent attempt; safely resolve it, then enforce the inter-user quiet interval.
- A user's multiple phones form one requester workload; do not multiply cooldown by worker count or treat those phones as separate queue users.
- No Gateway inter-user cooldown is applied to Full local-only mode. The cooldown is not a delay between every device in the same requester's turn.

### 12.5 Shared cache rules

- Latest accepted device results are shared across all clients authorized for that device, regardless of which user or Gateway produced them.
- Store canonical device identity, checked-at and received-at timestamps, source Gateway, job/attempt, parser version and validation status.
- Cache retrieval is separate from fresh checking and must be visibly labelled CACHED/STALE, never FRESH.
- Late results may update cache only when attributable to the original attempt and newer under the acceptance policy. Never misattribute them to a newer request or let older delayed data overwrite a newer accepted daily value.

### 12.6 Automatic Gateway quality suspension and recovery

- Score each worker using configurable rolling samples and minimum evidence thresholds; a single invalid result is not enough to suspend it.
- Compare malformed, incomplete, unparseable or otherwise unusable results and send/receive failures against peer Gateways processing comparable work.
- If one worker repeatedly fails while peers succeed, mark SUSPECT, stop new assignments, then suspend/quarantine when the threshold is met. Cancel its unstarted assignments and freshly redistribute them to healthy workers.
- Preserve any in-flight SMS attempt until safely terminal; never duplicate an uncertain query.
- If all Gateways show similar failures, investigate HQ/carrier/parser/shared-service causes. If one device fails across workers, classify it as device-specific rather than worker failure.
- Re-entry requires a health/recovery check. Do not silently clear ambiguous late-reply quarantine. Audit evidence, suspension, reassignment and recovery.

### 12.7 Implementation and acceptance checklist

- [ ] Implement equal initial allocation and live adaptive redistribution.
- [ ] Implement idle-worker work stealing from the shared unstarted pool.
- [ ] Implement per-worker cancel/move and whole-operation cancellation.
- [ ] Implement server-side requester-turn cooldown and test successful-final-reply and timeout paths.
- [ ] Verify one user's multiple phones are one requester queue turn.
- [ ] Implement shared-cache provenance and late-result ordering/attribution tests.
- [ ] Implement configurable worker quality scoring, suspension, reassignment and recovery tests.
- [ ] Test two/three workers with deliberately delayed HQ replies, invalid results, disconnects and cancellation.
- [ ] Verify Full local-only regression and Full/Gateway-connected Hybrid parity.

These are approved requirements, not completed implementation. Do not mark complete until source changes, CI, controller integration and physical-device tests provide evidence.



## 13. Adaptive Hybrid implementation progress — 22 November 2026

**Status: Source implementation started across the isolated Gateway components; end-to-end validation and release integration remain pending.**

### Implemented in source

- **Cloudflare Gateway controller branch:** server-side requester-turn state, separate 120-second inter-user quiet interval, synchronous expiration of reply windows before a new turn, per-device worker preferences for equal initial allocation, adaptive claims/work stealing by eligible workers, per-worker cancel/move endpoints, invalid-result retry on a different Gateway, rolling quality evidence, temporary suspension and probationary recovery.
- **Cancellation safety:** cancellation after a confirmed SMS_SENT no longer closes the active attempt or starts a local four-minute timer. The original response window remains attached to its attempt. If the reply arrives, it can update the shared cache while the cancelled operation stops; if the response window expires, the attempt is quarantined and the cancelled job is closed.
- **Android Gateway worker branch:** claim response now exposes server dispatch/cooldown state; worker status can explain when another requester's two-minute quiet interval is active. Local cancellation state preserves a sent transaction until its original reply or timeout, and the obsolete new four-minute cancellation timer has been removed from the active path. Legacy persisted cooldown snapshots remain safely respected until their saved deadline expires.
- **Gateway control-console branch:** preview UI now describes equal initial distribution, adaptive work stealing, requester-turn cooldown, shared cache and worker reliability/recovery. It remains explicitly in preview mode and does not fabricate live queue data.

### Still pending — do not mark complete

- [x] Cloudflare Worker CI passed run #150: TypeScript validation, safety/cooldown/adaptive reliability tests, complete D1 schema validation, in-flight cancellation/requester-cooldown/quarantine smoke scenarios, and Worker compilation all succeeded. No deployment or D1 migration was performed.
- [ ] Apply the Cloudflare D1 migration 0002_adaptive_hybrid_reliability.sql to the intended database only after reviewing the migration and confirming the target database. No D1 migration has been applied by this work.
- [ ] Integrate the gateway_ids and per-worker controls into the actual DevMonitor Gateway client and Full Hybrid client screens. The current Android worker is still a claim/state prototype; its real SMS send/receive dispatch remains disabled pending controlled physical 3030 tests.
- [ ] Port and validate equivalent scheduling/reliability behaviour in the FastAPI/PostgreSQL reference controller and OpenAPI contract.
- [ ] Build and test the Android worker and Gateway console; test two and three physical phones, delayed HQ replies, invalid payloads, cancellation, disconnects, cache provenance and recovery.
- [ ] Integrate Gateway-connected Full/Hybrid mode in a separate 5.0 Full development branch. The production Full app and its local-only SMS workflow have deliberately not been changed.
- [ ] Deploy only after CI, D1 migration review, controller integration and physical-device acceptance tests; deployment still requires separate approval.

**Important boundary:** These commits modify isolated development source and documentation only. They do not deploy a Worker, mutate D1 data, enable live SMS transmission, change production Full, or create a release APK. The initial CI failure is recorded honestly; no build or test is marked green until verified.


## 14. Validation update — 22 November 2026

- **Cloudflare Worker adaptive Hybrid controller:** CI validated in run #150 (all nine validation/build steps passed). This validates source compilation and local D1 schema/smoke tests only. The Worker has not been deployed, and migration 0002 has not been applied to the user's D1 database.
- **Android Gateway worker:** the obsolete SQLite test expecting the old four-minute local cooldown was corrected. Android worker, authentication and app unit tests passed, and the debug APK built and uploaded successfully in validation run #8 (artifact 14732571062). The APK is a debug build, not a signed release and not yet physically device-tested. SMS transmission/receiving remains disabled pending controlled 3030 tests. Debug builds do not require release-signing secrets; release builds still do.
- **Gateway console:** UI source is updated as a preview, not yet connected to live queue data or build-validated.
- **Full DevMonitor Android/Windows:** production Full remains untouched. Its local-only SMS behaviour is preserved. Gateway-connected Full/Hybrid integration, worker registration and combined operation UI remain outstanding.
- **Live SMS:** Android Gateway worker SMS transmission/receiving is still disabled pending controlled physical-device tests of 3030 reply timing and ambiguity handling.
- **Release boundary:** no Worker deployment, D1 migration, production app modification, SMS transmission, paid infrastructure or release promotion has occurred.


## 15. Full-app Hybrid activation and Gateway diagnostic update — 24 November 2026

### Agreed Full-app Hybrid user flow

**User-approved requirement — Hybrid Mode only:**

1. The user presses **Enable Hybrid Mode** in DevMonitor Full.
2. Hybrid Mode becomes enabled without requiring the user to manually enter a tenant/workspace ID or preconfigure device grants.
3. The app attempts to reuse or automatically provision the appropriate workspace and device grants.
4. The user returns to the main screen and presses **Start Sending SMS**. That is the complete normal activation flow.
5. If workspace/grant preparation cannot complete before any remote dispatch begins, the default split-Hybrid mode may continue with eligible local-SIM work while remote setup is retried. Once remote dispatch may have started, do not fall back locally in a way that could duplicate requests.
6. Full Gateway handover remains remote-only; it must never silently fall back to this phone's local SIM.

All other controls, modes and established Full-app workflows remain unchanged. This requirement does not authorize redesigning other settings or SMS flows.

### Source changes on the isolated working branch

Branch: `fix/gateway-hybrid-one-step-v354`  
Preserved base: `devmonitor-four-app-v354-preserved-work` (unchanged).

- [x] Hybrid enable no longer blocks on a manually supplied tenant ID or pre-entered device grants; it still requires a valid HTTPS controller URL and an available/non-busy state.
- [x] Added automatic workspace reuse/provisioning and device-grant preparation during activation.
- [x] Start Sending SMS retries workspace/grant preparation when required.
- [x] Added a dispatch-start safety boundary: local fallback is permitted only before remote dispatch may have started, preventing duplicate local sends after an uncertain remote request.
- [x] Full Gateway handover retains strict remote-only behavior.
- [x] Updated Hybrid instructions to explain the Enable Hybrid Mode → main screen → Start Sending SMS flow.
- [x] Gateway worker status updates are persisted and broadcast to the UI; the generic “No operator action has been requested” placeholder was replaced with a neutral waiting-for-status message so a stale placeholder is not presented as a live diagnosis.

### Build #315 — 24 November 2026

Working-branch validation: [GitHub Actions run #315](https://github.com/Busayocode/DevMonitor-Windows/actions/runs/45448616630).

- [x] Android unit tests passed.
- [x] Signed APK builds completed.
- [x] APK signature verification passed.
- [x] Cloudflare controller type-check and checks passed.
- [x] Full DevMonitor, Gateway Edition and standalone Gateway Worker APKs were published in the build release.
- [ ] Gateway Edition startup smoke test did not complete: the GitHub emulator failed to reach Android's `sys.boot_completed` state before timeout. This is an emulator boot/infrastructure failure, not evidence of an application crash; it also means startup has not been verified by that test.
- [ ] Real-device Hybrid activation, workspace provisioning, worker discovery, dispatch and 3030 send/reply acceptance remain outstanding.

### Current release and safety boundary

- Changes and Build #315 are on `fix/gateway-hybrid-one-step-v354` only.
- `devmonitor-four-app-v354-preserved-work` and the protected baseline remain unchanged.
- No merge to the preserved branch or `main` was performed.
- No Cloudflare Worker deployment, D1 migration, production endpoint switch, or live SMS operation was performed.
- Build artifacts and CI success are not equivalent to physical-device acceptance or production release approval.
