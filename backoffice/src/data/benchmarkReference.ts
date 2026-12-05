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
    id: string;
    filename: string;
    titleEn: string;
    titleVi: string;
    captionEn: string;
    captionVi: string;
}

export const REFERENCE_ABLATION_ROWS: readonly ReferenceAblationRow[] = [
    {
        uavCount: 10,
        mode: "BASELINE",
        nmacMean: 7.0,
        nmacCiLow: 7.0,
        nmacCiHigh: 7.0,
        losMean: 7.0,
        nfzMean: 0.0,
        l1InterceptionPct: 0.0,
        acasRaMean: 0.0,
        delaySec: 0.0,
        deltaWh: 0.0,
        deltaSocPct: 0.0,
        extraDistanceM: 0.0,
        tickP50Ms: 0.0,
        tickP95Ms: 0.0,
        execP95Ms: 0.0,
        coldLlmP50Ms: 0,
        cacheHitPct: 0.0,
    },
    {
        uavCount: 10,
        mode: "ACAS_ONLY",
        nmacMean: 1.18,
        nmacCiLow: 0.98,
        nmacCiHigh: 1.38,
        losMean: 3.06,
        nfzMean: 0.0,
        l1InterceptionPct: 0.0,
        acasRaMean: 19.9,
        delaySec: 0.0,
        deltaWh: 0.49,
        deltaSocPct: 0.1,
        extraDistanceM: 0.0,
        tickP50Ms: 0.0,
        tickP95Ms: 0.0,
        execP95Ms: 0.0,
        coldLlmP50Ms: 0,
        cacheHitPct: 0.0,
    },
    {
        uavCount: 10,
        mode: "TWO_LAYER_DETERMINISTIC",
        nmacMean: 0.06,
        nmacCiLow: 0.0,
        nmacCiHigh: 0.16,
        losMean: 0.9,
        nfzMean: 0.16,
        l1InterceptionPct: 75.5,
        acasRaMean: 2.56,
        delaySec: 5.6,
        deltaWh: 0.71,
        deltaSocPct: 0.14,
        extraDistanceM: 66.6,
        tickP50Ms: 0.89,
        tickP95Ms: 31.51,
        execP95Ms: 76.27,
        coldLlmP50Ms: 0,
        cacheHitPct: 0.0,
    },
    {
        uavCount: 10,
        mode: "TWO_LAYER_HYBRID_AI",
        nmacMean: 0.02,
        nmacCiLow: 0.0,
        nmacCiHigh: 0.06,
        losMean: 0.72,
        nfzMean: 0.08,
        l1InterceptionPct: 79.5,
        acasRaMean: 2.0,
        delaySec: 5.3,
        deltaWh: 0.68,
        deltaSocPct: 0.14,
        extraDistanceM: 67.2,
        tickP50Ms: 0.48,
        tickP95Ms: 20.78,
        execP95Ms: 49.56,
        coldLlmP50Ms: 2718,
        cacheHitPct: 80.1,
    },
    {
        uavCount: 25,
        mode: "BASELINE",
        nmacMean: 18.98,
        nmacCiLow: 18.88,
        nmacCiHigh: 19.1,
        losMean: 19.62,
        nfzMean: 0.12,
        l1InterceptionPct: 0.0,
        acasRaMean: 0.0,
        delaySec: 0.0,
        deltaWh: 0.0,
        deltaSocPct: 0.0,
        extraDistanceM: 0.0,
        tickP50Ms: 0.0,
        tickP95Ms: 0.0,
        execP95Ms: 0.0,
        coldLlmP50Ms: 0,
        cacheHitPct: 0.0,
    },
    {
        uavCount: 25,
        mode: "ACAS_ONLY",
        nmacMean: 2.98,
        nmacCiLow: 2.76,
        nmacCiHigh: 3.2,
        losMean: 8.46,
        nfzMean: 0.12,
        l1InterceptionPct: 0.0,
        acasRaMean: 44.84,
        delaySec: 0.0,
        deltaWh: 0.37,
        deltaSocPct: 0.07,
        extraDistanceM: 0.0,
        tickP50Ms: 0.0,
        tickP95Ms: 0.0,
        execP95Ms: 0.0,
        coldLlmP50Ms: 0,
        cacheHitPct: 0.0,
    },
    {
        uavCount: 25,
        mode: "TWO_LAYER_DETERMINISTIC",
        nmacMean: 0.2,
        nmacCiLow: 0.1,
        nmacCiHigh: 0.3,
        losMean: 2.24,
        nfzMean: 0.22,
        l1InterceptionPct: 65.7,
        acasRaMean: 6.52,
        delaySec: 8.6,
        deltaWh: 0.91,
        deltaSocPct: 0.18,
        extraDistanceM: 68.9,
        tickP50Ms: 1.52,
        tickP95Ms: 88.09,
        execP95Ms: 184.12,
        coldLlmP50Ms: 0,
        cacheHitPct: 0.0,
    },
    {
        uavCount: 25,
        mode: "TWO_LAYER_HYBRID_AI",
        nmacMean: 0.18,
        nmacCiLow: 0.08,
        nmacCiHigh: 0.3,
        losMean: 2.04,
        nfzMean: 0.18,
        l1InterceptionPct: 66.7,
        acasRaMean: 6.26,
        delaySec: 8.7,
        deltaWh: 0.92,
        deltaSocPct: 0.18,
        extraDistanceM: 67.9,
        tickP50Ms: 1.28,
        tickP95Ms: 59.62,
        execP95Ms: 125.72,
        coldLlmP50Ms: 2623,
        cacheHitPct: 86.5,
    },
    {
        uavCount: 50,
        mode: "BASELINE",
        nmacMean: 25.6,
        nmacCiLow: 25.36,
        nmacCiHigh: 25.86,
        losMean: 27.98,
        nfzMean: 0.34,
        l1InterceptionPct: 0.0,
        acasRaMean: 0.0,
        delaySec: 0.0,
        deltaWh: 0.0,
        deltaSocPct: 0.0,
        extraDistanceM: 0.0,
        tickP50Ms: 0.0,
        tickP95Ms: 0.0,
        execP95Ms: 0.0,
        coldLlmP50Ms: 0,
        cacheHitPct: 0.0,
    },
    {
        uavCount: 50,
        mode: "ACAS_ONLY",
        nmacMean: 3.9,
        nmacCiLow: 3.68,
        nmacCiHigh: 4.12,
        losMean: 11.12,
        nfzMean: 0.34,
        l1InterceptionPct: 0.0,
        acasRaMean: 58.8,
        delaySec: 0.0,
        deltaWh: 0.27,
        deltaSocPct: 0.05,
        extraDistanceM: 0.0,
        tickP50Ms: 0.0,
        tickP95Ms: 0.0,
        execP95Ms: 0.0,
        coldLlmP50Ms: 0,
        cacheHitPct: 0.0,
    },
    {
        uavCount: 50,
        mode: "TWO_LAYER_DETERMINISTIC",
        nmacMean: 0.22,
        nmacCiLow: 0.1,
        nmacCiHigh: 0.36,
        losMean: 3.22,
        nfzMean: 0.36,
        l1InterceptionPct: 65.2,
        acasRaMean: 9.52,
        delaySec: 5.9,
        deltaWh: 0.65,
        deltaSocPct: 0.13,
        extraDistanceM: 45.7,
        tickP50Ms: 9.09,
        tickP95Ms: 289.51,
        execP95Ms: 509.45,
        coldLlmP50Ms: 0,
        cacheHitPct: 0.0,
    },
    {
        uavCount: 50,
        mode: "TWO_LAYER_HYBRID_AI",
        nmacMean: 0.26,
        nmacCiLow: 0.12,
        nmacCiHigh: 0.42,
        losMean: 3.08,
        nfzMean: 0.34,
        l1InterceptionPct: 64.7,
        acasRaMean: 9.8,
        delaySec: 5.8,
        deltaWh: 0.64,
        deltaSocPct: 0.13,
        extraDistanceM: 42.9,
        tickP50Ms: 9.06,
        tickP95Ms: 197.17,
        execP95Ms: 347.79,
        coldLlmP50Ms: 2617,
        cacheHitPct: 83.6,
    },
    {
        uavCount: 100,
        mode: "BASELINE",
        nmacMean: 27.68,
        nmacCiLow: 27.18,
        nmacCiHigh: 28.2,
        losMean: 39.54,
        nfzMean: 0.58,
        l1InterceptionPct: 0.0,
        acasRaMean: 0.0,
        delaySec: 0.0,
        deltaWh: 0.0,
        deltaSocPct: 0.0,
        extraDistanceM: 0.0,
        tickP50Ms: 0.0,
        tickP95Ms: 0.0,
        execP95Ms: 0.0,
        coldLlmP50Ms: 0,
        cacheHitPct: 0.0,
    },
    {
        uavCount: 100,
        mode: "ACAS_ONLY",
        nmacMean: 3.86,
        nmacCiLow: 3.54,
        nmacCiHigh: 4.18,
        losMean: 14.78,
        nfzMean: 0.58,
        l1InterceptionPct: 0.0,
        acasRaMean: 73.56,
        delaySec: 0.0,
        deltaWh: 0.21,
        deltaSocPct: 0.04,
        extraDistanceM: 0.0,
        tickP50Ms: 0.0,
        tickP95Ms: 0.0,
        execP95Ms: 0.0,
        coldLlmP50Ms: 0,
        cacheHitPct: 0.0,
    },
    {
        uavCount: 100,
        mode: "TWO_LAYER_DETERMINISTIC",
        nmacMean: 0.66,
        nmacCiLow: 0.4,
        nmacCiHigh: 0.94,
        losMean: 6.08,
        nfzMean: 0.58,
        l1InterceptionPct: 60.4,
        acasRaMean: 17.42,
        delaySec: 4.4,
        deltaWh: 0.52,
        deltaSocPct: 0.1,
        extraDistanceM: 30.1,
        tickP50Ms: 7.37,
        tickP95Ms: 279.0,
        execP95Ms: 445.36,
        coldLlmP50Ms: 0,
        cacheHitPct: 0.0,
    },
    {
        uavCount: 100,
        mode: "TWO_LAYER_HYBRID_AI",
        nmacMean: 0.82,
        nmacCiLow: 0.56,
        nmacCiHigh: 1.08,
        losMean: 6.52,
        nfzMean: 0.58,
        l1InterceptionPct: 57.0,
        acasRaMean: 20.46,
        delaySec: 4.2,
        deltaWh: 0.51,
        deltaSocPct: 0.1,
        extraDistanceM: 26.1,
        tickP50Ms: 6.91,
        tickP95Ms: 162.0,
        execP95Ms: 254.93,
        coldLlmP50Ms: 2590,
        cacheHitPct: 76.5,
    },
];

