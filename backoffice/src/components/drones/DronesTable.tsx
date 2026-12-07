"use client";

import { useMemo, useState } from "react";
import { useTranslations } from "next-intl";
import { Drone as DroneIcon, Edit, PowerOff } from "lucide-react";
import {
    ChamferCard,
    ChamferButton,
    StatusBadge,
    ActionMenu,
    type ActionMenuItem,
    ConfirmDialog,
    Table,
    TableHeader,
    TableBody,
    TableRow,
    TableHead,
    TableCell,
    TableLoading,
    EmptyState,
    Pagination,
} from "@/components/ui";
import { useHubsAll, usePagination } from "@/hooks";
import { formatNullable, formatHubName } from "@/utils";
import { type Drone, DEFAULT_DRONE_STATUS } from "@/types";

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
    const colSpan = hasActions ? 7 : 6;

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

    return (
        <div className="flex flex-col gap-4 w-full">
            <ChamferCard size="lg" className="w-full">
                <div className="hidden lg:block">
                    <Table fixed={false}>
                        <TableHeader>
                            <TableRow>
                                <TableHead>{t("colRegistration")}</TableHead>
                                <TableHead>{t("colManufacturer")}</TableHead>
                                <TableHead>{t("colModel")}</TableHead>
                                <TableHead>{t("colHomeHub")}</TableHead>
                                <TableHead>{t("colStatus")}</TableHead>
                                <TableHead>{t("colSpecs")}</TableHead>
                                {hasActions && (
                                    <TableHead align="right">{t("colActions")}</TableHead>
                                )}
                            </TableRow>
                        </TableHeader>
                        <TableBody>
                            {loading ? (
                                <TableLoading colSpan={colSpan} message={t("loading")} />
                            ) : drones.length === 0 ? (
                                <TableRow>
                                    <TableCell colSpan={colSpan} className="py-10 text-center">
                                        <EmptyState
                                            icon={DroneIcon}
                                            title={
                                                hasFilters
                                                    ? t("emptyFilteredTitle")
                                                    : t("emptyTitle")
                                            }
                                            description={
                                                hasFilters ? t("emptyFilteredDesc") : t("emptyDesc")
                                            }
                                            action={
                                                hasFilters && onClearFilters ? (
                                                    <ChamferButton
                                                        variant="outline"
                                                        size="sm"
                                                        onClick={onClearFilters}
                                                    >
                                                        {t("clearFilters")}
                                                    </ChamferButton>
                                                ) : undefined
                                            }
                                        />
                                    </TableCell>
                                </TableRow>
                            ) : (
                                paginatedItems.map((drone) => {
                                    const regText = drone.registrationNumber || drone.id;
                                    const mfgText = drone.manufacturer || t("unknownManufacturer");
                                    const modelText = drone.model || "--";
                                    const hubText = formatHubName(
                                        drone.homeHub,
                                        drone.homeHubId,
                                        hubMap,
                                        t("unassignedHub")
                                    );
                                    const isAwayFromHome = Boolean(
                                        drone.currentHubId && drone.currentHubId !== drone.homeHubId
                                    );
                                    const currentHubLabel = isAwayFromHome
                                        ? hubMap.get(drone.currentHubId!) ||
                                          drone.currentHubId!.slice(0, 8)
                                        : null;
                                    const hubTooltip = currentHubLabel
                                        ? t("currentHubTooltip", {
                                              home: hubText,
                                              current: currentHubLabel,
                                          })
                                        : hubText;

                                    const payloadPart = formatNullable(
                                        drone.maxPayload,
                                        (val) => `${val} kg`
                                    );
                                    const batteryWhPart =
                                        drone.batteryCapacityWh != null
                                            ? `${Math.round(drone.batteryCapacityWh)} Wh`
                                            : null;
                                    const primarySpecs = batteryWhPart
                                        ? `${payloadPart} · ${batteryWhPart}`
                                        : payloadPart;

                                    const specsTooltipParts: string[] = [primarySpecs];
                                    if (drone.currentBatteryPct != null) {
                                        specsTooltipParts.push(
                                            t("chargeTooltip", {
                                                pct: Math.round(drone.currentBatteryPct),
                                            })
                                        );
                                    }
                                    if (drone.totalFlightHours != null) {
                                        specsTooltipParts.push(
                                            t("hoursTooltip", {
                                                hours: drone.totalFlightHours.toFixed(1),
                                            })
                                        );
                                    }
                                    const specsTooltip = specsTooltipParts.join(" · ");

                                    const idComplianceStatus = drone.cta2063Compliant
                                        ? "cta2063_verified"
                                        : drone.vnRegistrationCompliant
                                          ? "vn_reg_verified"
                                          : "id_unverified";

                                    return (
                                        <TableRow
                                            key={drone.id}
                                            onClick={canEdit ? () => onEditDrone(drone) : undefined}
                                        >
                                            <TableCell
                                                className="min-w-[175px] max-w-[230px] whitespace-normal"
                                                tooltip={regText}
                                            >
                                                <div className="flex flex-col items-start gap-0.5 min-w-0">
                                                    {canEdit ? (
                                                        <button
                                                            type="button"
                                                            onClick={(e) => {
                                                                e.stopPropagation();
                                                                onEditDrone(drone);
                                                            }}
                                                            className="font-mono font-bold text-[var(--color-accent-hover)] hover:underline text-left truncate max-w-full block focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--color-accent)] rounded cursor-pointer"
                                                        >
                                                            {regText}
                                                        </button>
                                                    ) : (
                                                        <span className="font-mono font-bold text-[var(--color-text-primary)] truncate max-w-full">
                                                            {regText}
                                                        </span>
                                                    )}
                                                    {drone.vnRegistrationId && (
                                                        <span className="text-[11px] font-mono text-[var(--color-text-muted)] truncate max-w-full">
                                                            {drone.vnRegistrationId}
                                                        </span>
                                                    )}
                                                    <StatusBadge status={idComplianceStatus} />
                                                </div>
                                            </TableCell>
                                            <TableCell
                                                darkText
                                                truncate
                                                className="max-w-[115px]"
                                                tooltip={mfgText}
                                            >
                                                {mfgText}
                                            </TableCell>
                                            <TableCell
                                                muted
                                                truncate
                                                className="max-w-[215px]"
                                                tooltip={modelText}
                                            >
                                                {modelText}
                                            </TableCell>
                                            <TableCell
                                                muted
                                                truncate
                                                className="max-w-[160px]"
                                                tooltip={hubTooltip}
                                            >
                                                {hubText}
                                            </TableCell>
                                            <TableCell>
                                                <StatusBadge
                                                    status={drone.status ?? DEFAULT_DRONE_STATUS}
                                                />
                                            </TableCell>
                                            <TableCell
                                                className="whitespace-normal"
                                                tooltip={specsTooltip}
                                            >
                                                <div className="flex flex-col items-start gap-1">
                                                    <span className="font-mono font-semibold text-xs text-[var(--color-text-primary)] tabular-nums">
                                                        {primarySpecs}
                                                    </span>
                                                    {(drone.mtowClass ||
                                                        drone.registrationAuthority) && (
                                                        <div className="flex flex-wrap items-center gap-x-2.5 gap-y-0.5">
                                                            {drone.mtowClass && (
                                                                <StatusBadge
                                                                    status={drone.mtowClass}
                                                                />
                                                            )}
                                                            {drone.registrationAuthority && (
                                                                <StatusBadge
                                                                    status={
                                                                        drone.registrationAuthority
                                                                    }
                                                                />
                                                            )}
                                                        </div>
                                                    )}
                                                </div>
                                            </TableCell>
                                            {hasActions && (
                                                <TableCell
                                                    align="right"
                                                    onClick={(e) => e.stopPropagation()}
                                                >
                                                    <ActionMenu items={getActions(drone)} />
                                                </TableCell>
                                            )}
                                        </TableRow>
                                    );
                                })
                            )}
                        </TableBody>
                    </Table>
                </div>

                <div className="lg:hidden">
                    {loading ? (
                        <div className="p-4 text-xs text-[var(--color-text-muted)]">
                            {t("loading")}
                        </div>
                    ) : drones.length === 0 ? (
                        <div className="p-4">
                            <EmptyState
                                icon={DroneIcon}
                                title={hasFilters ? t("emptyFilteredTitle") : t("emptyTitle")}
                                description={hasFilters ? t("emptyFilteredDesc") : t("emptyDesc")}
                                action={
                                    hasFilters && onClearFilters ? (
                                        <ChamferButton
                                            variant="outline"
                                            size="sm"
                                            onClick={onClearFilters}
                                        >
                                            {t("clearFilters")}
                                        </ChamferButton>
                                    ) : undefined
                                }
                            />
                        </div>
                    ) : (
                        <div className="grid grid-cols-1 md:grid-cols-2 gap-px bg-[var(--color-border-subtle)]">
                            {paginatedItems.map((drone) => {
                                const regText = drone.registrationNumber || drone.id;
                                const mfgText = drone.manufacturer || t("unknownManufacturer");
                                const modelText = drone.model || "--";
                                const hubText = formatHubName(
                                    drone.homeHub,
                                    drone.homeHubId,
                                    hubMap,
                                    t("unassignedHub")
                                );
                                const idComplianceStatus = drone.cta2063Compliant
                                    ? "cta2063_verified"
                                    : drone.vnRegistrationCompliant
                                      ? "vn_reg_verified"
                                      : "id_unverified";
                                return (
                                    <div
                                        key={drone.id}
                                        className="px-4 py-3 flex items-start justify-between gap-3 bg-white hover:bg-[var(--color-surface-base)] transition-colors"
                                    >
                                        <div className="min-w-0 flex-1 space-y-1">
                                            <div className="flex flex-wrap items-center gap-2">
                                                {canEdit ? (
                                                    <button
                                                        type="button"
                                                        onClick={() => onEditDrone(drone)}
                                                        className="min-h-11 inline-flex items-center font-mono text-sm font-bold text-[var(--color-accent-hover)] hover:underline text-left focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--color-accent)] rounded"
                                                    >
                                                        {regText}
                                                    </button>
                                                ) : (
                                                    <span className="font-mono text-sm font-bold text-[var(--color-text-primary)]">
                                                        {regText}
                                                    </span>
                                                )}
                                                <StatusBadge
                                                    status={drone.status ?? DEFAULT_DRONE_STATUS}
                                                />
                                                <StatusBadge status={idComplianceStatus} />
                                            </div>
                                            <div className="text-xs text-[var(--color-text-secondary)] truncate">
                                                {mfgText} · {modelText}
                                            </div>
                                            {(drone.mtowClass || drone.registrationAuthority) && (
                                                <div className="flex flex-wrap items-center gap-x-2.5 gap-y-0.5">
                                                    {drone.mtowClass && (
                                                        <StatusBadge status={drone.mtowClass} />
                                                    )}
                                                    {drone.registrationAuthority && (
                                                        <StatusBadge
                                                            status={drone.registrationAuthority}
                                                        />
                                                    )}
                                                </div>
                                            )}
                                            <div className="text-[11px] font-mono text-[var(--color-text-muted)] truncate">
                                                {hubText}
                                                {drone.vnRegistrationId
                                                    ? ` · ${drone.vnRegistrationId}`
                                                    : ""}
                                            </div>
                                        </div>
                                        {hasActions && (
                                            <div className="shrink-0">
                                                <ActionMenu items={getActions(drone)} />
                                            </div>
                                        )}
                                    </div>
                                );
                            })}
                        </div>
                    )}
                </div>

                <Pagination
                    currentPage={currentPage}
                    totalPages={totalPages}
                    totalItems={totalItems}
                    onPageChange={setCurrentPage}
                    itemLabel={tDrones("itemLabel")}
                />
            </ChamferCard>

            <ConfirmDialog
                isOpen={!!droneToDelete}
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
