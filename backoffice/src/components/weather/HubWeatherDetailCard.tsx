import { useMemo } from "react";
import { useLocale, useTranslations } from "next-intl";
import { CloudSun } from "lucide-react";
import { ChamferCard, EmptyState, Skeleton, StatusBadge } from "@/components/ui";
import { useHubCurrentWeather, useHubWeatherForecast, useHubWeatherAlerts } from "@/hooks";
import type { AppLocale } from "@/i18n";
import { formatDateTime, localizeWmoCode } from "@/utils";
import type { Hub } from "@/types";
import { HubCurrentWeatherGrid } from "./HubCurrentWeatherGrid";
import { HubHourlyForecastCard } from "./HubHourlyForecastCard";

interface HubWeatherDetailCardProps {
    hub?: Hub;
}

export function HubWeatherDetailCard({ hub }: HubWeatherDetailCardProps) {
    const locale = useLocale() as AppLocale;
    const t = useTranslations("weather");
    const hubId = hub?.id ?? "";
    const { data: current, isLoading: currentLoading } = useHubCurrentWeather(
        hubId,
        Boolean(hubId)
    );
    const { data: forecast, isLoading: forecastLoading } = useHubWeatherForecast(
        hubId,
        Boolean(hubId)
    );
    const { data: alerts = [] } = useHubWeatherAlerts(hubId, Boolean(hubId));

    const actionableAlerts = useMemo(
        () => alerts.filter((a) => (a.type || "").toUpperCase() !== "FLIGHT_CATEGORY"),
        [alerts]
    );

    if (!hub) {
        return (
            <ChamferCard size="md">
                <EmptyState
                    icon={CloudSun}
                    title={t("hubDetail.selectTitle")}
                    description={t("hubDetail.selectDesc")}
                />
            </ChamferCard>
        );
    }

    const hourlyRows = (forecast?.hourly ?? []).slice(0, 24);
    const subtitleParts = [
        current
            ? localizeWmoCode(current.weatherCode, current.conditionSummary, locale)
            : undefined,
        current?.observedAt
            ? t("hubDetail.observedAt", { time: formatDateTime(current.observedAt) })
            : undefined,
    ].filter(Boolean);

    return (
        <div className="flex flex-col gap-4">
            <ChamferCard size="md">
                <div className="p-4 flex flex-col gap-4">
                    <div className="flex flex-wrap items-center justify-between gap-2 border-b border-slate-200 pb-3">
                        <div>
                            <div className="flex items-center gap-2">
                                <h2 className="text-sm font-bold text-slate-900">{hub.name}</h2>
                                <span className="text-xs font-mono text-slate-500">
                                    ({hub.code})
                                </span>
                            </div>
                            {currentLoading ? (
                                <Skeleton className="h-3.5 w-44 mt-1" />
                            ) : subtitleParts.length > 0 ? (
                                <p className="text-xs text-slate-500 mt-0.5">
                                    {subtitleParts.join(" · ")}
                                </p>
                            ) : null}
                        </div>
                        <div className="flex flex-wrap items-center gap-2.5">
                            {current?.convectiveActivity && <StatusBadge status="convective" />}
                            {current?.flightCategory && (
                                <StatusBadge status={current.flightCategory} />
                            )}
                            {current?.flightConditions && (
                                <StatusBadge status={current.flightConditions} />
                            )}
                        </div>
                    </div>

                    <HubCurrentWeatherGrid
                        current={current}
                        currentLoading={currentLoading}
                        actionableAlerts={actionableAlerts}
                        locale={locale}
                    />
                </div>
            </ChamferCard>

            <HubHourlyForecastCard
                hubCodeLabel={hub.code || hub.name || "HUB"}
                hourlyRows={hourlyRows}
                forecastLoading={forecastLoading}
                locale={locale}
            />
        </div>
    );
}
