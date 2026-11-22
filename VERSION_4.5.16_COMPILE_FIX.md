# DevMonitor 4.5.16 — Cloud Build Compile Fix

This release is based on DevMonitor 4.5.15 and fixes the Kotlin compilation regressions reported by the cloud build.

Fixes:
- Safe handling of nullable PackageManager signing information.
- Correct Kotlin Pair syntax in the Intelligent Export menu.
- Visual Trends state is declared before its refresh function uses it.
- Visual Trends Canvas no longer calls MaterialTheme from a non-Composable draw scope.
- Replaced the missing AuroraRed reference with the Material error color.
- Corrected Device Monitor payment-card source detection without changing payment rules.
- Safe handling of nullable PaymentEngine dates.
- Safe rendering of nullable payment warnings.

Payment business rules were not intentionally changed in this compile-fix milestone.
