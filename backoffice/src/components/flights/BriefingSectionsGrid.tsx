import { useTranslations } from "next-intl";
import { StatusBadge } from "@/components/ui";
import type { AppLocale } from "@/i18n";
import type { FlightBriefing } from "@/types";
import { formatLocalizedMessage } from "@/utils";

function readNum(rec: Record<string, unknown> | undefined, key: string): number | undefined {
    const v = rec?.[key];
    return typeof v === "number" && Number.isFinite(v) ? v : undefined;
}

function readStr(rec: Record<string, unknown> | undefined, key: string): string | undefined {
    const v = rec?.[key];
    return typeof v === "string" && v.trim() ? v.trim() : undefined;
}

interface BriefingSectionsGridProps {
    sections: FlightBriefing["sections"];
    locale: AppLocale;
}

export function BriefingSectionsGrid({ sections, locale }: BriefingSectionsGridProps) {
    const t = useTranslations("flights.briefing");

    const wx = sections?.weather;
    const wxVerdict = readStr(wx, "verdict");
    const wxCat = readStr(wx, "flightCategory");
    const wxWind = readNum(wx, "windMs") ?? readNum(wx, "windSpeedMs");
    const wxIcao = readStr(wx, "icao") ?? readStr(wx, "nearestStation");

    const air = sections?.airspace;
    const airSafe = typeof air?.safe === "boolean" ? air.safe : undefined;
    const breachCount =
        readNum(air, "breachCount") ?? (Array.isArray(air?.violations) ? air.violations.length : 0);

    const tr = sections?.traffic;
    const nearbyAircraft = readNum(tr, "nearbyCount") ?? readNum(tr, "total") ?? 0;
    const warningContacts = readNum(tr, "warningCount") ?? 0;
    const cautionContacts = readNum(tr, "cautionCount") ?? 0;

    const nt = sections?.notam;
    const notamRelevant = readNum(nt, "relevantCount") ?? readNum(nt, "total") ?? 0;
    const notamCritical = readNum(nt, "criticalCount") ?? 0;

    return (
        <div className="divide-y divide-[var(--color-border-subtle)]">
            <div className="grid grid-cols-1 md:grid-cols-2 divide-y md:divide-y-0 md:divide-x divide-[var(--color-border-subtle)] pb-3.5">
                <div className="pb-3.5 md:pb-0 md:pr-5 flex flex-col gap-1.5">
                    <div className="flex items-center justify-between gap-2">
                        <span className="text-[13px] font-sans font-semibold text-[var(--color-text-primary)]">
                            {t("weather")}
                        </span>
                        {wxVerdict && <StatusBadge status={wxVerdict} />}
                    </div>
                    <div className="text-xs font-sans text-[var(--color-text-secondary)] space-y-1">
                        <div>
                            {t("category")}{" "}
                            <strong className="font-mono text-[var(--color-text-primary)]">
                                {wxCat || "VFR"}
                            </strong>
                            {wxIcao ? ` · ${t("station", { icao: wxIcao })}` : ""}
                        </div>
                        <div className="text-[var(--color-text-muted)] tabular-nums">
                            {wxWind != null
                                ? t("sustainedWind", { speed: wxWind.toFixed(1) })
                                : t("weatherNominal")}
                        </div>
                    </div>
                </div>

                <div className="pt-3.5 md:pt-0 md:pl-5 flex flex-col gap-1.5">
                    <div className="flex items-center justify-between gap-2">
                        <span className="text-[13px] font-sans font-semibold text-[var(--color-text-primary)]">
                            {t("airspaceSectors")}
                        </span>
                        {airSafe !== undefined && (
                            <StatusBadge
                                status={airSafe ? "go" : "no_go"}
                                label={airSafe ? t("clear") : t("violation")}
                            />
                        )}
                    </div>
                    <div className="text-xs font-sans text-[var(--color-text-secondary)] space-y-1">
                        <div>
                            {t("zoneIntersections")}{" "}
                            <strong className="font-mono text-[var(--color-text-primary)] tabular-nums">
                                {breachCount}
                            </strong>
                        </div>
                        <div className="text-[var(--color-text-muted)]">
                            {breachCount === 0
                                ? t("trajectoryClear")
                                : t("sectorConflicts", { count: breachCount })}
                        </div>
                    </div>
                </div>
            </div>

            <div className="grid grid-cols-1 md:grid-cols-2 divide-y md:divide-y-0 md:divide-x divide-[var(--color-border-subtle)] pt-3.5">
                <div className="pb-3.5 md:pb-0 md:pr-5 flex flex-col gap-1.5">
                    <div className="flex items-center justify-between gap-2">
                        <span className="text-[13px] font-sans font-semibold text-[var(--color-text-primary)]">
                            {t("adsbTraffic")}
                        </span>
                        <StatusBadge
                            status={
                                warningContacts > 0
                                    ? "no_go"
                                    : cautionContacts > 0
                                      ? "warning"
                                      : "go"
                            }
                            label={t("nearbyBadge", { count: nearbyAircraft })}
                        />
                    </div>
                    <div className="text-xs font-sans text-[var(--color-text-secondary)] space-y-1 tabular-nums">
                        <div>
                            {t("warningContacts")}{" "}
                            <strong className="font-mono text-[var(--color-text-primary)]">
                                {warningContacts}
                            </strong>{" "}
                            · {t("cautionContacts")}{" "}
                            <strong className="font-mono text-[var(--color-text-primary)]">
                                {cautionContacts}
                            </strong>
                        </div>
                        <div className="text-[var(--color-text-muted)]">{t("adsbSubtitle")}</div>
                    </div>
                </div>

                <div className="pt-3.5 md:pt-0 md:pl-5 flex flex-col gap-1.5">
                    <div className="flex items-center justify-between gap-2">
                        <span className="text-[13px] font-sans font-semibold text-[var(--color-text-primary)]">
                            {t("notamAdvisories")}
                        </span>
                        <StatusBadge
                            status={notamCritical > 0 ? "warning" : "info"}
                            label={t("activeBadge", { count: notamRelevant })}
                        />
                    </div>
                    <div className="text-xs font-sans text-[var(--color-text-secondary)] space-y-1 tabular-nums">
                        <div>
                            {t("criticalNotices")}{" "}
                            <strong className="font-mono text-[var(--color-text-primary)]">
                                {notamCritical}
                            </strong>
                        </div>
                        <div className="text-[var(--color-text-muted)]">
                            {readStr(nt, "messageKey")
                                ? formatLocalizedMessage(
                                      {
                                          code: readStr(nt, "messageKey"),
                                          params: nt?.messageParams as
                                              Record<string, unknown> | undefined,
                                          defaultMessage: readStr(nt, "message"),
                                      },
                                      locale
                                  )
                                : notamRelevant === 0
                                  ? t("noNotams")
                                  : t("activeNotams", { count: notamRelevant })}
                        </div>
                    </div>
                </div>
            </div>
        </div>
    );
}
