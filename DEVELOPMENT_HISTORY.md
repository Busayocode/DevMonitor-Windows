# DevMonitor Development History

## Source of truth
1. **Git commits** are the permanent technical record. Each implementation commit must describe the change clearly. Git records the timestamp, author, parent revision, and exact file-level diff.
2. **`CHANGELOG.md`** is the readable product/change summary. Update it in the same commit as each meaningful feature, fix, protocol, migration, or release-workflow change.
3. **Version-specific notes** document app-specific details when a change is tied to a release or a component needs deeper technical notes.
4. **GitHub Actions runs and release tags** record what was built from which source revision. A successful commit is not the same as a successful build; a successful build is not the same as a verified published APK/installer.

## Required entry for each change
- Date (UTC; include local Nigeria date/time in the entry when useful).
- Short description and reason.
- Exact app/component scope: Full Android, Gateway Edition, Gateway Worker, DevMonitor PC, Cloudflare controller, shared protocol, build/release workflow.
- Important files changed, with paths.
- Behaviour before/after and any compatibility or migration impact.
- Tests/checks performed and their result.
- Version code/name changes for every affected deliverable.
- Commit SHA/link.
- Build run IDs and release/download links only after verified success.
- Known limitations or follow-up work.

## Working rules
- Continue on the current working branch unless the user explicitly requests a new branch. Keep `main` untouched unless explicitly authorized.
- Keep feature/fix commits focused and use descriptive commit messages. Do not use workflow-trigger-only commits as substitutes for implementation commits.
- For coordinated protocol changes, identify every participating app/controller and record which components were updated versus intentionally unchanged.
- Advance each affected app's version before producing a new distributable. Never silently reuse an existing release version or overwrite a release tag.
- Record the exact source commit SHA in every build/release summary. Verify the workflow run's head SHA matches the intended source revision.
- Separate status labels: **implemented**, **committed**, **tests passed**, **built**, **signature/package verified**, **published**, and **runtime verified**. Never imply a later status from an earlier one.
- Record failed/cancelled runs and the stage at which they stopped; do not erase failed history when retrying.
- Do not delete historical commits, tags, release notes, or version-specific documentation as part of artifact cleanup.

## Routine
For each meaningful implementation:
1. Inspect and modify the relevant source files.
2. Run the relevant tests and validation.
3. Update `CHANGELOG.md` with the change summary and exact commit reference (or update it in the same commit using the resulting commit link in a follow-up documentation commit).
4. Commit on the current branch with a descriptive message.
5. Build only after checking affected app versions and workflow configuration.
6. Verify the build run's head SHA, test/build/signing steps, artifacts, and release assets.
7. Report a concise changelog summary to the user, including exact commit and run links.

## Initial baseline
History tracking was introduced on 2026-12-11 on branch `feature/device-partner-code-rules-all-apps`, based on source head `5663fef6336423780f6aabeded71ca64e7261197`. The initial changelog summarizes verified December 11 work and links to the corresponding commits. Earlier history is preserved in Git and will be added to the human-readable changelog as it is audited.

