## 2026-12-20 — Gateway Worker backend registration validation requirement

- Added a mandatory Worker requirement: backend registration status is authoritative on fresh installation and every fresh app opening; a saved local flag must never bypass verification.
- Defined the three distinct UI outcomes: **Gateway Registered** only after a valid backend confirmation; **Not Registered** with **Register Gateway** after authoritative deletion/revocation; and **Unable to Verify Registration** with **Retry** for network, timeout, or invalid-response failures.
- Gateway services, registered heartbeat, polling, and task assignment must remain disabled until backend validation succeeds. A confirmed deleted registration must invalidate stale local state and must not be silently recreated.
- Explicitly covered the factory-reset case: an installed Worker whose backend registration was removed must detect the deletion on its next fresh opening.
- Updated the master worksheet with lifecycle, safeguards, test cases, and implementation/build checklist.
- Repository inspection on `main` found Full app source under `app/` and Gateway Edition source under `gateway-edition-app/`, but no separate Gateway Worker module/source ZIP/build target. The existing Android workflow targets `com.aziitech.simregmonitor` (Full app), so it cannot safely be used to produce a Gateway Worker APK.
- Status: **documentation committed; Worker source implementation and APK build blocked pending restoration of the actual Worker source and build configuration.** No Worker APK was built, and no other app is being passed off as the Worker.
