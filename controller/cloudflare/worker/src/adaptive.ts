export type QualityOutcome = "VALID" | "INVALID";

export const INTER_USER_COOLDOWN_MS = 120_000;
export const CANCELLATION_SAFETY_COOLDOWN_MS = 4 * 60_000;

export interface PriorityGatewayStatus {
  owner_user_id: string;
  revoked_at: string | null;
  health_state: string;
  heartbeat_at: string | null;
  sms_permission_ready: number | boolean;
  inbox_read_ready: number | boolean;
  telephony_ready: number | boolean;
  network_ready: number | boolean;
  worker_service_running: number | boolean;
  outbound_sms_enabled: number | boolean;
  selected_sim_ready: number | boolean;
}

/** An owner-priority reservation is valid only while its own Gateway can actually claim work. */
export function isPriorityGatewayAvailable(
  gateway: PriorityGatewayStatus | null | undefined,
  ownerUserId: string,
  nowMs = Date.now()
): boolean {
  if (!gateway || gateway.owner_user_id !== ownerUserId || gateway.revoked_at !== null || gateway.health_state !== "READY") return false;
  const heartbeatMs = gateway.heartbeat_at ? Date.parse(gateway.heartbeat_at) : NaN;
  return Number.isFinite(heartbeatMs) && nowMs - heartbeatMs <= 90_000 &&
    Boolean(gateway.sms_permission_ready) && Boolean(gateway.inbox_read_ready) && Boolean(gateway.telephony_ready) && Boolean(gateway.network_ready) && Boolean(gateway.worker_service_running) && Boolean(gateway.outbound_sms_enabled) && Boolean(gateway.selected_sim_ready);
}

/** Keep the longer already-active global cooldown when a requester turn ends. */
export function laterIsoDeadline(existing: string | null | undefined, minimum: string): string {
  const minimumMs = Date.parse(minimum);
  if (!Number.isFinite(minimumMs)) throw new Error("minimum cooldown deadline must be a valid ISO timestamp");
  const existingMs = existing ? Date.parse(existing) : NaN;
  return new Date(Math.max(Number.isFinite(existingMs) ? existingMs : 0, minimumMs)).toISOString();
}

export interface QualityPolicyEnv {
  GATEWAY_QUALITY_SAMPLE_SIZE?: string;
  GATEWAY_QUALITY_INVALID_THRESHOLD?: string;
  GATEWAY_PEER_SAMPLE_MINIMUM?: string;
  GATEWAY_PEER_SUCCESS_RATE_MINIMUM?: string;
  GATEWAY_QUALITY_SUSPENSION_MS?: string;
  GATEWAY_QUALITY_RECOVERY_SUCCESSES?: string;
}

export interface QualityPolicy {
  sampleSize: number;
  invalidThreshold: number;
  peerSampleMinimum: number;
  peerSuccessRateMinimum: number;
  suspensionMs: number;
  recoverySuccesses: number;
}

export const DEFAULT_QUALITY_POLICY: QualityPolicy = {
  sampleSize: 5,
  invalidThreshold: 3,
  peerSampleMinimum: 3,
  peerSuccessRateMinimum: 0.7,
  suspensionMs: 5 * 60_000,
  recoverySuccesses: 3
};

function boundedInteger(value: string | undefined, fallback: number, minimum: number, maximum: number): number {
  const parsed = value == null ? NaN : Number(value);
  return Number.isInteger(parsed) ? Math.max(minimum, Math.min(maximum, parsed)) : fallback;
}

