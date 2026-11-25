# DevMonitor Gateway Worker — build 363

Date: 25 November 2026

## Scope

This release corrects Gateway SMS channel safety and recovery. The Gateway Android module is versionCode 363 and versionName 5.0.0-GATEWAY-WORKER-V363.

## Changes

- Distinguishes a definite pre-Android-submission block from a send attempt whose outcome may be uncertain.
- Definite pre-send blocks request controller-confirmed cancellation. The local channel is released only when the controller explicitly returns CANCELLED_BEFORE_SEND. Any missing, failed, or uncertain cancellation response remains quarantined.
- Exceptions thrown at the Android SMS submission boundary remain conservatively quarantined because the outcome cannot safely be assumed.
- Adds an operator-confirmed quarantine recovery control under Settings. It requires confirmation that the 3030 inbox was reviewed and drained, then independently checks the controller for an active attempt, local in-flight attempts, and pending or uncertain controller result submissions before clearing the gate.
- Uses handset receipt time for incoming 3030 reply correlation rather than the carrier-provided timestamp.
- Restarts an active user-started foreground worker with START_STICKY after process death while preserving an explicit operator pause.
- Keeps the existing one-SMS-at-a-time dispatch, selected-SIM checks, four-minute cancellation safety interval, and no-duplicate-send recovery rules.

## Validation

The repository's Full + Gateway validation workflow runs the unit-test suites for Full, Gateway, worker-core, and shared modules; builds signed APKs; verifies the established signing certificate; and publishes version-labelled APK and source ZIP assets.

A successful workflow run is required before treating this source as a tested release. The source changes alone do not prove runtime behavior on a physical SIM or carrier network.