## 2026-12-11 — Firebase and signing audit
- Repository branch audited: `feature/device-partner-code-rules-all-apps`.
- Gateway Edition Firebase package ID and explicit FirebaseOptions were checked against the documented registration. The configured SHA-1 matches `RELEASE_SHA1`; Firebase project and Web OAuth client are aligned in source. Firebase Console was not queried live in this audit.
- Tracked root `gradle.properties` had plaintext release store/key password properties. They were removed in commit [6bb3fd8](https://github.com/Bubusoft/DevMonitor-Windows/commit/6bb3fd8847d9f58fe87dc18b245ffdf1b0c8b35d). CI/local signing must inject credentials from protected secrets at build time.
- Security status: exposed credentials must be rotated; Git history still contains the earlier values unless history is explicitly rewritten. Do not disclose the values in logs, chat, or changelogs.
- No app versions advanced and no APKs were built in this audit-only change.

## 2026-12-11 — Google Drive Online Reports configuration

- **Branch:** `feature/device-partner-code-rules-all-apps`; `main` was not modified.
- **Scope:** Full Android and Gateway Edition build configuration; local phone release validation; CI release workflows.
- **User-confirmed folder:** `1d2mCmBiFgQXoIYHAvgjXAD_JgSvITbwI`, extracted from the exact Google Drive folder URL supplied in chat.
- **Files changed:** `gradle.properties`, `app/build.gradle.kts`, `build-phone.sh`, `gateway-edition-app/build.gradle.kts`, `.github/workflows/build-full-hybrid-gateway-readiness.yml`, and `.github/workflows/build-cross-app-release-apks.yml`.
- **Behaviour:** Full Android now uses the confirmed folder ID in both the root property and fallback; local release builds verify the ID before invoking Gradle; Full CI enforces the same canonical ID after key injection. Gateway Edition CI now requires `DRIVE_REPORT_API_KEY`, injects it only into the runner workspace, applies the confirmed folder ID, and runs a non-blocking live Drive listing diagnostic.
- **Versions:** Full Android v378 → v379; Gateway Edition v369 → v370. Package IDs and release signing identity are unchanged.
- **Security scope:** The tracked API-key entry was intentionally left untouched at the user's direction. No key rotation, deletion, or restriction changes were made. GitHub Secret availability/value cannot be inspected from this workflow.
- **Validation:** Source-level change reviewed in commit diff. Automated tests, live Drive preflight, signed APK builds, package/signature verification, publication and runtime behaviour are not yet verified; inspect the resulting GitHub Actions runs before claiming these stages.
- **Implementation commit:** [dc0904b71e7fbc84fa84d59bebb4ae47328be6ad](https://github.com/Bubusoft/DevMonitor-Windows/commit/dc0904b71e7fbc84fa84d59bebb4ae47328be6ad).


## 2026-12-11 — Gateway Edition folder-property correction

- The first configuration commit exposed that Gateway Edition's `DRIVE_REPORT_FOLDER_ID` BuildConfig field was still a hardcoded stale value. The live CI preflight had passed against the root property, but that alone did not prove the APK's BuildConfig value was correct.
- Changed Gateway Edition to read the root `DRIVE_REPORT_FOLDER_ID` Gradle property, with the user-confirmed folder ID as its fallback.
- Advanced Gateway Edition from intermediate v370 to corrected v371 because the v370 workflow had already started against the earlier source revision. Treat any v370 output as superseded; the intended corrected release is v371.
- Full Android remains v379. No additional Full version change was needed.
- Validation still pending: the corrected Gateway Edition workflow must build v371 and verify the package/signature. The earlier v370 run is not evidence for the corrected Gateway Edition config.
- Follow-up commit: [34b420bda8332cbe9fb3cbefe45d2502d930c0e1](https://github.com/Bubusoft/DevMonitor-Windows/commit/34b420bda8332cbe9fb3cbefe45d2502d930c0e1).


## 2026-12-11 — Gateway Edition v371 release guard

- Updated the Gateway Edition workflow title and added a pre-build source assertion for version code/name v371, the confirmed Drive folder ID, and property-driven folder/API-key BuildConfig wiring.
- This workflow-only validation change is intended to trigger a fresh build from the corrected source after the intermediate v370 run was already underway.
- Commit: [0b1f380781554b468437cb39f9a4869519807f18](https://github.com/Bubusoft/DevMonitor-Windows/commit/0b1f380781554b468437cb39f9a4869519807f18).


## 2026-12-11 — Gateway Edition Gradle interpolation correction

- Corrected the property lookup expression in the Gateway Edition Gradle BuildConfig field to use valid Kotlin DSL interpolation syntax, matching the established Full-app pattern.
- This preserves the v371 release version and ensures the confirmed folder ID supplied by the CI setup script is actually compiled into Gateway Edition.
- Commit: [2c6df77e2a149cdf93b1ecb228fce3874e5ecabb](https://github.com/Bubusoft/DevMonitor-Windows/commit/2c6df77e2a149cdf93b1ecb228fce3874e5ecabb).


## 2026-12-12 — Synchronized four-app release rebuild

- **Branch:** `feature/device-partner-code-rules-all-apps`; no new branch; `main` untouched.
- **Release set:** Full Android v379, Gateway Edition v371, Gateway Worker v385, and DevMonitor PC v4.7.0.360.
- **Trigger:** updated only the Gateway Worker and PC release-workflow trigger comments to queue their existing release workflows from the current branch. App versions were not incremented for Worker/PC because their app source did not change.
- **Existing builds:** Full v379 run was already active from the preceding Drive configuration commit; Gateway v371 run was queued from the corrected Gateway source head.
- **Packaging:** separate APKs for the three Android apps; separate PC installer and portable executable; no ZIP bundle.
- **Validation:** final tests, APK signing identity, package/version checks, PC packaging and release publication must be confirmed from the four Actions runs before delivery.

