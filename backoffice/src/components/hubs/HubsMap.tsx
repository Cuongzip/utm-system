"use client";

import { useTranslations } from "next-intl";
import { Edit, MapPin } from "lucide-react";
import { TacticalMapContainer, HubsLayer, MapInspector } from "@/components/map";
import { StatusBadge } from "@/components/ui";
import { formatDistance, formatAltitude, formatCoordinates } from "@/utils";
import {
    ACTIVE_HUB_STATUS,
    HUB_AIRSPACE_DEFAULTS,
    type Hub,
    type HubDraftPreview,
    type HubOperationalMetrics,
} from "@/types";

interface HubsMapProps {
    hubs: Hub[];
    selectedHubId: string | null;
    hubMetricsMap: Record<string, HubOperationalMetrics>;
    onSelectHub: (hub: Hub | null) => void;
    onEditHub?: (hub: Hub) => void;
    pickMode?: boolean;
    onMapPick?: (coords: { latitude: number; longitude: number }) => void;
    draftPreview?: HubDraftPreview | null;
    editingHubId?: string | null;
}

export function HubsMap({
    hubs = [],
    selectedHubId,
    hubMetricsMap,
    onSelectHub,
    onEditHub,
    pickMode = false,
    onMapPick,
    draftPreview = null,
    editingHubId = null,
}: HubsMapProps) {
    const t = useTranslations("hubs.map");
    const tTable = useTranslations("hubs.table");
    const tCommon = useTranslations("common");
    const selectedHub = hubs.find((h) => h.id === selectedHubId);
    const selectedMetrics = selectedHub
        ? (hubMetricsMap[selectedHub.id] ?? { activeFlights: 0, stationedDrones: 0 })
        : { activeFlights: 0, stationedDrones: 0 };
    const showInspector = Boolean(selectedHub && !draftPreview);

    const selectedFloor = selectedHub?.airspaceFloor ?? HUB_AIRSPACE_DEFAULTS.airspaceFloor;
    const selectedCeiling = selectedHub?.airspaceCeiling ?? HUB_AIRSPACE_DEFAULTS.airspaceCeiling;
    const selectedCapacity =
        selectedHub?.maxSimultaneousDrones ?? HUB_AIRSPACE_DEFAULTS.maxSimultaneousDrones;

    return (
        <TacticalMapContainer
            onEntityClick={(entityId) => {
                if (pickMode) return;
                const found = hubs.find((h) => h.id === entityId);
                if (found) {
                    onSelectHub(found);
                }
            }}
            onMapClick={onMapPick}
            pickMode={pickMode}
            legendSlot={
                <>
                    <span className="inline-flex items-center gap-1.5 whitespace-nowrap">
                        <span className="w-2 h-2 rounded-full bg-[#06b6d4]" />
                        <span>{t("legendActive")}</span>
                    </span>
                    <span className="inline-flex items-center gap-1.5 whitespace-nowrap">
                        <span className="w-2 h-2 rounded-full bg-amber-400" />
                        <span>{t("legendMaint")}</span>
                    </span>
                    <span className="inline-flex items-center gap-1.5 whitespace-nowrap">
                        <span className="w-2 h-2 rounded-full bg-slate-400" />
                        <span>{t("legendInactive")}</span>
                    </span>
                </>
            }
            overlay={
                pickMode ? (
                    <div className="absolute top-14 left-1/2 -translate-x-1/2 z-30 flex items-center gap-2 px-3 py-1.5 rounded-md bg-[#1E293B]/95 text-slate-100 border border-slate-500/80 text-[11px] font-mono shadow-lg pointer-events-none whitespace-nowrap">
                        <MapPin
                            className="w-3.5 h-3.5 text-slate-200 shrink-0"
                            aria-hidden="true"
                        />
                        <span>{t("pickBanner")}</span>
                    </div>
                ) : null
            }
            inspector={
                showInspector && selectedHub ? (
                    <MapInspector
                        code={selectedHub.code}
                        title={selectedHub.name}
                        badge={
                            <StatusBadge
                                status={selectedHub.status ?? ACTIVE_HUB_STATUS}
                                tone="dark"
                            />
                        }
                        metaItems={[
                            {
                                label: t("metaLocation"),
                                value: formatCoordinates(selectedHub.location),
                                subValue: `${formatAltitude(selectedHub.altitudeMsl)} MSL`,
                            },
                            {
                                label: t("metaAirspace"),
                                value: formatDistance(selectedHub.airspaceRadius),
                                subValue: `${selectedFloor}–${selectedCeiling} m`,
                            },
                            {
                                label: t("metaCapacity"),
                                value: t("activeCount", {
                                    active: selectedMetrics.activeFlights,
                                    cap: selectedCapacity,
                                }),
                                subValue:
                                    selectedMetrics.stationedDrones === 1
                                        ? tTable("droneSingular", {
                                              count: selectedMetrics.stationedDrones,
                                          })
                                        : tTable("dronePlural", {
                                              count: selectedMetrics.stationedDrones,
                                          }),
                            },
                        ]}
                        actions={
                            onEditHub ? (
                                <button
                                    type="button"
                                    onClick={() => onEditHub(selectedHub)}
                                    className="inline-flex items-center gap-1.5 h-7 px-2.5 chamfer-border-xs [--chamfer-border:#64748b] [--chamfer-bg:#334155] hover:[--chamfer-bg:#475569] text-[11px] font-medium text-slate-100 transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-slate-200 cursor-pointer"
                                >
                                    <Edit className="w-3 h-3" aria-hidden="true" />
                                    <span>{tCommon("edit")}</span>
                                </button>
                            ) : undefined
                        }
                        onClose={() => onSelectHub(null)}
                    />
                ) : null
            }
        >
            <HubsLayer
                hubs={hubs}
                selectedHubId={selectedHubId}
                draftPreview={draftPreview}
                editingHubId={editingHubId}
            />
        </TacticalMapContainer>
    );
}
