import type { Flight, Hub } from "@/types";
import { ROUTE_STYLE_TOKENS } from "../mapTokens";
import { calculateDistance, isValidGeoPoint } from "@/utils";

export interface FlightHubCoord {
    lat: number;
    lng: number;
    name?: string;
    code?: string;
}

export interface CorridorPoint3D {
    lng: number;
    lat: number;
    alt: number;
}

export interface HeadingArrowSegment {
    from: CorridorPoint3D;
    to: CorridorPoint3D;
}

export type RouteLabelVisibility = "all" | "focused" | "none";
export type FlightRouteStyle = "primary" | "reference";

function formatRoutePt(pt: unknown): string {
    return Array.isArray(pt) ? `${pt[0]},${pt[1]},${pt[2] ?? ""}` : "";
}

export function buildRouteSignature(route: unknown): string {
    if (!route) return "";
    if (typeof route === "string") {
        return `s:${route.length}:${route.slice(0, 24)}:${route.slice(-24)}`;
    }
    if (typeof route === "object" && "coordinates" in route) {
        const coords = (route as { coordinates?: unknown }).coordinates;
        if (Array.isArray(coords)) {
            const len = coords.length;
            if (len === 0) return "a:0";
            let sLng = 0;
            let sLat = 0;
            let sAlt = 0;
            for (let i = 0; i < len; i++) {
                const pt = coords[i];
                if (Array.isArray(pt)) {
                    const lng = Number(pt[0]);
                    const lat = Number(pt[1]);
                    const alt = Number(pt[2]);
                    if (Number.isFinite(lng)) sLng += lng * (i + 1);
                    if (Number.isFinite(lat)) sLat += lat * (i + 1);
                    if (Number.isFinite(alt)) sAlt += alt * (i + 1);
                }
            }
            return `a:${len}:${formatRoutePt(coords[0])}:${formatRoutePt(coords[len - 1])}:${sLng.toFixed(5)}:${sLat.toFixed(5)}:${sAlt.toFixed(2)}`;
        }
    }
    return "o";
}

export function serializeIdSet(ids?: ReadonlySet<string>): string {
    if (!ids || ids.size === 0) return "";
    return Array.from(ids).sort().join(",");
}

export function buildHubCoordMap(hubs?: readonly Hub[]): Map<string, FlightHubCoord> {
    const map = new Map<string, FlightHubCoord>();
    if (!hubs) return map;
    for (const h of hubs) {
        if (h.location?.latitude !== undefined && h.location?.longitude !== undefined) {
            map.set(h.id, {
                lat: h.location.latitude,
                lng: h.location.longitude,
                name: h.name,
                code: h.code,
            });
        }
    }
    return map;
}

export function resolveFlightCorridorCoordinates(
    flight: Flight,
    hubMap: ReadonlyMap<string, FlightHubCoord>
): number[][] {
    let coordinates: number[][] = [];
    let parsedRoute: unknown = flight.plannedRoute;
    if (typeof parsedRoute === "string") {
        try {
            parsedRoute = JSON.parse(parsedRoute);
        } catch {
            parsedRoute = null;
        }
    }
    const plannedRoute =
        parsedRoute && typeof parsedRoute === "object"
            ? (parsedRoute as { coordinates?: unknown })
            : null;

    const dep = flight.departureHubId ? hubMap.get(flight.departureHubId) : null;
    const arr = flight.arrivalHubId ? hubMap.get(flight.arrivalHubId) : null;

    if (plannedRoute?.coordinates && Array.isArray(plannedRoute.coordinates)) {
        const sanitizedCoords = (plannedRoute.coordinates as number[][])
            .filter(
                (pt) =>
                    Array.isArray(pt) &&
                    pt.length >= 2 &&
                    isValidGeoPoint(Number(pt[1]), Number(pt[0]))
            )
            .map((pt) => [...pt]);

        if (sanitizedCoords.length >= 2) {
            coordinates = sanitizedCoords;
            if (
                dep &&
                isValidGeoPoint(dep.lat, dep.lng) &&
                calculateDistance(
                    Number(coordinates[0][1]),
                    Number(coordinates[0][0]),
                    dep.lat,
                    dep.lng
                ) <= 60
            ) {
                coordinates[0] = [dep.lng, dep.lat, coordinates[0][2] ?? 10];
            }
            const lastIdx = coordinates.length - 1;
            if (
                arr &&
                isValidGeoPoint(arr.lat, arr.lng) &&
                calculateDistance(
                    Number(coordinates[lastIdx][1]),
                    Number(coordinates[lastIdx][0]),
                    arr.lat,
                    arr.lng
                ) <= 60
            ) {
                coordinates[lastIdx] = [arr.lng, arr.lat, coordinates[lastIdx][2] ?? 10];
            }
        }
    }

    if (
        coordinates.length < 2 &&
        dep &&
        arr &&
        isValidGeoPoint(dep.lat, dep.lng) &&
        isValidGeoPoint(arr.lat, arr.lng)
    ) {
        coordinates = [
            [dep.lng, dep.lat, 10],
            [arr.lng, arr.lat, 10],
        ];
    }

    return coordinates;
}

