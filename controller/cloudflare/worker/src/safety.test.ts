import { describe, expect, it } from "vitest";
import { classifyCancellation, cooldownExpiry, maySafelyRetryExpiredAttempt, queueExpiryCutoff, replyTimeoutSeconds, requiresGatewayQuarantine } from "./safety";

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
});
