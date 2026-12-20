## Agents database upgrade — next approved work (2026-10-22)

Tracked in GitHub issue #1: https://github.com/Busayocode/DevMonitor-Windows/issues/1

Scope: editable contact import including name, all phone numbers, email addresses, postal address, and existing thumbnail/photo; reviewable duplicate detection/merge; all agent fields editable after import; and a real map location picker that persists coordinates to the agent record. The picker must support place/address search and manual map-pin selection with explicit confirmation/save. Current-device location is optional and permission-dependent. Keep postal address distinct from saved coordinates.

Implementation order:
1. Confirm the latest Android and Windows ZIPs and inspect actual Agents screens, data model/schema, and map integration.
2. Plan safe schema migration for multiple phones/emails and photo storage/reference without data loss.
3. Implement contact selection/import preview, duplicate review, and complete editable agent detail form.
4. Implement the saveable map picker and edit/reopen/clear flows.
5. Compare Android/Windows behavior and update the parity register/change log.
6. Build each affected platform and report compile/build evidence separately from device/runtime tests.

Guardrails: do not change finalized payment/MOM logic, cycle/snapshot rules, targets, or reach rules. Preserve profile-specific operational data. Current repository ZIP references must be refreshed before implementation; the documentation baseline does not prove they are still the newest packages.

# DevMonitor Master Development Worksheet

Last updated: 2026-10-21

## Permanent release rules

1. Use `ANDROID_WINDOWS_PARITY_MATRIX.md` before and after every platform change.
2. Follow `DEVELOPMENT_PARITY_AND_VERSION_NAMING.md` for platform-prefixed source ZIP filenames:
   - Android: `DevMonitor-An-v<android-build>-<version>-<change>.zip`
   - PC: `DevMonitor-PC-v<windows-build>-<version>-<change>.zip`
3. Compare each new platform source against the latest available source for the other platform before packaging.
4. Update the parity register and change log with implementation status and evidence.
5. Do not claim compile/build/runtime success based only on source inspection or ZIP integrity.
6. Do not alter finalized payment/MOM formulas or protected business rules without explicit user authorization.
7. Keep Android-only permissions and Android AdMob behavior platform-specific unless an approved equivalent is designed for Windows.
8. Inspect GitHub Actions logs to confirm the selected Android and Windows ZIP paths whenever more than one ZIP could be selected.

## Current context references (verify before release)

These are the latest package references in the development context at the time this worksheet was created, not proof of successful builds:

- Android: `DevMonitor-4.7.0-TARGET-v292-AD-FREQUENCY-CORRECTION.zip` — not confirmed pushed or built.
- Windows: `DevMonitor-Windows-Native-v279-ANDROID-PARITY-SHARE-CARD-LEGIBILITY.zip` — ZIP integrity passed; Windows compile/runtime not confirmed; not confirmed pushed.
- Workflow: `.github/workflows/build-devmonitor.yml` — detects project types by ZIP contents. It does not require a particular platform prefix.

## Trend requirement — corrected 2026-10-21

- The trend section used by the app is **month-on-month only**. Remove/avoid 7-day, 30-day, and 7/30-day trend UI or options on both Android and Windows/PC.
- Preserve the existing monthly comparison/data logic. This is a display/scope correction, not authorization to change payment formulas or MOM snapshot behavior.
- Verify the actual screen in each platform source and record build/runtime evidence before marking parity complete.

## Next packaging actions

- [ ] Inspect the actual latest Android source package and choose its next unused Android build number.
- [ ] Inspect the actual latest Windows source package and choose its next unused PC build number.
- [ ] Use the new filename convention for the next package of each platform.
- [ ] Compare source changes against the other platform and update the parity register.
- [ ] Include the parity register, naming procedure, change log and master worksheet in source packages where these project documents are maintained.
- [ ] Build each intended platform and report the selected ZIP, workflow run, compile status, and runtime test status separately.

## Gateway Worker — mandatory backend registration validation (2026-12-20)

**Priority: required before any Gateway Worker release.**

Every Gateway Worker installation must treat the backend as the authoritative source of registration status. A locally persisted registration flag, cached label, or previous successful session must never be sufficient to declare the Worker registered.

### Required validation lifecycle

1. **Fresh installation / first launch:** contact the registration-status endpoint before showing the Worker as registered or enabling any gateway service.
2. **Every fresh app opening:** perform a new backend registration check, even when local storage says the Worker was previously registered.
3. **Backend confirms registration exists and is valid:** persist the verified registration identity/status and show **Gateway Registered**. Only then may the Worker start its normal heartbeat and accept/perform gateway work.
4. **Backend confirms registration is absent, deleted, revoked, or invalid:** clear or invalidate stale local registration state, stop/withhold registered heartbeat and task assignment, and show **Not Registered** with a clear **Register Gateway** action. Do not silently recreate the deleted registration.
5. **Backend cannot be reached / request times out / response cannot be validated:** show **Unable to Verify Registration** with a **Retry** action. Do not report registered or not registered, and do not enable gateway work.
6. **Retry:** repeat the backend check. Transition to Registered or Not Registered only on an authoritative, valid backend response.

### Factory-reset consequence

When the Full app administrator's factory-reset operation removes a Worker registration from the backend, an already-installed Worker must detect that deletion on its next fresh opening. It must no longer continue displaying a stale **Gateway Registered** state. It must present **Not Registered** and the **Register Gateway** action after the backend confirms the deletion.

### Safety and compatibility rules

- Backend verification must complete before gateway services, registered heartbeat, polling, or task assignment are enabled.
- Network/server failure is an **unknown** state, not proof of registration or deletion.
- Do not let cached/local registration state bypass a fresh-open verification.
- Do not silently re-register or recreate a backend record after reset/revocation.
- Preserve the existing gateway dispatch/heartbeat architecture; this requirement governs registration authority and startup gating, not the hybrid dispatch strategy.
- Apply to every Worker installation, including upgrades from older releases, not only newly installed copies.

### Implementation and build status — 2026-12-20

- [x] Requirement documented and approved for the Worker master worksheet.
- [ ] Worker source module located and inspected.
- [ ] Backend registration-status API contract confirmed against the deployed controller.
- [ ] Startup/fresh-open validation implemented; stale local state invalidated on confirmed deletion.
- [ ] Gateway services and task assignment gated on successful validation.
- [ ] Tests added for registered, deleted/revoked, offline/timeout, malformed response, retry, and upgrade/fresh-open paths.
- [ ] Worker version code incremented and release APK built.
- [ ] Build logs and APK artifact verified.

**Repository blocker found during this review:** the current `main` tree contains only the Full app source under `app/` and Gateway Edition source under `gateway-edition-app/`. No separate Gateway Worker module, Worker source ZIP, or Worker-specific build target is present in the inspected tree. The existing `.github/workflows/build-devmonitor.yml` detects Android/Windows projects inside source ZIPs and its Android job is specifically configured for the Full app package `com.aziitech.simregmonitor`; it is not a Gateway Worker build target. Therefore the Worker implementation and APK build must remain **blocked / not built** until the actual Worker source and its build configuration are restored to this repository. Do not substitute the Full app or Gateway Edition and label it as Worker.
