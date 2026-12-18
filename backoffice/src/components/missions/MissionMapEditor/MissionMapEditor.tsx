import { useState, useMemo } from "react";
import { useTranslations } from "next-intl";
import { MousePointer, Plus, Route } from "lucide-react";
import { ChamferButton } from "@/components/ui";
import {
    TacticalMapContainer,
    MissionLayer,
    AirspaceLayer,
    HubsLayer,
    AltitudeProfile,
    MapUndoClear,
    MapLayerToggle,
} from "@/components/map";
import { useAirspaceAll, useHubsAll } from "@/hooks";
import { cn } from "@/lib";
import { isValidGeoPoint } from "@/utils";
import {
    AIRSPACE_ZONE_STATUS,
    HUB_STATUS,
    type Waypoint,
    type Hub,
    type ProfilePoint,
} from "@/types";
import { MissionInteractionController, type EditorMode } from "./MissionInteractionController";
import { MissionCameraController } from "./MissionCameraController";

interface MissionMapEditorProps {
    waypoints: Waypoint[];
    selectedWaypointId: string | null;
    defaultAltitude: number;
    onDefaultAltitudeChange: (alt: number) => void;
    departureHub: Hub | null;
    arrivalHub: Hub | null;
    onAddWaypoint: (lat: number, lng: number, altitude: number) => void;
    onMoveWaypoint: (wpId: string, lat: number, lng: number) => void;
    onSelectWaypoint: (waypoint: Waypoint | null) => void;
    onUndoWaypoint: () => void;
    onClearWaypoints: () => void;
    onGenerateHubToHub: () => void;
    isReadOnly: boolean;
    className?: string;
}

