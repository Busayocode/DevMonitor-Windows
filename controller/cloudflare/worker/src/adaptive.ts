export type QualityOutcome = "VALID" | "INVALID";

export const INTER_USER_COOLDOWN_MS = 120_000;
export const QUALITY_SAMPLE_SIZE = 5;
export const QUALITY_INVALID_THRESHOLD = 3;
export const PEER_SAMPLE_MINIMUM = 3;
export const PEER_SUCCESS_RATE_MINIMUM = 0.7;
export const QUALITY_SUSPENSION_MS = 5 * 60_000;
export const QUALITY_RECOVERY_SUCCESSES = 3;

const METRIC_KEYS = [
  "todayCount", "mtdCount", "todaySimRegCount", "mtdSimRegCount",
  "active", "bar48", "bar96", "duplicates", "monthlyTarget"
] as const;

/** A parsed reply is useful only when it contains at least one real numeric metric. */
export function isUsefulGatewayResult(values: Record<string, unknown>): boolean {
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
  peerRecent: QualityOutcome[]
): boolean {
  if (ownRecent.length < QUALITY_SAMPLE_SIZE || peerRecent.length < PEER_SAMPLE_MINIMUM) return false;
  const ownInvalid = ownRecent.filter((x) => x === "INVALID").length;
  const peerValid = peerRecent.filter((x) => x === "VALID").length;
  return ownInvalid >= QUALITY_INVALID_THRESHOLD &&
    ownInvalid / ownRecent.length >= 0.6 &&
    peerValid / peerRecent.length >= PEER_SUCCESS_RATE_MINIMUM;
}

export function nextQualityState(
  current: "HEALTHY" | "SUSPECT" | "SUSPENDED" | "PROBATION",
  outcome: QualityOutcome,
  consecutiveValid: number
): { state: "HEALTHY" | "SUSPECT" | "SUSPENDED" | "PROBATION"; consecutiveValid: number } {
  if (outcome === "INVALID") {
    return { state: current === "PROBATION" ? "SUSPENDED" : "SUSPECT", consecutiveValid: 0 };
  }
  if (current === "PROBATION" || current === "SUSPECT") {
    const next = consecutiveValid + 1;
    return { state: next >= QUALITY_RECOVERY_SUCCESSES ? "HEALTHY" : current, consecutiveValid: next };
  }
  return { state: current, consecutiveValid: 0 };
}

/** Round-robin preferences make the initial allocation as even as possible. */
export function initialWorkerPreferences<T>(items: T[], workerIds: string[]): Array<string | null> {
  if (workerIds.length === 0) return items.map(() => null);
  return items.map((_, index) => workerIds[index % workerIds.length]);
}
