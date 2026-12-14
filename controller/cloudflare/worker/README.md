# DevMonitor Gateway 5.0 — Cloudflare backend

This branch contains the isolated Cloudflare implementation of the existing Gateway controller contract. It does not change the Android application or the original FastAPI/PostgreSQL backend.

## What is implemented

- Firebase Authentication ID-token verification against the configured Firebase project, issuer, audience, expiry and required claims.
- Random 256-bit Gateway installation credentials; only SHA-256 digests are stored.
- Tenant membership and active device-grant checks.
- Idempotent client batch creation, per-device worker preferences, queue visibility and whole-operation cancellation.
- Equal initial preference across up to ten paired personal Gateways, followed by pull-based adaptive work stealing: an idle eligible worker can claim unstarted work from the same requester turn when the preferred worker is busy/unavailable or when its recent observed SMS reply latency is faster. HQ reply-arrival latency, not raw SMS send speed, is used as the execution signal.
- Per-worker cancel/move controls at POST /v1/client/check-batches/{batch_id}/workers/{gateway_id}/cancel and POST /v1/client/check-batches/{batch_id}/workers/{gateway_id}/move. They exclude a worker from future claims or redirect unstarted jobs; already-sent SMS attempts remain bound to their original Gateway.
- The batch queue response includes per-worker waiting/active/completed/unusable counts, readiness, quality state, probation/suspension deadline, observed reply latency and the current global requester-turn/cooldown state.
- A server-authoritative requester-turn queue. One authenticated requester account is active at a time; the requester's multiple phones are workers for one turn, not separate queue users.
- Claimed-Gateway owner priority: when an owner starts a check, the owner Gateway raises a persistent priority request. All workers stop claiming additional community jobs; unsent leases are safely returned, while already-sent or uncertain SMS attempts remain bound to their original Gateway and must settle before the owner turn begins.
- Owner yield returns every unfinished community batch assigned to that Gateway to the shared queue without changing the original batch creation or device enqueue timestamps. The owner's jobs then receive the next eligible requester turn on that Gateway after the existing safety cooldown.
- A separate 120-second inter-user quiet interval after the requester's last successful reply or terminal timeout. Standard reply timeout remains 120 seconds and Partner reply timeout remains 180 seconds; a full timeout is followed by the separate two-minute quiet interval.
- Exact attempt/lease-token checks for send-start, SMS_SENT acknowledgement, result, cancellation, ambiguous outcome and definitive pre-send failure.
- Cancellation after confirmed SMS_SENT no longer closes the attempt or starts a local four-minute timer. It records the cancellation request and preserves the original reply window; the result may still update shared cache while the cancelled operation stops.
- Shared latest-result cache with source attempt, Gateway, parser version and timestamps; fresh jobs remain distinct from cache reads.
- Rolling Gateway result-quality monitoring. Repeated unusable results trigger suspension only when peer Gateways are succeeding on comparable device/profile work. The failed device is queued for a fresh attempt on another Gateway; the suspended worker enters probation after five minutes and needs three consecutive valid results to recover.
- SENDING/AMBIGUOUS cancellation or expiry quarantines the Gateway. Uncertain attempts are never automatically retried.
- Daily result cache with two-month retention; scheduled queue snapshots with 30-day retention.
- Bounded scheduled recovery once per minute. This replaces the old infinite 15-second/60-second loops; safety-critical deadlines are checked synchronously by API operations.
- Tenant-admin analytics and controller-operator actions for explicit ambiguous-attempt resolution and Gateway quarantine release.

## Safety rules preserved

1. Android remains the only SMS sender. The backend never sends an SMS.
2. Cancellation before send is only safe for LEASED with no send-start or SMS_SENT evidence.
3. Cancellation after confirmed SMS_SENT never cancels the in-flight request; it remains bound to its original attempt until reply or timeout.
4. The server enforces a separate two-minute quiet interval between different requester accounts after the prior turn is resolved. It is not multiplied by the number of phones belonging to one requester.
5. A claimed Gateway's owner may pre-empt future community dispatch, but cannot interrupt an SMS that has already been sent or whose send outcome is uncertain. The shared queue drains already-active attempts before switching requester turns.
6. A timeout after a possible SMS send quarantines that physical Gateway; the next requester may proceed after the global quiet interval, but the quarantined phone cannot accept new work until safe recovery.
7. Invalid results are retried on another eligible Gateway; repeated Gateway-specific failures trigger evidence-based suspension and probationary recovery.
8. The backend never exposes a stored lease token through active-attempt recovery.
9. A result must match the authenticated Gateway, exact job, exact attempt and hashed lease token.

## Important implementation differences from PostgreSQL

The existing PostgreSQL controller has row-locked PL/pgSQL procedures. D1 uses SQLite transactions through atomic D1Database.batch() calls and conditional updates. The implementation is a port, not a SQL migration. Concurrency, idempotency and transition tests are required before production traffic is switched.

