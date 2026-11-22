import { describe, expect, it } from "vitest";
import {
  INTER_USER_COOLDOWN_MS,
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

  it("allows conservative quality thresholds to be configured within safe bounds", () => {
    expect(qualityPolicyFromEnv({GATEWAY_QUALITY_SAMPLE_SIZE:"8",GATEWAY_QUALITY_INVALID_THRESHOLD:"4",GATEWAY_PEER_SAMPLE_MINIMUM:"5",GATEWAY_PEER_SUCCESS_RATE_MINIMUM:"0.8",GATEWAY_QUALITY_SUSPENSION_MS:"600000",GATEWAY_QUALITY_RECOVERY_SUCCESSES:"4"})).toEqual({
      sampleSize:8,invalidThreshold:4,peerSampleMinimum:5,peerSuccessRateMinimum:0.8,suspensionMs:600000,recoverySuccesses:4
    });
    expect(qualityPolicyFromEnv({GATEWAY_QUALITY_SAMPLE_SIZE:"1"}).sampleSize).toBe(DEFAULT_QUALITY_POLICY.sampleSize);
  });

  it("accepts numeric zero as a useful result and rejects empty metrics", () => {
    expect(isUsefulGatewayResult({ todayCount: 0, mtdCount: 0 })).toBe(true);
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