export const REFERENCE_WILCOXON_ROWS: readonly ReferenceWilcoxonRow[] = [
    {
        uavCount: 10,
        comparison: "HYBRID_AI vs BASELINE",
        nmacP: "2.46e-12",
        losP: "2.43e-10",
        acasRaP: "--",
    },
    {
        uavCount: 10,
        comparison: "HYBRID_AI vs ACAS_ONLY",
        nmacP: "1.26e-08",
        losP: "--",
        acasRaP: "7.75e-10",
    },
    {
        uavCount: 25,
        comparison: "HYBRID_AI vs BASELINE",
        nmacP: "1.23e-10",
        losP: "6.34e-10",
        acasRaP: "--",
    },
    {
        uavCount: 25,
        comparison: "HYBRID_AI vs ACAS_ONLY",
        nmacP: "6.35e-10",
        losP: "--",
        acasRaP: "7.38e-10",
    },
    {
        uavCount: 50,
        comparison: "HYBRID_AI vs BASELINE",
        nmacP: "4.08e-10",
        losP: "7.08e-10",
        acasRaP: "--",
    },
    {
        uavCount: 50,
        comparison: "HYBRID_AI vs ACAS_ONLY",
        nmacP: "5.03e-10",
        losP: "--",
        acasRaP: "7.47e-10",
    },
    {
        uavCount: 100,
        comparison: "HYBRID_AI vs BASELINE",
        nmacP: "6.49e-10",
        losP: "7.31e-10",
        acasRaP: "--",
    },
    {
        uavCount: 100,
        comparison: "HYBRID_AI vs ACAS_ONLY",
        nmacP: "1.29e-09",
        losP: "--",
        acasRaP: "7.50e-10",
    },
];

