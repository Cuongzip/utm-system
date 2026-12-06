"use client";

import { useState, useMemo } from "react";
import { useTranslations } from "next-intl";
import { FileWarning } from "lucide-react";
import {
    ChamferCard,
    ChamferButton,
    StatusBadge,
    EmptyState,
    SearchInput,
    CustomSelect,
    Pagination,
    Skeleton,
} from "@/components/ui";
import { useWeatherNotams } from "@/hooks";
import { formatDateTime } from "@/utils";

const PAGE_SIZE = 8;

export function NotamBoard() {
    const t = useTranslations("weather");
    const tCommon = useTranslations("common");
    const { data, isLoading } = useWeatherNotams();
    const [search, setSearch] = useState("");
    const [icaoFilter, setIcaoFilter] = useState("all");
    const [severityFilter, setSeverityFilter] = useState("all");
    const [page, setPage] = useState(1);

    const notams = useMemo(() => data?.notams ?? [], [data?.notams]);

    const icaoOptions = useMemo(() => {
        const set = new Set<string>(data?.icaos ?? []);
        for (const n of notams) {
            if (n.icao) set.add(n.icao);
        }
        return [
            { value: "all", label: t("notam.allFir") },
            ...Array.from(set)
                .sort()
                .map((code) => ({ value: code, label: code })),
        ];
    }, [data?.icaos, notams, t]);

    const hasFilters = Boolean(search.trim()) || icaoFilter !== "all" || severityFilter !== "all";

    const filtered = useMemo(() => {
        const q = search.trim().toLowerCase();
        return notams.filter((n) => {
            if (icaoFilter !== "all" && n.icao !== icaoFilter) return false;
            if (severityFilter !== "all" && (n.severity || "").toLowerCase() !== severityFilter) {
                return false;
            }
            if (!q) return true;
            return (
                (n.seriesNumber || "").toLowerCase().includes(q) ||
                (n.icao || "").toLowerCase().includes(q) ||
                (n.subject || "").toLowerCase().includes(q) ||
                (n.text || "").toLowerCase().includes(q)
            );
        });
    }, [notams, search, icaoFilter, severityFilter]);

    const totalPages = Math.max(1, Math.ceil(filtered.length / PAGE_SIZE));
    const currentPage = Math.min(page, totalPages);
    const pageItems = filtered.slice((currentPage - 1) * PAGE_SIZE, currentPage * PAGE_SIZE);

    const clearFilters = () => {
        setSearch("");
        setIcaoFilter("all");
        setSeverityFilter("all");
        setPage(1);
    };

    return (
        <ChamferCard size="md">
            <div className="px-4 py-3 border-b border-slate-200 flex flex-wrap items-center justify-between gap-3">
                <div className="flex items-center gap-2">
                    <h2 className="text-xs font-sans font-bold uppercase tracking-wide text-[var(--color-text-primary)]">
                        {t("notam.heading", { count: filtered.length })}
                    </h2>
                    {data?.source && (
                        <span className="text-[11px] font-mono text-[var(--color-text-muted)]">
                            · {data.source}
                        </span>
                    )}
                </div>

                <div className="flex flex-wrap items-center gap-2 w-full sm:w-auto">
                    <div className="w-full sm:w-52">
                        <SearchInput
                            value={search}
                            onChange={(val) => {
                                setSearch(val);
                                setPage(1);
                            }}
                            placeholder={t("notam.searchPlaceholder")}
                        />
                    </div>
                    <div className="w-full sm:w-44">
                        <CustomSelect
                            ariaLabel={t("notam.filterFirAria")}
                            value={icaoFilter}
                            onValueChange={(val) => {
                                setIcaoFilter(val);
                                setPage(1);
                            }}
                            options={icaoOptions}
                            className="lg:h-[34px] text-xs font-medium rounded-md"
                        />
                    </div>
                    <div className="w-full sm:w-36">
                        <CustomSelect
                            ariaLabel={t("notam.filterSeverityAria")}
                            value={severityFilter}
                            onValueChange={(val) => {
                                setSeverityFilter(val);
                                setPage(1);
                            }}
                            options={[
                                { value: "all", label: t("notam.allSeverities") },
                                { value: "critical", label: t("notam.sevCritical") },
                                { value: "warning", label: t("notam.sevWarning") },
                                { value: "info", label: t("notam.sevAdvisory") },
                            ]}
                            className="lg:h-[34px] text-xs font-medium rounded-md"
                        />
                    </div>
                    {hasFilters && (
                        <ChamferButton
                            variant="outline"
                            size="xs"
                            clip="xs"
                            onClick={clearFilters}
                            innerClassName="lg:h-[32px] font-sans text-xs font-semibold"
                        >
                            {tCommon("clear")}
                        </ChamferButton>
                    )}
                </div>
            </div>

            {isLoading ? (
                <div className="divide-y divide-slate-200">
                    {Array.from({ length: 3 }).map((_, idx) => (
                        <div key={idx} className="p-4 flex flex-col gap-2">
                            <div className="flex items-center justify-between">
                                <Skeleton className="h-4 w-44" />
                                <Skeleton className="h-5 w-16" />
                            </div>
                            <Skeleton className="h-3.5 w-full" />
                            <Skeleton className="h-3.5 w-2/3" />
                        </div>
                    ))}
                </div>
            ) : data?.enabled === false ? (
                <EmptyState
                    as="h3"
                    icon={FileWarning}
                    title={t("notam.disabledTitle")}
                    description={t("notam.disabledDesc")}
                />
            ) : filtered.length === 0 ? (
                <EmptyState
                    as="h3"
                    icon={FileWarning}
                    title={hasFilters ? t("notam.emptyFilteredTitle") : t("notam.emptyTitle")}
                    description={hasFilters ? t("notam.emptyFilteredDesc") : t("notam.emptyDesc")}
                    action={
                        hasFilters ? (
                            <ChamferButton variant="outline" size="sm" onClick={clearFilters}>
                                {t("notam.clearFilters")}
                            </ChamferButton>
                        ) : undefined
                    }
                />
            ) : (
                <>
                    <div className="divide-y divide-slate-200">
                        {pageItems.map((n, idx) => (
                            <div
                                key={n.id ?? n.seriesNumber ?? idx}
                                className="px-4 py-3.5 flex flex-col gap-1.5"
                            >
                                <div className="flex flex-wrap items-center justify-between gap-2">
                                    <div className="flex flex-wrap items-center gap-2">
                                        <span className="font-mono text-xs font-bold text-slate-900">
                                            {n.seriesNumber || n.id || "NOTAM"}
                                        </span>
                                        {n.icao && (
                                            <span className="px-1.5 py-0.5 rounded bg-slate-200/80 text-slate-800 text-[10px] font-mono font-bold">
                                                {n.icao}
                                            </span>
                                        )}
                                        {n.qCode && (
                                            <span className="text-[11px] font-mono text-slate-500">
                                                {n.qCode}
                                            </span>
                                        )}
                                        {n.subject && (
                                            <span className="text-xs font-semibold text-slate-800">
                                                {n.subject}
                                            </span>
                                        )}
                                    </div>
                                    <StatusBadge status={n.severity ?? "info"} />
                                </div>

                                <div className="flex flex-wrap items-center gap-x-4 gap-y-1 text-[11px] font-mono text-slate-500">
                                    <span>
                                        {t("notam.altLabel")}{" "}
                                        {n.lowerLimitM != null || n.upperLimitM != null
                                            ? `${n.lowerLimitM ?? 0}m – ${n.upperLimitM ?? "UNL"}m`
                                            : "SFC – UNL"}
                                    </span>
                                    {n.radiusNm != null && (
                                        <span>
                                            {t("notam.radiusLabel", { radius: n.radiusNm })}
                                        </span>
                                    )}
                                    {n.validFrom && (
                                        <span>
                                            {t("notam.fromLabel", {
                                                time: formatDateTime(n.validFrom),
                                            })}
                                        </span>
                                    )}
                                    {n.validTo && (
                                        <span>
                                            {t("notam.toLabel", {
                                                time: formatDateTime(n.validTo),
                                            })}
                                        </span>
                                    )}
                                </div>

                                {n.text && (
                                    <p className="text-[11px] font-mono text-slate-700 leading-relaxed whitespace-pre-wrap break-words pt-0.5">
                                        {n.text}
                                    </p>
                                )}
                            </div>
                        ))}
                    </div>

                    {totalPages > 1 && (
                        <div className="px-4 py-3 border-t border-slate-200">
                            <Pagination
                                currentPage={currentPage}
                                totalPages={totalPages}
                                totalItems={filtered.length}
                                pageSize={PAGE_SIZE}
                                onPageChange={setPage}
                            />
                        </div>
                    )}
                </>
            )}
        </ChamferCard>
    );
}
