import { describe, expect, it } from "vitest";
import { buildCompliantHubGeometryPatch, evaluateHubGeometryLive } from "../evaluateHubGeometry";

const fmt = {
    minValue: (min: string) => `Min >= ${min} m`,
    requiredWithDRd: "Required",
    minFatoTlofGap: (min: string) => `Gap >= ${min} m`,
    mustExceed: (min: string) => `> ${min} m`,
    maxSlope: (max: string) => `<= ${max}%`,
    minBearingSep: (min: string) => `>= ${min} deg`,
    windConeRequired: "Wind cone required",
    emiHazardActive: "EMI hazard",
};

describe("evaluateHubGeometryLive (FAA EB 105A / EASA PTS-VPT-DSN)", () => {
    it("returns null compliance when no geometry inputs are provided", () => {
        const res = evaluateHubGeometryLive(
            { windConeInstalled: true, emiHazardPresent: false },
            fmt
        );
        expect(res.compliant).toBeNull();
        expect(res.violationCount).toBe(0);
    });

    it("computes live thresholds and flags exact field violations matching backend HubGeometryComplianceEvaluator", () => {
        const res = evaluateHubGeometryLive(
            {
                vertiportClass: "EVTOL_VERTIPORT",
                controllingDimensionDM: 14,
                propulsionDimensionRdM: 11,
                tlofDiameterM: 10,
                fatoDiameterM: 19,
                safetyAreaWidthM: 2.5,
                dcaRadiusM: 11,
                surfaceSlopePct: 3.5,
                approachBearingDeg: 90,
                departureBearingDeg: 135,
                windConeInstalled: true,
                emiHazardPresent: false,
            },
            fmt
        );

        expect(res.compliant).toBe(false);
        expect(res.thresholds.minTlofM).toBeCloseTo(11.62, 2);
        expect(res.thresholds.minFatoM).toBeCloseTo(22.0, 2);
        expect(res.thresholds.minSaM).toBeCloseTo(7.0, 2);
        expect(res.fieldViolations.tlofDiameterM).toBe("Min >= 11.62 m");
        expect(res.fieldViolations.fatoDiameterM).toBe("Min >= 22 m");
        expect(res.fieldViolations.safetyAreaWidthM).toBe("Min >= 7 m");
        expect(res.fieldViolations.dcaRadiusM).toBe("> 12 m");
        expect(res.fieldViolations.surfaceSlopePct).toBe("<= 2%");
        expect(res.fieldViolations.approachBearingDeg).toBe(">= 90 deg");
    });

    it("passes compliance when recommended minimums are applied", () => {
        const initial = evaluateHubGeometryLive(
            {
                vertiportClass: "EVTOL_VERTIPORT",
                controllingDimensionDM: 14,
                propulsionDimensionRdM: 11,
                windConeInstalled: true,
                emiHazardPresent: false,
            },
            fmt
        );

        const filled = evaluateHubGeometryLive(
            {
                vertiportClass: "EVTOL_VERTIPORT",
                controllingDimensionDM: 14,
                propulsionDimensionRdM: 11,
                tlofDiameterM: initial.thresholds.recommendedTlofM,
                fatoDiameterM: initial.thresholds.recommendedFatoM,
                safetyAreaWidthM: initial.thresholds.recommendedSaM,
                dcaRadiusM: initial.thresholds.recommendedDcaM,
                surfaceSlopePct: 1.5,
                approachBearingDeg: 90,
                departureBearingDeg: 270,
                windConeInstalled: true,
                emiHazardPresent: false,
            },
            fmt
        );

        expect(filled.compliant).toBe(true);
        expect(filled.violationCount).toBe(0);
    });

    it("normalizes invalid slope, missing wind cone, EMI flag, and narrow bearing gap via buildCompliantHubGeometryPatch", () => {
        const nonCompliantInput = {
            vertiportClass: "CARGO_UAS",
            controllingDimensionDM: 14.5,
            propulsionDimensionRdM: 3.2,
            tlofDiameterM: 9,
            fatoDiameterM: 18,
            safetyAreaWidthM: 2,
            dcaRadiusM: 10,
            surfaceSlopePct: 2.6,
            approachBearingDeg: 310,
            departureBearingDeg: 330,
            windConeInstalled: false,
            emiHazardPresent: true,
        };

        const before = evaluateHubGeometryLive(nonCompliantInput, fmt);
        expect(before.compliant).toBe(false);
        expect(before.fieldViolations.surfaceSlopePct).toBe("<= 2%");
        expect(before.unmappedViolations).toContain("Wind cone required");

        const patch = buildCompliantHubGeometryPatch(nonCompliantInput, before.thresholds);
        const after = evaluateHubGeometryLive({ ...nonCompliantInput, ...patch }, fmt);

        expect(after.compliant).toBe(true);
        expect(after.violationCount).toBe(0);
        expect(patch.surfaceSlopePct).toBe(1.5);
        expect(patch.windConeInstalled).toBe(true);
        expect(patch.emiHazardPresent).toBe(false);
        expect(patch.departureBearingDeg).toBe(130);
    });
});