export function MissionMapEditor({
    waypoints = [],
    selectedWaypointId,
    defaultAltitude = 120,
    onDefaultAltitudeChange,
    departureHub,
    arrivalHub,
    onAddWaypoint,
    onMoveWaypoint,
    onSelectWaypoint,
    onUndoWaypoint,
    onClearWaypoints,
    onGenerateHubToHub,
    isReadOnly = false,
    className = "",
}: MissionMapEditorProps) {
    const t = useTranslations("missions");
    const tDeck = useTranslations("flights.deck");
    const tCtrl = useTranslations("controlCenter");
    const [mode, setMode] = useState<EditorMode>(isReadOnly ? "select" : "add");
    const [altDraft, setAltDraft] = useState<string | null>(null);
    const [showZones, setShowZones] = useState(true);
    const [showHubs, setShowHubs] = useState(true);
    const [fitTrigger, setFitTrigger] = useState(0);
    const { data: zones = [] } = useAirspaceAll();
    const { data: hubs = [] } = useHubsAll();
    const [flyToTarget, setFlyToTarget] = useState<{
        lat: number;
        lng: number;
        altitude?: number;
        key: number;
    } | null>(null);

    const activeZones = useMemo(
        () => zones.filter((z) => z.status === AIRSPACE_ZONE_STATUS.ACTIVE),
        [zones]
    );

    const visibleHubs = useMemo(() => {
        const selectedIds = new Set(
            [departureHub?.id, arrivalHub?.id].filter((id): id is string => Boolean(id))
        );
        return hubs.filter(
            (h) => (h.status ?? "").toLowerCase() !== HUB_STATUS.INACTIVE || selectedIds.has(h.id)
        );
    }, [hubs, departureHub?.id, arrivalHub?.id]);

    const fallbackHubPoints = useMemo(
        () =>
            visibleHubs
                .filter(
                    (h) =>
                        h.location?.latitude !== undefined &&
                        h.location?.longitude !== undefined &&
                        isValidGeoPoint(h.location.latitude, h.location.longitude)
                )
                .map((h) => ({ lat: h.location!.latitude, lng: h.location!.longitude })),
        [visibleHubs]
    );

    const allMissionPoints = useMemo(() => {
        const pts: { lat: number; lng: number }[] = [];
        if (
            departureHub?.location?.latitude !== undefined &&
            departureHub?.location?.longitude !== undefined
        ) {
            pts.push({ lat: departureHub.location.latitude, lng: departureHub.location.longitude });
        }
        waypoints.forEach((wp) => {
            if (typeof wp.latitude === "number" && typeof wp.longitude === "number") {
                pts.push({ lat: wp.latitude, lng: wp.longitude });
            }
        });
        if (
            arrivalHub?.location?.latitude !== undefined &&
            arrivalHub?.location?.longitude !== undefined &&
            arrivalHub.id !== departureHub?.id
        ) {
            pts.push({ lat: arrivalHub.location.latitude, lng: arrivalHub.location.longitude });
        }
        return pts;
    }, [departureHub, arrivalHub, waypoints]);

    const handleProfilePointClick = (point: ProfilePoint) => {
        if (point.waypoint) {
            onSelectWaypoint(point.waypoint);
        }
        if (point.latitude !== undefined && point.longitude !== undefined) {
            setFlyToTarget({
                lat: point.latitude,
                lng: point.longitude,
                altitude: point.altitude,
                key: Date.now(),
            });
        }
    };

    const handleAltChange = (val: string) => {
        setAltDraft(val);
        const parsed = parseFloat(val);
        if (!isNaN(parsed) && parsed > 0) {
            onDefaultAltitudeChange(parsed);
        }
    };

    return (
        <TacticalMapContainer
            className={className}
            onResetView={() => setFitTrigger((n) => n + 1)}
            resetViewTitle={tDeck("fitRoute")}
            resetViewDisabled={allMissionPoints.length === 0 && fallbackHubPoints.length === 0}
            header={
                <div className="px-3.5 py-2 border-b border-[var(--color-border-subtle)] flex items-center justify-between gap-2 overflow-x-auto utm-scroll bg-[var(--color-surface-panel)] z-10">
                    {isReadOnly ? (
                        <div className="inline-flex items-center h-8 gap-1.5 px-2.5 text-xs font-semibold chamfer-border-xs [--chamfer-bg:var(--color-surface-card)] text-slate-600 shrink-0">
                            <span className="w-1.5 h-1.5 rounded-full bg-slate-400" />
                            <span>{t("map.readOnly")}</span>
                        </div>
                    ) : (
                        <div className="flex items-center gap-1.5 shrink-0">
                            <div className="inline-flex items-center h-8 gap-0.5 chamfer-border-xs [--chamfer-bg:var(--color-surface-card)] p-0.5">
                                <button
                                    type="button"
                                    aria-pressed={mode === "select"}
                                    onClick={() => setMode("select")}
                                    className={cn(
                                        "h-full inline-flex items-center gap-1.5 px-2.5 text-xs font-semibold chamfer-xs transition-colors cursor-pointer whitespace-nowrap focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-[var(--color-accent)]",
                                        mode === "select"
                                            ? "bg-[var(--color-accent)] text-white"
                                            : "text-[var(--color-text-secondary)] hover:bg-[var(--color-surface-panel)]"
                                    )}
                                    title={t("map.selectTooltip")}
                                >
                                    <MousePointer className="w-3.5 h-3.5" aria-hidden="true" />
                                    <span>{t("map.select")}</span>
                                </button>

                                <button
                                    type="button"
                                    aria-pressed={mode === "add"}
                                    onClick={() => setMode("add")}
                                    className={cn(
                                        "h-full inline-flex items-center gap-1.5 px-2.5 text-xs font-semibold chamfer-xs transition-colors cursor-pointer whitespace-nowrap focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-[var(--color-accent)]",
                                        mode === "add"
                                            ? "bg-[var(--color-accent)] text-white"
                                            : "text-[var(--color-text-secondary)] hover:bg-[var(--color-surface-panel)]"
                                    )}
                                    title={t("map.addTooltip")}
                                >
                                    <Plus className="w-3.5 h-3.5" aria-hidden="true" />
                                    <span>{t("map.add")}</span>
                                </button>
                            </div>

                            <ChamferButton
                                type="button"
                                variant="outline"
                                size="sm"
                                clip="xs"
                                onClick={onGenerateHubToHub}
                                title={t("map.hubToHubTooltip")}
                                innerClassName="px-2.5"
                            >
                                <Route className="w-3.5 h-3.5 text-slate-600" aria-hidden="true" />
                                <span className="whitespace-nowrap">{t("map.hubToHub")}</span>
                            </ChamferButton>
                        </div>
                    )}

                    <div className="flex items-center gap-1.5 shrink-0">
                        {!isReadOnly && (
                            <>
                                <MapUndoClear
                                    onUndo={onUndoWaypoint}
                                    onClear={onClearWaypoints}
                                    disabled={waypoints.length === 0}
                                />

                                <div className="inline-flex items-center h-8 gap-1.5 text-xs font-medium text-[var(--color-text-secondary)] chamfer-border-xs [--chamfer-bg:var(--color-surface-card)] px-2 shrink-0">
                                    <span className="text-[11px] font-sans font-semibold uppercase text-[var(--color-text-muted)]">
                                        {t("map.altShort")}
                                    </span>
                                    <input
                                        type="number"
                                        aria-label={t("map.defaultAltAria")}
                                        min="10"
                                        max="1000"
                                        value={altDraft ?? String(defaultAltitude)}
                                        onChange={(e) => handleAltChange(e.target.value)}
                                        onBlur={() => setAltDraft(null)}
                                        className="w-12 h-6 px-1 border border-[var(--color-border-default)] rounded text-center font-mono text-xs bg-[var(--color-surface-panel)] text-[var(--color-text-primary)] focus-visible:outline-none focus-visible:border-[var(--color-border-dark)] focus-visible:ring-2 focus-visible:ring-slate-300"
                                    />
                                    <span className="font-mono text-[var(--color-text-muted)] text-[11px]">
                                        m
                                    </span>
                                </div>
                            </>
                        )}

                        <MapLayerToggle
                            tone="airspace"
                            label={tCtrl("layerAirspace")}
                            count={activeZones.length}
                            active={showZones}
                            onToggle={() => setShowZones((prev) => !prev)}
                        />

                        <MapLayerToggle
                            tone="hubs"
                            label={tCtrl("layerHubs")}
                            count={visibleHubs.length}
                            active={showHubs}
                            onToggle={() => setShowHubs((prev) => !prev)}
                        />
                    </div>
                </div>
            }
            overlay={
                !isReadOnly && mode === "add" ? (
                    <div className="absolute bottom-12 left-3 z-[var(--z-map-hud-base)] chamfer-border-sm [--chamfer-border:rgba(100,116,139,0.75)] [--chamfer-bg:rgba(30,41,59,0.95)] text-white text-[11px] font-mono px-3 py-1.5 shadow-md flex items-center gap-2 pointer-events-none">
                        <Plus className="w-3.5 h-3.5 text-white" aria-hidden="true" />
                        <span>{t("map.mapHint")}</span>
                    </div>
                ) : null
            }
            footer={
                <AltitudeProfile
                    waypoints={waypoints}
                    selectedWaypointId={selectedWaypointId}
                    departureHub={departureHub}
                    arrivalHub={arrivalHub}
                    cruisingAltitudeM={defaultAltitude}
                    airspaceZones={activeZones}
                    onWaypointClick={onSelectWaypoint}
                    onPointClick={handleProfilePointClick}
                />
            }
        >
            <MissionLayer
                waypoints={waypoints}
                selectedWaypointId={selectedWaypointId}
                departureHub={departureHub}
                arrivalHub={arrivalHub}
                defaultAltitude={defaultAltitude}
            />

            <MissionInteractionController
                mode={mode}
                defaultAltitude={defaultAltitude}
                waypoints={waypoints}
                isReadOnly={isReadOnly}
                onAddWaypoint={onAddWaypoint}
                onMoveWaypoint={onMoveWaypoint}
                onSelectWaypoint={onSelectWaypoint}
            />

            <MissionCameraController
                targetLocation={flyToTarget}
                missionPoints={allMissionPoints}
                fallbackPoints={fallbackHubPoints}
                fitTrigger={fitTrigger}
            />

            {showZones && activeZones.length > 0 && <AirspaceLayer zones={activeZones} />}
            {showHubs && visibleHubs.length > 0 && (
                <HubsLayer hubs={visibleHubs} autoFitBounds={false} />
            )}
        </TacticalMapContainer>
    );
}
