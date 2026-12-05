"use client";

import Image from "next/image";
import { useMemo, useState } from "react";
import { useTranslations } from "next-intl";
import { BarChart3, Download, Maximize2 } from "lucide-react";
import {
    ChamferCard,
    Modal,
    Table,
    TableBody,
    TableCell,
    TableHead,
    TableHeader,
    TableRow,
    TacticalCallout,
} from "@/components/ui";
import {
    REFERENCE_ABLATION_ROWS,
    REFERENCE_COMPONENT_ABLATION,
    REFERENCE_FIGURES,
    REFERENCE_ROBUSTNESS_GRID,
    REFERENCE_WILCOXON_ROWS,
    type ReferenceFigureMeta,
} from "@/data/benchmarkReference";
import { useAppLocale, type AppLocale } from "@/i18n";
import { getBenchmarkModeLabel } from "./benchmarkHelpers";

type DensityFilter = "all" | "10" | "25" | "50" | "100";

const FOCUS_RING_CLASS =
    "focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-slate-400 focus-visible:ring-offset-1";

const DENSITY_FILTERS: readonly DensityFilter[] = ["all", "10", "25", "50", "100"];
const ROBUSTNESS_GPS_VALUES = [0, 5, 10] as const;
const ROBUSTNESS_C2_VALUES = [0, 2, 5] as const;

