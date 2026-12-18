import { useState } from "react";
import { useTranslations } from "next-intl";
import { Building2, Edit, MapPin, Power, PowerOff, Wrench, FilterX, Plus } from "lucide-react";
import { type ActionMenuItem, ConfirmDialog, DataTable, EmptyState } from "@/components/ui";
import { usePagination } from "@/hooks";
import {
    ACTIVE_HUB_STATUS,
    HUB_STATUS,
    type Hub,
    type HubOperationalMetrics,
    type HubStatus,
} from "@/types";
import { buildHubColumns, renderHubDesktopLoading, renderHubMobileCard } from "./hubColumns";

interface HubsTableProps {
    hubs: Hub[];
    totalHubsCount: number;
    loading: boolean;
    selectedHubId: string | null;
    hubMetricsMap: Record<string, HubOperationalMetrics>;
    canManageHubs: boolean;
    canEditHubs: boolean;
    hasActiveFilters: boolean;
    compact?: boolean;
    onClearFilters: () => void;
    onAddHub?: () => void;
    onSelectHub: (hub: Hub) => void;
    onFocusOnMap: (hub: Hub) => void;
    onEditHub: (hub: Hub) => void;
    onChangeStatus: (hub: Hub, status: HubStatus) => void;
    onDeactivateHub: (id: string) => void;
}

export function HubsTable({
    hubs = [],
    totalHubsCount,
    loading = false,
    selectedHubId,
    hubMetricsMap,
    canManageHubs,
    canEditHubs,
    hasActiveFilters,
    compact = false,
    onClearFilters,
    onAddHub,
    onSelectHub,
    onFocusOnMap,
    onEditHub,
    onChangeStatus,
    onDeactivateHub,
}: HubsTableProps) {
    const t = useTranslations("hubs.table");
    const tHubs = useTranslations("hubs");
    const [hubToDeactivate, setHubToDeactivate] = useState<Hub | null>(null);
    const pageSize = compact ? 6 : 10;
    const { currentPage, totalPages, totalItems, paginatedItems, setCurrentPage } = usePagination(
        hubs,
        { defaultPageSize: pageSize }
    );

    const getActions = (hub: Hub): ActionMenuItem[] => {
        const status = hub.status ?? ACTIVE_HUB_STATUS;
        const items: ActionMenuItem[] = [
            {
                label: t("focusOnMap"),
                icon: <MapPin className="w-3.5 h-3.5 text-slate-500" aria-hidden="true" />,
                onClick: () => onFocusOnMap(hub),
            },
        ];

        if (canEditHubs) {
            items.push({
                label: t("editSpecs"),
                icon: <Edit className="w-3.5 h-3.5 text-slate-500" aria-hidden="true" />,
                onClick: () => onEditHub(hub),
            });

            if (status === HUB_STATUS.ACTIVE) {
                items.push({
                    label: t("setMaintenance"),
                    icon: <Wrench className="w-3.5 h-3.5 text-amber-600" aria-hidden="true" />,
                    onClick: () => onChangeStatus(hub, HUB_STATUS.MAINTENANCE),
                });
            } else {
                items.push({
                    label: t("activateHub"),
                    icon: <Power className="w-3.5 h-3.5 text-emerald-600" aria-hidden="true" />,
                    onClick: () => onChangeStatus(hub, HUB_STATUS.ACTIVE),
                });
            }
        }

        if (canManageHubs && status !== HUB_STATUS.INACTIVE) {
            items.push({
                label: t("deactivateHub"),
                icon: <PowerOff className="w-3.5 h-3.5" aria-hidden="true" />,
                danger: true,
                onClick: () => setHubToDeactivate(hub),
            });
        }
        return items;
    };

    const columns = buildHubColumns({
        compact,
        selectedHubId,
        hubMetricsMap,
        t,
        onSelectHub,
        getActions,
    });

    const filteredEmpty = (
        <EmptyState
            icon={FilterX}
            title={t("emptyFilteredTitle")}
            description={t("emptyFilteredDesc")}
            action={{ label: t("clearFilters"), onClick: onClearFilters, variant: "outline" }}
        />
    );

    const desktopEmpty =
        hasActiveFilters && totalHubsCount > 0 ? (
            filteredEmpty
        ) : (
            <EmptyState
                icon={Building2}
                title={t("emptyTitle")}
                description={t("emptyDesc")}
                action={
                    canManageHubs && onAddHub
                        ? {
                              label: tHubs("addHub"),
                              onClick: onAddHub,
                              icon: Plus,
                              variant: "chamfer",
                          }
                        : undefined
                }
            />
        );

    const mobileEmpty =
        hasActiveFilters && totalHubsCount > 0 ? (
            filteredEmpty
        ) : (
            <EmptyState icon={Building2} title={t("emptyTitle")} description={t("emptyDesc")} />
        );

    return (
        <div className="flex flex-col gap-3 w-full h-full min-h-0">
            <DataTable
                items={paginatedItems}
                columns={columns}
                getRowKey={(hub) => hub.id}
                loading={loading}
                loadingMessage={`${t("colHub")}...`}
                stickyHeader
                cardClassName="flex flex-col flex-1 min-h-0"
                cardInnerClassName="overflow-hidden"
                desktopWrapperClassName="flex-1 min-h-0 overflow-auto utm-scroll pb-2"
                mobileWrapperClassName="flex-1 min-h-0 overflow-y-auto utm-scroll pb-2"
                isRowSelected={(hub) => selectedHubId === hub.id}
                onRowClick={onSelectHub}
                renderDesktopLoading={renderHubDesktopLoading}
                emptyState={desktopEmpty}
                mobileEmptyState={mobileEmpty}
                renderMobileCard={(hub) =>
                    renderHubMobileCard(hub, {
                        selectedHubId,
                        hubMetricsMap,
                        t,
                        onSelectHub,
                        getActions,
                    })
                }
                pagination={{
                    currentPage,
                    totalPages,
                    totalItems,
                    pageSize,
                    itemLabel: tHubs("itemLabel"),
                    onPageChange: setCurrentPage,
                }}
            />

            <ConfirmDialog
                isOpen={Boolean(hubToDeactivate)}
                tone="danger"
                onClose={() => setHubToDeactivate(null)}
                onConfirm={() => {
                    if (hubToDeactivate) {
                        onDeactivateHub(hubToDeactivate.id);
                        setHubToDeactivate(null);
                    }
                }}
                title={t("deactivateTitle")}
                description={
                    <span>
                        {t("deactivateDescPrefix")}
                        <strong className="text-slate-900">
                            {hubToDeactivate?.name} ({hubToDeactivate?.code})
                        </strong>
                        {t("deactivateDescMiddle")}
                        <strong className="text-slate-900">{t("deactivateDescStatus")}</strong>
                        {t("deactivateDescSuffix")}
                    </span>
                }
                confirmText={t("deactivateHub")}
            />
        </div>
    );
}
