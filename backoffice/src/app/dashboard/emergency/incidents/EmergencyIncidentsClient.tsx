"use client";

import { useMemo, useState } from "react";
import { useRouter } from "next/navigation";
import { useTranslations } from "next-intl";
import { RefreshCw } from "lucide-react";
import { ChamferButton, PageHeader } from "@/components/ui";
import { EmergencyNavTabs } from "@/components/emergency/EmergencyNavTabs";
import { IncidentsFilterBar } from "@/components/emergency/IncidentsFilterBar";
import { IncidentsTableCard } from "@/components/emergency/IncidentsTableCard";
import { useEmergencyIncidents, useDronesAll, useEntityCodeMap, useFlightsAll } from "@/hooks";
import { translateStatusLabel, useAppLocale } from "@/i18n";
import {
    EMERGENCY_SEVERITIES,
    EMERGENCY_TYPES,
    INCIDENT_STATUSES,
    type EmergencySeverity,
    type EmergencyType,
    type IncidentStatus,
    type IncidentQueryParams,
} from "@/types";

const PAGE_SIZE = 20;
const ALL_VALUE = "__all__";

function formatLabel(value: string) {
    return value.replace(/_/g, " ").replace(/\b\w/g, (ch) => ch.toUpperCase());
}

export function EmergencyIncidentsClient() {
    const router = useRouter();
    const t = useTranslations("emergency");
    const tCommon = useTranslations("common");
    const locale = useAppLocale();
    const [statusFilter, setStatusFilter] = useState<string>(ALL_VALUE);
    const [severityFilter, setSeverityFilter] = useState<string>(ALL_VALUE);
    const [typeFilter, setTypeFilter] = useState<string>(ALL_VALUE);
    const [page, setPage] = useState(1);

    const queryParams = useMemo<IncidentQueryParams>(() => {
        const params: IncidentQueryParams = {
            limit: PAGE_SIZE,
            offset: (page - 1) * PAGE_SIZE,
        };
        if (statusFilter !== ALL_VALUE) params.status = statusFilter as IncidentStatus;
        if (severityFilter !== ALL_VALUE) params.severity = severityFilter as EmergencySeverity;
        if (typeFilter !== ALL_VALUE) params.type = typeFilter as EmergencyType;
        return params;
    }, [statusFilter, severityFilter, typeFilter, page]);

    const {
        data: incidentPage,
        isLoading,
        isError,
        isFetching,
        refetch,
    } = useEmergencyIncidents(queryParams);
    const { data: drones = [] } = useDronesAll();
    const { data: flights = [] } = useFlightsAll();
    const entityMap = useEntityCodeMap();

    const droneMap = useMemo(
        () =>
            new Map(
                drones
                    .filter((d) => d.id)
                    .map((d) => [d.id, d.registrationNumber || d.model || d.id])
            ),
        [drones]
    );

    const flightMap = useMemo(
        () => new Map(flights.filter((f) => f.id).map((f) => [f.id, f])),
        [flights]
    );

    const getTypeLabel = useMemo(
        () => (rawType?: string) => {
            if (!rawType) return "";
            if ((EMERGENCY_TYPES as readonly string[]).includes(rawType)) {
                return t(`types.${rawType as EmergencyType}`);
            }
            return formatLabel(rawType);
        },
        [t]
    );

    const statusOptions = useMemo(
        () => [
            { value: ALL_VALUE, label: tCommon("allStatuses") },
            ...INCIDENT_STATUSES.map((s) => ({
                value: s,
                label: translateStatusLabel(s, locale) ?? formatLabel(s),
            })),
        ],
        [tCommon, locale]
    );

    const severityOptions = useMemo(
        () => [
            { value: ALL_VALUE, label: t("incidentsPage.allSeverities") },
            ...EMERGENCY_SEVERITIES.map((s) => ({
                value: s,
                label: translateStatusLabel(s, locale) ?? formatLabel(s),
            })),
        ],
        [t, locale]
    );

    const typeOptions = useMemo(
        () => [
            { value: ALL_VALUE, label: t("incidentsPage.allTypes") },
            ...EMERGENCY_TYPES.map((tp) => ({ value: tp, label: t(`types.${tp}`) })),
        ],
        [t]
    );

    const incidents = incidentPage?.data ?? [];
    const totalItems = incidentPage?.total ?? incidents.length;
    const totalPages = Math.max(1, Math.ceil(totalItems / PAGE_SIZE));
    const hasActiveFilters =
        statusFilter !== ALL_VALUE || severityFilter !== ALL_VALUE || typeFilter !== ALL_VALUE;

    const handleResetFilters = () => {
        setStatusFilter(ALL_VALUE);
        setSeverityFilter(ALL_VALUE);
        setTypeFilter(ALL_VALUE);
        setPage(1);
    };

    return (
        <div className="p-4 sm:p-6 lg:p-8 flex flex-col gap-5 w-full">
            <PageHeader title={t("title")}>
                <ChamferButton
                    variant="outline"
                    size="sm"
                    onClick={() => refetch()}
                    disabled={isFetching}
                >
                    <RefreshCw className={`w-3.5 h-3.5 ${isFetching ? "animate-spin" : ""}`} />
                    <span>{tCommon("refresh")}</span>
                </ChamferButton>
            </PageHeader>

            <EmergencyNavTabs />

            <IncidentsFilterBar
                statusFilter={statusFilter}
                severityFilter={severityFilter}
                typeFilter={typeFilter}
                statusOptions={statusOptions}
                severityOptions={severityOptions}
                typeOptions={typeOptions}
                hasActiveFilters={hasActiveFilters}
                totalItems={totalItems}
                onStatusChange={(v) => {
                    setStatusFilter(v);
                    setPage(1);
                }}
                onSeverityChange={(v) => {
                    setSeverityFilter(v);
                    setPage(1);
                }}
                onTypeChange={(v) => {
                    setTypeFilter(v);
                    setPage(1);
                }}
                onReset={handleResetFilters}
            />

            <IncidentsTableCard
                incidents={incidents}
                isLoading={isLoading}
                isError={isError}
                isFetching={isFetching}
                hasActiveFilters={hasActiveFilters}
                page={page}
                pageSize={PAGE_SIZE}
                totalPages={totalPages}
                totalItems={totalItems}
                locale={locale}
                droneMap={droneMap}
                flightMap={flightMap}
                entityMap={entityMap}
                getTypeLabel={getTypeLabel}
                onSelectIncident={(id) => router.push(`/dashboard/emergency/incidents/${id}`)}
                onPageChange={setPage}
                onRetry={() => refetch()}
                onResetFilters={handleResetFilters}
            />
        </div>
    );
}
