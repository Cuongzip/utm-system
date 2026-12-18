import type { HubFormPayload } from "@/types";

const EPS = 1e-6;

export interface LiveHubGeometryInput {
    vertiportClass?: string | null;
    controllingDimensionDM?: number | null;
    propulsionDimensionRdM?: number | null;
    tlofDiameterM?: number | null;
    fatoDiameterM?: number | null;
    safetyAreaWidthM?: number | null;
    dcaRadiusM?: number | null;
    approachBearingDeg?: number | null;
    departureBearingDeg?: number | null;
    surfaceSlopePct?: number | null;
    windConeInstalled?: boolean | null;
    emiHazardPresent?: boolean | null;
}

export interface LiveHubGeometryThresholds {
    hasEnvelopeAnchor: boolean;
    minTlofM?: number;
    minFatoM?: number;
    minFatoTlofGapM?: number;
    minSaM?: number;
    minDcaM?: number;
    recommendedTlofM?: number;
    recommendedFatoM?: number;
    recommendedSaM?: number;
    recommendedDcaM?: number;
}

export interface LiveHubGeometryEvaluation {
    compliant: boolean | null;
    violationCount: number;
    thresholds: LiveHubGeometryThresholds;
    fieldViolations: Partial<Record<keyof HubFormPayload, string>>;
    unmappedViolations: string[];
}

function toFinitePositive(val: unknown): number | null {
    return typeof val === "number" && Number.isFinite(val) && val > 0 ? val : null;
}

function toFiniteNumber(val: unknown): number | null {
    return typeof val === "number" && Number.isFinite(val) ? val : null;
}

function roundUp1(val: number): number {
    return Math.ceil((val - 1e-9) * 10) / 10;
}

export function fmtGeometryNum(val: number): string {
    return Number.isInteger(val) ? `${val}` : val.toFixed(2).replace(/\.?0+$/, "");
}

export interface GeometryViolationFormatter {
    minValue: (min: string) => string;
    requiredWithDRd: string;
    minFatoTlofGap: (min: string) => string;
    mustExceed: (min: string) => string;
    maxSlope: (max: string) => string;
    minBearingSep: (min: string) => string;
    windConeRequired: string;
    emiHazardActive: string;
}

