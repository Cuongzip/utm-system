import { HUB_STATUS, type Hub, type HubDraftPreview, type HubStatus } from "@/types";
import { generateGeodesicCircleRing } from "../cesiumOutlineUtils";

export interface HubStatusPalette {
    icon: string;
    fill: string;
    fillAlpha: number;
    outline: string;
    outlineAlpha: number;
}

export type HubLabelHorizontalAnchor = "center" | "left" | "right";
export type HubLabelVerticalAnchor = "center" | "top" | "bottom";

export interface VertiportHubGeometry {
    hub: Hub;
    lat: number;
    lng: number;
    radiusM: number;
    floorM: number;
    ceilingM: number;
    ringDegrees: number[];
    palette: HubStatusPalette;
    isSelected: boolean;
    coordKey: string;
    stackIndex: number;
    showHubLabel: boolean;
    labelText: string;
    hasNeighbors: boolean;
    horizontalAnchor: HubLabelHorizontalAnchor;
    verticalAnchor: HubLabelVerticalAnchor;
    offsetX: number;
    offsetY: number;
}

export interface VertiportDraftGeometry {
    lat: number;
    lng: number;
    radiusM: number;
    floorM: number;
    ceilingM: number;
    ringDegrees: number[];
    name: string;
    labelText: string;
}

export function getHubStatusPalette(
    status: HubStatus | undefined,
    isSelected: boolean
): HubStatusPalette {
    switch (status) {
        case HUB_STATUS.MAINTENANCE:
            return {
                icon: isSelected ? "#fbbf24" : "#f59e0b",
                fill: "#f59e0b",
                fillAlpha: isSelected ? 0.28 : 0.14,
                outline: isSelected ? "#fcd34d" : "#f59e0b",
                outlineAlpha: isSelected ? 0.95 : 0.72,
            };
        case HUB_STATUS.INACTIVE:
            return {
                icon: isSelected ? "#cbd5e1" : "#94a3b8",
                fill: "#64748b",
                fillAlpha: isSelected ? 0.2 : 0.08,
                outline: isSelected ? "#cbd5e1" : "#94a3b8",
                outlineAlpha: isSelected ? 0.85 : 0.55,
            };
        case HUB_STATUS.ACTIVE:
        default:
            return {
                icon: isSelected ? "#00e5ff" : "#06b6d4",
                fill: "#06b6d4",
                fillAlpha: isSelected ? 0.24 : 0.12,
                outline: isSelected ? "#00e5ff" : "#06b6d4",
                outlineAlpha: isSelected ? 0.95 : 0.7,
            };
    }
}

