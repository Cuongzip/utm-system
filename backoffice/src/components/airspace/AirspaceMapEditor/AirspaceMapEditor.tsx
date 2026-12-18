import { useMemo, useRef, useState } from "react";
import { useTranslations } from "next-intl";
import { Circle, Pentagon } from "lucide-react";
import {
    TacticalMapContainer,
    MapUndoClear,
    MapLayerToggle,
    AirspaceLayer,
    HubsLayer,
} from "@/components/map";
import { useHubsAll } from "@/hooks";
import { cn } from "@/lib";
import { calculatePolygonArea, formatArea, formatCoordinates } from "@/utils";
import {
    HUB_STATUS,
    type AirspaceRestriction,
    type AirspaceZone,
    type AirspaceZoneType,
} from "@/types";
import type { GeometryMode, GeoPoint } from "../useAirspaceGeometry";
import { AirspaceCameraController } from "./AirspaceCameraController";
import { AirspaceInteractionController } from "./AirspaceInteractionController";
import { ActiveAirspaceGraphic } from "./ActiveAirspaceGraphic";

interface AirspaceMapEditorProps {
    readOnly?: boolean;
    geometryMode: GeometryMode;
    onGeometryModeChange: (mode: GeometryMode) => void;
    center: GeoPoint;
    onCenterChange: (lat: number, lng: number) => void;
    radiusMeters: number;
    polygonPoints: GeoPoint[];
    onAddPolygonPoint: (lat: number, lng: number) => void;
    onUpdatePolygonPoint: (index: number, lat: number, lng: number) => void;
    onUndoPolygonPoint: () => void;
    onClearPolygonPoints: () => void;
    zoneType: AirspaceZoneType;
    restriction?: AirspaceRestriction;
    altitudeFloor: number;
    altitudeCeiling: number;
    existingZones: AirspaceZone[];
    currentZoneId?: string;
    className: string;
}

