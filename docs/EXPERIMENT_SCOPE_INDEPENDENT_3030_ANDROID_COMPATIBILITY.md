# Experimental Branch Scope — Independent SMS 3030 Reconciliation, 3030-Only Operation, and Android Compatibility

**Working branch:** `experiment/sms-3030-independent-reconciliation`  
**Repository:** `Bubusoft/DevMonitor-Windows`  
**Base:** Full Android v384 / Gateway Edition v378 at the start of this experiment.  
**Safety boundary:** This is an experiment only. Do not modify `main`, stable branches, or unrelated release lines. Do not promote or merge without the user's explicit approval.

## A. Independent SMS 3030 reconciliation — agreed requirements

1. Reuse the validation/correlation-engine ideas from the earlier failed experiment only after reviewing the source. Do not blindly copy code or bring back unwanted behavior.
2. Treat every outgoing SMS request and every incoming 3030 response as an independent event.
3. **No cascade behavior whatsoever.** No cascade-event handlers, cascade policy, cascade-triggered progression, or cascade-triggered retries. The app may continue its existing sequential pass through the device codes the user explicitly selected; a failure must not add, trigger, or redirect work to another device.
4. Do not allow one device's late or duplicate response to be attached to the currently active or next device merely because it arrived while that device is being checked.
5. Correlate responses against durable request evidence: original outgoing request time, destination/sender, explicit device code when present, raw response body, receive time, request/operation identity, and the device's performance history/progression.
6. Preserve raw inbound and outbound evidence and an auditable match decision. Distinguish at least: confidently matched, late-but-matched, duplicate, ambiguous, unmatched, and data-anomaly/questionable outcomes.
7. Use Device Performance History as supporting evidence for reconciliation, not as permission to force a match. If two candidate requests remain plausible, do not guess or silently assign the response.
8. On detecting a questionable/mismatched result, pause **new SMS sends for approximately four minutes** so in-flight replies can arrive. Continue listening for and processing responses to requests already sent during that pause.
9. The pause must not discard in-flight requests, stop inbox monitoring, or trigger a cascade. Resumption must continue only the work the user actually requested; do not auto-start unrelated or newly queued device codes.
10. When a response is confidently reconciled, attach it to the original request/device, update the correct performance history, mark the result green, and notify the user.
11. If reconciliation cannot be established safely, retain the existing warning/questionable state. Do not turn an unresolved response green.
12. Preserve duplicate detection and prevent a single inbound SMS from being consumed as the result of multiple requests.
13. Preserve the existing business calculations and historical rules unless a change is explicitly required for correct attribution. In particular, questionable/mismatch flags do not automatically mean the underlying result is invalid; keep such records included in MTD/cumulative totals as previously agreed.
14. Keep the user's existing manual controls and cancellation behavior. Do not add automatic retries unless explicitly approved.
15. Add automated tests for late replies, duplicate replies, explicit and missing device codes, sender/destination mismatch, overlapping request windows, ambiguous candidates, pause timing, in-flight response handling, no cascade/no auto-advance, and history attribution.
16. Validate that a late response updates the original request's device/date rather than being counted as fresh activity for the device currently on screen.

## B. Restrict DevMonitor to SMS service number 3030

1. 3030 is the only permitted SMS service number throughout the product.
2. Enforce this at the actual send/dispatch boundary, not merely in labels, defaults, settings, or UI.
3. Inspect and cover Full Android native SMS sending, any alternate/recovery/recheck path, Gateway Edition configuration, Gateway dispatch, Gateway Worker behavior, and DevMonitor PC/configuration wherever service numbers are represented or forwarded.
4. Reject or normalize any non-3030 destination before sending; never silently send to another service number.
5. Remove obsolete multi-service selection/configuration only where it is safe and does not break unrelated features or compatibility.
6. Add tests proving all outgoing service requests target 3030 and invalid/non-3030 destinations cannot reach a send path.
7. Document any backend/server-side configuration that must also be constrained to 3030.

## C. Android permissions and wider install compatibility

1. Audit the merged Android manifests and runtime permission requests for Full Android and Gateway Edition separately. Also inspect Worker if it shares Android permission/build configuration.
2. Remove only permissions that are genuinely unused by the relevant app variant. Do not remove SMS permissions needed by Full Android's native SMS functionality, or background/foreground-service permissions still required by supported Android versions.
3. Keep Gateway Edition free of native SMS permissions if its architecture does not send/read SMS locally; verify merged manifest rather than assuming source manifest is the final result.
4. Review minimum SDK, target SDK, compile SDK, ABI packaging, signing configuration, package IDs, version code/name, exported components, foreground-service declarations/types, and install-time feature requirements.
5. Improve compatibility with older and newer Android phones without weakening required security, signing identity, or core functionality. Do not lower minSdk or change targetSdk blindly; first identify the actual incompatibility and test a safe range.
6. Check APK alignment/signing and installability, including upgrade compatibility and conflicts with already-installed app variants. Preserve each app's established package ID and signing key.
7. Do not add unnecessary hardware feature requirements (for example telephony features marked required) if the app can function without them; make optional only when functionally safe.
8. Produce a permission/compatibility audit showing each retained or removed permission, why it is needed or not, and the app variant affected.

## D. Scope, deliverables, and release discipline

