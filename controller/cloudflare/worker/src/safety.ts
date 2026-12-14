export type AttemptState = "LEASED" | "SENDING" | "AWAITING_REPLY" | "AMBIGUOUS" | "COMPLETED" | "REJECTED";
export type CancellationOutcome = "CANCELLED_BEFORE_SEND" | "CANCEL_REQUESTED_IN_FLIGHT" | "BLOCKED_QUARANTINED";

/** Unclaimed queue work expires after six hours; sent/uncertain attempts are never covered by this TTL. */
export const QUEUED_JOB_MAX_AGE_MS = 6 * 60 * 60 * 1000;

export function queueExpiryCutoff(nowMs: number): string {
  return new Date(nowMs - QUEUED_JOB_MAX_AGE_MS).toISOString();
}

export function replyTimeoutSeconds(profile: string): number {
  return /partner/i.test(profile) ? 180 : 120;
}

/** Classify cancellation only from persisted attempt/job state and SMS_SENT evidence. */
export function classifyCancellation(
  attempt: { state: AttemptState; sendStartedAt?: string | null; smsSentAt?: string | null },
  jobState: AttemptState,
): CancellationOutcome | null {
  if (attempt.state === "LEASED" && jobState === "LEASED" && !attempt.sendStartedAt && !attempt.smsSentAt) {
    return "CANCELLED_BEFORE_SEND";
  }
  if (attempt.state === "AWAITING_REPLY" && jobState === "AWAITING_REPLY" && !!attempt.sendStartedAt && !!attempt.smsSentAt) {
    return "CANCEL_REQUESTED_IN_FLIGHT";
  }
  if (attempt.state === "SENDING" || attempt.state === "AMBIGUOUS" || jobState === "SENDING" || jobState === "AMBIGUOUS") {
    return "BLOCKED_QUARANTINED";
  }
  return null;
}

export function cooldownExpiry(nowMs: number): string {
  return new Date(nowMs + 2 * 60 * 1000).toISOString();
}

export function maySafelyRetryExpiredAttempt(state: AttemptState, sendStartedAt?: string | null, smsSentAt?: string | null): boolean {
  return state === "LEASED" && !sendStartedAt && !smsSentAt;
}

/**
 * A late transport is recoverable only when the controller timed out an already
 * confirmed SMS send, the reply was received inside that original reply window,
 * and this attempt is still the job's active attempt. This never authorizes resend.
 */
export function mayAcceptLateReplyAfterDisconnect(input: {
  attemptState: string;
  jobState: string;
  failureCode?: string | null;
  activeAttemptId?: string | null;
  attemptId: string;
  sendStartedAt?: string | null;
  smsSentAt?: string | null;
  replyDeadlineAt?: string | null;
  receivedAt: string;
}): boolean {
  if (input.attemptState !== "AMBIGUOUS" || input.jobState !== "AMBIGUOUS" ||
      input.failureCode !== "REPLY_WINDOW_EXPIRED" ||
      !input.activeAttemptId || input.activeAttemptId !== input.attemptId ||
      !input.sendStartedAt || !input.smsSentAt || !input.replyDeadlineAt) return false;
  const started = Date.parse(input.sendStartedAt);
  const sent = Date.parse(input.smsSentAt);
  const deadline = Date.parse(input.replyDeadlineAt);
  const received = Date.parse(input.receivedAt);
  return Number.isFinite(started) && Number.isFinite(sent) && Number.isFinite(deadline) && Number.isFinite(received) &&
    sent >= started && deadline >= sent && received >= started && received <= deadline;
}

export function requiresGatewayQuarantine(state: AttemptState): boolean {
  return state === "SENDING" || state === "AWAITING_REPLY" || state === "AMBIGUOUS";
}

/** Default maximum time a requester may wait on an uncertain quarantined Gateway job. */
export const DEFAULT_GATEWAY_QUARANTINE_WINDOW_MS = 10 * 60 * 1000;

export function gatewayQuarantineWindowMs(configuredMinutes?: string | number | null): number {
  const parsed = Number(configuredMinutes ?? 10);
  const minutes = Number.isFinite(parsed) && parsed >= 1 && parsed <= 60 ? parsed : 10;
  return minutes * 60 * 1000;
}

export function gatewayQuarantineExpiry(startedAt: string, windowMs = DEFAULT_GATEWAY_QUARANTINE_WINDOW_MS): string {
  const started = Date.parse(startedAt);
  if (!Number.isFinite(started)) throw new Error("Invalid quarantine start timestamp");
  if (!Number.isFinite(windowMs) || windowMs < 1) throw new Error("Invalid quarantine window");
  return new Date(started + windowMs).toISOString();
}

export function isGatewayQuarantineExpired(expiresAt: string | null | undefined, nowMs: number): boolean {
  if (!expiresAt) return false;
  const expiry = Date.parse(expiresAt);
  return Number.isFinite(expiry) && expiry <= nowMs;
}