export function AirspaceMapEditor({
    readOnly = false,
    geometryMode,
    onGeometryModeChange,
    center,
    onCenterChange,
    radiusMeters,
    polygonPoints,
    onAddPolygonPoint,
    onUpdatePolygonPoint,
    onUndoPolygonPoint,
    onClearPolygonPoints,
    zoneType,
    restriction,
    altitudeFloor,
    altitudeCeiling,
    existingZones,
    currentZoneId,
    className,
}: AirspaceMapEditorProps) {
    const t = useTranslations("airspace");
    const tMap = useTranslations("map");
    const tCtrl = useTranslations("controlCenter");
    const [showContextZones, setShowContextZones] = useState(true);
    const [showHubs, setShowHubs] = useState(true);
    const [fitTrigger, setFitTrigger] = useState(0);
    const hoverPointRef = useRef<GeoPoint | null>(null);
    const { data: hubs = [] } = useHubsAll();
    const backgroundZones = useMemo(
        () => existingZones.filter((z) => z.id !== currentZoneId),
        [existingZones, currentZoneId]
    );
    const activeHubs = useMemo(
        () => hubs.filter((h) => (h.status ?? "").toLowerCase() !== HUB_STATUS.INACTIVE),
        [hubs]
    );
    const hasZoneBounds =
        geometryMode === "radius"
            ? Number.isFinite(center?.lat) &&
              Number.isFinite(center?.lng) &&
              (center.lat !== 0 || center.lng !== 0)
            : polygonPoints.length > 0;

    const computedAreaSqM = useMemo(() => {
        if (geometryMode === "radius") {
            return radiusMeters > 0 ? Math.PI * radiusMeters * radiusMeters : 0;
        }
        return calculatePolygonArea(polygonPoints);
    }, [geometryMode, radiusMeters, polygonPoints]);

    return (
        <TacticalMapContainer
            className={className}
            onResetView={() => setFitTrigger((n) => n + 1)}
            resetViewTitle={tMap("fitZone")}
            resetViewDisabled={!hasZoneBounds}
            header={
                <div className="px-3.5 py-2 border-b border-[var(--color-border-subtle)] flex items-center justify-between gap-2 overflow-x-auto utm-scroll bg-[var(--color-surface-panel)] z-10">
                    {!readOnly && (
                        <div className="inline-flex items-center h-8 gap-0.5 chamfer-border-xs [--chamfer-bg:var(--color-surface-card)] p-0.5 shrink-0">
                            <button
                                type="button"
                                onClick={() => onGeometryModeChange("radius")}
                                className={cn(
                                    "h-full inline-flex items-center gap-1.5 px-2.5 text-xs font-semibold chamfer-xs transition-colors cursor-pointer focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-[var(--color-accent)]",
                                    geometryMode === "radius"
                                        ? "bg-[var(--color-accent)] text-white"
                                        : "text-[var(--color-text-secondary)] hover:bg-[var(--color-surface-base)]"
                                )}
                                title={t("boundary.circleModeTitle")}
                            >
                                <Circle className="w-3.5 h-3.5" aria-hidden="true" />
                                <span>{t("boundary.radiusCircle")}</span>
                            </button>

                            <button
                                type="button"
                                onClick={() => onGeometryModeChange("polygon")}
                                className={cn(
                                    "h-full inline-flex items-center gap-1.5 px-2.5 text-xs font-semibold chamfer-xs transition-colors cursor-pointer focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-[var(--color-accent)]",
                                    geometryMode === "polygon"
                                        ? "bg-[var(--color-accent)] text-white"
                                        : "text-[var(--color-text-secondary)] hover:bg-[var(--color-surface-base)]"
                                )}
                                title={t("boundary.polygonModeTitle")}
                            >
                                <Pentagon className="w-3.5 h-3.5" aria-hidden="true" />
                                <span>{t("boundary.drawPolygon")}</span>
                            </button>
                        </div>
                    )}

                    <div className="flex items-center gap-1.5 shrink-0">
                        {!readOnly && geometryMode === "polygon" && (
                            <MapUndoClear
                                onUndo={onUndoPolygonPoint}
                                onClear={onClearPolygonPoints}
                                disabled={polygonPoints.length === 0}
                            />
                        )}

                        <MapLayerToggle
                            tone="airspace"
                            label={tCtrl("layerAirspace")}
                            count={backgroundZones.length}
                            active={showContextZones}
                            onToggle={() => setShowContextZones((prev) => !prev)}
                        />

                        <MapLayerToggle
                            tone="hubs"
                            label={tCtrl("layerHubs")}
                            count={activeHubs.length}
                            active={showHubs}
                            onToggle={() => setShowHubs((prev) => !prev)}
                        />
                    </div>
                </div>
            }
            legendSlot={
                geometryMode === "radius" ? (
                    <>
                        <span>
                            {t("boundary.hudCenter")}{" "}
                            <strong className="text-white">
                                {formatCoordinates(
                                    { latitude: center.lat, longitude: center.lng },
                                    5
                                )}
                            </strong>
                        </span>
                        <span>
                            {t("boundary.hudRadius")}{" "}
                            <strong className="text-white font-bold">{radiusMeters}m</strong>
                        </span>
                        <span>
                            {t("boundary.hudArea")}{" "}
                            <strong className="text-slate-100 font-bold">
                                {formatArea(computedAreaSqM)}
                            </strong>
                        </span>
                    </>
                ) : (
                    <>
                        <span>
                            {t("boundary.hudVertices")}{" "}
                            <strong className="text-white">
                                {t("boundary.hudPts", { count: polygonPoints.length })}
                            </strong>
                            {polygonPoints.length < 3 && (
                                <span className="text-amber-300 ml-1.5 font-medium">
                                    {t("boundary.hudMin3")}
                                </span>
                            )}
                        </span>
                        {computedAreaSqM > 0 && (
                            <span>
                                {t("boundary.hudArea")}{" "}
                                <strong className="text-slate-100 font-bold">
                                    {formatArea(computedAreaSqM)}
                                </strong>
                            </span>
                        )}
                    </>
                )
            }
        >
            <AirspaceCameraController
                geometryMode={geometryMode}
                center={center}
                radiusMeters={radiusMeters}
                polygonPoints={polygonPoints}
                fitTrigger={fitTrigger}
            />

            {!readOnly && (
                <AirspaceInteractionController
                    geometryMode={geometryMode}
                    onCenterChange={onCenterChange}
                    onAddPolygonPoint={onAddPolygonPoint}
                    onUpdatePolygonPoint={onUpdatePolygonPoint}
                    hoverPointRef={hoverPointRef}
                />
            )}

            <ActiveAirspaceGraphic
                geometryMode={geometryMode}
                center={center}
                radiusMeters={radiusMeters}
                polygonPoints={polygonPoints}
                hoverPointRef={hoverPointRef}
                zoneType={zoneType}
                restriction={restriction}
                altitudeFloor={altitudeFloor}
                altitudeCeiling={altitudeCeiling}
            />

            {showContextZones && backgroundZones.length > 0 && (
                <AirspaceLayer zones={backgroundZones} labelFilter="all" />
            )}
            {showHubs && activeHubs.length > 0 && (
                <HubsLayer hubs={activeHubs} autoFitBounds={false} />
            )}
        </TacticalMapContainer>
    );
}
