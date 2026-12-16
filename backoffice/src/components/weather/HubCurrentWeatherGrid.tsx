import { AlertTriangle } from "lucide-react";
import { useTranslations } from "next-intl";
import { Skeleton, StatusBadge, TacticalCallout } from "@/components/ui";
import type { AppLocale } from "@/i18n";
import { formatLocalizedMessage, localizeAlertTypeTitle } from "@/utils";
import type { HubCurrentWeather, HubWeatherAlert } from "@/types";

interface HubCurrentWeatherGridProps {
    current: HubCurrentWeather | undefined;
    currentLoading: boolean;
    actionableAlerts: readonly HubWeatherAlert[];
    locale: AppLocale;
}

export function HubCurrentWeatherGrid({
    current,
    currentLoading,
    actionableAlerts,
    locale,
}: HubCurrentWeatherGridProps) {
    const t = useTranslations("weather");

    return (
        <>
            {currentLoading ? (
                <div className="grid grid-cols-2 md:grid-cols-3 xl:grid-cols-6 gap-px bg-[var(--color-border-default)] border border-[var(--color-border-default)] rounded-md overflow-hidden">
                    {Array.from({ length: 6 }).map((_, idx) => (
                        <div
                            key={idx}
                            className="bg-[var(--color-surface-panel)] px-3.5 py-3 flex flex-col gap-1.5"
                        >
                            <Skeleton className="h-3 w-16" />
                            <Skeleton className="h-6 w-20" />
                        </div>
                    ))}
                </div>
            ) : (
                <dl className="grid grid-cols-2 md:grid-cols-3 xl:grid-cols-6 gap-px bg-[var(--color-border-default)] border border-[var(--color-border-default)] rounded-md overflow-hidden">
                    <div className="bg-[var(--color-surface-panel)] px-3.5 py-3">
                        <dt className="text-[10px] font-mono uppercase tracking-wider text-[var(--color-text-muted)]">
                            {t("hubDetail.temperature")}
                        </dt>
                        <dd className="font-mono text-xl font-bold text-slate-900 tabular-nums mt-0.5">
                            {current?.temperatureC != null
                                ? `${current.temperatureC.toFixed(1)}°C`
                                : "--"}
                        </dd>
                        {current?.apparentTemperatureC != null && (
                            <div className="text-[10px] font-mono text-[var(--color-text-muted)]">
                                {t("hubDetail.feelsLike", {
                                    temp: current.apparentTemperatureC.toFixed(1),
                                })}
                            </div>
                        )}
                    </div>

                    <div className="bg-[var(--color-surface-panel)] px-3.5 py-3">
                        <dt className="text-[10px] font-mono uppercase tracking-wider text-[var(--color-text-muted)]">
                            {t("hubDetail.windGust")}
                        </dt>
                        <dd className="font-mono text-xl font-bold text-slate-900 tabular-nums mt-0.5">
                            {current?.windSpeedMs != null
                                ? `${current.windSpeedMs.toFixed(1)} m/s`
                                : "--"}
                        </dd>
                        <div className="text-[11px] font-sans text-[var(--color-text-muted)]">
                            <span className="font-mono tabular-nums">
                                {current?.windDirectionDeg != null
                                    ? `${Math.round(current.windDirectionDeg)}°`
                                    : "--"}
                                {current?.windGustMs != null
                                    ? ` · G ${current.windGustMs.toFixed(1)}`
                                    : ""}
                            </span>
                            {current?.windVariable && <span> · {t("hubDetail.vrbWindBadge")}</span>}
                        </div>
                    </div>

                    <div className="bg-[var(--color-surface-panel)] px-3.5 py-3">
                        <dt className="text-[10px] font-sans font-semibold uppercase tracking-wider text-[var(--color-text-muted)]">
                            {t("hubDetail.visibility")}
                        </dt>
                        <dd className="font-mono text-xl font-bold text-slate-900 tabular-nums mt-0.5">
                            {current?.visibilityM != null
                                ? `${(current.visibilityM / 1000).toFixed(1)} km`
                                : "--"}
                        </dd>
                        <div className="text-[11px] font-sans text-[var(--color-text-muted)]">
                            <span>
                                {t("hubDetail.cloudPct", {
                                    pct: current?.cloudCoverPct ?? 0,
                                })}
                            </span>
                            {current && (
                                <span>
                                    {" · "}
                                    {current.lowestCloudCeilingFtAgl != null
                                        ? t("hubDetail.ceilingLabel", {
                                              ft: Math.round(current.lowestCloudCeilingFtAgl),
                                          })
                                        : t("hubDetail.ceilingNone")}
                                </span>
                            )}
                        </div>
                    </div>

                    <div className="bg-[var(--color-surface-panel)] px-3.5 py-3">
                        <dt className="text-[10px] font-sans font-semibold uppercase tracking-wider text-[var(--color-text-muted)]">
                            {t("hubDetail.humidity")}
                        </dt>
                        <dd className="font-mono text-xl font-bold text-slate-900 tabular-nums mt-0.5">
                            {current?.humidityPct != null
                                ? `${Math.round(current.humidityPct)}%`
                                : "--"}
                        </dd>
                    </div>

                    <div className="bg-[var(--color-surface-panel)] px-3.5 py-3">
                        <dt className="text-[10px] font-sans font-semibold uppercase tracking-wider text-[var(--color-text-muted)]">
                            {t("hubDetail.precip")}
                        </dt>
                        <dd className="font-mono text-xl font-bold text-slate-900 tabular-nums mt-0.5">
                            {current?.precipitationMm != null
                                ? `${current.precipitationMm.toFixed(1)} mm`
                                : "0.0 mm"}
                        </dd>
                        {current?.precipitationType && (
                            <div className="text-[11px] font-sans text-[var(--color-text-muted)]">
                                {t("hubDetail.precipTypePrefix", {
                                    type: current.precipitationType,
                                })}
                            </div>
                        )}
                    </div>

                    <div className="bg-[var(--color-surface-panel)] px-3.5 py-3">
                        <dt className="text-[10px] font-sans font-semibold uppercase tracking-wider text-[var(--color-text-muted)]">
                            {t("hubDetail.pressure")}
                        </dt>
                        <dd className="font-mono text-xl font-bold text-slate-900 tabular-nums mt-0.5">
                            {(current?.qnhHpa ?? current?.pressureHpa) != null
                                ? `${Math.round((current?.qnhHpa ?? current?.pressureHpa)!)} hPa`
                                : "--"}
                        </dd>
                        {current?.qnhArea && (current?.qnhHpa ?? current?.pressureHpa) != null && (
                            <div className="text-[11px] font-sans text-[var(--color-text-muted)]">
                                {t("hubDetail.qnhArea", {
                                    qnh: Math.round((current.qnhHpa ?? current.pressureHpa)!),
                                    area: current.qnhArea,
                                })}
                            </div>
                        )}
                    </div>
                </dl>
            )}

            {actionableAlerts.length > 0 && (
                <div className="flex flex-col gap-2 pt-0.5">
                    <h3 className="text-[10px] font-mono font-bold uppercase tracking-wider text-[var(--color-text-muted)]">
                        {t("hubDetail.thresholdAdvisories", {
                            count: actionableAlerts.length,
                        })}
                    </h3>
                    <div className="flex flex-col gap-2">
                        {actionableAlerts.map((alert, idx) => {
                            const isCrit = (alert.severity || "").toLowerCase() === "critical";
                            const hasThreshold =
                                alert.measuredValue != null && alert.thresholdValue != null;

                            return (
                                <TacticalCallout
                                    key={`${alert.type}-${idx}`}
                                    tone={isCrit ? "critical" : "warning"}
                                    icon={AlertTriangle}
                                    title={
                                        formatLocalizedMessage(alert.titleMessage, locale, {
                                            fallbackText: alert.title,
                                        }) || localizeAlertTypeTitle(alert.type, locale)
                                    }
                                    description={
                                        formatLocalizedMessage(alert.detailMessage, locale, {
                                            fallbackText: alert.message,
                                        }) || undefined
                                    }
                                    rightSlot={
                                        <div className="flex items-center gap-2.5">
                                            {hasThreshold && (
                                                <span className="text-[11px] font-mono text-slate-600 tabular-nums">
                                                    {alert.measuredValue} / {alert.thresholdValue}{" "}
                                                    {alert.unit || ""}
                                                </span>
                                            )}
                                            <StatusBadge status={alert.severity ?? "warning"} />
                                        </div>
                                    }
                                />
                            );
                        })}
                    </div>
                </div>
            )}
        </>
    );
}