export const REFERENCE_COMPONENT_ABLATION: ReferenceComponentAblationSummary = {
    staticFixed: {
        nmacMean: 0.4,
        nmacCi: "0.24 – 0.58",
        losMean: 3.12,
        nfzMean: 0.4,
        acasRaMean: 13.02,
        acasRaCi: "11.18 – 15.00",
        l1InterceptionPct: 53.5,
        l1Ci: "48.8% – 58.5%",
    },
    adaptiveTubeAstar: {
        nmacMean: 0.3,
        nmacCi: "0.14 – 0.46",
        losMean: 3.12,
        nfzMean: 0.42,
        acasRaMean: 11.26,
        acasRaCi: "9.70 – 12.90",
        l1InterceptionPct: 59.6,
        l1Ci: "55.6% – 63.7%",
    },
    deltas: {
        nmacDeltaLabel: "-25.0%",
        nmacP: "0.408",
        acasRaDeltaLabel: "-13.5%",
        acasRaP: "0.067",
        l1DeltaLabel: "+6.0 pp",
        l1P: "0.010",
    },
};

export const REFERENCE_ROBUSTNESS_GRID: readonly ReferenceRobustnessCell[] = [
    {
        gpsSigmaM: 0,
        c2MaxSec: 0,
        nmacMean: 0.2,
        losMean: 3.15,
        acasRaMean: 10.3,
        l1InterceptionPct: 63.7,
    },
    {
        gpsSigmaM: 0,
        c2MaxSec: 2,
        nmacMean: 0.35,
        losMean: 3.15,
        acasRaMean: 8.0,
        l1InterceptionPct: 67.6,
    },
    {
        gpsSigmaM: 0,
        c2MaxSec: 5,
        nmacMean: 0.2,
        losMean: 4.05,
        acasRaMean: 7.3,
        l1InterceptionPct: 70.1,
    },
    {
        gpsSigmaM: 5,
        c2MaxSec: 0,
        nmacMean: 0.3,
        losMean: 2.75,
        acasRaMean: 12.65,
        l1InterceptionPct: 57.8,
    },
    {
        gpsSigmaM: 5,
        c2MaxSec: 2,
        nmacMean: 0.4,
        losMean: 2.85,
        acasRaMean: 10.25,
        l1InterceptionPct: 62.0,
    },
    {
        gpsSigmaM: 5,
        c2MaxSec: 5,
        nmacMean: 0.8,
        losMean: 4.95,
        acasRaMean: 9.55,
        l1InterceptionPct: 62.1,
    },
    {
        gpsSigmaM: 10,
        c2MaxSec: 0,
        nmacMean: 0.3,
        losMean: 2.5,
        acasRaMean: 16.35,
        l1InterceptionPct: 51.4,
    },
    {
        gpsSigmaM: 10,
        c2MaxSec: 2,
        nmacMean: 0.35,
        losMean: 3.2,
        acasRaMean: 12.4,
        l1InterceptionPct: 56.1,
    },
    {
        gpsSigmaM: 10,
        c2MaxSec: 5,
        nmacMean: 0.95,
        losMean: 4.6,
        acasRaMean: 11.4,
        l1InterceptionPct: 58.8,
    },
];

