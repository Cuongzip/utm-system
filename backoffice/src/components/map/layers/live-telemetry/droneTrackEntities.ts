import type * as CesiumType from "cesium";
import type { EntityCollection, PolylineCollection, Viewer } from "cesium";
import type { Flight, TelemetryRecord } from "@/types";
import { isValidGeoPoint } from "@/utils";
import { getDroneIconUri, type DroneIconVariant } from "../../mapIcons";
import { ROUTE_STYLE_TOKENS } from "../../mapTokens";
import { resolveFlightColor, type FlightColorPair } from "../../flightPalette";
import { deleteLiveInterpolatedPosition } from "../../livePositionRegistry";
import { createDroneTrackEntities, type ResolvedDroneVisuals } from "./createDroneEntities";
import { formatDroneLabelText } from "./droneLabelFormatter";
import type { DroneTrackState } from "./types";
import { updateDroneTrackEntities } from "./updateDroneEntities";

interface ReconcileDroneTracksParams {
    Cesium: typeof CesiumType;
    viewer: Viewer;
    entities: EntityCollection;
    trailCollection: PolylineCollection;
    dynamicLineCollection: PolylineCollection;
    tracksMap: Map<string, DroneTrackState>;
    flights: Flight[];
    telemetryMap: Record<string, TelemetryRecord>;
    trailHistoryMap?: Record<string, TelemetryRecord[]>;
    selectedFlightId?: string | null;
    flightColorMap?: ReadonlyMap<string, FlightColorPair>;
    showTrail: boolean;
    interpolate: boolean;
    variant: "live" | "replay";
    sceneRevision: number;
    anyInterpolatingRef: { current: boolean };
}

interface ReconcileDroneTracksResult {
    allPoints: Array<{ lng: number; lat: number }>;
    focusedDronePos: { lng: number; lat: number; alt: number } | null;
}

function buildHistorySignature(records?: readonly TelemetryRecord[]): string {
    if (!records || records.length === 0) return "";
    const first = records[0];
    const last = records[records.length - 1];
    return `${records.length}:${first?.id ?? first?.timestamp ?? ""}:${last?.id ?? last?.timestamp ?? ""}`;
}

