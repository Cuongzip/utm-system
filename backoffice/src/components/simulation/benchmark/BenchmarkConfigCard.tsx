"use client";

import { useMemo, useState } from "react";
import { useTranslations } from "next-intl";
import { AlertTriangle, Play, ShieldAlert, Square } from "lucide-react";
import {
    ChamferButton,
    ChamferCard,
    CustomSelect,
    FormInput,
    Switch,
    TacticalCallout,
} from "@/components/ui";
import { startRunBody } from "@/generated/safety/zod/4d-foresight-benchmark/4d-foresight-benchmark";
import { BENCHMARK_MODES, type BenchmarkMode, type BenchmarkRunPayload } from "@/types";
import { clearFieldError } from "@/utils";
import { validateSchema } from "@/utils/validation/validateSchema";
import { getBenchmarkModeLabel } from "./benchmarkHelpers";

const DENSITY_OPTIONS = [10, 25, 50, 100] as const;
const SEED_OPTIONS = [1, 3, 5, 10] as const;

const FOCUS_RING_CLASS =
    "focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-slate-400 focus-visible:ring-offset-1";

interface BenchmarkConfigCardProps {
    canRunBenchmark: boolean;
    anyJobRunning: boolean;
    isStarting: boolean;
    isCancelling: boolean;
    runningJobId: string | null;
    onStartRun: (payload: BenchmarkRunPayload) => void;
    onCancelRun: (jobId: string) => void;
}

function parseNumericField(raw: string): number {
    const trimmed = raw.trim();
    return trimmed === "" ? Number.NaN : Number(trimmed);
}

