import { useEffect, useMemo, useRef, useState } from "react";
import { useTranslations } from "next-intl";
import { Edit, MapPin } from "lucide-react";
import {
    TacticalMapContainer,
    HubsLayer,
    AirspaceLayer,
    MapInspector,
    MapLayerToggle,
    useCesium,
    fitCameraToBounds,
} from "@/components/map";
import { StatusBadge } from "@/components/ui";
import { useAirspaceAll } from "@/hooks";
import { formatDistance, formatAltitude, formatCoordinates, isValidGeoPoint } from "@/utils";
import {
    ACTIVE_HUB_STATUS,
    AIRSPACE_ZONE_STATUS,
    HUB_AIRSPACE_DEFAULTS,
    type Hub,
    type HubDraftPreview,
    type HubOperationalMetrics,
} from "@/types";

function HubsCameraResetHandler({ hubs, trigger }: { hubs: Hub[]; trigger: number }) {
    const { viewer, isLoaded } = useCesium();
    const lastTriggerRef = useRef(trigger);

    useEffect(() => {
        if (!viewer || !isLoaded || viewer.isDestroyed()) return;
        if (trigger === lastTriggerRef.current) return;
        lastTriggerRef.current = trigger;

        const points = hubs
            .filter(
                (h) =>
                    h.location?.latitude !== undefined &&
                    h.location?.longitude !== undefined &&
                    isValidGeoPoint(h.location.latitude, h.location.longitude)
            )
            .map((h) => ({ lat: h.location!.latitude, lng: h.location!.longitude }));

        if (points.length > 0) {
            fitCameraToBounds(viewer, points, { animate: true, duration: 0.8 });
        }
    }, [viewer, isLoaded, hubs, trigger]);

    return null;
}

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
    const tMap = useTranslations("map");
    const tCtrl = useTranslations("controlCenter");
    const { data: zones = [] } = useAirspaceAll();
    const [showAirspaceOverride, setShowAirspaceOverride] = useState<boolean | null>(null);
    const [fitTrigger, setFitTrigger] = useState(0);
    const showAirspace = showAirspaceOverride ?? pickMode;
    const activeZones = useMemo(
        () => zones.filter((z) => z.status === AIRSPACE_ZONE_STATUS.ACTIVE),
        [zones]
    );
    const hasHubCoords = hubs.some(
        (h) =>
            h.location?.latitude !== undefined &&
            h.location?.longitude !== undefined &&
            isValidGeoPoint(h.location.latitude, h.location.longitude)
    );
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
            onResetView={() => setFitTrigger((n) => n + 1)}
            resetViewTitle={tMap("resetView")}
            resetViewDisabled={!hasHubCoords}
            header={
                <div className="px-4 py-2 border-b border-[var(--color-border-subtle)] flex flex-wrap items-center justify-between gap-2 bg-[var(--color-surface-panel)] z-10">
                    <h2 className="text-xs font-sans font-bold tracking-wide text-[var(--color-text-primary)] uppercase">
                        {t("mapTitle")}
                    </h2>
                    <div className="flex flex-wrap items-center gap-1.5">
                        <MapLayerToggle
                            tone="airspace"
                            label={tCtrl("layerAirspace")}
                            count={activeZones.length}
                            active={showAirspace}
                            onToggle={() => setShowAirspaceOverride((prev) => !(prev ?? pickMode))}
                        />
                    </div>
                </div>
            }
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
                        <span
                            className="w-1.5 h-1.5 rounded-full bg-emerald-400"
                            aria-hidden="true"
                        />
                        <span>{t("legendActive")}</span>
                    </span>
                    <span className="inline-flex items-center gap-1.5 whitespace-nowrap">
                        <span
                            className="w-1.5 h-1.5 rounded-full bg-orange-400"
                            aria-hidden="true"
                        />
                        <span>{t("legendMaint")}</span>
                    </span>
                    <span className="inline-flex items-center gap-1.5 whitespace-nowrap">
                        <span
                            className="w-1.5 h-1.5 rounded-full bg-slate-500"
                            aria-hidden="true"
                        />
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
                                    className="inline-flex items-center gap-1.5 min-h-11 lg:min-h-0 lg:h-7 px-2.5 chamfer-border-xs [--chamfer-border:#64748b] [--chamfer-bg:#334155] hover:[--chamfer-bg:#475569] text-[11px] font-medium text-slate-100 transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-slate-200 cursor-pointer"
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
            {showAirspace && activeZones.length > 0 && <AirspaceLayer zones={activeZones} />}
            <HubsCameraResetHandler hubs={hubs} trigger={fitTrigger} />
        </TacticalMapContainer>
    );
}
