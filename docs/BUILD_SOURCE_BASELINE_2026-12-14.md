# DevMonitor release source baseline — 2026-12-14

This file is the permanent source-of-truth map for the four deliverables published on 2026-12-14. The exact source revision for each release is taken from the GitHub Actions workflow run's `head_branch` and `head_sha`, not inferred from the release tag's `target_commitish` metadata.

## Permanent development branch

- Repository: `Bubusoft/DevMonitor-Windows`
- Continue all four-app development on: `feature/device-partner-code-rules-all-apps`
- Recovery/source restoration commit: [b9b94aa0b479f981d582a45fa5ff38ed88ba75e2](https://github.com/Bubusoft/DevMonitor-Windows/commit/b9b94aa0b479f981d582a45fa5ff38ed88ba75e2)
- The current branch contains the recovery commit and all four build source commits as ancestors. GitHub compare checks returned `ahead` with `behind_by: 0` for every build source commit.
- Do not create another feature branch for routine work. Advance each app's version code/version on this branch. Keep `main` untouched unless the user explicitly requests otherwise.

## Exact source revision used for each published build

| Deliverable | Published version | Workflow run | Run head branch | Exact source commit | Release |
|---|---:|---:|---|---|---|
| Full Android | v380 | [49270516827](https://github.com/Bubusoft/DevMonitor-Windows/actions/runs/49270516827) | `feature/device-partner-code-rules-all-apps` | [6d751233a46cbc137d77b383c98f535173e47af7](https://github.com/Bubusoft/DevMonitor-Windows/commit/6d751233a46cbc137d77b383c98f535173e47af7) | [full-devmonitor-v380](https://github.com/Bubusoft/DevMonitor-Windows/releases/tag/full-devmonitor-v380) |
| Gateway Edition | v372 | [49270488824](https://github.com/Bubusoft/DevMonitor-Windows/actions/runs/49270488824) | `feature/device-partner-code-rules-all-apps` | [3bca5790bc7274fc662765709b21cc56634e6c97](https://github.com/Bubusoft/DevMonitor-Windows/commit/3bca5790bc7274fc662765709b21cc56634e6c97) | [gateway-edition-v372](https://github.com/Bubusoft/DevMonitor-Windows/releases/tag/gateway-edition-v372) |
| Gateway Worker | v387 | [49232548113](https://github.com/Bubusoft/DevMonitor-Windows/actions/runs/49232548113) | `feature/device-partner-code-rules-all-apps` | [314a52698457ffbf262ae076f9a0d4151290311b](https://github.com/Bubusoft/DevMonitor-Windows/commit/314a52698457ffbf262ae076f9a0d4151290311b) | [gateway-worker-v387](https://github.com/Bubusoft/DevMonitor-Windows/releases/tag/gateway-worker-v387) |
| DevMonitor PC | v4.7.0.361 | [49231312398](https://github.com/Bubusoft/DevMonitor-Windows/actions/runs/49231312398) | `feature/device-partner-code-rules-all-apps` | [f3fed3fce0e8bdf41d71426760c95391b9b61cc3](https://github.com/Bubusoft/DevMonitor-Windows/commit/f3fed3fce0e8bdf41d71426760c95391b9b61cc3) | [devmonitor-pc-v4.7.0.361](https://github.com/Bubusoft/DevMonitor-Windows/releases/tag/devmonitor-pc-v4.7.0.361) |

## Restored pre-release source anchors

The coordinated working tree was reconstructed from these verified release-era snapshots in the source restoration commit above:

- Full Android v379: `dc0904b71e7fbc84fa84d59bebb4ae47328be6ad`, verified run [48808491351](https://github.com/Bubusoft/DevMonitor-Windows/actions/runs/48808491351).
- Gateway Edition v371: `eb451ea8ce283036a31ae639be26707f136c1d0c`, verified run [48809227876](https://github.com/Bubusoft/DevMonitor-Windows/actions/runs/48809227876).
- DevMonitor PC v4.7.0.360: `273d8887685e2c775c2f2daeb171c9e6caaf0fe7`, verified run [48931756182](https://github.com/Bubusoft/DevMonitor-Windows/actions/runs/48931756182).
- Gateway Worker v386 source was preserved from `89735af09b7653e32598b5e4b76e3b8cc7579caa`, verified run [49214125900](https://github.com/Bubusoft/DevMonitor-Windows/actions/runs/49214125900).

These are recovery anchors, not the exact source commits of the newer v380/v372/v387/v4.7.0.361 artifacts. Use the exact source commits in the preceding table when tracing those artifacts.

## Build and verification notes

- Full v380 and Gateway Edition v372 completed their release workflows successfully and published APKs with SHA-256 checksum assets.
- Gateway Worker v387 and PC v4.7.0.361 completed successfully and published their respective APK/EXE assets with SHA-256 checksum assets.
- The Android emulator was not a successful runtime verification: Full v380's emulator boot timed out; Gateway Edition v372's launch smoke test failed. These outcomes are not passes and must remain visible in release notes. Successful compilation, signing and publication do not prove emulator launch/runtime correctness.
- The Online Reports helper scripts are tracked in `trial-overlays/android/scripts/`. The Drive folder ID is retained in source; `DRIVE_REPORT_API_KEY` remains injected from the protected GitHub Actions secret at build time and must never be committed.
- Keep the existing signing, package/version checks, unit/regression tests, Crashlytics configuration checks, release assets and changelog discipline.

## Continuation rule

For the next feature or fix, start from the current head of `feature/device-partner-code-rules-all-apps`, inspect the existing implementation before editing, preserve all accepted behaviour, increment only the affected app versions as appropriate, and record the exact implementation commit, workflow run, source SHA, test outcomes and release links in `CHANGELOG.md` and this baseline history. Do not silently restore an older source snapshot over newer work.
