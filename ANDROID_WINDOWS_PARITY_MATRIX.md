# Cross-platform parity update — 2026-12-31 (Full v397 baseline)

| Feature | Full Android | Gateway Edition | DevMonitor PC | Release gate |
|---|---|---|---|---|
| SMS sales / activation / conversion loss | MTD sales; Activation = MTD − Bar 48; loss = Bar 48 | Ported into MOM metrics, payment progression, XLSX and share card | Device Monitor, partner calculations and MOM phone-snapshot panel use MTD − Bar 48; loss is Bar 48 | Gateway v382 and PC v4.7.0.368 CI pending |
| Month-on-Month SMS conversion | Current and previous month latest successful device snapshots | Same metric definition and monthly comparison; remote-worker result history only | Latest successful phone-delivered snapshots for the active My Devices scope | Validate month cutoffs, missing prior snapshots and profile scoping |
| Partner Promo Target / ORSC | Current activation value, Promo Target and 21st–20th ORSC; current device report and prior-circle report | Existing partner stores/reports retained; calculation inputs now use corrected activation value | Existing local target, ORSC and device-performance reports retained; corrected activation model | Compare fixture outputs across all three products |
| Report export labels | MTD sales, Activation Value, Bar 48 conversion loss | XLSX and partner share-card labels updated | Device Monitor/partner reports expose activation and Bar 48 loss separately | Inspect generated XLSX/card output |
| Loaded SIMReg Report orientation | Fresh launch portrait; native Android rotation in report viewer; close returns portrait | Same behaviour added; native Android rotation suggestion, no custom switch | Resizable Windows window; no Android orientation control | Emulator rotation test pending for Gateway |
| Native 3030 inbox / thread reconciliation | Platform-specific: native SMS inbox/thread access and sequential recovery | Not included: remote-only Gateway Edition; worker owns SMS transport | Not included: PC receives phone-delivered structured results and does not send/read SMS | Preserve platform boundaries; do not copy native SMS permissions or receivers |

**Release status:** PC v4.7.0.368 passed its release workflow, Windows build, installer packaging and asset publication. Gateway Edition v382 is in final CI verification. Full v397 remains a separate build gate. All source work stays on `experiment/busayos-perspective`. 

---

## Agents database — editable contact import, photos, and location picker (2026-10-22)

- Requirement source: user-approved scope tracked in GitHub issue #1.
- Android status: **Needs verification** — inspect latest actual source; implement contact permission/selection, multi-value phone/email fields, address, contact thumbnail, editable details, duplicate review, and persisted map selection.
- Windows/PC status: **Needs verification** — inspect latest actual source; implement the appropriate desktop contact-import path if available and equivalent editable fields/map-picker behavior. Clearly document platform-specific constraints rather than pretending Android contact APIs exist on Windows.
- Shared data behavior: every field remains editable after import; repeated phone/email values can be added/removed; photo can be replaced/cleared; no silent overwrites on duplicate matches; imported postal address remains distinct from selected coordinates.
- Location must be picked and saved in DevMonitor, not merely open Google Maps. Support search/manual pin selection and explicit save; current-device location is optional and permission-dependent.
- Protect profile separation and finalized payment/MOM business rules.
- Status remains **Needs verification** until actual source inspection and build/runtime evidence are recorded for each affected platform.

# DevMonitor Android–Windows Parity Register

Last updated: 2026-10-21
Purpose: single cross-platform checklist so changes made on either app are reviewed for the other app before a release is packaged.

## How to maintain this register

- Update this file whenever either platform changes.
- Check the actual source ZIPs and their contents. A version filename or ZIP integrity check is not evidence that a feature compiles or works.
- Use the statuses below. Do not mark Shared — verified without evidence from both platforms.
- Record source version, relevant files, test evidence, and the next action in each change-log entry.
- Keep platform-only features explicit so they are not mistakenly treated as missing parity.
- Do not change finalized payment formulas, targets, reach rules, or cycle calculations unless the user explicitly authorizes it.

## Status definitions

- **Shared — verified:** implemented and verified on both platforms.
- **Android → PC:** Android has the feature; Windows still needs it or needs parity review.
- **PC → Android:** Windows has the feature; Android still needs it or needs parity review.
- **Platform-specific:** intentionally platform-only; record why.
- **Needs verification:** source suggests implementation exists, but build/runtime evidence is missing.
- **Blocked:** awaiting design, dependency, or test.

## Baselines currently known to this development context

These are source-package references, not claims of successful builds:

- Android source package most recently generated in the current development context: `DevMonitor-4.7.0-TARGET-v292-AD-FREQUENCY-CORRECTION.zip`. ZIP/build not confirmed by GitHub in the context of this register.
- Windows source package most recently generated in the current development context: `DevMonitor-Windows-Native-v279-ANDROID-PARITY-SHARE-CARD-LEGIBILITY.zip`. ZIP integrity passed; Windows compilation and runtime were not confirmed; it was not pushed to GitHub.
- The repository's current GitHub workflow is `.github/workflows/build-devmonitor.yml`; it detects Android and Windows source by inspecting ZIP contents, not by requiring platform text in the filename.

Refresh these baseline references against the actual files and latest GitHub workflow run before each release. If later packages exist, replace these references with the actual latest source inputs and evidence.

## Trend scope correction (2026-10-21)