export function computeVertiportHubGeometries(
    hubs: readonly Hub[],
    selectedHubId: string | null | undefined,
    editingHubId: string | null | undefined,
    hasDraftPreview: boolean
): VertiportHubGeometry[] {
    const coordTotals: Record<string, number> = {};
    const coordHasSelected = new Set<string>();
    const visibleCoords: Array<{ id: string; lat: number; lng: number }> = [];

    for (const h of hubs) {
        if (editingHubId && h.id === editingHubId && hasDraftPreview) continue;
        const hLat = h.location?.latitude;
        const hLng = h.location?.longitude;
        if (hLat === undefined || hLng === undefined) continue;
        const key = `${hLat.toFixed(4)}_${hLng.toFixed(4)}`;
        coordTotals[key] = (coordTotals[key] ?? 0) + 1;
        if (selectedHubId === h.id) coordHasSelected.add(key);
        visibleCoords.push({ id: h.id, lat: hLat, lng: hLng });
    }

    const coordCounter: Record<string, number> = {};
    const geometries: VertiportHubGeometry[] = [];

    for (const hub of hubs) {
        if (editingHubId && hub.id === editingHubId && hasDraftPreview) continue;
        const lat = hub.location?.latitude;
        const lng = hub.location?.longitude;
        if (lat === undefined || lng === undefined) continue;

        const isSelected = selectedHubId === hub.id;
        const radiusM = Math.max(hub.airspaceRadius ?? 1500, 50);
        const floorM = hub.airspaceFloor ?? 0;
        const ceilingM = Math.max(hub.airspaceCeiling ?? 120, floorM + 10);
        const palette = getHubStatusPalette(hub.status, isSelected);

        const coordKey = `${lat.toFixed(4)}_${lng.toFixed(4)}`;
        const stackIndex = coordCounter[coordKey] ?? 0;
        coordCounter[coordKey] = stackIndex + 1;
        const groupCount = coordTotals[coordKey] ?? 1;
        const showHubLabel = isSelected || (!coordHasSelected.has(coordKey) && stackIndex === 0);
        const baseHubCode = hub.code || hub.name || "HUB";
        const labelText = groupCount > 1 ? `${baseHubCode} (+${groupCount - 1})` : baseHubCode;

        const nearbyNeighbors = visibleCoords.filter(
            (other) => other.id !== hub.id && Math.hypot(other.lat - lat, other.lng - lng) < 0.085
        );
        const hasNeighbors = nearbyNeighbors.length > 0;
        let horizontalAnchor: HubLabelHorizontalAnchor = "center";
        let verticalAnchor: HubLabelVerticalAnchor = "top";
        let offsetX = 0;
        let offsetY = isSelected ? 26 : 22;

        if (hasNeighbors) {
            const avgLat =
                nearbyNeighbors.reduce((sum, n) => sum + n.lat, 0) / nearbyNeighbors.length;
            const avgLng =
                nearbyNeighbors.reduce((sum, n) => sum + n.lng, 0) / nearbyNeighbors.length;
            const dx = lng - avgLng;
            const dy = lat - avgLat;
            if (Math.abs(dx) >= Math.abs(dy)) {
                horizontalAnchor = dx >= 0 ? "left" : "right";
                verticalAnchor = "center";
                offsetX = dx >= 0 ? 22 : -22;
                offsetY = dy >= 0 ? -8 : 8;
            } else {
                horizontalAnchor = "center";
                verticalAnchor = dy >= 0 ? "bottom" : "top";
                offsetX = 0;
                offsetY = dy >= 0 ? -24 : 24;
            }
        }

        geometries.push({
            hub,
            lat,
            lng,
            radiusM,
            floorM,
            ceilingM,
            ringDegrees: generateGeodesicCircleRing(lat, lng, radiusM, 64),
            palette,
            isSelected,
            coordKey,
            stackIndex,
            showHubLabel,
            labelText,
            hasNeighbors,
            horizontalAnchor,
            verticalAnchor,
            offsetX,
            offsetY,
        });
    }

    return geometries;
}

export function buildVertiportDraftGeometry(
    draftPreview: HubDraftPreview | null | undefined
): VertiportDraftGeometry | null {
    if (
        !draftPreview ||
        !Number.isFinite(draftPreview.latitude) ||
        !Number.isFinite(draftPreview.longitude) ||
        draftPreview.latitude < -90 ||
        draftPreview.latitude > 90 ||
        draftPreview.longitude < -180 ||
        draftPreview.longitude > 180
    ) {
        return null;
    }
    const radiusM = Math.max(draftPreview.airspaceRadius ?? 1500, 50);
    const floorM = Math.max(draftPreview.airspaceFloor ?? 0, 0);
    const ceilingM = Math.max(draftPreview.airspaceCeiling ?? 120, floorM + 10);
    return {
        lat: draftPreview.latitude,
        lng: draftPreview.longitude,
        radiusM,
        floorM,
        ceilingM,
        ringDegrees: generateGeodesicCircleRing(
            draftPreview.latitude,
            draftPreview.longitude,
            radiusM,
            64
        ),
        name: draftPreview.name || "Draft Hub",
        labelText: draftPreview.code?.trim() || draftPreview.name?.trim() || "NEW HUB",
    };
}
