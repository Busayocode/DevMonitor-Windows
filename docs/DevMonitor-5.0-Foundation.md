# DevMonitor 5.0 — Project Foundation

**Status:** Foundation approved; implementation is in progress across isolated development branches, with physical acceptance and production deployment pending  
**Strategic direction:** Two editions, one unified DevMonitor ecosystem.

## 1. Central decision

DevMonitor 5.0 will offer two alternative editions. Each user chooses which edition to install and use. Users are not expected to install both editions on the same Android phone.

### DevMonitor Full

The existing edition, retaining native SMS capabilities:

- Sends SMS queries directly to 3030.
- Receives and processes SMS responses.
- Retains the existing SMS Checker workflow.
- Continues to support established reporting, history, MOM, Conversion, Google Drive and other existing features.

### DevMonitor Gateway

A second edition intended for users whose Android devices cannot successfully install or grant the required native SMS permissions:

- Does not declare or use native SMS sending or receiving permissions.
- Connects to DevMonitor Gateway infrastructure over the internet.
- Requests SMS checks through available dedicated gateway phones.
- Receives processed results from the gateway.
- Retains the essential DevMonitor reporting and management capabilities.

The Gateway edition is not a stripped-down application. It should offer the same core business functionality as Full edition, using a different SMS transport.

## 2. Shared application foundation

Both editions should use one shared application codebase wherever practical. Preserve:

- Device Monitor and My Partners.
- SMS Checker and its daily historical records.
- Loaded Reports and Online Company Reports.
- MOM and Conversion.
- Google Drive backup and synchronization.
- Existing payment calculations and established business rules.
- Existing user interface conventions and reporting tables.

The two editions should be separate Android build flavours/release targets, with distinct application IDs where needed for release management. They are user-selected alternatives, not companion apps.

## 3. Multi-phone gateway infrastructure

DevMonitor 5.0 will introduce a central gateway controller capable of coordinating multiple dedicated Android gateway phones.

The system should:

1. Register and monitor available gateway phones.
2. Distribute SMS requests among available phones according to availability and workload.
3. Prevent duplicate device queries and response confusion.
4. Maintain persistent queues and request histories.
5. Collect and consolidate responses.
6. Recover or safely reassign unfinished requests when a gateway disconnects.
7. Return results only to the correct authenticated DevMonitor user.

Gateway capacity should expand by adding more gateway phones.

## 4. Security and reliability

- Authenticate every gateway phone and DevMonitor client.
- Isolate each user's requests and results.
- Encrypt client/controller/gateway communications.
- Use unique request identifiers, idempotency and duplicate protection.
- Preserve the existing daily SMS history rules.
- Provide gateway availability and processing status.
- Prevent interrupted operations from corrupting saved results.
- Minimize stored personal and operational data.

## 5. Development strategy

Development should proceed on separate experimental branches.

- Preserve the existing Full edition as the working reference.
- Build Gateway edition without disturbing Full edition SMS functionality.
- Develop the gateway controller independently.
- Test with two or three existing working Android phones.
- Verify parallel processing, request correlation, retries, duplicate handling and recovery.
- Test Gateway edition installation and permissions on affected devices.
- Promote only tested changes after explicit approval.

No changes to the existing production application or main branch are authorized merely by approving this project direction.

## 6. Technical qualification

The Gateway edition should eliminate native SMS permission requirements from ordinary client installations. Dedicated gateway phones will still require the appropriate SMS permissions and Android installer authorization. Removing SMS permissions may improve installation accessibility, but cannot guarantee that Play Protect will never flag an application for another reason.

## 7. Definition of success

DevMonitor 5.0 should:

1. Preserve the dependable direct-SMS experience of DevMonitor Full.
2. Make DevMonitor Gateway installable on a wider range of Android devices without native SMS permissions.
3. Allow SMS Checker capacity to grow by adding gateway phones rather than requiring every user's phone to perform SMS operations.

**Guiding principle:** One DevMonitor ecosystem, two user-selected installation editions, and scalable SMS infrastructure.

## 8. Dedicated gateway phone availability

A phone that contributes SMS capacity to the shared Gateway pool must be explicitly enabled by its owner and must expose its operating state. While the gateway worker is available or processing an assigned request, the Android app will use a compliant foreground service and an ongoing notification with clear status and Pause/Resume/Stop controls. It must persist job/attempt state and recover safely after permitted interruptions.

For dedicated gateway phones, the app will check Android battery-optimisation status and explain the effect of Doze/standby. Where legally and distribution-policy eligible, the operator may be guided through the system exemption prompt; otherwise the app will open the general system settings and provide manufacturer-specific instructions. This is a user-controlled setup step, not a hidden permission or a guarantee of uninterrupted execution.

Ordinary Gateway Edition clients do not need battery-optimisation exemption. They submit requests and receive results; they are not expected to remain continuously active as workers.

