"use client";

import { useState, useCallback, useMemo, useDeferredValue } from "react";
import dynamic from "next/dynamic";
import { useRouter } from "next/navigation";
import { useLocale, useTranslations } from "next-intl";
import type { AppLocale } from "@/i18n";
import { Plus, RotateCw, ShieldCheck } from "lucide-react";
import {
    ChamferButton,
    CustomSelect,
    PageHeader,
    TableFilterBar,
    ErrorState,
    type SelectOption,
} from "@/components/ui";
import { AirspaceTable } from "@/components/airspace/AirspaceTable";
import {
    deleteZone as deleteZoneApi,
    getAllZones,
} from "@/generated/registry/api/airspace-geofencing-management/airspace-geofencing-management";
import { normalizeList } from "@/services/apiClient";
import { useCrudList, useHubsAll, usePermissions, QUERY_KEYS } from "@/hooks";
import { createStatusOptions, compareCreatedDesc } from "@/utils";
import { AIRSPACE_RESTRICTIONS, AIRSPACE_ZONE_STATUSES, type AirspaceZone } from "@/types";

const AirspaceBriefingModal = dynamic(
    () =>
        import("@/components/airspace/AirspaceBriefingModal").then((m) => m.AirspaceBriefingModal),
    { ssr: false }
);

