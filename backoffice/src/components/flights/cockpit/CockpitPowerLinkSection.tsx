"use client";

import { useLocale, useTranslations } from "next-intl";
import { CloudSun } from "lucide-react";
import { StatusBadge } from "@/components/ui";
import { translateStatusLabel, type AppLocale } from "@/i18n";
import { cn } from "@/lib";
import { formatCoordinates, formatLocalizedMessage, formatRemoteIdAccuracy } from "@/utils";
import {
    TELEMETRY_MODES,
    type Hub,
    type HubGoNoGo,
    type TelemetryMode,
    type TelemetryRecord,
} from "@/types";
import { MODE_HZ_LABELS } from "./useCockpitHudMetrics";

interface CockpitPowerLinkSectionProps {
    batteryPct: number | null;
    batteryVoltage: number | null;
    batteryTemp: number | null;
    powerDrawW: number | null;
    remainingMinutes: number | null;
    telemetry: TelemetryRecord | null;
    linkedDeviceIdentifier: string | null | undefined;
    hasLinkedDevice: boolean;
    activeTelemetryMode: TelemetryMode;
    isSettingRate: boolean;
    onSelectRate: (mode: TelemetryMode) => void;
    arrivalHub: Hub | null;
    arrivalGoNoGo: HubGoNoGo | null | undefined;
}

