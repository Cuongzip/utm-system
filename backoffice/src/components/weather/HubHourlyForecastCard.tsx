import { CloudSun } from "lucide-react";
import { useTranslations } from "next-intl";
import {
    ChamferCard,
    EmptyState,
    Skeleton,
    StatusBadge,
    Table,
    TableBody,
    TableCell,
    TableHead,
    TableHeader,
    TableLoading,
    TableRow,
} from "@/components/ui";
import type { AppLocale } from "@/i18n";
import { localizeWmoCode } from "@/utils";
import type { HubForecastResponse } from "@/types";

type HubWeatherForecastSlot = NonNullable<HubForecastResponse["hourly"]>[number];

interface HubHourlyForecastCardProps {
    hubCodeLabel: string;
    hourlyRows: readonly HubWeatherForecastSlot[];
    forecastLoading: boolean;
    locale: AppLocale;
}

export function HubHourlyForecastCard({
    hubCodeLabel,
    hourlyRows,
    forecastLoading,
    locale,
}: HubHourlyForecastCardProps) {
    const t = useTranslations("weather");

    return (
        <ChamferCard size="md">
            <div className="px-4 py-3 border-b border-slate-200 flex items-center justify-between gap-2">
                <h2 className="min-w-0 text-xs font-mono font-bold uppercase tracking-wider text-slate-800">
                    {t("hubDetail.forecastHeading", { code: hubCodeLabel })}
                </h2>
                {forecastLoading ? (
                    <Skeleton className="h-3.5 w-24 shrink-0" />
                ) : (
                    <span className="text-[11px] font-mono text-[var(--color-text-muted)] whitespace-nowrap shrink-0">
                        {t("hubDetail.hourlySlots", { count: hourlyRows.length })}
                    </span>
                )}
            </div>

            {!forecastLoading && hourlyRows.length === 0 ? (
                <EmptyState
                    as="h3"
                    icon={CloudSun}
                    title={t("hubDetail.noForecastTitle")}
                    description={t("hubDetail.noForecastDesc")}
                />
            ) : (
                <>
                    <div className="lg:hidden divide-y divide-slate-200 max-h-[380px] overflow-y-auto utm-scroll">
                        {forecastLoading ? (
                            <div className="p-4 flex flex-col gap-2.5">
                                {Array.from({ length: 4 }).map((_, idx) => (
                                    <Skeleton key={idx} className="h-12 w-full" />
                                ))}
                            </div>
                        ) : (
                            hourlyRows.map((slot, idx) => (
                                <div
                                    key={slot.time ?? idx}
                                    className="px-4 py-3 flex flex-col gap-1.5 text-xs"
                                >
                                    <div className="flex items-center justify-between gap-2">
                                        <span className="font-mono font-bold text-slate-900 tabular-nums">
                                            {slot.time
                                                ? slot.time.replace("T", " ").slice(5, 16)
                                                : "--"}
                                        </span>
                                        <StatusBadge status={slot.flightConditions ?? "unknown"} />
                                    </div>
                                    <div className="text-slate-700">
                                        {localizeWmoCode(
                                            slot.weatherCode,
                                            slot.conditionSummary,
                                            locale
                                        )}
                                    </div>
                                    <div className="flex flex-wrap items-center gap-x-3 gap-y-1 text-[11px] font-mono text-[var(--color-text-muted)] tabular-nums">
                                        <span>
                                            {slot.temperatureC != null
                                                ? `${slot.temperatureC.toFixed(1)}°C`
                                                : "--"}
                                        </span>
                                        <span>
                                            {slot.windSpeedMs != null
                                                ? `${slot.windSpeedMs.toFixed(1)} m/s`
                                                : "--"}
                                            {slot.windGustMs != null
                                                ? ` (G ${slot.windGustMs.toFixed(1)})`
                                                : ""}
                                        </span>
                                        <span>
                                            {slot.precipitationProbabilityPct != null
                                                ? `${Math.round(slot.precipitationProbabilityPct)}%`
                                                : "--"}
                                        </span>
                                        <span>
                                            {slot.visibilityM != null
                                                ? `${(slot.visibilityM / 1000).toFixed(1)} km`
                                                : "--"}
                                        </span>
                                    </div>
                                </div>
                            ))
                        )}
                    </div>

                    <div className="hidden lg:block max-h-[380px] overflow-y-auto utm-scroll">
                        <Table fixed={false}>
                            <TableHeader className="sticky top-0 z-10 bg-slate-50">
                                <TableRow>
                                    <TableHead>{t("hubDetail.colTime")}</TableHead>
                                    <TableHead>{t("hubDetail.colCondition")}</TableHead>
                                    <TableHead className="text-right">
                                        {t("hubDetail.colTemp")}
                                    </TableHead>
                                    <TableHead className="text-right">
                                        {t("hubDetail.colWindGust")}
                                    </TableHead>
                                    <TableHead className="text-right">
                                        {t("hubDetail.colPrecip")}
                                    </TableHead>
                                    <TableHead className="text-right">
                                        {t("hubDetail.colVisibility")}
                                    </TableHead>
                                    <TableHead>{t("hubDetail.colFlightOps")}</TableHead>
                                </TableRow>
                            </TableHeader>
                            <TableBody>
                                {forecastLoading ? (
                                    <TableLoading
                                        colSpan={7}
                                        rows={4}
                                        message={t("hubDetail.loadingForecast")}
                                    />
                                ) : (
                                    hourlyRows.map((slot, idx) => (
                                        <TableRow key={slot.time ?? idx}>
                                            <TableCell mono darkText>
                                                {slot.time
                                                    ? slot.time.replace("T", " ").slice(5, 16)
                                                    : "--"}
                                            </TableCell>
                                            <TableCell>
                                                {localizeWmoCode(
                                                    slot.weatherCode,
                                                    slot.conditionSummary,
                                                    locale
                                                )}
                                            </TableCell>
                                            <TableCell mono className="text-right tabular-nums">
                                                {slot.temperatureC != null
                                                    ? `${slot.temperatureC.toFixed(1)}°C`
                                                    : "--"}
                                            </TableCell>
                                            <TableCell mono className="text-right tabular-nums">
                                                {slot.windSpeedMs != null
                                                    ? `${slot.windSpeedMs.toFixed(1)} m/s`
                                                    : "--"}
                                                {slot.windGustMs != null
                                                    ? ` (G ${slot.windGustMs.toFixed(1)})`
                                                    : ""}
                                            </TableCell>
                                            <TableCell mono className="text-right tabular-nums">
                                                {slot.precipitationProbabilityPct != null
                                                    ? `${Math.round(slot.precipitationProbabilityPct)}%`
                                                    : "--"}
                                                {slot.precipitationMm != null &&
                                                slot.precipitationMm > 0
                                                    ? ` · ${slot.precipitationMm.toFixed(1)}mm`
                                                    : ""}
                                            </TableCell>
                                            <TableCell mono className="text-right tabular-nums">
                                                {slot.visibilityM != null
                                                    ? `${(slot.visibilityM / 1000).toFixed(1)} km`
                                                    : "--"}
                                            </TableCell>
                                            <TableCell>
                                                <StatusBadge
                                                    status={slot.flightConditions ?? "unknown"}
                                                />
                                            </TableCell>
                                        </TableRow>
                                    ))
                                )}
                            </TableBody>
                        </Table>
                    </div>
                </>
            )}
        </ChamferCard>
    );
}
