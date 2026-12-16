import type * as CesiumType from "cesium";
import type { Cartesian3, CustomDataSource, Viewer } from "cesium";
import type { Hub } from "@/types";
import { getHubIconUri } from "./mapIcons";
import { ROUTE_STYLE_TOKENS } from "./mapTokens";
import { createTacticalLabel } from "./mapLabels";
import { addAltitudeDropLine, addRouteCurtainWall } from "./cesiumOutlineUtils";
import type { TwoPhaseRouteEntry } from "./altitude-profile/twoPhaseRouteBuilder";
import { calculateDistance } from "@/utils";

export function isCoordCoincidentWithHub(
    lat: number | null | undefined,
    lng: number | null | undefined,
    hub?: Hub | null
): boolean {
    if (
        !hub?.location ||
        hub.location.latitude == null ||
        hub.location.longitude == null ||
        lat == null ||
        lng == null
    ) {
        return false;
    }
    return (
        Math.abs(lat - hub.location.latitude) < 0.00015 &&
        Math.abs(lng - hub.location.longitude) < 0.00015
    );
}

export function renderTwoPhaseCorridorEntities(
    Cesium: typeof CesiumType,
    viewer: Viewer,
    params: {
        twoPhaseEntries: readonly TwoPhaseRouteEntry[];
        is3D: boolean;
        polylineId: string;
        polylineName?: string;
        arrowIdPrefix: string;
        curtainId: string;
        transitionDropPrefix: string;
        transitionDropColorCss: string;
        newEntityIds: string[];
    }
): void {
    const editorTokens = ROUTE_STYLE_TOKENS.editor;
    const routePositions: Cartesian3[] = [];
    const routeCoords: Array<{ lng: number; lat: number; alt: number }> = [];

    params.twoPhaseEntries.forEach((entry, idx) => {
        const { longitude, latitude, altitude, id } = entry.point;
        const prev = routeCoords[routeCoords.length - 1];
        const sameHorizontal =
            prev && Math.abs(prev.lng - longitude) < 1e-6 && Math.abs(prev.lat - latitude) < 1e-6;

        if (!params.is3D && sameHorizontal) {
            prev.alt = Math.max(prev.alt, altitude);
        } else if (!params.is3D || !sameHorizontal || Math.abs(prev.alt - altitude) >= 0.5) {
            routePositions.push(
                Cesium.Cartesian3.fromDegrees(longitude, latitude, params.is3D ? altitude : 5)
            );
            routeCoords.push({ lng: longitude, lat: latitude, alt: altitude });
        }

        if (entry.isTransitionPoint && altitude > 0) {
            const transDropId = addAltitudeDropLine(Cesium, viewer, {
                id: `${params.transitionDropPrefix}-${id || idx}`,
                lng: longitude,
                lat: latitude,
                altitudeM: altitude,
                colorCss: params.transitionDropColorCss,
                alpha: 0.28,
                showGroundDot: false,
            });
            if (transDropId) params.newEntityIds.push(transDropId);
        }
    });

    if (routePositions.length < 2) return;

    const routeArcType = params.is3D ? Cesium.ArcType.NONE : Cesium.ArcType.GEODESIC;
    viewer.entities.add({
        id: params.polylineId,
        name: params.polylineName,
        polyline: {
            positions: routePositions,
            arcType: routeArcType,
            width: editorTokens.width,
            material: new Cesium.PolylineOutlineMaterialProperty({
                color: Cesium.Color.fromCssColorString(editorTokens.color),
                outlineColor: Cesium.Color.fromCssColorString(editorTokens.outlineColor),
                outlineWidth: editorTokens.outlineWidth,
            }),
            clampToGround: false,
        },
    });
    params.newEntityIds.push(params.polylineId);

    for (let i = 0; i < routeCoords.length - 1; i++) {
        const pStart = routeCoords[i];
        const pEnd = routeCoords[i + 1];
        if (calculateDistance(pStart.lat, pStart.lng, pEnd.lat, pEnd.lng) <= 140) continue;
        const arrowId = `${params.arrowIdPrefix}-${i}`;
        viewer.entities.add({
            id: arrowId,
            polyline: {
                positions: [
                    Cesium.Cartesian3.fromDegrees(
                        pStart.lng + (pEnd.lng - pStart.lng) * 0.42,
                        pStart.lat + (pEnd.lat - pStart.lat) * 0.42,
                        params.is3D ? pStart.alt + (pEnd.alt - pStart.alt) * 0.42 + 0.5 : 6
                    ),
                    Cesium.Cartesian3.fromDegrees(
                        pStart.lng + (pEnd.lng - pStart.lng) * 0.62,
                        pStart.lat + (pEnd.lat - pStart.lat) * 0.62,
                        params.is3D ? pStart.alt + (pEnd.alt - pStart.alt) * 0.62 + 0.5 : 6
                    ),
                ],
                arcType: routeArcType,
                width: 8,
                material: new Cesium.PolylineArrowMaterialProperty(
                    Cesium.Color.fromCssColorString(editorTokens.arrowColor).withAlpha(0.95)
                ),
            },
        });
        params.newEntityIds.push(arrowId);
    }

    const curtainId = addRouteCurtainWall(Cesium, viewer, {
        id: params.curtainId,
        points: routeCoords,
        colorCss: editorTokens.color,
        alpha: editorTokens.curtainAlpha,
    });
    if (curtainId) params.newEntityIds.push(curtainId);
}