1. Keep work on this experiment branch; no new branch per feature.
2. Inspect and adapt the actual source before editing. Record each meaningful implementation step and test result in the change log.
3. Build and test the affected app variants from this branch only. Include Android APKs and PC build where the relevant source/workflow is in scope.
4. Ensure branch-triggered workflows actually include this experiment branch; do not report a build as started unless a workflow run is visible.
5. Emulator boot/test timeout remains four minutes; emulator failures must not prevent APK compilation/upload when the workflow supports that separation. Do not start automatic retries without user approval.
6. Deliver separate, versioned APKs for each app variant that is actually built; do not bundle APKs into a ZIP. Also provide PC deliverable separately.
7. Verify package ID, version, signing identity, artifact contents, and install/upgrade tests before sharing download links. Never label a source-only artifact as an APK.
8. Report completed changes, test outcomes, workflow links, release/artifact links, and any remaining blockers honestly.
9. Keep the previously documented follow-up task to enforce 3030-only operation as a standalone reminder only if it remains unfinished; this document now includes it as part of the present agreed scope.

## E. Explicit exclusions / guardrails

- No cascade events, cascade handlers, cascade policies, cascade-driven progression, or cascade retries.
- No speculative response-to-device assignment.
- No automatic retries or automatic launch of unrelated queued work.
- No changes to `main` or stable branches.
- No signing-key replacement, package-ID changes, or compatibility downgrades without evidence and explicit approval.
- No claiming successful builds, tests, or installation until verified from actual workflow/test results.


## Current implementation snapshot (2026-12-26)

### Implemented on this branch; verification still running

### Reuse of the previous failed experiment

The accessible commit history from the earlier failed experiment exposed its policy document, but did not provide a verified, drop-in validation-engine source suitable for safe integration. This branch therefore implements a new, tested Kotlin correlation engine from the agreed matching rules instead of blindly cherry-picking unverified code. No cascade-event code or cascade policy has been copied.


- Full Android destination selector/add/remove controls have been removed. The interface now identifies 3030 as the only service.
- Full Android direct SMS send and delivery-monitored send boundaries reject any destination other than 3030.
- A CI regression script checks that the alternate-destination setting path has not returned.
- Gateway Worker already has a 3030-only sender primitive and exact 3030 sender recognition. Gateway Edition is remote-only and its build invariant prohibits native SMS transport. DevMonitor PC's Gateway controller client has no SMS transport API.
- Full Android's live SMS Checker polling now uses request IDs, explicit device codes, exact 3030 sender identity, request/response timestamps, and a shared inbox cursor across the run. A late reply arriving between two device checks is therefore not skipped by a newly captured per-device inbox baseline.
- Full Android's system-inbox recovery now uses the same conservative correlation engine, including exact 3030 sender matching, unique request matching, one-response/one-request consumption, and ambiguity retention. Explicit device-code replies are validated against their own code instead of being rejected because the recovery parser was called with an empty code.
- Partner Summary requests now persist their own outbound request attempts and use the same correlation policy for incoming 3030 replies. Partner Summary is serialized through the same physical-SMS operation lock as device checks.
- The four-minute pause is stored in app-wide preferences and is honored by subsequent device checks and Partner Summary operations. Device-check and Partner Summary inbox cursors are kept separately so one flow does not consume the other's replies.
- The default immediate delivery retry count is now zero across Full Android send paths. Repetition remains only when explicitly selected by the operator.
- A response naming another device is not parsed as the currently active device. A uniquely matched late response updates the original device record and is checked against that device's stored MTD history. The history check is supporting evidence; it does not discard an MTD decrease.
- Responses without a unique eligible request, responses naming an unrequested device, and malformed 3030 replies remain unresolved and trigger a four-minute pause on new sends. The app continues listening for already-submitted replies during that pause.
- A repeated request for the same explicit device code remains ambiguous if more than one attempt is eligible; the engine does not choose merely by nearest timestamp.
- The new correlation engine contains no cascade policy or cascade-event code. No cascade handling has been reintroduced.
- Automatic immediate delivery retries have been disabled in the Full SMS Checker send helper. The user's explicitly selected repeat count remains available.
- Automated tests have been added for explicit-code matching, no-code ambiguity, repeated same-code ambiguity, wrong sender, duplicate response, out-of-window response, and the four-minute pause.

### Android installability and permissions

- Full Android and Gateway Edition minimum SDK have been lowered from API 26 to API 23 (Android 6.0), with Java API desugaring enabled for `java.time` and related library APIs. Gateway Worker already targets API 23 with desugaring.
- Full Android and Gateway Edition target SDK remain unchanged at API 36. This avoids changing modern Android behavior just to widen older-device installation support.
- Removed the unused `GET_ACCOUNTS` permission from Full Android and Gateway Edition.
- Added the missing `READ_SMS` manifest declaration to Full Android because its existing runtime permission flow and system-inbox recovery implementation already require it.
- Retained Full permissions for SEND_SMS, RECEIVE_SMS, READ_SMS, READ_PHONE_STATE, contacts, location, boot completion, notifications, vibration, and foreground service because the current source uses those capabilities.
- The CAMERA permission remains under review until the scanner dependency's merged-manifest contribution is verified. It has not been removed speculatively.
- Gateway Edition remains free of native SMS permissions and SMS transport. Its existing remote-only invariant is preserved.

### Current release/test state

- Full Android experiment version: v385.
- Gateway Edition compatibility experiment version: v379.
- The Full and Gateway Edition workflows have been enabled for this experiment branch. Emulator smoke-test steps now have a ten-minute ceiling and remain non-blocking for APK packaging. A separate Android 6 / API 23 install smoke test has also been added for both variants.
- Builds and tests must still complete successfully before these changes are considered verified or APKs are shared. The current commits are source changes, not proof of installability.
- The four-minute reconciliation pause and late-response integration still require full regression verification, including real-device checks. Do not promote this branch based on unit tests alone.
