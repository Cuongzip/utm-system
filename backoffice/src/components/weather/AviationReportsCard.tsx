import { useState } from "react";
import { useLocale, useTranslations } from "next-intl";
import { AlertTriangle, Cloud } from "lucide-react";
import { ChamferCard, StatusBadge, EmptyState, Skeleton, TacticalCallout } from "@/components/ui";
import { useWeatherMetar, useWeatherTaf, useWeatherSigmet } from "@/hooks";
import { formatStatusFallback, translateStatusLabel, type AppLocale } from "@/i18n";
import { formatDateTime } from "@/utils";

type ReportTab = "metar" | "taf" | "sigmet";

export function AviationReportsCard() {
    const locale = useLocale() as AppLocale;
    const t = useTranslations("weather");
    const [tab, setTab] = useState<ReportTab>("metar");
    const { data: metars = [], isLoading: metarLoading } = useWeatherMetar();
    const { data: tafs = [], isLoading: tafLoading } = useWeatherTaf(true);
    const { data: sigmets = [], isLoading: sigmetLoading } = useWeatherSigmet();

    const reportTabs: { id: ReportTab; label: string; count?: number }[] = [
        { id: "metar", label: "METAR", count: metarLoading ? undefined : metars.length },
        { id: "taf", label: "TAF", count: tafLoading ? undefined : tafs.length },
        { id: "sigmet", label: "SIGMET", count: sigmetLoading ? undefined : sigmets.length },
    ];

    return (
        <ChamferCard size="md">
            <div className="px-4 py-3 border-b border-slate-200 flex flex-wrap items-center justify-between gap-2">
                <h2 className="text-xs font-sans font-bold uppercase tracking-wider text-slate-800">
                    {t("aviation.heading")}
                </h2>
                <div
                    role="tablist"
                    aria-label={t("aviation.categoriesAria")}
                    className="flex items-center gap-1 chamfer-border-xs [--chamfer-bg:#f1f5f9] p-0.5"
                >
                    {reportTabs.map((item) => {
                        const selected = tab === item.id;
                        return (
                            <button
                                key={item.id}
                                type="button"
                                role="tab"
                                aria-selected={selected}
                                onClick={() => setTab(item.id)}
                                className={`min-h-10 sm:min-h-0 px-2.5 py-1 chamfer-xs text-[11px] font-mono font-bold transition-colors cursor-pointer focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-[var(--color-accent)] ${
                                    selected
                                        ? "bg-[var(--color-accent)] text-white"
                                        : "text-slate-600 hover:text-slate-900"
                                }`}
                            >
                                {item.label}
                                {item.count !== undefined ? ` (${item.count})` : ""}
                            </button>
                        );
                    })}
                </div>
            </div>

            {tab === "metar" && (
                <>
                    {metarLoading ? (
                        <div className="divide-y divide-slate-200">
                            {Array.from({ length: 3 }).map((_, idx) => (
                                <div key={idx} className="p-4 flex flex-col gap-2.5">
                                    <div className="flex items-center justify-between">
                                        <Skeleton className="h-4 w-44" />
                                        <Skeleton className="h-5 w-14" />
                                    </div>
                                    <Skeleton className="h-8 w-full" />
                                </div>
                            ))}
                        </div>
                    ) : metars.length === 0 ? (
                        <EmptyState
                            as="h3"
                            icon={Cloud}
                            title={t("aviation.noMetarTitle")}
                            description={t("aviation.noMetarDesc")}
                        />
                    ) : (
                        <div className="divide-y divide-slate-200">
                            {metars.map((m, idx) => (
                                <div key={m.icaoId ?? idx} className="p-4 flex flex-col gap-2.5">
                                    <div className="flex flex-wrap items-center justify-between gap-2">
                                        <div className="flex items-center gap-2">
                                            <span className="font-mono text-sm font-bold text-slate-900">
                                                {m.icaoId}
                                            </span>
                                            {m.stationName && (
                                                <span className="text-xs text-[var(--color-text-muted)]">
                                                    {m.stationName}
                                                </span>
                                            )}
                                        </div>
                                        <div className="flex flex-wrap items-center gap-3">
                                            <div className="flex flex-wrap items-center gap-3 text-[11px] font-mono text-slate-600 tabular-nums">
                                                <span>
                                                    {t("aviation.temp")}{" "}
                                                    <strong className="text-slate-900">
                                                        {m.temperatureC ?? "--"}°/
                                                        {m.dewpointC ?? "--"}°
                                                    </strong>
                                                </span>
                                                <span>
                                                    {t("aviation.wind")}{" "}
                                                    <strong className="text-slate-900">
                                                        {m.windSpeedKt != null
                                                            ? `${m.windDirectionDeg ?? (m.windVariable ? "VRB" : "--")}° @ ${m.windSpeedKt}kt`
                                                            : "--"}
                                                    </strong>
                                                </span>
                                                <span>
                                                    {t("aviation.vis")}{" "}
                                                    <strong className="text-slate-900">
                                                        {m.visibilityM != null
                                                            ? `${(m.visibilityM / 1000).toFixed(1)}km`
                                                            : "--"}
                                                    </strong>
                                                </span>
                                                <span>
                                                    {t("aviation.qnh")}{" "}
                                                    <strong className="text-slate-900">
                                                        {(m.qnhHpa ?? m.altimeterHpa) != null
                                                            ? `${Math.round((m.qnhHpa ?? m.altimeterHpa)!)} hPa`
                                                            : "--"}
                                                    </strong>
                                                </span>
                                            </div>
                                            {m.convectiveActivity && (
                                                <StatusBadge status="convective" />
                                            )}
                                            <StatusBadge status={m.flightCategory ?? "unknown"} />
                                        </div>
                                    </div>

                                    {(m.qnhArea ||
                                        m.lowestCloudCeilingFtAgl != null ||
                                        m.windVariable ||
                                        m.precipitationType) && (
                                        <div className="flex flex-wrap items-center gap-x-3 gap-y-1 text-[11px] font-sans text-[var(--color-text-muted)]">
                                            {m.qnhArea && (
                                                <span className="font-mono font-medium text-[var(--color-text-secondary)]">
                                                    {m.qnhArea}
                                                </span>
                                            )}
                                            <span>
                                                {m.lowestCloudCeilingFtAgl != null
                                                    ? t("hubDetail.ceilingLabel", {
                                                          ft: Math.round(m.lowestCloudCeilingFtAgl),
                                                      })
                                                    : t("hubDetail.ceilingNone")}
                                            </span>
                                            {m.windVariable && (
                                                <span>{t("hubDetail.vrbWindBadge")}</span>
                                            )}
                                            {m.precipitationType &&
                                                m.precipitationType.toUpperCase() !== "NONE" && (
                                                    <span>
                                                        {translateStatusLabel(
                                                            m.precipitationType,
                                                            locale
                                                        ) ??
                                                            formatStatusFallback(
                                                                m.precipitationType
                                                            )}
                                                    </span>
                                                )}
                                        </div>
                                    )}

                                    {m.rawOb && (
                                        <div className="rounded-[2px] border border-slate-200 bg-slate-50 px-3 py-2 text-[11px] font-mono text-slate-700 whitespace-pre-wrap break-all">
                                            {m.rawOb}
                                        </div>
                                    )}
                                </div>
                            ))}
                        </div>
                    )}
                </>
            )}

            {tab === "taf" && (
                <>
                    {tafLoading ? (
                        <div className="divide-y divide-slate-200">
                            {Array.from({ length: 2 }).map((_, idx) => (
                                <div key={idx} className="p-4 flex flex-col gap-2">
                                    <div className="flex items-center justify-between">
                                        <Skeleton className="h-4 w-32" />
                                        <Skeleton className="h-3.5 w-40" />
                                    </div>
                                    <Skeleton className="h-12 w-full" />
                                </div>
                            ))}
                        </div>
                    ) : tafs.length === 0 ? (
                        <EmptyState
                            as="h3"
                            icon={Cloud}
                            title={t("aviation.noTafTitle")}
                            description={t("aviation.noTafDesc")}
                        />
                    ) : (
                        <div className="divide-y divide-slate-200">
                            {tafs.map((tItem, idx) => (
                                <div key={tItem.icaoId ?? idx} className="p-4 flex flex-col gap-2">
                                    <div className="flex flex-wrap items-center justify-between gap-2">
                                        <div>
                                            <span className="font-mono text-sm font-bold text-slate-900">
                                                {tItem.icaoId}
                                            </span>
                                            {tItem.stationName && (
                                                <span className="text-xs text-[var(--color-text-muted)] ml-2">
                                                    {tItem.stationName}
                                                </span>
                                            )}
                                        </div>
                                        <span className="text-[11px] font-mono text-[var(--color-text-muted)]">
                                            {tItem.validTimeFrom
                                                ? t("aviation.validFrom", {
                                                      time: formatDateTime(tItem.validTimeFrom),
                                                  })
                                                : ""}
                                            {tItem.validTimeTo
                                                ? ` → ${formatDateTime(tItem.validTimeTo)}`
                                                : ""}
                                        </span>
                                    </div>
                                    <div className="rounded border border-slate-200 bg-slate-50 px-3 py-2 text-[11px] font-mono text-slate-700 whitespace-pre-wrap break-words">
                                        {tItem.rawTaf || "--"}
                                    </div>
                                </div>
                            ))}
                        </div>
                    )}
                </>
            )}

            {tab === "sigmet" && (
                <div className="p-4">
                    {sigmetLoading ? (
                        <div className="flex flex-col gap-3">
                            {Array.from({ length: 2 }).map((_, idx) => (
                                <Skeleton key={idx} className="h-16 w-full" />
                            ))}
                        </div>
                    ) : sigmets.length === 0 ? (
                        <EmptyState
                            as="h3"
                            icon={AlertTriangle}
                            title={t("aviation.noSigmetTitle")}
                            description={t("aviation.noSigmetDesc")}
                        />
                    ) : (
                        <div className="flex flex-col gap-3">
                            {sigmets.map((s, idx) => (
                                <TacticalCallout
                                    key={s.id ?? idx}
                                    showDot={false}
                                    tone={
                                        (s.severity || "").toLowerCase() === "critical"
                                            ? "critical"
                                            : "warning"
                                    }
                                    title={`${s.firId || "FIR"}: ${s.hazard || "SIGMET"}${
                                        s.qualifier ? ` (${s.qualifier})` : ""
                                    }`}
                                    rightSlot={<StatusBadge status={s.severity ?? "warning"} />}
                                >
                                    {s.rawSigmet && (
                                        <div className="rounded border border-slate-200 bg-white px-3 py-2 text-[11px] font-mono text-slate-700 whitespace-pre-wrap break-words">
                                            {s.rawSigmet}
                                        </div>
                                    )}
                                </TacticalCallout>
                            ))}
                        </div>
                    )}
                </div>
            )}
        </ChamferCard>
    );
}
