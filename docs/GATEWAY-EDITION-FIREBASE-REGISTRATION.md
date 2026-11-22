# Gateway Edition Firebase registration — required before account testing

The separate Gateway Edition target uses Android package:

`com.aziitech.devmonitor.gatewayedition`

It must be registered as its own Android app in the existing Firebase project `fieldpulse-b3eb3`. Do not reuse or rename the worker app's package, and do not replace the Full app's Firebase registration.

## Firebase Console steps

1. Open Firebase Console and select project `fieldpulse-b3eb3`.
2. Open Project settings → Your apps → Add app → Android.
3. Enter package name exactly: `com.aziitech.devmonitor.gatewayedition`.
4. Add the established DevMonitor release signing SHA-1 fingerprint:

   `8A:C3:1B:96:52:7D:F8:96:83:D5:84:A6:D5:99:10:0D:88:5D:F5:36`

5. Register the app and download its `google-services.json`.
6. Add that file at `gateway-edition-app/google-services.json` on the active working branch.
7. Keep Google as an enabled Firebase Authentication provider. The existing project Web OAuth client remains the server client ID used by Google Sign-In.

The release fingerprint above was verified from the existing signed DevMonitor Full and Standalone Gateway release APKs. Do not create a new signing key.

## Registration completed

The supplied `google-services.json` confirms the Gateway Edition package is registered with Firebase and has its own Android OAuth client for the established release SHA-1. The Gateway Edition's manual Firebase initialisation uses app ID `1:276884313547:android:d9fb924e6fecb10c04d24e`; the project ID, API key, storage bucket and existing Web OAuth client remain shared with the Fieldpulse project. The module uses explicit `FirebaseOptions`, so it does not need to apply the Google Services Gradle plugin or add a second generated Firebase configuration path.

Do not distribute the Gateway Edition as a usable account-connected release before this registration and a physical-device sign-in test succeed. The source build also performs an APK manifest/DEX check to ensure the Gateway Edition has no native SMS send/receive permission or API.

## Separate monetization registration before distribution

The Gateway Edition is a separate Play Store package, so its monetization configuration must also be registered for that package rather than assuming the Full app's registrations automatically cover it:

- Register a separate Gateway Edition app in AdMob and create its own app ID and ad-unit IDs. Update the `ADMOB_APP_ID`, banner, interstitial and rewarded fields in `gateway-edition-app/build.gradle.kts`.
- Create the matching remove-ads monthly/yearly products for the Gateway Edition app in Play Console (the existing product IDs may be reused as names only if they are created separately under this app's package).
- The current values copied from Full are temporary CI defaults, not confirmation that Gateway Edition ads or billing are ready for public distribution.
