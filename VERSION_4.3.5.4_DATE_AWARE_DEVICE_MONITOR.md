# DevMonitor 4.3.5.4 — Date-Aware Device Monitor

- Extends the live-date guard to Device Monitor historical-bridge lookups.
- Future reference dates are clamped to the real current date before selecting the previous calendar month.
- Device Monitor payment cards now explicitly show the real as-of date.
- Device Monitor continues to use its independent model: current-month SMS Active + previous-calendar-month 21st–month-end historical bridge.
- Sunday qualification is still not used by Device Monitor.
- Loaded Reports payment intelligence remains date-aware and ignores future-dated rows.
- Existing onboarding, SMS, billing, Google/Firebase, Drive backup, reports, agent/location management and other functionality are unchanged.
