# Permanent archive source refs

The archive workflow reads these source refs. Update this file and the matching checkout refs in `.github/workflows/maintain-source-archive.yml` when the active development line changes.

| Product/source | Ref | Notes |
|---|---|---|
| Protected Android baseline | `devmonitor-v353-source-baseline` | Immutable v353 starting point |
| Active Android Full + hybrid + Gateway Edition + Gateway worker/controller | `devmonitor-four-app-v354-preserved-work` | Active line; archive workflow checks it daily and on archive-branch updates |
| Windows PC historical ZIP intake | `devmonitor-four-app-v353-work` | Preserves the historical PC ZIP series through v340 |
| Gateway Edition Android client | `devmonitor-four-app-v354-preserved-work` | Separate `gateway-edition-app` module plus shared Full app source/media and `hybrid-core`; packaged as project + media companion ZIPs |
| Active Windows PC source project | `devmonitor-four-app-v354-preserved-work` | The materialized `pc/dmpc` project includes authenticated Gateway controller transport and workspace UI; archived as a commit-linked PC source ZIP |

Archive package filenames include the Android `versionCode` and source commit prefix. The SHA-256 index is `Manifests/source-archive-index.json`.

Do not change protected baseline refs, overwrite existing ZIPs, store signing material, or deploy the controller as part of archiving.
