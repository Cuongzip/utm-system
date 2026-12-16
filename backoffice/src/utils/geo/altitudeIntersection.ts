import { AIRSPACE_RESTRICTION, AIRSPACE_ZONE_TYPE } from "@/types";

export interface ZoneAltitudeBounds {
    floorM: number;
    ceilingM: number;
}

export function resolveZoneAltitudeBounds(
    altitudeFloor?: number | null,
    altitudeCeiling?: number | null
): ZoneAltitudeBounds {
    const floorM = altitudeFloor ?? 0;
    const ceilingM =
        altitudeCeiling !== undefined && altitudeCeiling !== null && altitudeCeiling > floorM
            ? altitudeCeiling
            : floorM + 150;
    return { floorM, ceilingM };
}

export function doesSegmentOverlapAltitudeBand(
    altA: number,
    altB: number,
    floorM: number,
    ceilingM: number
): boolean {
    const minSegAlt = Math.min(altA, altB);
    const maxSegAlt = Math.max(altA, altB);
    return maxSegAlt >= floorM && minSegAlt <= ceilingM;
}

export function isZonePermissive(zoneType: string, restriction?: string | null): boolean {
    if (restriction) {
        return restriction === AIRSPACE_RESTRICTION.NO_RESTRICTION;
    }
    const normalizedType = zoneType.toLowerCase();
    return (
        normalizedType === AIRSPACE_ZONE_TYPE.HUB_CORRIDOR ||
        normalizedType === AIRSPACE_ZONE_TYPE.HUB_ZONE ||
        normalizedType === AIRSPACE_ZONE_TYPE.CONTROLLED
    );
}

export interface AltitudePenetrationInput {
    alt0: number;
    alt1: number;
    floorM: number;
    ceilingM: number;
    isPermissiveZone: boolean;
    isHubCorridorWithFloor: boolean;
    startD: number;
    endD: number;
    totalRouteDist: number;
}

export function evaluateAltitudePenetration({
    alt0,
    alt1,
    floorM,
    ceilingM,
    isPermissiveZone,
    isHubCorridorWithFloor,
    startD,
    endD,
    totalRouteDist,
}: AltitudePenetrationInput): boolean {
    const maxSegAlt = Math.max(alt0, alt1);
    const minSegAlt = Math.min(alt0, alt1);
    const isMidCorridorBelowFloor =
        isHubCorridorWithFloor && minSegAlt < floorM && startD > 120 && endD < totalRouteDist - 120;
    return isPermissiveZone
        ? maxSegAlt > ceilingM || isMidCorridorBelowFloor
        : doesSegmentOverlapAltitudeBand(alt0, alt1, floorM, ceilingM);
}