/** Environment overrides are optional; conservative defaults are safe for first deployment. */
export function qualityPolicyFromEnv(env: QualityPolicyEnv = {}): QualityPolicy {
  const sampleSize = boundedInteger(env.GATEWAY_QUALITY_SAMPLE_SIZE, DEFAULT_QUALITY_POLICY.sampleSize, 3, 50);
  return {
    sampleSize,
    invalidThreshold: Math.min(sampleSize, boundedInteger(env.GATEWAY_QUALITY_INVALID_THRESHOLD, DEFAULT_QUALITY_POLICY.invalidThreshold, 2, 50)),
    peerSampleMinimum: boundedInteger(env.GATEWAY_PEER_SAMPLE_MINIMUM, DEFAULT_QUALITY_POLICY.peerSampleMinimum, 2, 50),
    peerSuccessRateMinimum: (() => {
      const parsed = Number(env.GATEWAY_PEER_SUCCESS_RATE_MINIMUM);
      return Number.isFinite(parsed) ? Math.max(0.5, Math.min(1, parsed)) : DEFAULT_QUALITY_POLICY.peerSuccessRateMinimum;
    })(),
    suspensionMs: boundedInteger(env.GATEWAY_QUALITY_SUSPENSION_MS, DEFAULT_QUALITY_POLICY.suspensionMs, 60_000, 60 * 60_000),
    recoverySuccesses: boundedInteger(env.GATEWAY_QUALITY_RECOVERY_SUCCESSES, DEFAULT_QUALITY_POLICY.recoverySuccesses, 2, 20)
  };
}

const METRIC_KEYS = [
  "todayCount", "mtdCount", "todaySimRegCount", "mtdSimRegCount",
  "active", "bar48", "bar96", "duplicates", "monthlyTarget"
] as const;

/** A parsed reply is useful only when it contains at least one real numeric metric. */
export function isUsefulGatewayResult(values: Record<string, unknown>): boolean {
  // Gateway transports the untouched 3030 body; Full DevMonitor performs
  // the authoritative parse after it retrieves the correlated result.
  if (typeof values.rawMessage === "string" && values.rawMessage.trim().length > 0) return true;
  // Compatibility for older Gateway clients that still submit parsed values.
  if (values.status === "SUCCESS" || values.status === "NOT_FOUND") return true;
  return METRIC_KEYS.some((key) => {
    const value = values[key];
    return typeof value === "number" && Number.isFinite(value) && value >= 0;
  });
}

/**
 * Suspend only when a meaningful sample shows repeated invalid results and
 * comparable peers are succeeding. A single bad device/result never suspends a worker.
 */
export function shouldSuspendGateway(
  ownRecent: QualityOutcome[],
  peerRecent: QualityOutcome[],
  policy: QualityPolicy = DEFAULT_QUALITY_POLICY
): boolean {
  if (ownRecent.length < policy.sampleSize || peerRecent.length < policy.peerSampleMinimum) return false;
  const ownInvalid = ownRecent.filter((x) => x === "INVALID").length;
  const peerValid = peerRecent.filter((x) => x === "VALID").length;
  return ownInvalid >= policy.invalidThreshold &&
    ownInvalid / ownRecent.length >= 0.6 &&
    peerValid / peerRecent.length >= policy.peerSuccessRateMinimum;
}

export function nextQualityState(
  current: "HEALTHY" | "SUSPECT" | "SUSPENDED" | "PROBATION",
  outcome: QualityOutcome,
  consecutiveValid: number,
  recoverySuccesses = DEFAULT_QUALITY_POLICY.recoverySuccesses
): { state: "HEALTHY" | "SUSPECT" | "SUSPENDED" | "PROBATION"; consecutiveValid: number } {
  if (outcome === "INVALID") {
    return { state: current === "PROBATION" ? "SUSPENDED" : "SUSPECT", consecutiveValid: 0 };
  }
  if (current === "PROBATION" || current === "SUSPECT") {
    const next = consecutiveValid + 1;
    return { state: next >= recoverySuccesses ? "HEALTHY" : current, consecutiveValid: next };
  }
  return { state: current, consecutiveValid: 0 };
}

/** Round-robin preferences make the initial allocation as even as possible. */
export function initialWorkerPreferences<T>(items: T[], workerIds: string[]): Array<string | null> {
  if (workerIds.length === 0) return items.map(() => null);
  return items.map((_, index) => workerIds[index % workerIds.length]);
}
