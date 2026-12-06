"use client";

import { useState } from "react";
import { useLocale, useTranslations } from "next-intl";
import { Shield, Edit, Trash2 } from "lucide-react";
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
import { usePagination } from "@/hooks";
import { translateStatusLabel, type AppLocale } from "@/i18n";
import { formatNullable, formatHubName } from "@/utils";
import {
    AIRSPACE_RESTRICTION,
    AIRSPACE_ZONE_TYPE,
    DEFAULT_AIRSPACE_ZONE_STATUS,
    DEFAULT_AIRSPACE_ZONE_TYPE,
    DEFAULT_VERTICAL_REFERENCE,
    type AirspaceRestriction,
    type AirspaceZone,
    type AirspaceZoneType,
} from "@/types";

const DANGER_ZONE_TYPES = new Set<AirspaceZoneType>([
    AIRSPACE_ZONE_TYPE.NO_FLY_ZONE,
    AIRSPACE_ZONE_TYPE.PROHIBITED,
    AIRSPACE_ZONE_TYPE.EMERGENCY_EXCLUSION,
]);

const CAUTION_ZONE_TYPES = new Set<AirspaceZoneType>([
    AIRSPACE_ZONE_TYPE.RESTRICTED,
    AIRSPACE_ZONE_TYPE.TEMPORARY_RESTRICTION,
    AIRSPACE_ZONE_TYPE.WARNING,
]);

interface AirspaceTableProps {
    zones: AirspaceZone[];
    loading: boolean;
    canDelete: boolean;
    selectedZoneId?: string | null;
    hasFilters?: boolean;
    onClearFilters?: () => void;
    onSelectZone: (zone: AirspaceZone) => void;
    onDeleteZone: (id: string) => void;
    hubMap: Map<string, string>;
}