D1 is single-threaded per database. The batch is the requester operation envelope; individual device jobs are claimed atomically by eligible workers. Each physical Gateway has at most one active or ambiguous SMS attempt. If usage grows beyond free D1 limits or query throughput, reassess before scaling; do not silently upgrade to a paid plan.

Scheduled recovery runs once per minute, not every 15 seconds. Claim/cooldown enforcement does not depend on Cron. A missed Cron run may delay stale status/queue maintenance, but must not release uncertain SMS attempts.

## Local validation

The GitHub Actions workflow performs npm dependency installation, strict TypeScript checking, safety and adaptive-policy tests, local D1 schema initialization/validation, cancellation/cooldown smoke checks and a Wrangler Worker dry-run build.

Workflow: .github/workflows/gateway-cloudflare-runtime.yml.

## Cloudflare account setup — after CI is green

No bank card, domain purchase, Oracle account, VPS, paid service or SMS provider is required for this code path.

1. Create a free Cloudflare account.
2. In Workers & Pages → D1 SQL Database, create a database named devmonitor-gateway.
3. Copy its database ID and replace the all-zero placeholder in wrangler.jsonc.
4. In the D1 Console, apply schema.sql once to a newly created empty database. For an existing database, apply all unapplied files in migrations/ in numerical order (0002 through 0006 for this branch); never reapply schema.sql to a populated database as a reset.
5. In Workers & Pages, connect the repository using Cloudflare Workers Builds. Set the project root to controller/cloudflare/worker, the build command to npm run build and the deploy command to npm run deploy. Select the gateway-5.0-cloudflare-adaptation branch.
6. Set Worker variable FIREBASE_PROJECT_ID to the exact Firebase Project ID (the existing Fieldpulse Firebase project is intended; verify the exact ID in Firebase Project settings).
7. Keep the default workers.dev HTTPS hostname. No custom domain or DuckDNS is needed.
8. Verify GET /health, Firebase user authentication, Gateway registration, heartbeat, batch create/read, multi-worker claims, per-worker move/cancel, whole-operation cancellation, reply timeout, result-quality suspension/recovery and requester cooldown before building an Android app configured with this URL.

Do not copy Firebase service-account private keys into this Worker. ID-token verification uses Google's public signing keys. Do not put Gateway bearer credentials in source control.

## Tenant provisioning

The API intentionally does not allow arbitrary callers to create tenants or grant device access. Tenant records, OWNER membership and approved device grants must be provisioned by an administrator using the D1 Console. Use the template in bootstrap-tenant.example.sql, replacing every placeholder with verified values. The Firebase user must sign in once so their UID is present in dm_users. Use the original tenant/device authorization source of truth; do not invent grants merely to make a test pass. The authenticated Firebase UID is stored as dm_users.auth_subject on first authenticated request.

Controller operator access is a separate global privilege. Grant it only to a trusted administrator by inserting their verified user row into dm_controller_operators. The operator endpoints are POST /v1/operator/attempts/{attempt_id}/resolve and POST /v1/operator/gateways/{gateway_id}/release-quarantine. Ambiguous attempts must be explicitly resolved before a quarantined Gateway can be released.

## Not yet production-verified

- Cloudflare account and D1 database have not been provisioned.
- No Worker has been deployed and no public endpoint is active.
- GitHub Actions passed at commit f523c0dd: TypeScript validation, safety tests, local D1 schema validation and Wrangler dry-run build.
- Real Firebase tokens, D1 concurrent-claim races, Cron execution, limits and restart/recovery behaviour still require integration testing.
- Android is not pointed at this endpoint; outbound SMS remains disabled pending controlled physical Glo/3030 tests.

The original PostgreSQL backend branch remains the reference/fallback until parity tests pass. Do not merge this branch into the Android or main application branch without an explicit review.


### Gateway quality policy defaults and overrides

The default conservative policy uses the latest 5 worker outcomes, requires at least 3 invalid results, and compares at least 3 peer outcomes. A worker is suspended only when its invalid rate is at least 60% while comparable peers have at least a 70% success rate. Suspension lasts 5 minutes; probation requires 3 consecutive valid results. Numeric zero is a valid metric, not an invalid response.

These values can be overridden with Cloudflare Worker variables:

- GATEWAY_QUALITY_SAMPLE_SIZE
- GATEWAY_QUALITY_INVALID_THRESHOLD
- GATEWAY_PEER_SAMPLE_MINIMUM
- GATEWAY_PEER_SUCCESS_RATE_MINIMUM
- GATEWAY_QUALITY_SUSPENSION_MS
- GATEWAY_QUALITY_RECOVERY_SUCCESSES

Values are clamped to safe ranges in code. Keep the default thresholds until physical-device observations justify tuning them.

