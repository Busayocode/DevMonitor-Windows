# DevMonitor 4.3.5.6 — Live Payment SMS Override

- Payment cycle remains based on the real current date and ignores future-dated imported rows.
- Device Monitor can use the normalized Loaded Reports current-cycle total as a seed through today.
- The exact imported value for today is identified separately.
- A successful SMS result received today with `Todays SIMReg Count` replaces the imported value for today.
- Example: Loaded Reports has 14 for Sep 21 and future Sep 22–23 rows; Device Monitor shows 14 before today's SMS check. If the Sep 21 SMS returns `Todays SIMReg Count: 0`, Device Monitor immediately uses 0 for Sep 21 instead of the imported 14.
- Previous-month historical bridge remains reference-only and does not advance the current cycle.
- Future report dates never advance the current payment cycle.
- Existing onboarding, SMS, billing, ads, Drive backup, agent/location management, Device Monitor, and Loaded Reports functionality are preserved.

Build on Android Code Studio with:
`sh ./gradlew :app:assembleDebug`