export function ReferenceBenchmarkPanel() {
    const locale = useAppLocale();
    const t = useTranslations("simulation.benchmark");

    const [densityFilter, setDensityFilter] = useState<DensityFilter>("all");
    const [figLangOverride, setFigLangOverride] = useState<AppLocale | null>(null);
    const [zoomedFigure, setZoomedFigure] = useState<ReferenceFigureMeta | null>(null);

    const activeFigLang: AppLocale = figLangOverride ?? locale;

    const filteredRows = useMemo(() => {
        if (densityFilter === "all") return REFERENCE_ABLATION_ROWS;
        const target = Number(densityFilter);
        return REFERENCE_ABLATION_ROWS.filter((row) => row.uavCount === target);
    }, [densityFilter]);

    const filteredWilcoxon = useMemo(() => {
        if (densityFilter === "all") return REFERENCE_WILCOXON_ROWS;
        const target = Number(densityFilter);
        return REFERENCE_WILCOXON_ROWS.filter((row) => row.uavCount === target);
    }, [densityFilter]);

    const getRobCell = (gps: number, c2: number) =>
        REFERENCE_ROBUSTNESS_GRID.find((c) => c.gpsSigmaM === gps && c.c2MaxSec === c2);

    return (
        <div className="flex flex-col gap-5 w-full">
            <TacticalCallout
                tone="info"
                icon={BarChart3}
                title={t("refIntroTitle")}
                description={t("refIntroDesc")}
            />

            <ChamferCard size="lg" className="w-full">
                <div className="p-5 flex flex-col gap-4">
                    <div className="flex flex-wrap items-center justify-between gap-3 border-b border-slate-100 pb-3">
                        <span className="text-xs font-mono font-bold uppercase tracking-wider text-slate-900">
                            {t("tableHeading")}
                        </span>
                        <div className="flex flex-wrap items-center gap-1.5">
                            <span className="text-[11px] font-mono text-slate-500 mr-1">
                                {t("filterDensityLabel")}:
                            </span>
                            {DENSITY_FILTERS.map((opt) => {
                                const active = densityFilter === opt;
                                const label =
                                    opt === "all"
                                        ? t("allDensities")
                                        : t("densityN", { n: Number(opt) });
                                return (
                                    <button
                                        key={opt}
                                        type="button"
                                        aria-pressed={active}
                                        onClick={() => setDensityFilter(opt)}
                                        className={`h-7 px-2.5 rounded border text-[11px] font-mono font-semibold cursor-pointer transition-colors ${FOCUS_RING_CLASS} ${
                                            active
                                                ? "bg-[var(--color-accent)] text-white border-[var(--color-accent)]"
                                                : "bg-white text-[var(--color-text-secondary)] border-[var(--color-border-control)] hover:border-[var(--color-accent-hover)]"
                                        }`}
                                    >
                                        {label}
                                    </button>
                                );
                            })}
                        </div>
                    </div>

                    <Table fixed={false}>
                        <TableHeader>
                            <TableRow>
                                <TableHead>N</TableHead>
                                <TableHead>{t("colMode")}</TableHead>
                                <TableHead align="right">{t("colNmac")} (95% CI)</TableHead>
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
                            {filteredRows.map((row) => (
                                <TableRow key={`${row.uavCount}-${row.mode}`}>
                                    <TableCell mono bold>
                                        {row.uavCount}
                                    </TableCell>
                                    <TableCell bold darkText>
                                        {getBenchmarkModeLabel(t, row.mode)}
                                    </TableCell>
                                    <TableCell align="right" mono bold darkText>
                                        {row.nmacMean.toFixed(2)}{" "}
                                        <span className="text-[var(--color-text-muted)] font-normal">
                                            [{row.nmacCiLow.toFixed(2)}, {row.nmacCiHigh.toFixed(2)}
                                            ]
                                        </span>
                                    </TableCell>
                                    <TableCell align="right" mono>
                                        {row.losMean.toFixed(2)}
                                    </TableCell>
                                    <TableCell align="right" mono>
                                        {row.nfzMean.toFixed(2)}
                                    </TableCell>
                                    <TableCell align="right" mono bold>
                                        {row.l1InterceptionPct.toFixed(1)}%
                                    </TableCell>
                                    <TableCell align="right" mono>
                                        {row.acasRaMean.toFixed(2)}
                                    </TableCell>
                                    <TableCell align="right" mono>
                                        {row.delaySec.toFixed(1)}
                                    </TableCell>
                                    <TableCell align="right" mono>
                                        {row.deltaWh.toFixed(2)}
                                    </TableCell>
                                    <TableCell align="right" mono>
                                        {row.tickP50Ms.toFixed(2)}
                                    </TableCell>
                                    <TableCell align="right" mono>
                                        {row.tickP95Ms.toFixed(2)}
                                    </TableCell>
                                    <TableCell align="right" mono>
                                        {row.cacheHitPct.toFixed(1)}%
                                    </TableCell>
                                </TableRow>
                            ))}
                        </TableBody>
                    </Table>
                </div>
            </ChamferCard>

            <div className="grid grid-cols-1 xl:grid-cols-2 gap-5 w-full">
                <ChamferCard size="lg" className="w-full">
                    <div className="p-5 flex flex-col gap-3 h-full">
                        <span className="text-xs font-mono font-bold uppercase tracking-wider text-slate-900 border-b border-slate-100 pb-2">
                            {t("wilcoxonHeading")}
                        </span>
                        <Table fixed={false}>
                            <TableHeader>
                                <TableRow>
                                    <TableHead>N</TableHead>
                                    <TableHead>{t("colComparison")}</TableHead>
                                    <TableHead align="right">{t("colNmacP")}</TableHead>
                                    <TableHead align="right">{t("colLosP")}</TableHead>
                                    <TableHead align="right">{t("colAcasP")}</TableHead>
                                </TableRow>
                            </TableHeader>
                            <TableBody>
                                {filteredWilcoxon.map((row) => (
                                    <TableRow key={`${row.uavCount}-${row.comparison}`}>
                                        <TableCell mono bold>
                                            {row.uavCount}
                                        </TableCell>
                                        <TableCell mono darkText>
                                            {row.comparison}
                                        </TableCell>
                                        <TableCell align="right" mono bold>
                                            {row.nmacP}
                                        </TableCell>
                                        <TableCell align="right" mono>
                                            {row.losP}
                                        </TableCell>
                                        <TableCell align="right" mono>
                                            {row.acasRaP}
                                        </TableCell>
                                    </TableRow>
                                ))}
                            </TableBody>
                        </Table>
                    </div>
                </ChamferCard>

                <div className="flex flex-col gap-5 w-full">
                    <ChamferCard size="md" className="w-full">
                        <div className="p-5 flex flex-col gap-3">
                            <span className="text-xs font-mono font-bold uppercase tracking-wider text-slate-900 border-b border-slate-100 pb-2">
                                {t("componentHeading")}
                            </span>
                            <div className="grid grid-cols-1 sm:grid-cols-2 gap-3 text-xs font-mono">
                                <div className="rounded border border-slate-200 bg-slate-50 p-3 flex flex-col gap-1.5">
                                    <span className="font-bold text-slate-700">
                                        {t("staticFixedTitle")}
                                    </span>
                                    <span className="tabular-nums text-slate-600">
                                        NMAC:{" "}
                                        <strong className="text-slate-900">
                                            {REFERENCE_COMPONENT_ABLATION.staticFixed.nmacMean.toFixed(
                                                2
                                            )}
                                        </strong>{" "}
                                        [{REFERENCE_COMPONENT_ABLATION.staticFixed.nmacCi}]
                                    </span>
                                    <span className="tabular-nums text-slate-600">
                                        ACAS RA:{" "}
                                        <strong className="text-slate-900">
                                            {REFERENCE_COMPONENT_ABLATION.staticFixed.acasRaMean.toFixed(
                                                2
                                            )}
                                        </strong>
                                    </span>
                                    <span className="tabular-nums text-slate-600">
                                        L1 Int:{" "}
                                        <strong className="text-slate-900">
                                            {REFERENCE_COMPONENT_ABLATION.staticFixed.l1InterceptionPct.toFixed(
                                                1
                                            )}
                                            %
                                        </strong>
                                    </span>
                                </div>

                                <div className="rounded border border-emerald-200 bg-emerald-50/50 p-3 flex flex-col gap-1.5">
                                    <span className="font-bold text-emerald-900">
                                        {t("adaptiveTubeTitle")}
                                    </span>
                                    <span className="tabular-nums text-slate-700">
                                        NMAC:{" "}
                                        <strong className="text-emerald-800">
                                            {REFERENCE_COMPONENT_ABLATION.adaptiveTubeAstar.nmacMean.toFixed(
                                                2
                                            )}
                                        </strong>{" "}
                                        ({REFERENCE_COMPONENT_ABLATION.deltas.nmacDeltaLabel}, p=
                                        {REFERENCE_COMPONENT_ABLATION.deltas.nmacP})
                                    </span>
                                    <span className="tabular-nums text-slate-700">
                                        ACAS RA:{" "}
                                        <strong className="text-emerald-800">
                                            {REFERENCE_COMPONENT_ABLATION.adaptiveTubeAstar.acasRaMean.toFixed(
                                                2
                                            )}
                                        </strong>{" "}
                                        ({REFERENCE_COMPONENT_ABLATION.deltas.acasRaDeltaLabel}, p=
                                        {REFERENCE_COMPONENT_ABLATION.deltas.acasRaP})
                                    </span>
                                    <span className="tabular-nums text-slate-700">
                                        L1 Int:{" "}
                                        <strong className="text-emerald-800">
                                            {REFERENCE_COMPONENT_ABLATION.adaptiveTubeAstar.l1InterceptionPct.toFixed(
                                                1
                                            )}
                                            %
                                        </strong>{" "}
                                        ({REFERENCE_COMPONENT_ABLATION.deltas.l1DeltaLabel}, p=
                                        {REFERENCE_COMPONENT_ABLATION.deltas.l1P})
                                    </span>
                                </div>
                            </div>
                        </div>
                    </ChamferCard>

                    <ChamferCard size="md" className="w-full">
                        <div className="p-5 flex flex-col gap-3">
                            <span className="text-xs font-mono font-bold uppercase tracking-wider text-slate-900 border-b border-slate-100 pb-2">
                                {t("robustnessHeading")}
                            </span>
                            <div className="grid grid-cols-4 gap-1.5 text-xs font-mono">
                                <div className="p-2 font-bold text-slate-500">
                                    {t("gpsSigmaAxis")} \ C2
                                </div>
                                {ROBUSTNESS_C2_VALUES.map((c2) => (
                                    <div
                                        key={c2}
                                        className="p-2 text-center font-bold text-slate-700 bg-slate-50 rounded"
                                    >
                                        {t("c2DelayValue", { sec: c2 })}
                                    </div>
                                ))}

                                {ROBUSTNESS_GPS_VALUES.map((gps) => (
                                    <div key={gps} className="contents">
                                        <div className="p-2 font-bold text-slate-700 bg-slate-50 rounded flex items-center">
                                            σ = {gps}m
                                        </div>
                                        {ROBUSTNESS_C2_VALUES.map((c2) => {
                                            const cell = getRobCell(gps, c2);
                                            const nmac = cell?.nmacMean ?? 0;
                                            const l1 = cell?.l1InterceptionPct ?? 0;
                                            const tintClass =
                                                nmac >= 0.75
                                                    ? "bg-amber-100 border-amber-200 text-amber-950"
                                                    : nmac >= 0.35
                                                      ? "bg-yellow-50 border-yellow-200 text-slate-900"
                                                      : "bg-emerald-50 border-emerald-200 text-emerald-950";
                                            return (
                                                <div
                                                    key={`${gps}-${c2}`}
                                                    className={`p-2 rounded border text-center tabular-nums text-[11px] font-semibold ${tintClass}`}
                                                >
                                                    {t("cellNmacL1", {
                                                        nmac: nmac.toFixed(2),
                                                        l1: l1.toFixed(1),
                                                    })}
                                                </div>
                                            );
                                        })}
                                    </div>
                                ))}
                            </div>
                        </div>
                    </ChamferCard>
                </div>
            </div>

            <ChamferCard size="lg" className="w-full">
                <div className="p-5 flex flex-col gap-4">
                    <div className="flex flex-wrap items-center justify-between gap-2 border-b border-slate-100 pb-3">
                        <h2 className="text-xs font-mono font-bold uppercase tracking-wider text-slate-900">
                            {t("figuresHeading")}
                        </h2>
                        <div className="flex items-center gap-1.5">
                            {(["vi", "en"] as const).map((lang) => {
                                const active = activeFigLang === lang;
                                return (
                                    <button
                                        key={lang}
                                        type="button"
                                        aria-pressed={active}
                                        onClick={() => setFigLangOverride(lang)}
                                        className={`h-7 px-2.5 rounded border text-xs font-mono font-semibold cursor-pointer transition-colors ${FOCUS_RING_CLASS} ${
                                            active
                                                ? "bg-[var(--color-accent)] text-white border-[var(--color-accent)]"
                                                : "bg-white text-[var(--color-text-secondary)] border-[var(--color-border-control)] hover:border-[var(--color-accent-hover)]"
                                        }`}
                                    >
                                        {lang === "vi" ? t("figLangVi") : t("figLangEn")}
                                    </button>
                                );
                            })}
                        </div>
                    </div>

                    <div className="grid grid-cols-1 md:grid-cols-2 xl:grid-cols-3 gap-4">
                        {REFERENCE_FIGURES.map((fig) => {
                            const src = `/benchmarks/${activeFigLang}/${fig.filename}`;
                            const title = locale === "vi" ? fig.titleVi : fig.titleEn;
                            const caption = locale === "vi" ? fig.captionVi : fig.captionEn;
                            return (
                                <div
                                    key={fig.id}
                                    className="rounded-md border border-slate-200 bg-white overflow-hidden flex flex-col"
                                >
                                    <button
                                        type="button"
                                        onClick={() => setZoomedFigure(fig)}
                                        className="relative group bg-white border-b border-slate-100 cursor-pointer overflow-hidden text-left"
                                        aria-label={t("zoomFigure")}
                                    >
                                        <Image
                                            src={src}
                                            alt={title}
                                            width={1600}
                                            height={720}
                                            unoptimized
                                            className="w-full h-44 object-contain bg-white p-1.5"
                                        />
                                        <span className="absolute top-2 right-2 w-7 h-7 rounded bg-[var(--color-tactical-bg)]/85 text-white inline-flex items-center justify-center opacity-0 group-hover:opacity-100 transition-opacity">
                                            <Maximize2 className="w-3.5 h-3.5" />
                                        </span>
                                    </button>

                                    <div className="p-3 flex flex-col gap-1.5 flex-1 justify-between">
                                        <div>
                                            <h3 className="text-xs font-mono font-bold text-slate-900">
                                                {title}
                                            </h3>
                                            <p className="text-[11px] text-slate-500 mt-0.5 leading-snug">
                                                {caption}
                                            </p>
                                        </div>
                                        <div className="flex items-center justify-end gap-2 pt-1">
                                            <a
                                                href={src}
                                                download={fig.filename}
                                                className="inline-flex items-center gap-1.5 h-7 px-2.5 rounded border border-slate-200 hover:border-slate-400 bg-white hover:bg-slate-50 text-xs font-mono font-semibold text-slate-700 transition-colors"
                                            >
                                                <Download className="w-3 h-3" />
                                                <span>{t("downloadPng")}</span>
                                            </a>
                                        </div>
                                    </div>
                                </div>
                            );
                        })}
                    </div>
                </div>
            </ChamferCard>

            <Modal
                isOpen={Boolean(zoomedFigure)}
                onClose={() => setZoomedFigure(null)}
                title={
                    zoomedFigure
                        ? locale === "vi"
                            ? zoomedFigure.titleVi
                            : zoomedFigure.titleEn
                        : ""
                }
                maxWidth="1040px"
            >
                {zoomedFigure && (
                    <div className="flex flex-col gap-3">
                        <Image
                            src={`/benchmarks/${activeFigLang}/${zoomedFigure.filename}`}
                            alt={locale === "vi" ? zoomedFigure.titleVi : zoomedFigure.titleEn}
                            width={1800}
                            height={840}
                            unoptimized
                            className="w-full h-auto object-contain bg-white rounded border border-slate-200 p-2"
                        />
                        <p className="text-xs text-slate-600">
                            {locale === "vi" ? zoomedFigure.captionVi : zoomedFigure.captionEn}
                        </p>
                    </div>
                )}
            </Modal>
        </div>
    );
}