export const REFERENCE_FIGURES: readonly ReferenceFigureMeta[] = [
    {
        id: "fig1",
        filename: "fig1_safety_nmac_los_scaling.png",
        titleEn: "Fig 1 · Safety Scaling (NMAC & LoS)",
        titleVi: "Hình 1 · An toàn theo Mật độ (NMAC & LoS)",
        captionEn:
            "50-seed mean NMAC and LoS episodes across 10–100 concurrent UAVs with 95% bootstrap confidence intervals.",
        captionVi:
            "Số sự cố NMAC và mất phân cách LoS trung bình (50 seeds, khoảng tin cậy Bootstrap 95%) từ 10–100 UAV.",
    },
    {
        id: "fig2",
        filename: "fig2_layer1_interception_rate.png",
        titleEn: "Fig 2 · Layer-1 Interception vs. ACAS RA",
        titleVi: "Hình 2 · Tỷ lệ Chặn Tầng 1 & ACAS RA",
        captionEn:
            "Proactive 4D Foresight conflict interception percentage alongside reactive Layer-2 ACAS RA fallback triggers.",
        captionVi:
            "Tỷ lệ chặn xung đột chủ động tại Tầng 1 và số lượt kích hoạt phản ứng khẩn cấp ACAS RA Tầng 2.",
    },
    {
        id: "fig3",
        filename: "fig3_operational_cost_tradeoff.png",
        titleEn: "Fig 3 · Operational Cost Trade-off",
        titleVi: "Hình 3 · Chi phí Khai thác & Năng lượng",
        captionEn:
            "Mission arrival delay Δt, energy delta ΔE (Wh), and path detour distance across active deconfliction strategies.",
        captionVi:
            "Độ trễ đến đích Δt, tiêu thụ năng lượng cộng thêm ΔE (Wh) và quãng đường tránh né giữa các chiến lược.",
    },
    {
        id: "fig4",
        filename: "fig4_realtime_latency_and_caching.png",
        titleEn: "Fig 4 · Watchdog Latency & Intent Caching",
        titleVi: "Hình 4 · Độ trễ Thời gian thực & Intent Cache",
        captionEn:
            "p50/p95/p99 watchdog cycle scaling under the 2000 ms budget vs. cold LLM advisory latency.",
        captionVi:
            "Độ trễ chu kỳ quét watchdog (p50/p95/p99) dưới ngưỡng 2000 ms so với gọi LLM trực tiếp.",
    },
    {
        id: "fig5",
        filename: "fig5_uncertainty_tube_astar_ablation.png",
        titleEn: "Fig 5 · Wind Tube & Local A* Ablation",
        titleVi: "Hình 5 · Đối chứng Ống Gió Động & Local A*",
        captionEn:
            "Paired comparison under strong wind gusts and pop-up NFZs (N=50, 50 seeds) with Wilcoxon p-values.",
        captionVi:
            "Đối chứng thành phần dưới gió giật mạnh + NFZ đột xuất (N=50, 50 seeds) kèm kiểm định Wilcoxon.",
    },
    {
        id: "fig6",
        filename: "fig6_robustness_gps_c2_heatmap.png",
        titleEn: "Fig 6 · GPS Noise × C2 Latency Robustness",
        titleVi: "Hình 6 · Độ bền vững Nhiễu GPS × Trễ C2",
        captionEn:
            "3×3 sensitivity sweep over GPS Gaussian noise σ ∈ {0, 5, 10} m and C2 uplink delay ∈ {0, 2, 5} s.",
        captionVi:
            "Ma trận độ nhạy 3×3 theo nhiễu định vị GPS σ ∈ {0, 5, 10} m và độ trễ lệnh C2 ∈ {0, 2, 5} s.",
    },
];