export function BenchmarkConfigCard({
    canRunBenchmark,
    anyJobRunning,
    isStarting,
    isCancelling,
    runningJobId,
    onStartRun,
    onCancelRun,
}: BenchmarkConfigCardProps) {
    const t = useTranslations("simulation.benchmark");

    const [uavCount, setUavCount] = useState<number>(25);
    const [seeds, setSeeds] = useState<string>("3");
    const [selectedModes, setSelectedModes] = useState<BenchmarkMode[]>([...BENCHMARK_MODES]);
    const [windSpeedStr, setWindSpeedStr] = useState<string>("8");
    const [windGustStr, setWindGustStr] = useState<string>("12");
    const [gpsNoiseStr, setGpsNoiseStr] = useState<string>("3");
    const [c2LatencyStr, setC2LatencyStr] = useState<string>("2");
    const [enableDynamicNfz, setEnableDynamicNfz] = useState<boolean>(true);
    const [uncertaintyTubeEnabled, setUncertaintyTubeEnabled] = useState<boolean>(true);
    const [aStarEnabled, setAStarEnabled] = useState<boolean>(true);
    const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({});

    const seedSelectOptions = useMemo(
        () =>
            SEED_OPTIONS.map((count) => ({
                value: String(count),
                label: t("seedsOption", { count }),
            })),
        [t]
    );

    const toggleMode = (mode: BenchmarkMode) => {
        clearFieldError(setFieldErrors, "modes");
        setSelectedModes((prev) =>
            prev.includes(mode) ? prev.filter((item) => item !== mode) : [...prev, mode]
        );
    };

    const handleRunClick = () => {
        if (!canRunBenchmark || anyJobRunning || isStarting) return;

        const candidate: Record<string, unknown> = {
            modes: selectedModes,
            uavCount,
            seeds: parseNumericField(seeds),
            windSpeedMs: parseNumericField(windSpeedStr),
            windGustMs: parseNumericField(windGustStr),
            gpsNoiseSigmaM: parseNumericField(gpsNoiseStr),
            c2LatencyMaxSec: parseNumericField(c2LatencyStr),
            enableDynamicNfz,
            uncertaintyTubeEnabled,
            aStarEnabled,
        };

        const validation = validateSchema<BenchmarkRunPayload>(startRunBody, candidate);
        if (!validation.success) {
            setFieldErrors(validation.errors);
            return;
        }

        const data = validation.data;
        if (
            data.windGustMs !== undefined &&
            data.windSpeedMs !== undefined &&
            data.windGustMs < data.windSpeedMs
        ) {
            setFieldErrors({ windGustMs: t("gustBelowWindError") });
            return;
        }

        setFieldErrors({});
        onStartRun(data);
    };

    return (
        <ChamferCard size="lg" className="w-full">
            <div className="p-5 flex flex-col gap-4">
                <div className="flex flex-wrap items-center justify-between gap-3 border-b border-slate-100 pb-3">
                    <span className="text-xs font-mono font-bold uppercase tracking-wider text-slate-900">
                        {t("headingQuick")}
                    </span>
                    <div className="flex items-center gap-2">
                        {runningJobId && (
                            <ChamferButton
                                variant="outline"
                                size="sm"
                                clip="xs"
                                disabled={isCancelling}
                                onClick={() => onCancelRun(runningJobId)}
                            >
                                <Square className="w-3.5 h-3.5 text-red-600" />
                                <span>{t("cancelBtn")}</span>
                            </ChamferButton>
                        )}
                        <ChamferButton
                            variant="dark"
                            size="sm"
                            disabled={
                                !canRunBenchmark ||
                                selectedModes.length === 0 ||
                                anyJobRunning ||
                                isStarting
                            }
                            onClick={handleRunClick}
                        >
                            <Play className="w-3.5 h-3.5 text-white" />
                            <span>{anyJobRunning ? t("runningBtn") : t("runBtn")}</span>
                        </ChamferButton>
                    </div>
                </div>

                {!canRunBenchmark && (
                    <TacticalCallout
                        tone="warning"
                        icon={ShieldAlert}
                        title={t("permissionHint")}
                    />
                )}

                <div className="grid grid-cols-1 lg:grid-cols-12 gap-4 items-start">
                    <div className="lg:col-span-4 flex flex-col gap-2">
                        <span className="form-label">{t("densityLabel")}</span>
                        <div className="grid grid-cols-4 gap-1.5">
                            {DENSITY_OPTIONS.map((count) => {
                                const active = uavCount === count;
                                return (
                                    <button
                                        key={count}
                                        type="button"
                                        aria-pressed={active}
                                        onClick={() => setUavCount(count)}
                                        className={`h-9 px-2 rounded border text-xs font-mono font-bold tabular-nums transition-colors cursor-pointer ${FOCUS_RING_CLASS} ${
                                            active
                                                ? "bg-[var(--color-accent)] text-white border-[var(--color-accent)]"
                                                : "bg-white text-[var(--color-text-secondary)] border-[var(--color-border-control)] hover:border-[var(--color-accent-hover)]"
                                        }`}
                                    >
                                        {count}
                                    </button>
                                );
                            })}
                        </div>
                    </div>

                    <div className="lg:col-span-3 flex flex-col gap-2">
                        <span className="form-label">{t("seedsLabel")}</span>
                        <CustomSelect
                            id="benchmark-seeds-select"
                            ariaLabel={t("seedsLabel")}
                            value={seeds}
                            onValueChange={setSeeds}
                            options={seedSelectOptions}
                            searchable={false}
                        />
                    </div>

                    <div className="lg:col-span-5 flex flex-col gap-2">
                        <span className="form-label">{t("modesLabel")}</span>
                        <div className="flex flex-wrap gap-1.5">
                            {BENCHMARK_MODES.map((mode) => {
                                const active = selectedModes.includes(mode);
                                return (
                                    <button
                                        key={mode}
                                        type="button"
                                        aria-pressed={active}
                                        onClick={() => toggleMode(mode)}
                                        className={`h-9 px-2.5 rounded border text-xs font-sans font-semibold transition-colors cursor-pointer ${FOCUS_RING_CLASS} ${
                                            active
                                                ? "bg-[var(--color-accent)] text-white border-[var(--color-accent)]"
                                                : "bg-white text-[var(--color-text-secondary)] border-[var(--color-border-control)] hover:border-[var(--color-accent-hover)]"
                                        }`}
                                    >
                                        {getBenchmarkModeLabel(t, mode)}
                                    </button>
                                );
                            })}
                        </div>
                        {(selectedModes.length === 0 || fieldErrors.modes) && (
                            <span className="form-error-msg">
                                {fieldErrors.modes ?? t("selectOneModeHint")}
                            </span>
                        )}
                    </div>
                </div>

                {uavCount >= 100 && (
                    <TacticalCallout
                        tone="warning"
                        icon={AlertTriangle}
                        title={t("densityWarn100")}
                    />
                )}

                <div className="grid grid-cols-2 sm:grid-cols-4 gap-3 pt-1">
                    <FormInput
                        id="bm-wind-speed"
                        type="number"
                        step="any"
                        label={t("windSpeedLabel")}
                        value={windSpeedStr}
                        error={fieldErrors.windSpeedMs}
                        onChange={(e) => {
                            setWindSpeedStr(e.target.value);
                            clearFieldError(setFieldErrors, "windSpeedMs", "windGustMs");
                        }}
                    />
                    <FormInput
                        id="bm-wind-gust"
                        type="number"
                        step="any"
                        label={t("windGustLabel")}
                        value={windGustStr}
                        error={fieldErrors.windGustMs}
                        onChange={(e) => {
                            setWindGustStr(e.target.value);
                            clearFieldError(setFieldErrors, "windGustMs");
                        }}
                    />
                    <FormInput
                        id="bm-gps-noise"
                        type="number"
                        step="any"
                        label={t("gpsNoiseLabel")}
                        value={gpsNoiseStr}
                        error={fieldErrors.gpsNoiseSigmaM}
                        onChange={(e) => {
                            setGpsNoiseStr(e.target.value);
                            clearFieldError(setFieldErrors, "gpsNoiseSigmaM");
                        }}
                    />
                    <FormInput
                        id="bm-c2-latency"
                        type="number"
                        step={1}
                        label={t("c2LatencyLabel")}
                        value={c2LatencyStr}
                        error={fieldErrors.c2LatencyMaxSec}
                        onChange={(e) => {
                            setC2LatencyStr(e.target.value);
                            clearFieldError(setFieldErrors, "c2LatencyMaxSec");
                        }}
                    />
                </div>

                <div className="flex flex-wrap items-center gap-6 pt-1 border-t border-slate-100">
                    <Switch
                        id="bm-toggle-nfz"
                        label={t("toggleDynamicNfz")}
                        checked={enableDynamicNfz}
                        onCheckedChange={setEnableDynamicNfz}
                    />
                    <Switch
                        id="bm-toggle-tube"
                        label={t("toggleUncertaintyTube")}
                        checked={uncertaintyTubeEnabled}
                        onCheckedChange={setUncertaintyTubeEnabled}
                    />
                    <Switch
                        id="bm-toggle-astar"
                        label={t("toggleAStar")}
                        checked={aStarEnabled}
                        onCheckedChange={setAStarEnabled}
                    />
                </div>
            </div>
        </ChamferCard>
    );
}
