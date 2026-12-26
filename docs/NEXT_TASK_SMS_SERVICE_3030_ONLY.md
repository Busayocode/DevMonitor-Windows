# DevMonitor SMS 3030-only restriction — next planned task

**Status:** Planned; do not implement as part of the current SMS reconciliation experiment.

## Requirement
Restrict DevMonitor's SMS service destination to **3030 only** across the applicable DevMonitor clients and workflows.

## Scope to inspect when this task begins
- Full Android SMS Checker and Partner Menu SMS operations.
- Any saved/custom SMS destination settings, destination selectors, defaults, retries, recovery paths, and background or hybrid dispatch paths.
- Gateway Worker / backend dispatch configuration where a service destination can be supplied.
- DevMonitor PC SMS-related configuration and UI, if any.
- Imports, migrations, and older saved settings that may contain a different destination.

## Expected behaviour
- 3030 is the only permitted SMS service destination.
- Users must not be able to enter, select, or persist another service number.
- All send, retry, recovery, and dispatch paths must enforce the same restriction, not merely display 3030 in the UI.
- Existing device-code handling, request correlation, and response parsing must remain unchanged except where necessary to enforce the destination restriction.
- Add tests proving that alternate destinations are rejected and cannot reach an SMS send/dispatch call.

## Separation from current experiment
Complete and verify the independent 3030 response reconciliation experiment first. This destination restriction is the next separate task and must not be mixed into the current reconciliation implementation.
