"use client";

import { useState, useMemo } from "react";
import { useLocale, useTranslations } from "next-intl";
import { ChevronRight } from "lucide-react";
import {
    Table,
    TableHeader,
    TableBody,
    TableRow,
    TableHead,
    TableCell,
    TableLoading,
    TableFilterBar,
    ChamferCard,
    StatusBadge,
    Pagination,
} from "@/components/ui";
import { useEntityCodeMap, usePagination } from "@/hooks";
import { formatStatusFallback, type AppLocale } from "@/i18n";
import {
    formatDateTime,
    createStatusOptions,
    compareCreatedDesc,
    localizeServerText,
} from "@/utils";
import { CONFLICT_SEVERITIES, DEFAULT_CONFLICT_SEVERITY, type Conflict } from "@/types";

interface ResolvedConflictsTableProps {
    conflicts: Conflict[];
    isLoading: boolean;
    onSelectConflict?: (conflict: Conflict) => void;
}

export function ResolvedConflictsTable({
    conflicts,
    isLoading = false,
    onSelectConflict,
}: ResolvedConflictsTableProps) {
    const locale = useLocale() as AppLocale;
    const t = useTranslations("conflicts");
    const entityMap = useEntityCodeMap();
    const [searchQuery, setSearchQuery] = useState("");
    const [severityFilter, setSeverityFilter] = useState("all");

    const severityOptions = useMemo(
        () =>
            createStatusOptions(CONFLICT_SEVERITIES, undefined, t("history.allSeverities"), locale),
        [t, locale]
    );

    const filtered = useMemo(() => {
        const query = searchQuery.toLowerCase().trim();
        const severity = severityFilter.toLowerCase();

        return [...conflicts]
            .filter((item) => {
                const matchesQuery =
                    !query ||
                    [item.id, item.conflictType, item.description, item.resolutionStrategy].some(
                        (s) => s?.toLowerCase().includes(query)
                    );
                const matchesSeverity =
                    severity === "all" || item.severity?.toLowerCase() === severity;
                return matchesQuery && matchesSeverity;
            })
            .sort(compareCreatedDesc);
    }, [conflicts, searchQuery, severityFilter]);

    const { currentPage, totalPages, totalItems, paginatedItems, setCurrentPage } =
        usePagination(filtered);

    return (
        <div className="space-y-3">
            <TableFilterBar
                searchQuery={searchQuery}
                onSearchChange={setSearchQuery}
                searchPlaceholder={t("history.searchPlaceholder")}
                statusFilter={severityFilter}
                onStatusFilterChange={setSeverityFilter}
                statusOptions={severityOptions}
                statusPlaceholder={t("history.allSeverities")}
            />

            <ChamferCard size="lg" className="w-full">
                <Table fixed={false}>
                    <TableHeader>
                        <TableRow>
                            <TableHead>{t("history.colType")}</TableHead>
                            <TableHead>{t("history.colSeverity")}</TableHead>
                            <TableHead>{t("history.colDescription")}</TableHead>
                            <TableHead>{t("history.colStrategy")}</TableHead>
                            <TableHead>{t("history.colResolvedAt")}</TableHead>
                            <TableHead width={44} align="right" className="px-2">
                                <span className="sr-only">{t("detail.inspectCol")}</span>
                            </TableHead>
                        </TableRow>
                    </TableHeader>
                    <TableBody>
                        {isLoading ? (
                            <TableLoading colSpan={6} message={t("history.loading")} />
                        ) : paginatedItems.length === 0 ? (
                            <TableRow>
                                <TableCell
                                    colSpan={6}
                                    className="py-8 text-center text-[var(--color-text-muted)] text-xs"
                                >
                                    {t("history.empty")}
                                </TableCell>
                            </TableRow>
                        ) : (
                            paginatedItems.map((item) => {
                                const formattedType =
                                    item.conflictType && t.has(`types.${item.conflictType}`)
                                        ? t(`types.${item.conflictType}`)
                                        : item.conflictType
                                          ? formatStatusFallback(item.conflictType)
                                          : t("fallbackShortType");

                                const formattedStrategy = item.resolutionStrategy
                                    ? t.has(`strategies.${item.resolutionStrategy}`)
                                        ? t(`strategies.${item.resolutionStrategy}`)
                                        : formatStatusFallback(item.resolutionStrategy)
                                    : "--";

                                const localizedDesc = item.description
                                    ? localizeServerText(item.description, locale, {
                                          entityMap,
                                          data: item.data,
                                      })
                                    : "";

                                const timeTooltip = item.detectedAt
                                    ? t("history.detectedTooltip", {
                                          time: formatDateTime(item.detectedAt),
                                      })
                                    : undefined;

                                const conflictCode = `CNF-${item.id.slice(0, 6).toUpperCase()}`;

                                return (
                                    <TableRow
                                        key={item.id}
                                        onClick={
                                            onSelectConflict
                                                ? () => onSelectConflict(item)
                                                : undefined
                                        }
                                    >
                                        <TableCell>
                                            <span className="inline-block border border-[var(--color-border-default)] bg-[var(--color-surface-subtle)] text-[var(--color-text-primary)] font-sans text-[10px] font-bold px-2 py-0.5 rounded uppercase whitespace-nowrap">
                                                {formattedType}
                                            </span>
                                        </TableCell>
                                        <TableCell>
                                            <StatusBadge
                                                status={item.severity ?? DEFAULT_CONFLICT_SEVERITY}
                                            />
                                        </TableCell>
                                        <TableCell
                                            truncate
                                            tooltip={localizedDesc || undefined}
                                            className="max-w-[340px] text-xs text-slate-700 font-normal"
                                        >
                                            {localizedDesc || "--"}
                                        </TableCell>
                                        <TableCell>
                                            <span className="inline-block font-sans text-xs font-semibold text-slate-700">
                                                {formattedStrategy}
                                            </span>
                                        </TableCell>
                                        <TableCell
                                            mono
                                            subtle
                                            className="text-xs"
                                            tooltip={timeTooltip}
                                        >
                                            {item.resolvedAt
                                                ? formatDateTime(item.resolvedAt)
                                                : "--"}
                                        </TableCell>
                                        <TableCell
                                            align="right"
                                            className="pl-1 pr-3 whitespace-nowrap"
                                        >
                                            <button
                                                type="button"
                                                onClick={(e) => {
                                                    e.stopPropagation();
                                                    onSelectConflict?.(item);
                                                }}
                                                aria-label={t("detail.inspectAria", {
                                                    code: conflictCode,
                                                })}
                                                className="min-w-11 min-h-11 lg:min-w-0 lg:min-h-0 lg:w-7 lg:h-7 inline-flex items-center justify-center rounded text-[var(--color-text-muted)] hover:text-[var(--color-text-primary)] focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--color-accent)] cursor-pointer"
                                            >
                                                <ChevronRight
                                                    className="w-4 h-4"
                                                    aria-hidden="true"
                                                />
                                            </button>
                                        </TableCell>
                                    </TableRow>
                                );
                            })
                        )}
                    </TableBody>
                </Table>
                <Pagination
                    currentPage={currentPage}
                    totalPages={totalPages}
                    totalItems={totalItems}
                    onPageChange={setCurrentPage}
                    itemLabel={t("history.itemLabel")}
                />
            </ChamferCard>
        </div>
    );
}
