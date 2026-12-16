import { useTranslations } from "next-intl";
import { Activity, ShieldAlert, ShieldCheck, Timer } from "lucide-react";
import {
    ChamferCard,
    Table,
    TableBody,
    TableCell,
    TableHead,
    TableHeader,
    TableRow,
    type KpiItem,
} from "@/components/ui";
import { BENCHMARK_MODE, type BenchmarkModeSummary } from "@/types";
import {
    getBenchmarkModeLabel,
    getBenchmarkModeShortLabel,
    type BenchmarkTranslator,
} from "./benchmarkHelpers";

export function buildBenchmarkKpiItems(
    summaries: readonly BenchmarkModeSummary[],
    t: BenchmarkTranslator
): KpiItem[] {
    if (summaries.length === 0) return [];

    const bestNmac = [...summaries].sort(
        (a, b) => (a.meanNmac ?? Number.MAX_VALUE) - (b.meanNmac ?? Number.MAX_VALUE)
    )[0];

    const bestL1 = [...summaries].sort(
        (a, b) => (b.meanLayer1InterceptionPct ?? 0) - (a.meanLayer1InterceptionPct ?? 0)
    )[0];

    const protectedSummaries = summaries.filter((s) => s.mode !== BENCHMARK_MODE.BASELINE);
    const acasPool = protectedSummaries.length > 0 ? protectedSummaries : summaries;
    const lowestAcas = [...acasPool].sort(
        (a, b) => (a.meanAcasRa ?? Number.MAX_VALUE) - (b.meanAcasRa ?? Number.MAX_VALUE)
    )[0];

    const foresightSummaries = summaries.filter(
        (s) =>
            s.mode === BENCHMARK_MODE.TWO_LAYER_DETERMINISTIC ||
            s.mode === BENCHMARK_MODE.TWO_LAYER_HYBRID_AI
    );
    const bestTick = [...(foresightSummaries.length > 0 ? foresightSummaries : summaries)].sort(
        (a, b) =>
            (a.meanTickLatencyP95Ms ?? Number.MAX_VALUE) -
            (b.meanTickLatencyP95Ms ?? Number.MAX_VALUE)
    )[0];

    return [
        {
            id: "best-nmac",
            label: t("kpiBestNmac"),
            value: bestNmac ? (bestNmac.meanNmac ?? 0).toFixed(2) : t("noActiveSummary"),
            subValue: bestNmac ? getBenchmarkModeShortLabel(t, bestNmac.mode) : undefined,
            icon: ShieldCheck,
        },
        {
            id: "best-l1",
            label: t("kpiBestL1"),
            value: bestL1
                ? `${(bestL1.meanLayer1InterceptionPct ?? 0).toFixed(1)}%`
                : t("noActiveSummary"),
            subValue: bestL1 ? getBenchmarkModeShortLabel(t, bestL1.mode) : undefined,
            icon: Activity,
        },
        {
            id: "lowest-acas",
            label: t("kpiLowestAcas"),
            value: lowestAcas ? (lowestAcas.meanAcasRa ?? 0).toFixed(2) : t("noActiveSummary"),
            subValue: lowestAcas ? getBenchmarkModeShortLabel(t, lowestAcas.mode) : undefined,
            icon: ShieldAlert,
        },
        {
            id: "tick-p95",
            label: t("kpiFastestTick"),
            value: bestTick
                ? `${(bestTick.meanTickLatencyP95Ms ?? 0).toFixed(1)} ms`
                : t("noActiveSummary"),
            subValue: bestTick ? getBenchmarkModeShortLabel(t, bestTick.mode) : undefined,
            icon: Timer,
        },
    ];
}

interface BenchmarkSummaryTableProps {
    summaries: readonly BenchmarkModeSummary[];
}

export function BenchmarkSummaryTable({ summaries }: BenchmarkSummaryTableProps) {
    const t = useTranslations("simulation.benchmark");

    return (
        <ChamferCard size="lg" className="w-full">
            <div className="p-5 flex flex-col gap-3">
                <span className="text-xs font-sans font-bold uppercase tracking-wider text-slate-900">
                    {t("tableHeading")}
                </span>
                <Table fixed={false}>
                    <TableHeader>
                        <TableRow>
                            <TableHead>{t("colMode")}</TableHead>
                            <TableHead align="right">{t("colSeeds")}</TableHead>
                            <TableHead align="right">{t("colNmac")}</TableHead>
                            <TableHead align="right">{t("colLos")}</TableHead>
                            <TableHead align="right">{t("colNfz")}</TableHead>
                            <TableHead align="right">{t("colL1")}</TableHead>
                            <TableHead align="right">{t("colAcas")}</TableHead>
                            <TableHead align="right">{t("colDelay")}</TableHead>
                            <TableHead align="right">{t("colEnergy")}</TableHead>
                            <TableHead align="right">{t("colTickP50")}</TableHead>
                            <TableHead align="right">{t("colTickP95")}</TableHead>
                            <TableHead align="right">{t("colCacheHit")}</TableHead>
                        </TableRow>
                    </TableHeader>
                    <TableBody>
                        {summaries.map((row) => (
                            <TableRow key={row.mode}>
                                <TableCell bold darkText>
                                    {getBenchmarkModeLabel(t, row.mode)}
                                </TableCell>
                                <TableCell align="right" mono>
                                    {row.completedSeeds ?? 0}
                                </TableCell>
                                <TableCell align="right" mono bold darkText>
                                    {(row.meanNmac ?? 0).toFixed(2)}
                                </TableCell>
                                <TableCell align="right" mono>
                                    {(row.meanLos ?? 0).toFixed(2)}
                                </TableCell>
                                <TableCell align="right" mono>
                                    {(row.meanNfzBreach ?? 0).toFixed(2)}
                                </TableCell>
                                <TableCell align="right" mono bold>
                                    {(row.meanLayer1InterceptionPct ?? 0).toFixed(1)}%
                                </TableCell>
                                <TableCell align="right" mono>
                                    {(row.meanAcasRa ?? 0).toFixed(2)}
                                </TableCell>
                                <TableCell align="right" mono>
                                    {(row.meanDelaySec ?? 0).toFixed(1)}
                                </TableCell>
                                <TableCell align="right" mono>
                                    {(row.meanDeltaWh ?? 0).toFixed(2)}
                                </TableCell>
                                <TableCell align="right" mono>
                                    {(row.meanTickLatencyP50Ms ?? 0).toFixed(2)}
                                </TableCell>
                                <TableCell align="right" mono>
                                    {(row.meanTickLatencyP95Ms ?? 0).toFixed(2)}
                                </TableCell>
                                <TableCell align="right" mono>
                                    {(row.meanCacheHitRatePct ?? 0).toFixed(1)}%
                                </TableCell>
                            </TableRow>
                        ))}
                    </TableBody>
                </Table>
            </div>
        </ChamferCard>
    );
}
