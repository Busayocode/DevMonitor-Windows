# DevMonitor Permanent Source Archive

This branch is the durable, additive source-ZIP trail for DevMonitor. It is intentionally separate from `main`, the protected v353 baseline, and active development branches.

## Layout

- `Android/` — Android source ZIPs, versioned and never overwritten.
- `PC/` — Windows/PC source ZIPs, versioned and never overwritten.
- `Gateway/` — standalone Gateway worker source snapshots and ZIPs.
- `Manifests/` — SHA-256 checksums, source refs/commits, archive date, and validation notes.

## Source lineage

| Archive | Source ref | Meaning |
|---|---|---|
| Android v353 | `devmonitor-v353-source-baseline` | Protected, original v353 baseline |
| Android integration v354 | `devmonitor-four-app-v354-preserved-work` | Active development line based on the v354 integration commit; future daily snapshots follow this branch |
| PC v340 | `devmonitor-four-app-v353-work` | Last confirmed Windows/PC source ZIP |

## Rules

1. Never overwrite an existing versioned ZIP. New work creates a new versioned file.
2. Keep the v353 baseline branch untouched.
3. Keep active development on its own work branch; archive branch is for durable source snapshots and manifests.
4. Every archive must record source branch/ref, exact commit SHA, SHA-256, and whether it is source-only, build-verified, or runtime-verified.
5. Do not store signing keys, passwords, Firebase private credentials, or other secrets in this archive.
6. The newest valid archive for each product is selected by its recorded version and validation status, not by filename alone.


## ZIP retention policy

The daily archive workflow keeps the newest **15 commit-linked source ZIP snapshots per product variant** and automatically deletes older snapshots from the archive branch:

- Android Full project
- Android Full companion media
- Gateway worker
- Gateway controller
- Gateway Edition (when that variant is added)
- Windows PC source

The companion packages are retained in their own version streams. The protected Android v353 baseline ZIP is the sole retention exemption. All versioned PC source ZIPs, including the historical v340 intake ZIP, count toward the 15-package Windows PC limit. The SHA-256 manifest is carried forward for retained packages and pruned when a ZIP is removed. Retention applies only to source ZIPs in this archive branch; it does not delete app releases, source branches, or user files.