export function renderRouteEndpointHubMarkers(
    Cesium: typeof CesiumType,
    markerDs: CustomDataSource,
    params: {
        departureHub?: Hub | null;
        arrivalHub?: Hub | null;
        depEntityId: string;
        arrEntityId: string;
    }
): void {
    const { departureHub, arrivalHub, depEntityId, arrEntityId } = params;
    if (
        departureHub?.location?.latitude !== undefined &&
        departureHub.location?.longitude !== undefined
    ) {
        const isSameHub = arrivalHub?.id === departureHub.id;
        markerDs.entities.add({
            id: depEntityId,
            name: `Departure: ${departureHub.name}`,
            position: Cesium.Cartesian3.fromDegrees(
                departureHub.location.longitude,
                departureHub.location.latitude,
                0
            ),
            billboard: {
                image: getHubIconUri(
                    isSameHub ? "#06b6d4" : "#10b981",
                    false,
                    isSameHub ? "default" : "departure"
                ),
                width: 32,
                height: 32,
                eyeOffset: new Cesium.Cartesian3(0, 0, -25),
                disableDepthTestDistance: Number.POSITIVE_INFINITY,
            },
            label: createTacticalLabel(Cesium, {
                text: isSameHub
                    ? `HUB: ${departureHub.code || departureHub.name}`
                    : `DEP: ${departureHub.code || departureHub.name}`,
                variant: "hub",
                accentColor: isSameHub ? "#06b6d4" : "#10b981",
                pixelOffset: new Cesium.Cartesian2(0, -22),
                eyeOffset: new Cesium.Cartesian3(0, 0, -25),
            }),
        });
    }

    if (
        arrivalHub?.location?.latitude !== undefined &&
        arrivalHub.location?.longitude !== undefined &&
        arrivalHub.id !== departureHub?.id
    ) {
        markerDs.entities.add({
            id: arrEntityId,
            name: `Arrival: ${arrivalHub.name}`,
            position: Cesium.Cartesian3.fromDegrees(
                arrivalHub.location.longitude,
                arrivalHub.location.latitude,
                0
            ),
            billboard: {
                image: getHubIconUri("#06b6d4", false, "arrival"),
                width: 32,
                height: 32,
                eyeOffset: new Cesium.Cartesian3(0, 0, -25),
                disableDepthTestDistance: Number.POSITIVE_INFINITY,
            },
            label: createTacticalLabel(Cesium, {
                text: `ARR: ${arrivalHub.code || arrivalHub.name}`,
                variant: "hub",
                accentColor: "#06b6d4",
                pixelOffset: new Cesium.Cartesian2(0, -22),
                eyeOffset: new Cesium.Cartesian3(0, 0, -25),
            }),
        });
    }
}