export function AirspaceTable({
    zones = [],
    loading = false,
    canDelete,
    selectedZoneId,
    hasFilters = false,
    onClearFilters,
    onSelectZone,
    onDeleteZone,
    hubMap = new Map(),
}: AirspaceTableProps) {
    const locale = useLocale() as AppLocale;
    const t = useTranslations("airspace");
    const tCommon = useTranslations("common");
    const [zoneToDelete, setZoneToDelete] = useState<AirspaceZone | null>(null);
    const { currentPage, totalPages, totalItems, paginatedItems, setCurrentPage } =
        usePagination(zones);

    const resolveZoneTypeLabel = (zoneType?: AirspaceZoneType | null) => {
        const effective = zoneType ?? DEFAULT_AIRSPACE_ZONE_TYPE;
        const translated = translateStatusLabel(effective, locale);
        if (translated) return translated;
        if (effective === AIRSPACE_ZONE_TYPE.HUB_ZONE) return t("zoneTypeBadges.hub_zone");
        if (effective === AIRSPACE_ZONE_TYPE.TEMPORARY_RESTRICTION) {
            return t("zoneTypeBadges.temporary_restriction");
        }
        return effective.replace(/_/g, " ").toUpperCase();
    };

    const getRestrictionTagClass = (
        restriction?: AirspaceRestriction | null,
        zoneType?: AirspaceZoneType | null
    ) => {
        if (
            restriction === AIRSPACE_RESTRICTION.PROHIBITED ||
            (!restriction && DANGER_ZONE_TYPES.has(zoneType ?? DEFAULT_AIRSPACE_ZONE_TYPE))
        ) {
            return "bg-[var(--color-status-alert-bg)] border-[var(--color-status-alert-border)] text-[var(--color-status-alert-text)]";
        }
        if (
            restriction === AIRSPACE_RESTRICTION.REQ_AUTHORISATION ||
            restriction === AIRSPACE_RESTRICTION.CONDITIONAL ||
            (!restriction && CAUTION_ZONE_TYPES.has(zoneType ?? DEFAULT_AIRSPACE_ZONE_TYPE))
        ) {
            return "bg-[var(--color-status-connecting-bg)] border-[var(--color-status-connecting-border)] text-[var(--color-status-connecting-text)]";
        }
        return "bg-[var(--color-surface-card)] border-[var(--color-border-default)] text-[var(--color-text-secondary)]";
    };

    const resolveRestrictionLabel = (
        restriction?: AirspaceRestriction | null,
        zoneType?: AirspaceZoneType | null
    ) => {
        if (restriction) {
            return t(`restrictions.${restriction}`);
        }
        return resolveZoneTypeLabel(zoneType);
    };

    const formatEnvelopeLabel = (zone: AirspaceZone) =>
        `${zone.altitudeFloor ?? 0}-${zone.altitudeCeiling ?? 120}m ${zone.verticalReference ?? DEFAULT_VERTICAL_REFERENCE}`;

    const getActions = (zone: AirspaceZone): ActionMenuItem[] => {
        const items: ActionMenuItem[] = [
            {
                label: t("table.viewDetails"),
                icon: <Edit className="w-3.5 h-3.5 text-slate-500" />,
                onClick: () => onSelectZone(zone),
            },
        ];
        if (canDelete) {
            items.push({
                label: tCommon("delete"),
                icon: <Trash2 className="w-3.5 h-3.5" />,
                danger: true,
                onClick: () => setZoneToDelete(zone),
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
                                <TableHead>{t("table.code")}</TableHead>
                                <TableHead>{t("table.zoneName")}</TableHead>
                                <TableHead>{t("table.restriction")}</TableHead>
                                <TableHead>{t("table.envelope")}</TableHead>
                                <TableHead>{t("table.status")}</TableHead>
                                <TableHead align="right">{t("table.actions")}</TableHead>
                            </TableRow>
                        </TableHeader>
                        <TableBody>
                            {loading ? (
                                <TableLoading colSpan={6} message={t("table.loading")} />
                            ) : zones.length === 0 ? (
                                <TableRow>
                                    <TableCell colSpan={6} className="py-10 text-center">
                                        <EmptyState
                                            icon={Shield}
                                            title={
                                                hasFilters
                                                    ? t("table.emptyFilteredTitle")
                                                    : t("table.emptyTitle")
                                            }
                                            description={
                                                hasFilters
                                                    ? t("table.emptyFilteredDesc")
                                                    : t("table.emptyDesc")
                                            }
                                            action={
                                                hasFilters && onClearFilters ? (
                                                    <ChamferButton
                                                        variant="outline"
                                                        size="sm"
                                                        onClick={onClearFilters}
                                                    >
                                                        {t("table.clearFilters")}
                                                    </ChamferButton>
                                                ) : undefined
                                            }
                                        />
                                    </TableCell>
                                </TableRow>
                            ) : (
                                paginatedItems.map((zone) => {
                                    const isSelected = selectedZoneId === zone.id;
                                    const hubName = formatHubName(null, zone.hubId, hubMap);
                                    const zoneName = zone.name || t("table.unnamedSector");

                                    return (
                                        <TableRow
                                            key={zone.id}
                                            selected={isSelected}
                                            onClick={() => onSelectZone(zone)}
                                        >
                                            <TableCell
                                                mono
                                                bold
                                                darkText
                                                truncate
                                                className="min-w-[140px] max-w-[205px]"
                                            >
                                                <button
                                                    type="button"
                                                    onClick={(e) => {
                                                        e.stopPropagation();
                                                        onSelectZone(zone);
                                                    }}
                                                    className="font-mono font-bold text-[var(--color-accent-hover)] hover:underline text-left truncate max-w-full block focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--color-accent)] rounded"
                                                >
                                                    {formatNullable(zone.code)}
                                                </button>
                                            </TableCell>
                                            <TableCell
                                                truncate
                                                bold
                                                className="max-w-[320px]"
                                                tooltip={zoneName}
                                            >
                                                <div className="min-w-0">
                                                    <span className="font-semibold text-[var(--color-text-primary)] block truncate">
                                                        {zoneName}
                                                    </span>
                                                    {zone.authority?.name && (
                                                        <span className="text-[11px] font-normal text-[var(--color-text-muted)] block truncate mt-0.5">
                                                            {zone.authority.name}
                                                        </span>
                                                    )}
                                                </div>
                                            </TableCell>
                                            <TableCell>
                                                <span
                                                    className={`inline-flex items-center px-2 py-0.5 rounded border font-sans text-[10px] font-bold uppercase tracking-wider whitespace-nowrap ${getRestrictionTagClass(zone.restriction, zone.zoneType)}`}
                                                >
                                                    {resolveRestrictionLabel(
                                                        zone.restriction,
                                                        zone.zoneType
                                                    )}
                                                </span>
                                            </TableCell>
                                            <TableCell
                                                truncate
                                                className="max-w-[240px]"
                                                tooltip={`${formatEnvelopeLabel(zone)} · ${hubName}`}
                                            >
                                                <div className="min-w-0 space-y-0.5">
                                                    <span className="block font-mono text-xs font-medium tabular-nums text-[var(--color-text-primary)] truncate">
                                                        {formatEnvelopeLabel(zone)}
                                                    </span>
                                                    <span className="block text-[11px] text-[var(--color-text-muted)] truncate">
                                                        {hubName}
                                                    </span>
                                                </div>
                                            </TableCell>
                                            <TableCell>
                                                <StatusBadge
                                                    status={
                                                        zone.status ?? DEFAULT_AIRSPACE_ZONE_STATUS
                                                    }
                                                    showDot={true}
                                                />
                                            </TableCell>
                                            <TableCell
                                                align="right"
                                                onClick={(e) => e.stopPropagation()}
                                            >
                                                <ActionMenu items={getActions(zone)} />
                                            </TableCell>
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
                            {t("table.loading")}
                        </div>
                    ) : zones.length === 0 ? (
                        <div className="p-4">
                            <EmptyState
                                icon={Shield}
                                title={
                                    hasFilters
                                        ? t("table.emptyFilteredTitle")
                                        : t("table.emptyTitle")
                                }
                                description={
                                    hasFilters ? t("table.emptyFilteredDesc") : t("table.emptyDesc")
                                }
                            />
                        </div>
                    ) : (
                        <div className="grid grid-cols-1 md:grid-cols-2 gap-px bg-[var(--color-border-subtle)]">
                            {paginatedItems.map((zone) => {
                                const hubName = formatHubName(null, zone.hubId, hubMap);
                                const zoneName = zone.name || t("table.unnamedSector");
                                return (
                                    <div
                                        key={zone.id}
                                        className="px-4 py-3 flex items-start justify-between gap-3 bg-white hover:bg-[var(--color-surface-base)] transition-colors"
                                    >
                                        <button
                                            type="button"
                                            onClick={() => onSelectZone(zone)}
                                            className="min-w-0 flex-1 min-h-11 py-1 text-left space-y-1.5 cursor-pointer focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--color-accent)] rounded group"
                                        >
                                            <div className="flex flex-wrap items-center gap-2">
                                                <span className="font-mono text-sm font-bold text-[var(--color-accent-hover)] group-hover:underline">
                                                    {formatNullable(zone.code)}
                                                </span>
                                                <StatusBadge
                                                    status={
                                                        zone.status ?? DEFAULT_AIRSPACE_ZONE_STATUS
                                                    }
                                                    showDot={true}
                                                />
                                            </div>
                                            <div className="text-xs font-semibold text-[var(--color-text-primary)] truncate">
                                                {zoneName}
                                            </div>
                                            <div className="flex flex-wrap items-center gap-2">
                                                <span
                                                    className={`inline-flex items-center px-2 py-0.5 rounded border font-sans text-[10px] font-bold uppercase tracking-wider ${getRestrictionTagClass(zone.restriction, zone.zoneType)}`}
                                                >
                                                    {resolveRestrictionLabel(
                                                        zone.restriction,
                                                        zone.zoneType
                                                    )}
                                                </span>
                                                <span className="text-[11px] font-mono tabular-nums text-[var(--color-text-secondary)] truncate">
                                                    {formatEnvelopeLabel(zone)}
                                                </span>
                                                <span className="text-[11px] font-sans text-[var(--color-text-muted)] truncate">
                                                    {hubName}
                                                </span>
                                            </div>
                                        </button>
                                        <div className="shrink-0">
                                            <ActionMenu items={getActions(zone)} />
                                        </div>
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
                    itemLabel={t("table.zonesLabel")}
                />
            </ChamferCard>

            <ConfirmDialog
                isOpen={!!zoneToDelete}
                onClose={() => setZoneToDelete(null)}
                onConfirm={() => {
                    if (zoneToDelete) {
                        onDeleteZone(zoneToDelete.id);
                        setZoneToDelete(null);
                    }
                }}
                title={t("table.deleteTitle")}
                description={
                    <span>
                        {t("table.deleteDescPrefix")}{" "}
                        <strong className="text-slate-900">
                            {zoneToDelete?.name || t("table.thisSector")}
                        </strong>
                        ? {t("table.deleteDescSuffix")}
                    </span>
                }
                confirmText={t("table.deleteConfirm")}
            />
        </div>
    );
}
