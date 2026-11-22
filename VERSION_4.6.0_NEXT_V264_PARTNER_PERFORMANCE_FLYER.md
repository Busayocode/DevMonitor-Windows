# DevMonitor 4.6.0-NEXT v264 — Partner performance flyer sharing

- Applied the earnings share-card flyer visual style to My Partners result sharing.
- Displays partner identity, Trade Code, available cluster/region/territory, and the current Today, MTD, B48, and B96 performance values.
- Does not display earnings tiers or invent/derive performance values.
- Uses 1.5x render density (1620 × 2715) and background-thread image rendering/compression before share-sheet launch.
- Payment logic and existing checker/report data remain unchanged.
- Verification completed: source review and ZIP integrity check. The build script was attempted but stopped before compilation because this environment lacks an ARM-compatible AAPT2. Android compilation and physical-device/WhatsApp testing are still required.