Foreground-service type selection, Android 14+ permissions, newer Android boot/start restrictions and distribution-policy eligibility must be verified against the final merged manifest and release target before implementation is considered complete. A force-stopped app, revoked permission, OEM task killer or lost network may still interrupt a gateway; durable leases, idempotency and recovery remain mandatory.


## 9. Implementation status update — 15 November 2026

The original “implementation not yet started” status above is superseded. Gateway implementation has started on isolated development branches; the project is still not release-ready.

- Phase 1 source/protocol audit is documented against the v340 Android source snapshot. The supplied real 3030 reply evidence confirms that the reply body does not echo the queried device or partner code. A timed-out phone therefore has an ambiguous SMS channel and must be quarantined; late/unsolicited replies must not be attached to the next job.
- Phase 2B has an isolated Kotlin reference scheduler with smoke tests for daily cache, idempotency, leases, ambiguity quarantine, personal-gateway priority and fair scheduling. It is not integrated into either release edition.
- Phase 3 has PostgreSQL migrations V001–V013, an OpenAPI contract and a reference FastAPI controller service. The controller CI validation is recorded as passing in workflow run #43511984083. It is source/CI validated, not deployed; cross-process, restart-recovery and live identity tests remain outstanding.
- The separate Android authentication/client prototype lives on `devmonitor-5.0-gateway-android-download`. Its GitHub Actions run #43681725883 succeeded on 15 November 2026, including Firebase package-config verification, unit tests, APK build and artifact upload. This is not the dedicated SMS worker.
- The detailed, current checklist is `docs/DevMonitor-5.0-Master-Development-Sheet.md`.

The Full edition and main branch remain outside this work. No SMS was sent by the CI build, no controller has been deployed, and no paid infrastructure has been provisioned.


## 10. Approved multi-worker execution and Gateway reliability design — 22 November 2026

The following operating model is approved for the DevMonitor 5.0 design. This is a requirements/specification update; it does not mean the scheduler, Android worker, controller, or UI has been implemented or deployed.

### 10.1 Full, Gateway and Hybrid execution

- **Full local-only:** the existing Full edition continues to send directly to 3030. It is not subject to the Gateway inter-user cooldown or shared Gateway queue.
- **Gateway-connected Full:** when Full uses Gateway in Gateway or Hybrid mode, it follows the same server-authoritative queue, worker assignment, cancellation, cache and reliability rules as Gateway edition.
- **Hybrid:** one operation is distributed across the user's local Full phone and all eligible paired Gateway workers. It has one operation ID, one combined progress/result view and one device-level ownership ledger.
- Multiple phones belonging to the same authenticated requester are workers for one requester's workload, not separate competing queue users. Personal Gateway ownership and shared-pool participation remain explicit and server-enforced.

### 10.2 Initial equal allocation plus adaptive redistribution

Use both allocation strategies as one adaptive policy:

1. At operation start, divide the eligible unstarted device list as evenly as practical among the workers currently eligible and ready.
2. During execution, adapt assignments using live availability, outstanding work, response/timeout history, send failures and validated result quality. SMS reply arrival time is a major execution factor; raw send speed alone must not be treated as worker performance.
3. When a worker becomes Idle, it may immediately claim unstarted work from the shared operation pool, including work initially allocated to another worker.
4. Rebalance remaining unstarted work when a worker becomes slow, unavailable or suspended. Do not move an in-flight device.
5. Never assign the same device to two workers within the same operation. Server-side atomic claims/leases are authoritative.

### 10.3 Per-worker and whole-operation controls

- The user can independently cancel a worker's remaining work, move its unstarted work to another route/worker, or cancel the entire operation.
- A worker cancellation stops new claims immediately. If an SMS has already been sent, the physical transaction cannot be recalled; keep it attached to its original attempt until safely resolved or timed out.
- Unstarted devices can be reassigned immediately. An in-flight or uncertain device can be reassigned only after the controller's safe terminal/ambiguity policy permits it.
- A worker disconnect or loss of readiness stops new assignments. Its unstarted work is redistributed; its in-flight attempt remains protected.
- The client shows worker-level state and one combined operation progress, without presenting cached values as newly completed checks.

### 10.4 Shared Gateway user-turn cooldown

The controller, not a client-side timer, enforces a two-minute quiet interval between different authenticated requester accounts' Gateway turns:

- Each SMS attempt has up to 120 seconds for its expected reply.
- When a requester's turn ends after a successful final reply, wait 120 seconds before dispatching the next requester's work.
- If the final outstanding request reaches its 120-second response timeout, allow that response window to finish, then wait a further 120 seconds before dispatching the next requester's work.
- The same two-minute post-turn quiet interval applies after a successful final response; it is not skipped because the reply arrived early.
- A cancelled turn does not erase an SMS already sent. Resolve the in-flight attempt/response window safely, then apply the inter-user quiet interval before the next account is dispatched.
- Multiple phones serving the same authenticated requester are one requester turn, not separate queue users. The inter-user cooldown must not be multiplied by the number of that user's phones.
- Do not apply this shared inter-user cooldown to Full local-only operations. Any separate per-phone SMS serialization/correlation safeguards still apply.

