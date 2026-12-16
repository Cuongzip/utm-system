import type * as CesiumType from "cesium";
import type { Viewer } from "cesium";
import type { Flight, Hub } from "@/types";
import { ROUTE_STYLE_TOKENS } from "../mapTokens";
import { createTacticalLabel } from "../mapLabels";
import { addRouteCurtainWall } from "../cesiumOutlineUtils";
import {
    buildHubCoordMap,
    computeHeadingArrowSegment,
    deduplicateCorridorPoints,
    resolveCorridorStyle,
    resolveFlightCorridorCoordinates,
    type FlightRouteStyle,
    type RouteLabelVisibility,
} from "./flightCorridorBuilder";

export interface RenderFlightCorridorsResult {
    entityIds: string[];
    selectedCoords: number[][] | null;
}

export function renderFlightCorridorEntities(
    Cesium: typeof CesiumType,
    viewer: Viewer,
    params: {
        targetFlights: readonly Flight[];
        hubs?: readonly Hub[];
        selectedFlightId?: string | null;
        highlightedFlightIds?: ReadonlySet<string>;
        foresightTrackedIds?: ReadonlySet<string>;
        dimUnselected: boolean;
        showRouteLabels: RouteLabelVisibility;
        routeStyle: FlightRouteStyle;
    }
): RenderFlightCorridorsResult {
    const is3D = viewer.scene.mode === Cesium.SceneMode.SCENE3D;
    const effectiveHubMap = buildHubCoordMap(params.hubs);
    const entityIds: string[] = [];
    const midpointStackCounter: Record<string, number> = {};
    const hasActiveFocus =
        Boolean(params.selectedFlightId) ||
        Boolean(params.highlightedFlightIds && params.highlightedFlightIds.size > 0);
    const planned = ROUTE_STYLE_TOKENS.planned;
    const activeHex = planned.color;
    const routeArcType = is3D ? Cesium.ArcType.NONE : Cesium.ArcType.GEODESIC;
    let selectedCoords: number[][] | null = null;

    for (const flight of params.targetFlights) {
        const coordinates = resolveFlightCorridorCoordinates(flight, effectiveHubMap);
        if (coordinates.length < 2) continue;

        const isSelected = params.selectedFlightId === flight.id;
        const isConflictHighlighted = Boolean(params.highlightedFlightIds?.has(flight.id));
        const isFocused = isSelected || isConflictHighlighted;
        if (isSelected) selectedCoords = coordinates;

        const isForesightTracked = Boolean(params.foresightTrackedIds?.has(flight.id));
        const parsedPoints = deduplicateCorridorPoints(
            coordinates,
            flight.cruisingAltitudeM ?? 120,
            is3D
        );
        const cartesianPositions = parsedPoints.map((p) =>
            Cesium.Cartesian3.fromDegrees(p.lng, p.lat, is3D ? p.alt : 5)
        );
        if (cartesianPositions.length < 2) continue;

        const isDimmed = params.dimUnselected && hasActiveFocus && !isFocused;
        const style = resolveCorridorStyle({
            isDimmed,
            isReference: params.routeStyle === "reference",
            isSelected,
            isConflictHighlighted,
            isForesightTracked,
        });

        const routeEntityId = `flight-route-${flight.id}`;
        viewer.entities.add({
            id: routeEntityId,
            name: flight.flightNumber || `Flight ${flight.id.slice(0, 8)}`,
            polyline: {
                positions: cartesianPositions,
                arcType: routeArcType,
                width: style.routeWidth,
                material: new Cesium.PolylineDashMaterialProperty({
                    color: Cesium.Color.fromCssColorString(activeHex).withAlpha(style.routeAlpha),
                    dashLength: planned.dashLength,
                    dashPattern: planned.dashPattern,
                }),
                clampToGround: false,
            },
        });
        entityIds.push(routeEntityId);

        if (!isDimmed) {
            const arrow = computeHeadingArrowSegment(parsedPoints, is3D);
            if (arrow) {
                const arrowId = `flight-heading-${flight.id}`;
                viewer.entities.add({
                    id: arrowId,
                    polyline: {
                        positions: [
                            Cesium.Cartesian3.fromDegrees(
                                arrow.from.lng,
                                arrow.from.lat,
                                arrow.from.alt
                            ),
                            Cesium.Cartesian3.fromDegrees(arrow.to.lng, arrow.to.lat, arrow.to.alt),
                        ],
                        arcType: routeArcType,
                        width: style.arrowWidth,
                        material: new Cesium.PolylineArrowMaterialProperty(
                            Cesium.Color.fromCssColorString(activeHex).withAlpha(style.arrowAlpha)
                        ),
                    },
                });
                entityIds.push(arrowId);
            }
        }

        if (isFocused) {
            const curtainId = addRouteCurtainWall(Cesium, viewer, {
                id: `flight-curtain-${flight.id}`,
                points: parsedPoints,
                colorCss: activeHex,
                alpha: planned.curtainAlpha,
            });
            if (curtainId) entityIds.push(curtainId);
        }

        const shouldRenderLabel =
            params.showRouteLabels === "all" || (params.showRouteLabels === "focused" && isFocused);
        if (shouldRenderLabel) {
            const midIdx = Math.floor(parsedPoints.length / 2);
            const midCoord = parsedPoints[midIdx];
            const bucketKey = `${midCoord.lat.toFixed(2)}_${midCoord.lng.toFixed(2)}`;
            const stackIdx = midpointStackCounter[bucketKey] ?? 0;
            midpointStackCounter[bucketKey] = stackIdx + 1;

            if (isFocused || stackIdx === 0) {
                const labelId = `flight-label-${flight.id}`;
                viewer.entities.add({
                    id: labelId,
                    position: cartesianPositions[midIdx],
                    label: createTacticalLabel(Cesium, {
                        text: flight.flightNumber || "FLIGHT",
                        isSelected: isFocused,
                        accentColor: "#00e5ff",
                        pixelOffset: new Cesium.Cartesian2(0, -10 - stackIdx * 22),
                        maxDistance: isFocused ? 120000 : 16000,
                    }),
                });
                entityIds.push(labelId);
            }
        }
    }

    return { entityIds, selectedCoords };
}
