import { describe, expect, it } from "vitest";
import {
  INTER_USER_COOLDOWN_MS,
  CANCELLATION_SAFETY_COOLDOWN_MS,
  isPriorityGatewayAvailable,
  laterIsoDeadline,
  DEFAULT_QUALITY_POLICY,
  qualityPolicyFromEnv,
  initialWorkerPreferences,
  isUsefulGatewayResult,
  nextQualityState,
  shouldSuspendGateway
} from "./adaptive";

describe("adaptive Gateway policy", () => {
  it("starts with an even round-robin allocation across ready workers", () => {
    expect(initialWorkerPreferences(["a","b","c","d","e"], ["phone-a","phone-b"])).toEqual(["phone-a","phone-b","phone-a","phone-b","phone-a"]);
    expect(initialWorkerPreferences(["a","b"], [])).toEqual([null,null]);
  });

  it("uses a separate two-minute requester cooldown", () => {
    expect(INTER_USER_COOLDOWN_MS).toBe(120_000);
  });

  it("enforces a four-minute shared cooldown after confirmed-send cancellation", () => {
    expect(CANCELLATION_SAFETY_COOLDOWN_MS).toBe(240_000);
  });

  it("retains owner priority while the Gateway is present even before readiness is challenged", () => {
    const online = {
      owner_user_id: "owner-a",
      revoked_at: null,
      health_state: "NOT_READY",
      heartbeat_at: "2026-11-22T12:00:30.000Z"
    };
    const now = Date.parse("2026-11-22T12:01:00.000Z");
    expect(isPriorityGatewayAvailable(online, "owner-a", now)).toBe(true);
    expect(isPriorityGatewayAvailable({ ...online, heartbeat_at: "2026-11-22T11:58:59.000Z" }, "owner-a", now)).toBe(false);
    expect(isPriorityGatewayAvailable({ ...online, health_state: "QUARANTINED" }, "owner-a", now)).toBe(false);
    expect(isPriorityGatewayAvailable({ ...online, revoked_at: "2026-11-22T12:00:30.000Z" }, "owner-a", now)).toBe(false);
    expect(isPriorityGatewayAvailable(online, "owner-b", now)).toBe(false);
    expect(isPriorityGatewayAvailable(null, "owner-a", now)).toBe(false);
  });

  it("preserves the longer cancellation deadline when a requester turn ends", () => {
    const minimum = "2026-11-22T12:02:00.000Z";
    expect(laterIsoDeadline("2026-11-22T12:04:00.000Z", minimum)).toBe("2026-11-22T12:04:00.000Z");
    expect(laterIsoDeadline("2026-11-22T12:01:00.000Z", minimum)).toBe(minimum);
    expect(laterIsoDeadline(null, minimum)).toBe(minimum);
  });

  it("allows conservative quality thresholds to be configured within safe bounds", () => {
    expect(qualityPolicyFromEnv({GATEWAY_QUALITY_SAMPLE_SIZE:"8",GATEWAY_QUALITY_INVALID_THRESHOLD:"4",GATEWAY_PEER_SAMPLE_MINIMUM:"5",GATEWAY_PEER_SUCCESS_RATE_MINIMUM:"0.8",GATEWAY_QUALITY_SUSPENSION_MS:"600000",GATEWAY_QUALITY_RECOVERY_SUCCESSES:"4"})).toEqual({
      sampleSize:8,invalidThreshold:4,peerSampleMinimum:5,peerSuccessRateMinimum:0.8,suspensionMs:600000,recoverySuccesses:4
    });
    expect(qualityPolicyFromEnv({GATEWAY_QUALITY_SAMPLE_SIZE:"1"}).sampleSize).toBe(3);
  });

  it("accepts numeric zero and the Full-app SUCCESS/NOT_FOUND statuses", () => {
    expect(isUsefulGatewayResult({ todayCount: 0, mtdCount: 0 })).toBe(true);
    expect(isUsefulGatewayResult({ status: "SUCCESS", todaySimRegCount: null, mtdSimRegCount: null })).toBe(true);
    expect(isUsefulGatewayResult({ status: "NOT_FOUND" })).toBe(true);
    expect(isUsefulGatewayResult({ todayCount: null, mtdCount: null, reportDateTime: "12:00" })).toBe(false);
  });

  it("does not suspend a Gateway from one or two invalid results", () => {
    expect(shouldSuspendGateway(["INVALID", "INVALID"], ["VALID", "VALID", "VALID"])).toBe(false);
  });

  it("suspends only when its rolling sample is poor and peers are succeeding", () => {
    expect(shouldSuspendGateway(
      ["INVALID", "INVALID", "INVALID", "VALID", "INVALID"],
      ["VALID", "VALID", "VALID", "VALID"]
    )).toBe(true);
    expect(shouldSuspendGateway(
      ["INVALID", "INVALID", "INVALID", "INVALID", "INVALID"],
      ["INVALID", "INVALID", "INVALID"]
    )).toBe(false);
  });

  it("requires three consecutive valid results to recover from probation", () => {
    expect(nextQualityState("PROBATION", "VALID", 0)).toEqual({ state: "PROBATION", consecutiveValid: 1 });
    expect(nextQualityState("PROBATION", "VALID", 2)).toEqual({ state: "HEALTHY", consecutiveValid: 3 });
    expect(nextQualityState("PROBATION", "INVALID", 2)).toEqual({ state: "SUSPENDED", consecutiveValid: 0 });
  });
});
