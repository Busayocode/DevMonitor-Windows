# DevMonitor Gateway Worker — build 363

Date: 25 November 2026

## Version identity

- Gateway Android versionCode: 363
- Gateway Android versionName: 5.0.0-GATEWAY-WORKER-V363
- Release source archive: DevMonitor-Gateway-Worker-v363-Source.zip

## Corrections

- Distinguishes a definite pre-Android-submission block from a send attempt whose outcome may be uncertain.
- A definite pre-submission block now uses the controller's authenticated `send-failed` transition. The controller accepts this only when the attempt is still in SENDING, the job is SENDING, a send-start record exists, and no Android SMS-sent timestamp has been recorded. It returns the job to retry, terminal failure, or cancellation according to the attempt limit and parent-batch cancellation state.
- The Android client updates its durable local job/attempt state and releases the matching local transaction only after the controller confirms the pre-submission transition.
- Any failure at the actual Android `sendTextMessage` boundary remains conservatively ambiguous and quarantined. Lost callbacks, late replies, and uncertain sends are not converted into retryable pre-send failures.
- Adds an operator-confirmed quarantine recovery control under Settings. It checks for active controller attempts, local in-flight attempts, and pending/uncertain controller result submissions before clearing the local quarantine.
- Uses handset receipt time for incoming 3030 reply correlation rather than the carrier-provided timestamp.
- Restarts an active user-started foreground worker with START_STICKY after process death while preserving an explicit operator pause.
- Keeps the existing one-SMS-at-a-time dispatch, selected-SIM checks, four-minute cancellation safety interval, and no-duplicate-send recovery rules.

## Validation

The Full + Gateway validation workflow runs unit tests for Full, Gateway, worker-core, and shared modules; type-checks/tests/builds the Cloudflare Worker; builds signed APKs; verifies the established signing certificate; and publishes version-labelled APK and source ZIP assets.

A successful workflow run is required before treating this source as a tested release. The source changes alone do not prove runtime behavior on a physical SIM or carrier network.
