import { describe, expect, it } from "vitest";
import { classifyCancellation, cooldownExpiry, mayAcceptLateReplyAfterDisconnect, maySafelyRetryExpiredAttempt, queueExpiryCutoff, replyTimeoutSeconds, requiresGatewayQuarantine, DEFAULT_GATEWAY_QUARANTINE_WINDOW_MS, gatewayQuarantineExpiry, gatewayQuarantineWindowMs, isGatewayQuarantineExpired } from "./safety";

describe("Gateway timing and cancellation safety", () => {
  it("expires unclaimed queue work after six hours", () => {
    expect(queueExpiryCutoff(Date.parse("2026-11-21T12:00:00.000Z"))).toBe("2026-11-21T06:00:00.000Z");
  });
  it("keeps Standard at 120 seconds and Partner at 180 seconds", () => {
    expect(replyTimeoutSeconds("standard")).toBe(120);
    expect(replyTimeoutSeconds("Partner menu")).toBe(180);
  });
  it("keeps a sent request in flight when cancellation is requested", () => {
    expect(classifyCancellation({state:"AWAITING_REPLY",sendStartedAt:"2026-11-21T00:00:00.000Z",smsSentAt:"2026-11-21T00:00:01.000Z"},"AWAITING_REPLY")).toBe("CANCEL_REQUESTED_IN_FLIGHT");
    expect(classifyCancellation({state:"LEASED"},"LEASED")).toBe("CANCELLED_BEFORE_SEND");
    expect(classifyCancellation({state:"SENDING"},"SENDING")).toBe("BLOCKED_QUARANTINED");
  });
  it("calculates the independent two-minute requester quiet interval", () => {
    expect(cooldownExpiry(Date.parse("2026-11-21T00:00:00.000Z"))).toBe("2026-11-21T00:02:00.000Z");
  });
  it("never automatically retries a possible-send state", () => {
    expect(maySafelyRetryExpiredAttempt("LEASED")).toBe(true);
    expect(maySafelyRetryExpiredAttempt("LEASED","sent-started")).toBe(false);
    expect(maySafelyRetryExpiredAttempt("SENDING")).toBe(false);
    expect(requiresGatewayQuarantine("AWAITING_REPLY")).toBe(true);
    expect(requiresGatewayQuarantine("AMBIGUOUS")).toBe(true);
  });
  it("accepts a reply received inside the original window after a reply-timeout transition", () => {
    const base = {
      attemptState: "AMBIGUOUS", jobState: "AMBIGUOUS", failureCode: "REPLY_WINDOW_EXPIRED",
      activeAttemptId: "attempt-1", attemptId: "attempt-1",
      sendStartedAt: "2026-12-14T09:59:59.500Z", smsSentAt: "2026-12-14T10:00:00.000Z", replyDeadlineAt: "2026-12-14T10:02:00.000Z",
      receivedAt: "2026-12-14T10:01:59.000Z"
    };
    expect(mayAcceptLateReplyAfterDisconnect(base)).toBe(true);
    expect(mayAcceptLateReplyAfterDisconnect({...base, receivedAt:"2026-12-14T10:02:00.001Z"})).toBe(false);
    expect(mayAcceptLateReplyAfterDisconnect({...base, activeAttemptId:"new-attempt"})).toBe(false);
    expect(mayAcceptLateReplyAfterDisconnect({...base, failureCode:"SEND_STATE_UNCERTAIN"})).toBe(false);
    expect(mayAcceptLateReplyAfterDisconnect({...base, smsSentAt:null})).toBe(false);
    expect(mayAcceptLateReplyAfterDisconnect({...base, receivedAt:"2026-12-14T09:59:59.700Z"})).toBe(true);
    expect(mayAcceptLateReplyAfterDisconnect({...base, sendStartedAt:"2026-12-14T10:00:00.100Z"})).toBe(false);
  });

  it("uses a configurable ten-minute quarantine window and expires only at its deadline", () => {
    const start = "2026-12-14T10:00:00.000Z";
    expect(DEFAULT_GATEWAY_QUARANTINE_WINDOW_MS).toBe(600000);
    expect(gatewayQuarantineWindowMs()).toBe(600000);
    expect(gatewayQuarantineWindowMs("15")).toBe(900000);
    expect(gatewayQuarantineWindowMs("0")).toBe(600000);
    const expiry = gatewayQuarantineExpiry(start);
    expect(expiry).toBe("2026-12-14T10:10:00.000Z");
    expect(isGatewayQuarantineExpired(expiry, Date.parse("2026-12-14T10:09:59.999Z"))).toBe(false);
    expect(isGatewayQuarantineExpired(expiry, Date.parse("2026-12-14T10:10:00.000Z"))).toBe(true);
    expect(isGatewayQuarantineExpired(null, Date.parse("2026-12-14T10:10:00.000Z"))).toBe(false);
  });

});
