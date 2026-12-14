## v214 — Android analytics and sync bridge alignment
- Advanced the Windows build and installer identity to 4.6.0.214.
- Preserved opt-in local-only desktop analytics and the existing encrypted Phone/PC bridge with extended operational records and deletion tombstones.
- No telemetry upload was added; diagnostics remain on the user's PC unless they choose to share the local log.
- Payment rules and HQ monthly snapshot handling remain unchanged.

# DevMonitor Windows Native v206 — Android parity workflows

This build continues from v182 and adds persistent operational features aligned with the Android application: Tasks & Follow-ups, Notes, Device Activity Timeline, Notifications/Inbox, management-oriented Agents & Partners reporting, and a local CSV Export Centre.

The payment engine and two-month HQ snapshot architecture are unchanged. The new operational tables are local SQLite tables and do not alter HQ calculations.

## v183 changes
- Persistent Tasks & Follow-ups with due date, priority and completion state.
- Persistent Notes with pinning.
- Device Activity Timeline combining current-month HQ observations with linked tasks/notes.
- Local Notifications/Inbox with unread counts and import/workflow alerts.
- Agents & Partners management view based on imported HQ hierarchy.
- CSV Export Centre for devices, monitor data, current month and operations.
- Dashboard quick actions and operational counts.

# DevMonitor — Native Windows Edition (source v181)

This project is a **real Windows desktop application** rebuilt from the supplied
DevMonitor Android v181 source. It does not use a web renderer, Vite, React,
Electron, or a browser window.

## What is carried over

- Dashboard / control-centre workflow
- SMS Checker desktop/sync boundary
- My Devices working set
- HQ/SIMReg Excel import
- Current + previous calendar month HQ storage
- Replace-All authoritative monthly snapshots
- Out-of-order month import
- Older coverage rejection
- Payment cycle dates (21st–20th)
- Active as the payment/progression input
- Activation reward tiers and Sunday qualification
- Earning Progress view
- Agents & Partners foundation
- Local/offline-first SQLite persistence
- Windows file dialogs and desktop navigation

## Important Windows difference

A Windows PC cannot directly read the Android phone's SIM SMS inbox.
The desktop SMS Checker therefore has a local inbox/sync boundary: SMS text can
be supplied by a future Android-to-PC bridge, or entered/imported for testing.
The PC architecture keeps SMS ingestion separate from the calculation engine.

## Build

Requirements:
- Windows 10/11 x64
- .NET 8 SDK
- Inno Setup 6 for the installer

Run:

    powershell -ExecutionPolicy Bypass -File .\BUILD_WINDOWS.ps1

The result is a self-contained `DevMonitor.exe` under `publish`. The normal
end-user release is the generated `DevMonitor-Setup-*.exe` installer.

## Windows installation

The release is intended to be installed, not run as a portable application.
The installer places DevMonitor under Program Files, creates a Start Menu
shortcut, optionally creates a desktop shortcut, and registers an uninstall
entry with Windows. The application database remains in the user's local
application-data folder so reinstalling/upgrading does not put user data inside
the Program Files installation directory.

## GitHub Actions

`.github/workflows/build-windows.yml` restores and publishes the self-contained
Windows x64 application, installs Inno Setup on the Windows runner, builds the
normal Windows installer, and uploads the installer as the primary artifact. A
developer-only publish artifact is also retained for diagnostics.

## Data

The application creates:

`%LOCALAPPDATA%\DevMonitor\devmonitor.db`

The database is local and uses WAL mode. The two-month HQ model is represented
inside the database as month-keyed authoritative snapshots; import does not
automatically refresh derived screens.

## Icon

`Assets/devmonitor_icon.png` is the icon taken directly from the supplied
Android source package. It is also converted to the Windows application icon
during packaging.


## v4.6.0.182 — Modern UI pass

- Preserved the v181 application/data/payment implementation as the functional baseline.
- Added a consistent modern DevMonitor visual system: rounded controls, softer surfaces, depth/shadows, improved spacing and typography.
- Added a teal primary action treatment with pressed/hover states.
- Added rounded, focus-aware text inputs.
- Improved navigation with rounded menu items, hover states and a clearly highlighted active page.
- Improved cards and dashboard metrics with cleaner borders and elevation.
- Increased the default workspace size for a more comfortable Windows desktop layout.
- No payment calculation rules or report/database logic were intentionally changed in this visual pass.


