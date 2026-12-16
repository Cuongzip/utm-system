import Link from "next/link";
import { useTranslations } from "next-intl";
import { ChevronRight, ShieldCheck } from "lucide-react";
import {
    ChamferButton,
    ChamferCard,
    EmptyState,
    ErrorState,
    Pagination,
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
import { formatDateTime, localizeResponseAction, localizeServerText } from "@/utils";
import { RESPONSE_ACTION, type EmergencyIncidentVm, type Flight } from "@/types";

interface IncidentsTableCardProps {
    incidents: readonly EmergencyIncidentVm[];
    isLoading: boolean;
    isError: boolean;
    isFetching: boolean;
    hasActiveFilters: boolean;
    page: number;
    pageSize: number;
    totalPages: number;
    totalItems: number;
    locale: AppLocale;
    droneMap: ReadonlyMap<string, string>;
    flightMap: ReadonlyMap<string, Flight>;
    entityMap: ReadonlyMap<string, string>;
    getTypeLabel: (rawType?: string) => string;
    onSelectIncident: (id: string) => void;
    onPageChange: (page: number) => void;
    onRetry: () => void;
    onResetFilters: () => void;
}

export function IncidentsTableCard({
    incidents,
    isLoading,
    isError,
    isFetching,
    hasActiveFilters,
    page,
    pageSize,
    totalPages,
    totalItems,
    locale,
    droneMap,
    flightMap,
    entityMap,
    getTypeLabel,
    onSelectIncident,
    onPageChange,
    onRetry,
    onResetFilters,
}: IncidentsTableCardProps) {
    const t = useTranslations("emergency");
    const tCommon = useTranslations("common");

    return (
        <ChamferCard size="lg" className="w-full">
            {isError && incidents.length === 0 ? (
                <ErrorState
                    wrapped={false}
                    title={t("incidentsPage.loadErrorTitle")}
                    description={t("incidentsPage.loadErrorDesc")}
                    onRetry={onRetry}
                    retrying={isFetching}
                />
            ) : !isLoading && incidents.length === 0 ? (
                <EmptyState
                    icon={ShieldCheck}
                    title={
                        hasActiveFilters
                            ? t("incidentsPage.emptyFilteredTitle")
                            : t("incidentsPage.emptyTitle")
                    }
                    description={
                        hasActiveFilters
                            ? t("incidentsPage.emptyFilteredDesc")
                            : t("incidentsPage.emptyDesc")
                    }
                    action={
                        hasActiveFilters ? (
                            <ChamferButton variant="outline" size="sm" onClick={onResetFilters}>
                                {t("incidentsPage.clearFilters")}
                            </ChamferButton>
                        ) : undefined
                    }
                />
            ) : (
                <>
                    <Table className="min-w-[880px]">
                        <TableHeader>
                            <TableRow>
                                <TableHead width={148} className="px-3">
                                    {t("incidentsPage.colIncident")}
                                </TableHead>
                                <TableHead className="px-2.5">
                                    {t("incidentsPage.colTypeSummary")}
                                </TableHead>
                                <TableHead width={116} className="px-2.5">
                                    {t("incidentsPage.colAircraft")}
                                </TableHead>
                                <TableHead width={106} className="px-2.5">
                                    {t("incidentsPage.colSeverity")}
                                </TableHead>
                                <TableHead width={118} className="px-2.5">
                                    {t("incidentsPage.colAction")}
                                </TableHead>
                                <TableHead width={126} className="px-2.5">
                                    {t("incidentsPage.colStatus")}
                                </TableHead>
                                <TableHead width={118} className="px-2.5">
                                    {t("incidentsPage.colDetected")}
                                </TableHead>
                                <TableHead width={40} className="pl-1 pr-3" align="right">
                                    <span className="sr-only">{tCommon("actions")}</span>
                                </TableHead>
                            </TableRow>
                        </TableHeader>
                        <TableBody>
                            {isLoading ? (
                                <TableLoading colSpan={8} message={t("incidentsPage.loading")} />
                            ) : (
                                incidents.map((incident) => {
                                    const flight = incident.flightId
                                        ? flightMap.get(incident.flightId)
                                        : undefined;
                                    const effectiveDroneId = incident.droneId || flight?.droneId;
                                    const droneLabel = effectiveDroneId
                                        ? droneMap.get(effectiveDroneId) ||
                                          (effectiveDroneId.length > 12
                                              ? `DRN-${effectiveDroneId.slice(0, 8).toUpperCase()}`
                                              : effectiveDroneId)
                                        : "--";
                                    const incidentCode =
                                        incident.incidentNumber ||
                                        `INC-${incident.id.slice(0, 8).toUpperCase()}`;
                                    const typeLabel = getTypeLabel(incident.emergencyType);
                                    const summary = incident.message
                                        ? localizeServerText(incident.message, locale, {
                                              entityMap,
                                              data: incident.detectionData,
                                          })
                                        : typeLabel;

                                    return (
                                        <TableRow
                                            key={incident.id}
                                            onClick={() => onSelectIncident(incident.id)}
                                            className="cursor-pointer"
                                        >
                                            <TableCell
                                                mono
                                                bold
                                                darkText
                                                truncate
                                                className="px-3 text-xs whitespace-nowrap"
                                            >
                                                {incidentCode}
                                            </TableCell>
                                            <TableCell className="px-2.5">
                                                <div className="flex flex-col min-w-0">
                                                    <span
                                                        className="text-xs font-semibold text-slate-900 truncate"
                                                        title={summary}
                                                    >
                                                        {summary}
                                                    </span>
                                                    <span className="text-[11px] font-sans text-slate-500 truncate">
                                                        {typeLabel}
                                                    </span>
                                                </div>
                                            </TableCell>
                                            <TableCell
                                                mono
                                                darkText
                                                truncate
                                                className="px-2.5 text-xs whitespace-nowrap"
                                            >
                                                {droneLabel}
                                            </TableCell>
                                            <TableCell className="px-2.5 whitespace-nowrap">
                                                <StatusBadge status={incident.severity} />
                                            </TableCell>
                                            <TableCell className="px-2.5 whitespace-nowrap">
                                                {incident.responseAction &&
                                                incident.responseAction !== RESPONSE_ACTION.NONE ? (
                                                    <span className="px-2 py-0.5 text-[11px] font-sans font-semibold rounded bg-slate-100 text-slate-700 border border-slate-200">
                                                        {localizeResponseAction(
                                                            incident.responseAction,
                                                            locale,
                                                            true
                                                        )}
                                                    </span>
                                                ) : (
                                                    <span className="text-[var(--color-text-muted)]">
                                                        --
                                                    </span>
                                                )}
                                            </TableCell>
                                            <TableCell className="px-2.5 whitespace-nowrap">
                                                <StatusBadge status={incident.status} />
                                            </TableCell>
                                            <TableCell
                                                mono
                                                muted
                                                className="px-2.5 text-xs whitespace-nowrap"
                                            >
                                                <span title={formatDateTime(incident.detectedAt)}>
                                                    {formatDateTime(
                                                        incident.detectedAt,
                                                        "dd/MM HH:mm:ss"
                                                    )}
                                                </span>
                                            </TableCell>
                                            <TableCell className="pl-1 pr-3 text-right whitespace-nowrap">
                                                <Link
                                                    href={`/dashboard/emergency/incidents/${incident.id}`}
                                                    onClick={(e) => e.stopPropagation()}
                                                    aria-label={t("incidentsPage.inspectAria", {
                                                        code: incidentCode,
                                                    })}
                                                    className="inline-flex items-center justify-end text-slate-500 hover:text-slate-900"
                                                >
                                                    <ChevronRight className="w-4 h-4" />
                                                </Link>
                                            </TableCell>
                                        </TableRow>
                                    );
                                })
                            )}
                        </TableBody>
                    </Table>

                    <Pagination
                        currentPage={page}
                        totalPages={totalPages}
                        totalItems={totalItems}
                        onPageChange={onPageChange}
                        pageSize={pageSize}
                        itemLabel={t("incidentsPage.itemLabel")}
                    />
                </>
            )}
        </ChamferCard>
    );
}