- The app's trend section must show **month-on-month trends only**. Do not add or display 7-day, 30-day, or 7/30-day trend selectors/views.
- Apply this requirement to Android and Windows/PC wherever a trend section exists. Keep the comparison based on monthly datasets; do not change the underlying source data, payment calculations, or MOM snapshot rules.
- Status remains **Needs verification** until both actual source packages are inspected and the relevant screen is built/tested.

## Cross-platform feature register

| Feature / area | Android status | Windows/PC status | Decision / next action |
|---|---|---|---|
| Trend section — month-on-month only | **Needs verification** — remove/avoid 7-day and 30-day trend UI; confirm actual source | **Needs verification** — apply the same month-on-month-only presentation if the section exists | Keep monthly comparisons only; do not add 7/30-day options; verify both platforms |
| Shareable result-card readability | **Needs verification** — v290/v291/v292 lineage includes Android share-card legibility changes; confirm exact source before porting | **Needs verification** — v279 source package includes share-card text fitting, stronger contrast, and supporting text changes; compile and visually inspect output | Compare final renderers, test long and short content on both, then mark shared only after visual verification |
| Quick Check result-card composition to match Add List | **Needs verification** — user-specified Android result-card behavior; inspect latest source | **Needs verification** — inspect Windows workflow and result card | Compare card composition and carry over only the matching presentation behavior; do not alter normal Add List → Start/Refresh All flow |
| SMS Checker workflow and result presentation | **Needs verification** — Android behavior is the reference for phone interaction | **Needs verification** — verify equivalent PC flow and document intentional desktop differences | Compare Add List, Quick Check, Start/Refresh All, result card and shareable card as separate concerns |
| First-launch location permission | **Platform-specific** — Android v291 change requests location permission only when a feature needs it | **Platform-specific** — Windows has no Android runtime location-permission dialog | Keep separate; Windows should request/handle location only using its own platform capability when needed |
| AdMob report-export reward and interstitial thresholds | **Needs verification** — v292 intended first 10 exports free, then rewarded unlock of 5 more; interstitial after 10 successful SMS-monitoring results; build/runtime not confirmed | **Platform-specific** — current Windows source has no AdMob integration | Do not add a fake desktop ad flow. If desktop export gating is ever desired, ask for an explicit product decision and design a Windows-appropriate approach |
| Payment calculator / payment cards / MOM rules | **Protected; verify parity before changing** | **Protected; verify parity before changing** | Never refactor or change formulas, cycle rules, targets, or reach logic without explicit user authorization. Compare outputs against agreed fixtures |
| Operational archive typed editors | **Needs verification** | **Known parity gap in prior review** | Inspect current sources; if Android already has the expected editor, record exact files and port the appropriate desktop equivalent |
| Phone query-result/history integration into monitoring calculations | **Needs verification** | **Known parity gap in prior review** | Trace source-to-storage-to-calculation path on both platforms; do not mark complete based on UI presence alone |
| Company activation database/report history | **Needs verification** | **Known parity gap in prior review** | Compare data model, persistence, report view and access rules; document the intentional platform design |
| Role and screen workflow parity | **Needs verification** | **Known parity gap in prior review** | Compare roles, visible actions, navigation, and permissions; record intended platform-only differences |
| Cross-platform golden/regression tests | **Needs verification** | **Needs verification** | Establish shared test cases for core rules and representative datasets; do not claim parity until both pass |
| Sync conflict, tombstone and resumability controls | **Needs verification** | **Known parity gap / previously left disabled pending design and tests** | Keep disabled until semantics and recovery tests are agreed; do not silently enable partial sync behavior |
| Online report/Drive configuration | **Needs verification** — prior reports of endless loading / configuration mismatch | **Needs verification** — inspect separately if the Windows app uses an online-report counterpart | Treat as a separate issue. Do not change secrets, folder IDs or Drive build injection as part of unrelated parity work |

## Per-build parity checklist

For every new Android or Windows source package, complete the following before calling it ready:

- [ ] Record the exact old and new source ZIP names and internal version values.
- [ ] Inspect changed source files and identify user-visible and data/business-rule changes.
- [ ] Compare against the latest available source of the other platform.
- [ ] Add a row or update the existing row for every feature changed.
- [ ] Mark porting direction, intentional platform-only behavior, blocker, or verification need.
- [ ] Preserve protected business rules unless explicitly authorized to change.
- [ ] Update `CHANGE_LOG.md` and `MASTER_WORK_SHEET.md` in the package/source baseline.
- [ ] Use the platform-prefixed ZIP naming convention in `DEVELOPMENT_PARITY_AND_VERSION_NAMING.md`.
- [ ] Verify ZIP integrity.
- [ ] Build each affected platform using the intended source ZIP and inspect the workflow's selected ZIP paths.
- [ ] Report compile/build results separately from runtime/device tests.
- [ ] Do not mark a feature complete until evidence is recorded for the relevant platform(s).
- [ ] List any known parity gaps and explicitly deferred ports in the final hand-off.

## Per-feature change record template

| Field | Record |
|---|---|
| Feature | |
| First changed on | Android / PC |
| Source version(s) | |
| Relevant files/components | |
| Counterpart status | Android → PC / PC → Android / Shared / Platform-specific / Needs verification / Blocked |
| Porting decision | |
| Build/test evidence | |
| Known limitations | |
| Next action / owner | |

## Release note

This register is a coordination mechanism, not an automated source-code diff service. Each package must be inspected and the register updated. If repository automation is added later, it should produce a report for review rather than silently asserting functional parity from filenames or matching file names alone.