## 4.6.0.202 — Full Offline Feature Set / Phone Data Ready

This Windows release is intended as a full offline-capable desktop counterpart to the Android application, not a foundation-only shell.

Implemented feature areas:
- Dashboard command centre and Action Centre
- SMS Checker as a non-sending desktop result store/review surface
- My Devices
- HQ report import with two-month authoritative storage and replace-all semantics
- Loaded Report search and full local report access
- Device Monitor with newer stored phone results taking precedence over older HQ snapshots
- Earning Progress and payment-tier estimates
- Month-on-Month report-aware comparison
- Agents & Partners / company hierarchy
- Tasks & Follow-ups
- Notes
- Device Activity Timeline
- Notifications / Inbox
- Trends & Insights
- Export Centre
- Local Profile & Company structure
- Phone Data Exchange package (.dmdata) for offline transfer of My Devices, phone results, tasks, notes, notifications and SMS history
- Local SQLite persistence and WAL-based offline operation

Windows does not send SMS. Phone-originated results can be transferred into the Windows local store and used without an internet connection. Live Android/Windows synchronization is deliberately not included in this release; it is the next integration phase.

Protected business rules:
- Payment calculation remains in PaymentRules.cs.
- Active remains the payment/progression input.
- HQ reports remain authoritative monthly snapshots.
- Only current and immediately previous calendar months are stored.
- Import is replace-all for a month.
- Month-on-Month remains report-data/cutoff based and separate from payment-cycle logic.


## 4.6.0.203 — SMS search, operational actions and reporting

- Added local SMS Checker search by device code or status, including the explicit `ZERO_DEVICES` result state. This is a result/status entry only; Windows still does not send cellular SMS.
- Added task editing, completion/reopen toggling, and confirmed deletion for selected tasks. Actions remain local and are recorded in the notification feed where applicable.
- Added CSV export for month-on-month device comparison and partner summary. The Month-on-Month export uses the same report-cutoff-bounded values shown in the comparison view.
- Added guardrails when importing `.dmdata` packages: supported package version, row-count limits, and validation against missing device codes or negative phone-result counts. Validation occurs before records are written.
- Preserved `PaymentRules.cs`, the two-month HQ snapshot model, replace-all month imports, local SQLite storage, and the existing offline phone exchange contract.

Build verification: source and packaging files were inspected and ZIP integrity checks are run for this source archive. A Windows .NET build should be confirmed by the repository's GitHub Actions runner; no local Windows compilation is claimed here.


## v4.6.0.204 — Phone/PC bridge protocol v1
- Added opt-in Windows local sync endpoint with pairing key and AES-GCM encrypted request/response bodies.
- Added Android Sync Centre connection fields and two-way merge for My Devices codes, operational tasks, notes, and SMS history.
- Kept `.dmdata` as fallback and excluded HQ snapshots/payment data from sync merges.
- Added `SyncRelay/`, a deployable .NET 8 HTTPS relay source project for remote store-and-forward sync. Full Android feature parity is not complete; see `PHONE_PC_SYNC_BRIDGE_V1.md`.


## v205 — Android feature data parity expansion
- The phone/PC bridge now transfers the Android operational/query families missing from the original bridge: saved query lists, archived/current query codes, query result JSON and history, daily observations, SMS query-attempt metadata, agents, agent phone contacts, agent-device relationships, profile metadata, and per-profile in-app notifications.
- Added the Android Data Archive page with family filter, search, JSON export and CSV index export for offline access to records not yet supported by native Windows edit screens.
- Extended archive data is included in Windows `.dmdata` exchange files as well as explicit bridge sync.
- Import/sync validates the complete extended-record set before merging it. Only an explicit allowlist of operational record families is accepted.
- HQ monthly snapshots, payment-cycle/payment records, historical activation bridge snapshots, account/authentication records and authorization audit records are excluded from this transport. `PaymentRules.cs` and Android payment formulas/cutoffs are unchanged.

Parity status: this is a meaningful data-transfer and offline-inspection expansion, not a claim of 100% UI parity. Android-only query lists/history and agent relationships are browsable/exportable on Windows; native create/edit/delete workflows and cross-platform golden tests remain future work.


