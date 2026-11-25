# DevMonitor shared operation and readiness protocol

## Authority

- Full DevMonitor owns the user operation, selected devices, local-SIM work, operator cancellation intent, and the canonical interpretation of 3030 SMS results.
- The Cloudflare controller and D1 own remote batch/job/attempt state, leases, queue order, cancellation markers, cooldowns, Gateway eligibility, and reconciliation decisions.
- Gateway Worker owns physical phone readiness, one leased SMS transaction at a time, Android send callbacks, durable inbox capture, and transport acknowledgements. A delivered command is not proof that Android submitted an SMS.

## State exchange

1. Gateway sends authenticated heartbeats to `POST /v1/gateway/heartbeat`. It reports app version, SEND_SMS + RECEIVE_SMS readiness, separate READ_SMS inbox-recovery readiness, SIM/telephony readiness, and validated network readiness.
2. Controller stores that state and returns the Gateway identity and health state. Gateway reconciles its durable local attempt ledger against `GET /v1/gateway/active-attempt` and `GET /v1/gateway/queue` before claiming more work.
3. Gateway claims work through `POST /v1/gateway/jobs/claim`, reports send transitions through job transition endpoints, and submits only correlated reply transport results.
4. Full DevMonitor reads Gateway readiness from `GET /v1/client/tenants/:tenantId/gateways`, creates remote work through `POST /v1/client/check-batches`, and polls the batch/queue snapshot. It reads the server state back after cancellation and reconnect.
5. The controller is authoritative when client and server state disagree. Unknown send outcomes remain protected for reconciliation; no automatic duplicate send is permitted.

## Operation lifecycle

`REQUESTED -> QUEUED -> LEASED -> SENDING -> AWAITING_REPLY -> RESULT_RECORDED -> COMPLETED`

Terminal alternatives include `FAILED`, `CANCELLED`, and `AMBIGUOUS`. Pre-send leases can be safely rejected; once Android submission may have happened, the attempt stays attached to its original Gateway.

## Cancellation and cooldown

- Full DevMonitor records cancellation intent immediately, including while batch creation is waiting for its server ID.
- Batch creation is allowed to return its ID; the phone then submits cancellation and reads the batch state back. This prevents an accepted remote batch becoming orphaned when the operator presses Stop during creation.
- Pre-send `LEASED` work can be rejected and cancelled. `SENDING`, `AWAITING_REPLY`, and `AMBIGUOUS` work remains protected and is not blindly replayed.
- A query already submitted to 3030 cannot be cancelled. The shared four-minute cancellation safety cooldown prevents a late reply being attributed to a later query.
- The separate two-minute inter-user queue quiet period is not the four-minute late-reply safety cooldown.

## Readiness meanings

- `sms_permission_ready`: SEND_SMS and RECEIVE_SMS are both granted.
- `inbox_read_ready`: READ_SMS is granted for system-inbox recovery. It is diagnostic/recovery capability, not a substitute for the SMS receiver and not a new send requirement.
- `telephony_ready`: selected SIM is active and reports SIM_STATE_READY.
- `network_ready`: phone has a validated network.
- `health_state`: controller-derived READY / NOT_READY / QUARANTINED based on send-critical capabilities and safety gates.

Older Gateway clients that omit `inbox_read_ready` remain compatible; the controller records false. READ_SMS is not required to send.

## Preservation boundary

Do not change Full DevMonitor's existing SMS parser, payment logic, local SMS transaction logic, or Windows edition as part of this protocol. Preserve complete inbound message content and its attempt correlation through the transport boundary; business interpretation remains with the Full DevMonitor parser.
