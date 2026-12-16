import type { BenchmarkMode } from "@/types";

export interface ReferenceAblationRow {
    uavCount: number;
    mode: BenchmarkMode;
    nmacMean: number;
    nmacCiLow: number;
    nmacCiHigh: number;
    losMean: number;
    nfzMean: number;
    l1InterceptionPct: number;
    acasRaMean: number;
    delaySec: number;
    deltaWh: number;
    deltaSocPct: number;
    extraDistanceM: number;
    tickP50Ms: number;
    tickP95Ms: number;
    execP95Ms: number;
    coldLlmP50Ms: number;
    cacheHitPct: number;
}

export interface ReferenceWilcoxonRow {
    uavCount: number;
    comparison: string;
    nmacP: string;
    losP: string;
    acasRaP: string;
}

export interface ReferenceComponentAblationSummary {
    staticFixed: {
        nmacMean: number;
        nmacCi: string;
        losMean: number;
        nfzMean: number;
        acasRaMean: number;
        acasRaCi: string;
        l1InterceptionPct: number;
        l1Ci: string;
    };
    adaptiveTubeAstar: {
        nmacMean: number;
        nmacCi: string;
        losMean: number;
        nfzMean: number;
        acasRaMean: number;
        acasRaCi: string;
        l1InterceptionPct: number;
        l1Ci: string;
    };
    deltas: {
        nmacDeltaLabel: string;
        nmacP: string;
        acasRaDeltaLabel: string;
        acasRaP: string;
        l1DeltaLabel: string;
        l1P: string;
    };
}

export interface ReferenceRobustnessCell {
    gpsSigmaM: number;
    c2MaxSec: number;
    nmacMean: number;
    losMean: number;
    acasRaMean: number;
    l1InterceptionPct: number;
}

export interface ReferenceFigureMeta {
    id: "fig1" | "fig2" | "fig3" | "fig4" | "fig5" | "fig6";
    filename: string;
}