## v206 — Operational parity workflows and notification reconciliation
- Added validated JSON-based add/edit/delete controls to Android Data Archive for operational record families, while keeping HQ and payment data excluded.
- Added a direct management path from Agents & Partners to the agent/phone/device relationship archive.
- Android-originated notifications are upserted into the Windows inbox by stable source key, including read state.
- Android v220 applies returned desktop edits to matching native operational SQLite rows for query codes/results, saved lists/history, daily observations, SMS attempts, agents, phones and agent-device assignments.
- Payment rules, HQ monthly snapshots and Windows SMS-sending boundary remain unchanged.
- Deletion tombstones, dedicated typed forms, profile/settings sync and cross-platform automated parity tests remain outstanding. Archive deletions are local only and can be reintroduced by a later phone sync.


## v207 sync reliability update
- Added operational archive deletion tombstones. Windows archive deletes are retained as sync markers and applied after incoming upserts so a stale copy does not immediately recreate the deleted archive record. Tombstones are exchanged through the encrypted bridge.
- HTTPS relay merge now unions extended Android records and tombstones rather than silently discarding those families after the first relay sync.
- This does not yet detect every edit/delete race or make native Android-side deletions observable; conflict review and complete two-way deletion semantics remain follow-up work.


## v209 build fixes

See `VERSION_4.6.0.209_SYNC_BUILD_FIXES.md` for corrections to WPF namespace imports, DataGrid selection types, collection-add calls, and synced SMS timestamp handling. The desktop project excludes `SyncRelay` sources; the relay is built separately.


## v210 build hardening

Fully qualifies file/path/data-validation APIs and WPF DataGrid selection mode in MainWindow.xaml.cs to avoid missing-using and enum ambiguity compile errors. This is a source patch; the GitHub Actions build must still be run to verify compilation.


### Version 4.6.0.211 — Sync bridge compile fix
- Added the missing `System.IO` namespace import to `SyncBridgeServer.cs`, resolving the reported `StreamReader` and `InvalidDataException` compiler errors.
- Retains the v210 build-hardening and earlier sync changes.


## v213 — Privacy-conscious analytics foundation

- Optional local-only usage diagnostics can be enabled in Settings.
- Events are written to `%LOCALAPPDATA%\DevMonitor\diagnostics\events.jsonl`; the app does not upload telemetry.
- The Windows event categories align with Android's usage-event model, but centralized reporting is not enabled until an approved HTTPS endpoint/provider is configured.


## v216 — Phone/PC connection visibility
- Windows local sync bridge remains available while the Windows app is running and the bridge is started.
- Phone Data Exchange shows the timestamp of the last successful encrypted Android exchange.
- Android v225 adds active-screen auto-sync with bounded retry/backoff and a five-minute standby check after a failed cycle.
- Android's loop may be suspended in the background; this is not represented as an always-on connection. Windows sleep/shutdown also makes the PC unavailable.
- HQ monthly snapshots and payment records remain outside the operational sync boundary.


## v4.6.0.217 — PC-to-Android earnings-card handoff
Use **Share Earnings Cards** to prepare source-labelled PNG cards on Windows and queue them for the paired Android phone. On the next sync response, Android opens its native share sheet; recipient selection and sending remain user-controlled. Figures are source-only (Today/MTD/Active), without newly calculated payment estimates. Verify a paired-device exchange before relying on delivery status.


## v287 — OpenStreetMap agent-location parity
Windows Agents & Partners now includes an **Open selected agent in OpenStreetMap** action for agents with synced valid coordinates. Set or change the pin on Android, save the agent, and run an explicit sync. Windows does not create or edit agent records. OpenStreetMap attribution is shown in the Agents view. No Google Maps SDK/API key or billing setup is required for this map flow.


### Version 4.7.0.314 — Firebase broadcast and release tracking
The Dashboard can show an active, non-expired public Firestore broadcast and release highlights from the configured Firebase project. The integration is read-only and optional; the PC app remains usable offline. See `VERSION_4.7.0.314_FIREBASE_BROADCAST_AND_RELEASE_READONLY.md` for schema expectations and validation limits. No payment, MOM, HQ activation snapshot, target, or sync-ownership logic was intentionally changed.


## v317 — Windows navigation accessibility fix
- Increased inactive navigation label contrast.
- Changed selected navigation item to a pale teal with dark text for clear focus.
- Strengthened hover contrast.
- Removed the narrow vertical OFFLINE-FIRST explanatory sidebar panel that wrapped text vertically.
- Navigation routes and business logic unchanged. Source package ZIP integrity and XAML XML parsing checked; Windows compilation/runtime not verified in this environment.