export default function AirspacePage() {
    const router = useRouter();
    const locale = useLocale();
    const t = useTranslations("airspace");
    const tCommon = useTranslations("common");
    const { canCreateAirspaceZone, canDeleteAirspaceZone } = usePermissions();
    const { data: hubs = [], refetch: fetchHubs } = useHubsAll();
    const [isBriefingOpen, setIsBriefingOpen] = useState(false);

    const statusOptions: SelectOption[] = useMemo(
        () =>
            createStatusOptions(AIRSPACE_ZONE_STATUSES, undefined, undefined, locale as AppLocale),
        [locale]
    );

    const restrictionOptions: SelectOption[] = useMemo(
        () =>
            createStatusOptions(
                AIRSPACE_RESTRICTIONS,
                {
                    prohibited: t("restrictions.prohibited"),
                    req_authorisation: t("restrictions.req_authorisation"),
                    conditional: t("restrictions.conditional"),
                    no_restriction: t("restrictions.no_restriction"),
                },
                t("allRestrictions"),
                locale as AppLocale
            ),
        [t, locale]
    );

    const fetchZones = useCallback(
        async () =>
            normalizeList<AirspaceZone>(
                (await getAllZones({ limit: 0 })) as { items?: AirspaceZone[]; total?: number }
            ),
        []
    );
    const deleteZone = useCallback((id: string) => deleteZoneApi(id), []);

    const {
        items: zones,
        loading,
        isError,
        refresh: refreshZones,
        highlightedId: highlightedZoneId,
        handleDelete: handleDeleteZone,
    } = useCrudList<AirspaceZone>({
        queryKey: QUERY_KEYS.airspace,
        fetchFn: fetchZones,
        deleteFn: deleteZone,
        entityName: t("entityName"),
    });

    const handleRefreshAll = useCallback(async () => {
        await Promise.all([refreshZones(), fetchHubs()]);
    }, [refreshZones, fetchHubs]);

    const hubMap = useMemo(
        () => new Map(hubs.filter((h) => h.id).map((h) => [h.id, h.name || h.code || h.id])),
        [hubs]
    );

    const [searchQuery, setSearchQuery] = useState("");
    const deferredSearch = useDeferredValue(searchQuery);
    const [statusFilter, setStatusFilter] = useState("all");
    const [restrictionFilter, setRestrictionFilter] = useState("all");

    const hasFilters =
        Boolean(searchQuery.trim()) || statusFilter !== "all" || restrictionFilter !== "all";

    const clearFilters = useCallback(() => {
        setSearchQuery("");
        setStatusFilter("all");
        setRestrictionFilter("all");
    }, []);

    const filteredZones = useMemo(() => {
        const query = deferredSearch.toLowerCase().trim();
        const status = statusFilter.toLowerCase();
        const restriction = restrictionFilter.toLowerCase();
        return [...zones]
            .filter((z) => {
                const hubName = (z.hubId ? hubMap.get(z.hubId) : "") || "";
                const matchesSearch =
                    !query ||
                    (z.code || "").toLowerCase().includes(query) ||
                    (z.name || "").toLowerCase().includes(query) ||
                    (z.zoneType || "").toLowerCase().includes(query) ||
                    (z.restriction || "").toLowerCase().includes(query) ||
                    (z.reason || "").toLowerCase().includes(query) ||
                    (z.authority?.name || "").toLowerCase().includes(query) ||
                    (z.description || "").toLowerCase().includes(query) ||
                    hubName.toLowerCase().includes(query);

                const matchesStatus = status === "all" || (z.status || "").toLowerCase() === status;
                const matchesRestriction =
                    restriction === "all" || (z.restriction || "").toLowerCase() === restriction;

                return matchesSearch && matchesStatus && matchesRestriction;
            })
            .sort(compareCreatedDesc);
    }, [zones, deferredSearch, statusFilter, restrictionFilter, hubMap]);

    const handleSelectZone = (zone: AirspaceZone) => {
        router.push(`/dashboard/airspace/${zone.id}`);
    };

    return (
        <div className="p-4 sm:p-6 lg:p-8 flex flex-col gap-5 w-full">
            <PageHeader title={t("title")}>
                <ChamferButton
                    variant="outline"
                    size="sm"
                    clip="xs"
                    onClick={() => setIsBriefingOpen(true)}
                >
                    <ShieldCheck className="w-3.5 h-3.5 text-slate-600" />
                    <span>{t("preFlightCheck")}</span>
                </ChamferButton>

                <ChamferButton variant="outline" size="sm" clip="xs" onClick={handleRefreshAll}>
                    <RotateCw className="w-3.5 h-3.5 text-slate-600" />
                    <span>{tCommon("refresh")}</span>
                </ChamferButton>

                {canCreateAirspaceZone && (
                    <ChamferButton
                        variant="dark"
                        size="sm"
                        onClick={() => router.push("/dashboard/airspace/new")}
                    >
                        <Plus className="w-4 h-4 text-white" />
                        <span>{t("addZone")}</span>
                    </ChamferButton>
                )}
            </PageHeader>

            <TableFilterBar
                searchQuery={searchQuery}
                onSearchChange={setSearchQuery}
                searchPlaceholder={t("searchPlaceholder")}
                statusFilter={statusFilter}
                onStatusFilterChange={setStatusFilter}
                statusOptions={statusOptions}
                onClearFilters={clearFilters}
                totalCount={zones.length}
                filteredCount={filteredZones.length}
                hasExtraFilters={restrictionFilter !== "all"}
                extraSlot={
                    <div className="w-full sm:w-48">
                        <CustomSelect
                            value={restrictionFilter}
                            onValueChange={(val) => setRestrictionFilter(val || "all")}
                            options={restrictionOptions}
                            placeholder={t("allRestrictions")}
                            ariaLabel={t("allRestrictions")}
                            className="lg:h-[34px] text-xs font-medium border-[var(--color-border-control)] bg-[var(--color-surface-panel)] rounded-md"
                        />
                    </div>
                }
            />

            {isError && zones.length === 0 ? (
                <ErrorState
                    title={t("loadErrorTitle")}
                    description={t("loadErrorDesc")}
                    onRetry={handleRefreshAll}
                />
            ) : (
                <AirspaceTable
                    zones={filteredZones}
                    loading={loading}
                    canDelete={canDeleteAirspaceZone}
                    selectedZoneId={highlightedZoneId}
                    hasFilters={hasFilters}
                    onClearFilters={clearFilters}
                    onSelectZone={handleSelectZone}
                    onDeleteZone={handleDeleteZone}
                    hubMap={hubMap}
                />
            )}

            {isBriefingOpen && (
                <AirspaceBriefingModal isOpen onClose={() => setIsBriefingOpen(false)} />
            )}
        </div>
    );
}
