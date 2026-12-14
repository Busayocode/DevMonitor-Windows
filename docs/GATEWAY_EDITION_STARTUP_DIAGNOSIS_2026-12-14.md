# Gateway Edition startup diagnosis — 2026-12-14

## Baseline reviewed

- Branch: `feature/device-partner-code-rules-all-apps`
- Prior release: Gateway Edition v372
- Prior source baseline: `3bca5790bc7274fc662765709b21cc56634e6c97`
- The v372 APK was packaged and signed, but its emulator launch test did not run: the Android emulator failed before ADB installation/launch because the runner attempted software emulation without TCG support.

## Source comparison

- Gateway Edition and Full Android use materially identical `MainActivity.onCreate` startup sequencing: optional analytics, guarded external-intent handling, optional ads, guarded billing startup, then Compose content.
- Gateway Edition had one notable app-process startup difference: it registered a custom `GatewayEditionApplication` that manually initialized Firebase and Crashlytics.
- Gateway Edition already has a package-matched `google-services.json`, the Google Services Gradle plugin, Firebase Crashlytics plugin/SDK and manifest collection flag. Those are sufficient for Firebase's standard provider-based default-app initialization; the custom manual initializer was redundant.
- The custom Application registration and class have therefore been removed. The app now relies on the Firebase SDK's standard initialization provider and generated Google Services resources.

## What this establishes — and does not establish

- It removes the only identified custom Firebase code path from before Activity creation and reduces the startup path to the standard Android/Firebase initialization sequence.
- This is a targeted isolation correction, not proof that the manual initializer was the user's observed crash cause.
- Firebase Console Crashlytics activation and actual event delivery are not verified by source inspection or CI string checks. The build verifies package registration and SDK wiring only.
- v373 must pass the signed-release launch instrumentation test on a working emulator or device before startup can be marked runtime-verified.

## Release acceptance

1. Unit and SMS-boundary tests pass.
2. Signed release APK builds with the existing signing certificate and correct package/version.
3. Release instrumentation launches MainActivity and confirms the Firebase default app is configured.
4. Emulator boot failures remain clearly marked NOT VERIFIED; they do not count as a pass and do not block APK compilation/publication.
