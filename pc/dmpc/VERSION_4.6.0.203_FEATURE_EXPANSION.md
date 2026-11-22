# DevMonitor Windows 4.6.0.203 — Offline Feature Expansion

Baseline: `DevMonitor-Windows-Native-v202-FULL-OFFLINE.zip`
Android reference inspected: `DevMonitor-4.6.0-NEXT-v216-V215-SMS-CHECKER-AGENT-BUTTON-FIX.zip`

## Changes
- SMS Checker now searches locally stored phone results by canonical device code or status.
- Added an explicit `ZERO_DEVICES` status option for cases where the phone workflow reports no assigned devices. This is a status/result state, not an SMS sending action.
- Task grid now supports editing, completion/reopening, and confirmed deletion of the selected task.
- Month-on-Month view includes an up/down/flat trend label and exports the same cutoff-bounded comparison rows to CSV.
- Export Centre adds partner summary CSV (partner, distinct device count, current-month activations, regions).
- `.dmdata` import now checks the package version, upper bounds on collection sizes, and invalid phone result codes/counts before beginning writes.
- Updated Windows assembly and installer version to 4.6.0.203.

## Protected behaviour
- `PaymentRules.cs` is unchanged from v202.
- No payment formulas, thresholds, payment-cycle rules, or Active-input semantics were changed.
- HQ month snapshots remain replace-all and limited to current and immediately previous calendar month.
- Phone results remain offline/local. Windows does not send cellular SMS.
- No live synchronization was introduced or claimed.

## Verification
- ZIP archive integrity checked.
- Project/XAML XML parsed successfully.
- C# delimiters checked for balanced parentheses, braces and brackets.
- A local .NET Windows build was not available in this environment; GitHub Actions must provide final compile/package verification.