export function reconcileDroneTracks({
    Cesium,
    viewer,
    entities,
    trailCollection,
    dynamicLineCollection,
    tracksMap,
    flights,
    telemetryMap,
    trailHistoryMap,
    selectedFlightId,
    flightColorMap,
    showTrail,
    interpolate,
    variant,
    sceneRevision,
    anyInterpolatingRef,
}: ReconcileDroneTracksParams): ReconcileDroneTracksResult {
    const now = performance.now();
    const activeFlightIds = new Set<string>();
    const allPoints: Array<{ lng: number; lat: number }> = [];
    let focusedDronePos: { lng: number; lat: number; alt: number } | null = null;
    const hasSelectedTarget = Boolean(selectedFlightId);
    const isReplayVariant = variant === "replay";

    const coordTotals = new Map<string, number>();
    const validEntries: Array<{
        flight: Flight;
        telemetry: TelemetryRecord;
        droneLat: number;
        droneLng: number;
        bucketKey: string;
        stackIdx: number;
    }> = [];

    for (const flight of flights) {
        const telemetry = telemetryMap[flight.id];
        if (
            !telemetry ||
            typeof telemetry.longitude !== "number" ||
            typeof telemetry.latitude !== "number" ||
            !isValidGeoPoint(telemetry.latitude, telemetry.longitude)
        ) {
            continue;
        }
        const droneLat = telemetry.latitude;
        const droneLng = telemetry.longitude;
        const bucketKey = `${droneLat.toFixed(2)}_${droneLng.toFixed(2)}`;
        const stackIdx = coordTotals.get(bucketKey) ?? 0;
        coordTotals.set(bucketKey, stackIdx + 1);
        validEntries.push({ flight, telemetry, droneLat, droneLng, bucketKey, stackIdx });
    }

    entities.suspendEvents();
    try {
        for (const { flight, telemetry, droneLat, droneLng, bucketKey, stackIdx } of validEntries) {
            activeFlightIds.add(flight.id);
            const isSelected = selectedFlightId === flight.id;
            const effectiveAlt = telemetry.altitudeAgl ?? telemetry.altitude;
            const droneAlt =
                typeof effectiveAlt === "number" && Number.isFinite(effectiveAlt)
                    ? Math.max(0, effectiveAlt)
                    : 120;
            const droneHeading = telemetry.heading ?? 0;
            const parsedTs = telemetry.timestamp ? Date.parse(telemetry.timestamp) : Number.NaN;
            const currentTimestampMs = Number.isFinite(parsedTs) ? parsedTs : undefined;

            allPoints.push({ lng: droneLng, lat: droneLat });
            if (isSelected) {
                focusedDronePos = { lng: droneLng, lat: droneLat, alt: droneAlt };
            }

            const sectorCount = coordTotals.get(bucketKey) ?? 1;

            const hasAlert =
                telemetry.batteryPercentage !== undefined && telemetry.batteryPercentage < 20;
            const iconVariant: DroneIconVariant = hasAlert
                ? "alert"
                : isReplayVariant
                  ? "replay"
                  : isSelected
                    ? "selected"
                    : "live";
            const paletteEntry = resolveFlightColor(flightColorMap, flight.id);
            const droneColor = hasAlert
                ? ROUTE_STYLE_TOKENS.actual.alertColor
                : isReplayVariant
                  ? ROUTE_STYLE_TOKENS.actual.replayColor
                  : isSelected
                    ? (paletteEntry?.base ?? "#00e5ff")
                    : (paletteEntry?.base ?? ROUTE_STYLE_TOKENS.actual.liveColor);
            const trailColor = hasAlert
                ? ROUTE_STYLE_TOKENS.actual.alertColor
                : isReplayVariant
                  ? ROUTE_STYLE_TOKENS.actual.replayColor
                  : ROUTE_STYLE_TOKENS.actual.liveColor;
            const trailOutlineColor = hasAlert
                ? ROUTE_STYLE_TOKENS.actual.alertOutlineColor
                : isReplayVariant
                  ? ROUTE_STYLE_TOKENS.actual.replayOutlineColor
                  : ROUTE_STYLE_TOKENS.actual.liveOutlineColor;
            const outlineColor = hasAlert
                ? "#fca5a5"
                : isReplayVariant
                  ? "#fef3c7"
                  : isSelected
                    ? (paletteEntry?.base ?? "#00e5ff")
                    : "#ffffff";
            const labelAccentColor = hasAlert
                ? "#fca5a5"
                : isReplayVariant
                  ? "#fbbf24"
                  : (paletteEntry?.base ?? "#00e5ff");

            const iconUri = getDroneIconUri(droneColor, outlineColor, {
                variant: iconVariant,
            });
            const isDimmed = hasSelectedTarget && !isSelected;
            const iconSize = isSelected ? 44 : isDimmed ? 32 : 36;
            const showFullLabel = isSelected || (!hasSelectedTarget && stackIdx === 0);
            const maxDistance = isSelected ? 250000 : hasSelectedTarget ? 10000 : 18000;
            const labelText = formatDroneLabelText(
                flight.flightNumber,
                droneAlt,
                telemetry.speed,
                isSelected,
                sectorCount
            );

            const historyRecords = trailHistoryMap?.[flight.id];
            const historySignature = buildHistorySignature(historyRecords);

            const visuals: ResolvedDroneVisuals = {
                flight,
                droneLng,
                droneLat,
                droneAlt,
                droneHeading,
                isSelected,
                isDimmed,
                hasAlert,
                droneColor,
                trailColor,
                trailOutlineColor,
                labelAccentColor,
                iconUri,
                iconSize,
                showFullLabel,
                maxDistance,
                labelText,
                showTrail,
                interpolate,
                now,
                currentTimestampMs,
                historyRecords,
                historySignature,
                sceneRevision,
            };

            const state = tracksMap.get(flight.id);
            if (!state) {
                tracksMap.set(
                    flight.id,
                    createDroneTrackEntities(
                        Cesium,
                        viewer,
                        entities,
                        trailCollection,
                        dynamicLineCollection,
                        visuals
                    )
                );
            } else {
                updateDroneTrackEntities(
                    Cesium,
                    viewer,
                    trailCollection,
                    dynamicLineCollection,
                    state,
                    visuals,
                    anyInterpolatingRef
                );
            }
        }

        for (const [flightId, stale] of tracksMap.entries()) {
            if (!activeFlightIds.has(flightId)) {
                entities.remove(stale.droneEntity);
                if (stale.trailPolyline) trailCollection.remove(stale.trailPolyline);
                if (stale.trailTipPolyline) dynamicLineCollection.remove(stale.trailTipPolyline);
                dynamicLineCollection.remove(stale.tetherPolyline);
                tracksMap.delete(flightId);
                deleteLiveInterpolatedPosition(flightId);
            }
        }
    } finally {
        if (!viewer.isDestroyed()) {
            entities.resumeEvents();
        }
    }

    return { allPoints, focusedDronePos };
}
