# DevMonitor PC Gateway connection setup

The Windows PC client now has a Gateway Workspace page and an authenticated controller transport. The PC never sends SMS directly. It submits tenant-authorised jobs to the controller; Android Gateway worker phones perform the 3030 SMS send/receive operation.

## One-time Google OAuth configuration

The PC sign-in uses Google OAuth's installed Desktop-app flow with PKCE, then exchanges the Google ID token for a Firebase ID token. No Google client secret is embedded or stored.

1. Open Google Cloud Console for Firebase project `fieldpulse-b3eb3`.
2. Go to **APIs & Services → Credentials → Create credentials → OAuth client ID**.
3. Select **Desktop app** and create the client.
4. Copy the Desktop client ID (the value ending in `.apps.googleusercontent.com`).
5. In DevMonitor PC, open **Gateway Workspace**, paste the client ID, and choose **Sign in with Google**.
6. The PC stores only the Firebase refresh token, encrypted using Windows DPAPI for the current Windows user. The short-lived Firebase ID token is refreshed when needed. Signing out clears the saved encrypted refresh token.

The Firebase Google sign-in provider must remain enabled for this project. Do not use an Android OAuth client ID or the existing web client ID in the Desktop client field.

## Using the workspace

1. Sign in with the Google account that owns or has been added to the Gateway workspace.
2. Create a workspace if the account does not already belong to one.
3. Select the workspace and refresh the Gateway worker list.
4. Select devices from the PC's saved device list and explicitly grant them to the workspace.
5. Select an eligible worker, or leave automatic selection enabled.
6. Queue selected checks. The page refreshes the controller batch status while it is active.
7. Cancellation is sent to the controller. A job already sent by a worker remains subject to the shared four-minute safety cooldown.

The controller independently enforces Firebase identity, tenant membership, device grants, worker ownership or explicit pool opt-in, worker readiness, job leases, and result correlation. The PC does not receive worker credentials.

## Current limitations

- The desktop OAuth client ID must be created in Google Cloud Console and entered locally before first sign-in.
- This first PC Gateway workspace exposes tenant selection, worker readiness, device grants, batch submission, status and cancellation. Device result values/history and the rest of the full Gateway Edition UI still need completion.
- The controller endpoint is the existing configured endpoint; this work does not deploy or modify Cloudflare.
- The PC's existing offline functions and Android↔PC LAN pairing remain separate and available.

The Firebase Web API key used for the Identity Toolkit and Secure Token REST calls is a public project identifier, not an account credential. If that key has an Android-only application restriction, create/use a Firebase-compatible key that permits the Identity Toolkit and Secure Token APIs for the desktop client; do not add a browser referrer restriction to a native Windows executable. The Firebase ID and refresh tokens remain protected separately by Windows DPAPI.
