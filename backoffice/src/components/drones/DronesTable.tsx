import { useMemo, useState } from "react";
import { useTranslations } from "next-intl";
import { Drone as DroneIcon, Edit, PowerOff } from "lucide-react";
import {
    ChamferButton,
    type ActionMenuItem,
    ConfirmDialog,
    DataTable,
    EmptyState,
} from "@/components/ui";
import { useHubsAll, usePagination } from "@/hooks";
import type { Drone } from "@/types";
import { buildDroneColumns, renderDroneMobileCard } from "./droneColumns";

interface DronesTableProps {
    drones: Drone[];
    loading: boolean;
    canEdit: boolean;
    canDelete: boolean;
    hasFilters?: boolean;
    onClearFilters?: () => void;
    onEditDrone: (drone: Drone) => void;
    onDeleteDrone: (id: string) => void;
}

export function DronesTable({
    drones = [],
    loading = false,
    canEdit,
    canDelete,
    hasFilters = false,
    onClearFilters,
    onEditDrone,
    onDeleteDrone,
}: DronesTableProps) {
    const t = useTranslations("drones.table");
    const tDrones = useTranslations("drones");
    const tCommon = useTranslations("common");
    const [droneToDelete, setDroneToDelete] = useState<Drone | null>(null);
    const { data: hubs = [] } = useHubsAll();
    const { currentPage, totalPages, totalItems, paginatedItems, setCurrentPage } =
        usePagination(drones);

    const hubMap = useMemo(
        () => new Map(hubs.filter((h) => h.id).map((h) => [h.id, h.code || h.name || h.id])),
        [hubs]
    );

    const hasActions = canEdit || canDelete;

    const getActions = (drone: Drone): ActionMenuItem[] => {
        const items: ActionMenuItem[] = [];
        if (canEdit) {
            items.push({
                label: tCommon("edit"),
                icon: <Edit className="w-3.5 h-3.5 text-slate-500" />,
                onClick: () => onEditDrone(drone),
            });
        }
        if (canDelete) {
            items.push({
                label: t("decommission"),
                icon: <PowerOff className="w-3.5 h-3.5" />,
                danger: true,
                onClick: () => setDroneToDelete(drone),
            });
        }
        return items;
    };

    const columnParams = { t, hubMap, canEdit, hasActions, onEditDrone, getActions };
    const columns = buildDroneColumns(columnParams);

    const emptyState = (
        <EmptyState
            icon={DroneIcon}
            title={hasFilters ? t("emptyFilteredTitle") : t("emptyTitle")}
            description={hasFilters ? t("emptyFilteredDesc") : t("emptyDesc")}
            action={
                hasFilters && onClearFilters ? (
                    <ChamferButton variant="outline" size="sm" onClick={onClearFilters}>
                        {t("clearFilters")}
                    </ChamferButton>
                ) : undefined
            }
        />
    );

    return (
        <div className="flex flex-col gap-4 w-full">
            <DataTable
                items={paginatedItems}
                columns={columns}
                getRowKey={(drone) => drone.id}
                loading={loading}
                loadingMessage={t("loading")}
                onRowClick={canEdit ? onEditDrone : undefined}
                emptyState={emptyState}
                renderMobileCard={(drone) => renderDroneMobileCard(drone, columnParams)}
                pagination={{
                    currentPage,
                    totalPages,
                    totalItems,
                    onPageChange: setCurrentPage,
                    itemLabel: tDrones("itemLabel"),
                }}
            />

            <ConfirmDialog
                isOpen={Boolean(droneToDelete)}
                tone="danger"
                onClose={() => setDroneToDelete(null)}
                onConfirm={() => {
                    if (droneToDelete) {
                        onDeleteDrone(droneToDelete.id);
                        setDroneToDelete(null);
                    }
                }}
                title={t("decommissionTitle")}
                description={
                    <span>
                        {t("decommissionDescPrefix")}
                        <strong className="text-slate-900">
                            {droneToDelete?.registrationNumber || droneToDelete?.id}
                        </strong>
                        {t("decommissionDescSuffix")}
                    </span>
                }
                confirmText={t("decommission")}
            />
        </div>
    );
}
