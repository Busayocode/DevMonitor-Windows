# DevMonitor Android v242 — My Partner reference compile fix

Removed the leftover `myPartnerStore.saveCheck(...)` call from the general Partner Summary SMS response path. That store reference became invalid when the My Partner menu/state was removed in v241. Partner Summary still parses and displays the SMS result; only the obsolete history write is removed.

Android `versionCode`: 242. `versionName`: `4.6.0-NEXT`. Payment formulas, report import behavior, notifications, and device observation logic are unchanged.

Validation: source checks and ZIP integrity only. GitHub Actions compilation and device testing remain pending.