The 120-second response window and 120-second quiet interval are separate intervals. The quiet interval is server-authoritative and applies between requester accounts, not as an arbitrary delay between every device handled by the same requester.

### 10.5 Shared cache and result provenance

- Maintain the latest accepted result per canonical device and business date in the shared Gateway data service, subject to the user's device authorization.
- Any authorized user may read the latest available result for an entitled device, regardless of which user or Gateway originally produced it.
- Every cache value retains checked-at and received-at timestamps, source gateway, source job/attempt, parser version and validation status.
- A cached value is available immediately but is labelled CACHED/STALE as appropriate; it is never presented as a fresh reply to a new operation.
- A late response may update the shared cache only when its original attempt can be safely identified and it passes freshness/ordering rules. It must never be attributed to a newer request merely because that request is active.
- An older delayed response cannot overwrite a newer accepted daily value.

### 10.6 Gateway result-quality monitoring and automatic recovery

- The controller continuously evaluates per-Gateway quality using a configurable rolling sample and minimum evidence threshold. Signals include malformed/unparseable replies, invalid field combinations, incomplete payloads, repeated send/receive failures and timeouts.
- Compare a Gateway's outcomes with other eligible Gateways and the broader service/device context. One bad result is not sufficient to suspend a worker.
- If one Gateway repeatedly produces invalid/unusable results while peer Gateways successfully process comparable requests, automatically mark it SUSPECT, stop new assignments, and then SUSPENDED/QUARANTINED when the configured evidence threshold is met.
- Cancel/revoke its unstarted assignments and redistribute those devices freshly to healthy workers. Preserve the original attempt history and never duplicate an SMS that may already have been sent.
- If all Gateways show the same failure pattern, do not blame one worker; classify the event as a possible HQ, carrier, parser or shared-service issue and apply system-wide safeguards.
- Device-specific failures must be distinguished from Gateway-specific failures. A single device that fails across workers should not cause every worker to be suspended.
- A suspended Gateway receives no new jobs until it passes an explicit health/recovery check. Automatic re-entry is permitted only after the health policy verifies recovery; ambiguous late-reply quarantine remains governed by the separate 3030 correlation safety rule and must not be silently cleared.
- Record the evidence, status transitions, cancelled assignments, reassignment decisions and recovery checks in the audit log.

### 10.7 Preserved hard safety constraints

- One unresolved/ambiguous 3030 SMS transaction per physical phone/SIM unless future reply-format evidence proves safe correlation.
- Replies do not echo the queried device/partner code in the audited real-world format; never attach an uncorrelated late/unsolicited reply to the next job.
- A worker's invalid result must not be confused with a valid cached result from another worker.
- Tenant/device authorization is checked on every job and cache read/write.
- Existing Full local-only SMS behaviour, payment/MOM calculations, Google Drive integration and established business rules remain unchanged.
- This approval changes the specification only. Implementation, schema migrations, deployment, production SMS activity and release promotion require their own controlled steps and evidence.


## 11. Full-app Hybrid one-step activation and validation record — 24 November 2026

### Approved user interaction

For DevMonitor Full Hybrid Mode only:

1. Press **Enable Hybrid Mode**.
2. Return to the main screen.
3. Press **Start Sending SMS**.

The app, not the user, should attempt workspace reuse/provisioning and device-grant preparation. A manually entered tenant/workspace ID or preconfigured device grants are not prerequisites to enabling Hybrid Mode. Other controls and modes remain as they are.

### Dispatch safety

- Split-Hybrid may use the local route if workspace/grant preparation fails before remote dispatch has started; remote setup can be retried.
- Once remote dispatch may have started, do not fall back locally for the same work because the remote outcome may be uncertain and duplicate SMS requests must be prevented.
- Full Gateway handover is remote-only and never silently falls back to local SIM sending.
- These rules apply to Hybrid/Gateway routing only and do not authorize changes to Full local-only behavior or unrelated business features.

### Gateway worker diagnostics

Worker service status changes are now persisted and broadcast to the UI. The generic initial “No operator action has been requested” message was replaced with a neutral waiting-for-status message. The intended diagnostic contract is to display actual service/controller status, not stale placeholder text. Queue entries alone do not establish that a worker successfully claimed or dispatched a job.

### Build #315 evidence and limits

On `fix/gateway-hybrid-one-step-v354`, Build #315 passed Android unit tests, signed APK builds, APK signature verification and Cloudflare controller checks. Full DevMonitor, Gateway Edition and standalone Gateway Worker APKs were published.

The Gateway Edition startup smoke test timed out because the GitHub emulator did not reach `sys.boot_completed`. This is an emulator boot failure, not proof of an app crash; startup remains unverified by that test. Physical-device Hybrid activation, live workspace/grant provisioning, worker dispatch and a controlled 3030 send/reply round trip remain outstanding.

No production Worker deployment, D1 migration, merge to the preserved v354 branch or merge to `main` was performed. Build/CI validation is not physical-device acceptance.