export function CockpitPowerLinkSection({
    batteryPct,
    batteryVoltage,
    batteryTemp,
    powerDrawW,
    remainingMinutes,
    telemetry,
    linkedDeviceIdentifier,
    hasLinkedDevice,
    activeTelemetryMode,
    isSettingRate,
    onSelectRate,
    arrivalHub,
    arrivalGoNoGo,
}: CockpitPowerLinkSectionProps) {
    const t = useTranslations("flights.deck");
    const locale = useLocale() as AppLocale;

    const accuracySummary = formatRemoteIdAccuracy(
        telemetry?.horizontalAccuracy,
        telemetry?.verticalAccuracy,
        telemetry?.speedAccuracy
    );
    const heightRefLabel = telemetry?.heightReference
        ? (translateStatusLabel(telemetry.heightReference, locale) ?? telemetry.heightReference)
        : null;
    const hasOperatorCoords =
        telemetry?.operatorLocation?.latitude != null &&
        telemetry?.operatorLocation?.longitude != null;
    const hasRemoteIdSection = Boolean(
        telemetry?.operationalStatus || accuracySummary || heightRefLabel || hasOperatorCoords
    );

    return (
        <>
            <div className="p-2.5 space-y-2">
                <div className="flex items-center justify-between gap-2 font-sans text-[11px]">
                    <span className="font-bold uppercase text-slate-300">
                        {t("powerPropulsion")}
                    </span>
                    {remainingMinutes != null && (
                        <span className="text-slate-300 tabular-nums">
                            <span className="font-mono">~{remainingMinutes}</span>{" "}
                            {t("minRemaining")}
                        </span>
                    )}
                </div>

                <div className="grid grid-cols-4 divide-x divide-slate-700/80 text-center bg-slate-800/70 rounded py-1.5 border border-slate-700/80 font-sans">
                    <div className="px-1">
                        <div className="text-[10px] text-slate-300 uppercase">{t("soc")}</div>
                        <div
                            className={cn(
                                "font-mono text-xs font-bold tabular-nums mt-0.5",
                                batteryPct != null && batteryPct < 20
                                    ? "text-red-400"
                                    : batteryPct != null && batteryPct <= 35
                                      ? "text-amber-400"
                                      : "text-white"
                            )}
                        >
                            {batteryPct != null ? `${Math.round(batteryPct)}%` : "--"}
                        </div>
                    </div>
                    <div className="px-1">
                        <div className="text-[10px] text-slate-300 uppercase">{t("voltage")}</div>
                        <div className="font-mono text-xs font-bold text-white tabular-nums mt-0.5">
                            {batteryVoltage != null ? `${batteryVoltage.toFixed(1)}V` : "--"}
                        </div>
                    </div>
                    <div className="px-1">
                        <div className="text-[10px] text-slate-300 uppercase">{t("temp")}</div>
                        <div className="font-mono text-xs font-bold text-white tabular-nums mt-0.5">
                            {batteryTemp != null ? `${batteryTemp.toFixed(0)}°C` : "--"}
                        </div>
                    </div>
                    <div className="px-1">
                        <div className="text-[10px] text-slate-300 uppercase">{t("load")}</div>
                        <div className="font-mono text-xs font-bold text-white tabular-nums mt-0.5">
                            {powerDrawW != null ? `${Math.round(powerDrawW)}W` : "--"}
                        </div>
                    </div>
                </div>

                <div className="space-y-1">
                    <div className="flex items-center justify-between gap-2 text-[10px] font-sans text-slate-300">
                        <span className="truncate">{t("telemetryRate")}</span>
                        <span className="font-mono truncate max-w-[135px] tabular-nums">
                            {telemetry?.latitude != null && telemetry?.longitude != null
                                ? formatCoordinates({
                                      latitude: telemetry.latitude,
                                      longitude: telemetry.longitude,
                                  })
                                : (linkedDeviceIdentifier ?? t("simulatedLink"))}
                        </span>
                    </div>
                    <div className="grid grid-cols-4 gap-1">
                        {TELEMETRY_MODES.map((m) => {
                            const selected = activeTelemetryMode === m;
                            const disabled = !hasLinkedDevice || isSettingRate;
                            return (
                                <button
                                    key={m}
                                    type="button"
                                    disabled={disabled}
                                    onClick={() => onSelectRate(m)}
                                    title={!hasLinkedDevice ? t("noDeviceLinked") : m}
                                    className={cn(
                                        "h-6 rounded text-[10px] font-mono font-bold transition-colors disabled:opacity-45 disabled:cursor-not-allowed focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-slate-300",
                                        selected
                                            ? "bg-slate-200 text-slate-950"
                                            : "border border-slate-500 bg-slate-800 text-slate-100 hover:bg-slate-700 hover:text-white"
                                    )}
                                >
                                    {MODE_HZ_LABELS[m]}
                                </button>
                            );
                        })}
                    </div>
                </div>
            </div>

            {hasRemoteIdSection && (
                <div className="px-2.5 py-2 space-y-1 font-sans text-[10px]">
                    <div className="flex items-center justify-between gap-2">
                        <span className="font-bold uppercase text-slate-300 truncate">
                            {t("remoteIdTitle")}
                        </span>
                        {telemetry?.operationalStatus && (
                            <StatusBadge status={telemetry.operationalStatus} tone="dark" />
                        )}
                    </div>
                    {(accuracySummary || heightRefLabel) && (
                        <div className="flex items-center justify-between gap-2 text-slate-300 tabular-nums">
                            <span
                                className="font-mono truncate"
                                title={accuracySummary ?? undefined}
                            >
                                {accuracySummary || "--"}
                            </span>
                            {heightRefLabel && (
                                <span className="shrink-0 font-sans text-slate-200">
                                    {heightRefLabel}
                                </span>
                            )}
                        </div>
                    )}
                    {hasOperatorCoords && telemetry?.operatorLocation && (
                        <div className="flex items-center justify-between gap-2 text-slate-300 tabular-nums">
                            <span className="shrink-0">{t("operatorPosLabel")}</span>
                            <span className="font-mono truncate">
                                {formatCoordinates({
                                    latitude: telemetry.operatorLocation.latitude!,
                                    longitude: telemetry.operatorLocation.longitude!,
                                })}
                            </span>
                        </div>
                    )}
                </div>
            )}

            {arrivalHub && (
                <div className="px-2.5 py-2 flex items-center justify-between gap-2 font-mono text-[11px]">
                    <span className="inline-flex items-center gap-1.5 text-slate-300 truncate">
                        <CloudSun
                            className="w-3.5 h-3.5 text-slate-300 shrink-0"
                            aria-hidden="true"
                        />
                        <span className="truncate">
                            {arrivalHub.code || arrivalHub.name}
                            {arrivalGoNoGo?.windSpeedMs != null
                                ? ` · ${arrivalGoNoGo.windSpeedMs.toFixed(1)}m/s`
                                : ""}
                        </span>
                    </span>
                    {arrivalGoNoGo?.verdict ? (
                        <span
                            title={
                                formatLocalizedMessage(arrivalGoNoGo.reasonMessages?.[0], locale, {
                                    fallbackText: arrivalGoNoGo.reasons?.[0],
                                }) || undefined
                            }
                        >
                            <StatusBadge status={arrivalGoNoGo.verdict.toLowerCase()} tone="dark" />
                        </span>
                    ) : (
                        <span className="text-[10px] text-slate-300">METAR --</span>
                    )}
                </div>
            )}
        </>
    );
}