export function deduplicateCorridorPoints(
    coordinates: readonly number[][],
    defaultAlt: number,
    is3D: boolean
): CorridorPoint3D[] {
    const parsedPoints: CorridorPoint3D[] = [];
    for (const pt of coordinates) {
        if (!Array.isArray(pt) || pt.length < 2) continue;
        const lng = Number(pt[0]);
        const lat = Number(pt[1]);
        const alt = pt.length >= 3 && typeof pt[2] === "number" ? pt[2] : defaultAlt;
        if (
            Number.isNaN(lng) ||
            Number.isNaN(lat) ||
            lng < -180 ||
            lng > 180 ||
            lat < -90 ||
            lat > 90
        ) {
            continue;
        }
        const prev = parsedPoints[parsedPoints.length - 1];
        const sameHorizontal =
            prev && Math.abs(prev.lng - lng) < 1e-6 && Math.abs(prev.lat - lat) < 1e-6;
        if (!is3D && sameHorizontal) {
            prev.alt = Math.max(prev.alt, alt);
            continue;
        }
        if (is3D && sameHorizontal && Math.abs(prev.alt - alt) < 0.5) {
            continue;
        }
        parsedPoints.push({ lng, lat, alt });
    }
    return parsedPoints;
}

export function resolveCorridorStyle(params: {
    isDimmed: boolean;
    isReference: boolean;
    isSelected: boolean;
    isConflictHighlighted: boolean;
    isForesightTracked: boolean;
}) {
    const planned = ROUTE_STYLE_TOKENS.planned;
    const isFocused = params.isSelected || params.isConflictHighlighted;
    const routeWidth = params.isDimmed
        ? planned.width.dimmed
        : params.isReference
          ? planned.width.default
          : params.isSelected
            ? planned.width.selected
            : params.isConflictHighlighted
              ? planned.width.highlighted
              : params.isForesightTracked
                ? planned.width.foresight
                : planned.width.default;

    const routeAlpha = params.isDimmed
        ? planned.alpha.dimmed
        : params.isReference
          ? planned.alpha.default
          : params.isSelected
            ? planned.alpha.selected
            : params.isConflictHighlighted
              ? planned.alpha.highlighted
              : params.isForesightTracked
                ? planned.alpha.foresight
                : planned.alpha.default;

    const arrowWidth =
        isFocused && !params.isReference
            ? planned.arrowWidth.selected
            : params.isForesightTracked
              ? planned.arrowWidth.foresight
              : planned.arrowWidth.default;

    const arrowAlpha =
        isFocused && !params.isReference
            ? planned.arrowAlpha.selected
            : params.isForesightTracked
              ? planned.arrowAlpha.foresight
              : planned.arrowAlpha.default;

    return { routeWidth, routeAlpha, arrowWidth, arrowAlpha };
}

export function computeHeadingArrowSegment(
    parsedPoints: readonly CorridorPoint3D[],
    is3D: boolean
): HeadingArrowSegment | null {
    const horizontalLegs = parsedPoints
        .slice(0, -1)
        .map((pStart, idx) => ({ pStart, pEnd: parsedPoints[idx + 1] }))
        .filter(
            ({ pStart, pEnd }) =>
                calculateDistance(pStart.lat, pStart.lng, pEnd.lat, pEnd.lng) > 160
        );
    const chosenLeg = horizontalLegs[Math.floor(horizontalLegs.length / 2)] ?? null;
    if (!chosenLeg) return null;
    const { pStart, pEnd } = chosenLeg;
    return {
        from: {
            lng: pStart.lng + (pEnd.lng - pStart.lng) * 0.42,
            lat: pStart.lat + (pEnd.lat - pStart.lat) * 0.42,
            alt: is3D ? pStart.alt + (pEnd.alt - pStart.alt) * 0.42 + 0.5 : 6,
        },
        to: {
            lng: pStart.lng + (pEnd.lng - pStart.lng) * 0.62,
            lat: pStart.lat + (pEnd.lat - pStart.lat) * 0.62,
            alt: is3D ? pStart.alt + (pEnd.alt - pStart.alt) * 0.62 + 0.5 : 6,
        },
    };
}

export function buildFlightsRenderSignature(params: {
    targetFlights: readonly Flight[];
    hubs?: readonly Hub[];
    sceneRevision: number;
    activeOnly: boolean;
    dimUnselected: boolean;
    showRouteLabels: RouteLabelVisibility;
    routeStyle: FlightRouteStyle;
    selectedFlightId?: string | null;
    highlightedFlightIds?: ReadonlySet<string>;
    foresightTrackedIds?: ReadonlySet<string>;
}): string {
    const hubSigMap = new Map<string, string>();
    if (params.hubs) {
        for (const h of params.hubs) {
            if (h.location?.latitude !== undefined && h.location?.longitude !== undefined) {
                hubSigMap.set(h.id, `${h.location.latitude},${h.location.longitude}`);
            }
        }
    }
    const parts: string[] = [
        String(params.sceneRevision),
        params.activeOnly ? "1" : "0",
        params.dimUnselected ? "1" : "0",
        params.showRouteLabels,
        params.routeStyle,
        params.selectedFlightId ?? "",
        serializeIdSet(params.highlightedFlightIds),
        serializeIdSet(params.foresightTrackedIds),
    ];
    for (const f of params.targetFlights) {
        const depSig = f.departureHubId ? (hubSigMap.get(f.departureHubId) ?? "") : "";
        const arrSig = f.arrivalHubId ? (hubSigMap.get(f.arrivalHubId) ?? "") : "";
        parts.push(
            `${f.id}|${f.flightNumber ?? ""}|${f.status ?? ""}|${f.cruisingAltitudeM ?? ""}|${f.departureHubId ?? ""}:${depSig}|${f.arrivalHubId ?? ""}:${arrSig}|${buildRouteSignature(f.plannedRoute)}`
        );
    }
    return parts.join(";");
}