export function evaluateHubGeometryLive(
    input: LiveHubGeometryInput,
    fmt: GeometryViolationFormatter
): LiveHubGeometryEvaluation {
    const d = toFinitePositive(input.controllingDimensionDM);
    const rd = toFinitePositive(input.propulsionDimensionRdM);
    const tlof = toFiniteNumber(input.tlofDiameterM);
    const fato = toFiniteNumber(input.fatoDiameterM);
    const sa = toFiniteNumber(input.safetyAreaWidthM);
    const dca = toFiniteNumber(input.dcaRadiusM);
    const slope = toFiniteNumber(input.surfaceSlopePct);
    const appBearing = toFiniteNumber(input.approachBearingDeg);
    const depBearing = toFiniteNumber(input.departureBearingDeg);
    const vClass = (input.vertiportClass || "CARGO_UAS").toUpperCase();

    const fieldViolations: Partial<Record<keyof HubFormPayload, string>> = {};
    const unmappedViolations: string[] = [];
    let violationCount = 0;

    const hasD = d !== null;
    const hasRd = rd !== null;
    const hasEnvelopeAnchor = hasD || hasRd;

    const thresholds: LiveHubGeometryThresholds = {
        hasEnvelopeAnchor,
    };

    if (hasEnvelopeAnchor) {
        const dVal = d ?? 0;
        const rdVal = rd ?? 0;

        let minTlof = Math.max(0.83 * dVal, rdVal);
        if (vClass === "TRANSPORT") {
            minTlof = Math.max(minTlof, 15.2);
        } else if (vClass === "HOSPITAL") {
            minTlof = Math.max(minTlof, 12.2);
        }
        thresholds.minTlofM = minTlof;

        const fatoFactor = vClass === "TRANSPORT" ? 1.66 : 1.5;
        let minFato = Math.max(fatoFactor * dVal, 2.0 * rdVal);
        if (vClass === "TRANSPORT") {
            minFato = Math.max(minFato, 30.5);
        }
        const minGap = hasD ? 0.68 * dVal : 0;
        if (hasD) {
            thresholds.minFatoTlofGapM = minGap;
        }
        thresholds.minFatoM = minFato;

        const saFactor = vClass === "TRANSPORT" ? 0.42 : vClass === "EVTOL_VERTIPORT" ? 0.5 : 0.25;
        const saFloor = vClass === "TRANSPORT" ? 9.1 : 3.0;
        const minSa = Math.max(saFloor, saFactor * dVal);
        thresholds.minSaM = minSa;

        const effectiveFatoForDca =
            fato !== null && fato > 0 ? fato : Math.max(minFato, minTlof + minGap);
        const effectiveSaForDca = sa !== null && sa > 0 ? sa : minSa;
        const minDca = effectiveFatoForDca / 2.0 + effectiveSaForDca;
        thresholds.minDcaM = minDca;

        const recTlof = roundUp1(minTlof);
        const recFato = roundUp1(Math.max(minFato, recTlof + minGap));
        const recSa = roundUp1(minSa);
        const recDca = roundUp1(recFato / 2.0 + recSa + 1.0);
        thresholds.recommendedTlofM = recTlof;
        thresholds.recommendedFatoM = recFato;
        thresholds.recommendedSaM = recSa;
        thresholds.recommendedDcaM = recDca;

        if (tlof === null) {
            violationCount++;
            fieldViolations.tlofDiameterM = fmt.requiredWithDRd;
        } else if (tlof + EPS < minTlof) {
            violationCount++;
            fieldViolations.tlofDiameterM = fmt.minValue(fmtGeometryNum(minTlof));
        }

        if (fato === null) {
            violationCount++;
            fieldViolations.fatoDiameterM = fmt.requiredWithDRd;
        } else if (fato + EPS < minFato) {
            violationCount++;
            fieldViolations.fatoDiameterM = fmt.minValue(fmtGeometryNum(minFato));
        } else if (hasD && tlof !== null && fato - tlof + EPS < minGap) {
            violationCount++;
            fieldViolations.fatoDiameterM = fmt.minFatoTlofGap(fmtGeometryNum(minGap));
        }

        if (sa === null) {
            violationCount++;
            fieldViolations.safetyAreaWidthM = fmt.requiredWithDRd;
        } else if (sa + EPS < minSa) {
            violationCount++;
            fieldViolations.safetyAreaWidthM = fmt.minValue(fmtGeometryNum(minSa));
        }

        if (dca !== null && fato !== null && sa !== null) {
            const actualMinDca = fato / 2.0 + sa;
            if (dca <= actualMinDca + EPS) {
                violationCount++;
                fieldViolations.dcaRadiusM = fmt.mustExceed(fmtGeometryNum(actualMinDca));
            }
        }
    }

    const hasAnySupplementalInput =
        hasEnvelopeAnchor ||
        slope !== null ||
        (appBearing !== null && depBearing !== null) ||
        input.windConeInstalled === false ||
        input.emiHazardPresent === true;

    if (hasEnvelopeAnchor || slope !== null) {
        if (slope !== null && slope > 2.0 + EPS) {
            violationCount++;
            fieldViolations.surfaceSlopePct = fmt.maxSlope("2");
        }
    }

    if (hasEnvelopeAnchor || (appBearing !== null && depBearing !== null)) {
        if (appBearing !== null && depBearing !== null) {
            const rawDiff = Math.abs(appBearing - depBearing) % 360.0;
            const angularSep = rawDiff > 180.0 ? 360.0 - rawDiff : rawDiff;
            if (angularSep + EPS < 90.0) {
                violationCount++;
                fieldViolations.approachBearingDeg = fmt.minBearingSep("90");
            }
        }
    }

    if (hasEnvelopeAnchor) {
        if (input.windConeInstalled === false) {
            violationCount++;
            unmappedViolations.push(fmt.windConeRequired);
        }
        if (input.emiHazardPresent === true) {
            violationCount++;
            unmappedViolations.push(fmt.emiHazardActive);
        }
    }

    const compliant = !hasAnySupplementalInput
        ? null
        : hasEnvelopeAnchor
          ? violationCount === 0
          : violationCount > 0
            ? false
            : null;

    return {
        compliant,
        violationCount,
        thresholds,
        fieldViolations,
        unmappedViolations,
    };
}

export function buildCompliantHubGeometryPatch(
    input: LiveHubGeometryInput,
    thresholds: LiveHubGeometryThresholds
): Partial<HubFormPayload> {
    if (!thresholds.hasEnvelopeAnchor) return {};

    const patch: Partial<HubFormPayload> = {
        windConeInstalled: true,
        emiHazardPresent: false,
    };

    if (thresholds.recommendedTlofM !== undefined) {
        patch.tlofDiameterM = thresholds.recommendedTlofM;
    }
    if (thresholds.recommendedFatoM !== undefined) {
        patch.fatoDiameterM = thresholds.recommendedFatoM;
    }
    if (thresholds.recommendedSaM !== undefined) {
        patch.safetyAreaWidthM = thresholds.recommendedSaM;
    }
    if (thresholds.recommendedDcaM !== undefined) {
        patch.dcaRadiusM = thresholds.recommendedDcaM;
    }

    const slope = toFiniteNumber(input.surfaceSlopePct);
    if (slope === null || slope < 0 || slope > 2.0 + EPS) {
        patch.surfaceSlopePct = 1.5;
    }

    const appBearing = toFiniteNumber(input.approachBearingDeg);
    const depBearing = toFiniteNumber(input.departureBearingDeg);
    if (appBearing !== null && depBearing !== null) {
        const normalizedApp = ((appBearing % 360) + 360) % 360;
        const normalizedDep = ((depBearing % 360) + 360) % 360;
        const rawDiff = Math.abs(normalizedApp - normalizedDep) % 360.0;
        const angularSep = rawDiff > 180.0 ? 360.0 - rawDiff : rawDiff;
        if (angularSep + EPS < 90.0) {
            patch.approachBearingDeg = Math.round(normalizedApp * 10) / 10;
            patch.departureBearingDeg = Math.round(((normalizedApp + 180.0) % 360.0) * 10) / 10;
        }
    }

    return patch;
}
