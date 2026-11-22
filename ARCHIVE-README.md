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
| Android integration v354 | `devmonitor-5.0-integration-work` | Snapshot containing the v354 Full build and Gateway integration work; not a claim that all four products are complete |
| PC v340 | `devmonitor-four-app-v353-work` | Last confirmed Windows/PC source ZIP |

## Rules

1. Never overwrite an existing versioned ZIP. New work creates a new versioned file.
2. Keep the v353 baseline branch untouched.
3. Keep active development on its own work branch; archive branch is for durable source snapshots and manifests.
4. Every archive must record source branch/ref, exact commit SHA, SHA-256, and whether it is source-only, build-verified, or runtime-verified.
5. Do not store signing keys, passwords, Firebase private credentials, or other secrets in this archive.
6. The newest valid archive for each product is selected by its recorded version and validation status, not by filename alone.
