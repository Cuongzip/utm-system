export const MAP_TOKENS = {
    colors: {
        flightStatus: {
            active: "#10b981",
            in_flight: "#10b981",
            authorized: "#00a3bf",
            scheduled: "#00a3bf",
            planned: "#00a3bf",
            completed: "#94a3b8",
            cancelled: "#ef4444",
            aborted: "#ef4444",
            warning: "#f59e0b",
        },
        airspace: {
            no_fly_zone: "#ef4444",
            prohibited: "#dc2626",
            emergency_exclusion: "#f43f5e",
            restricted: "#f59e0b",
            temporary_restriction: "#fb923c",
            warning: "#eab308",
            controlled: "#3b82f6",
            hub_corridor: "#06b6d4",
            hub_zone: "#14b8a6",
        },
    },
} as const;

// Canonical ICAO / U-space trajectory visual grammar shared across CesiumJS layers and legends.
export const ROUTE_STYLE_TOKENS = {
    planned: {
        color: "#38bdf8",
        dashLength: 20,
        dashPattern: 0xfff0,
        width: { selected: 3.0, highlighted: 3.0, default: 2.6, foresight: 2.4, dimmed: 1.8 },
        alpha: { selected: 0.92, highlighted: 0.92, default: 0.82, foresight: 0.65, dimmed: 0.36 },
        arrowWidth: { selected: 8.5, default: 7.5, foresight: 7.0 },
        arrowAlpha: { selected: 0.92, default: 0.85, foresight: 0.72 },
        curtainAlpha: 0.06,
    },
    actual: {
        liveColor: "#10b981",
        liveOutlineColor: "#052e16",
        alertColor: "#ef4444",
        alertOutlineColor: "#450a0a",
        replayColor: "#f59e0b",
        replayOutlineColor: "#1c1917",
        width: { selected: 4.0, default: 3.6, dimmed: 2.0, replay: 3.6 },
        alpha: { selected: 0.98, default: 0.95, dimmed: 0.32, replay: 0.96 },
        outlineWidth: 1.4,
        outlineAlpha: 0.86,
        dimmedOutlineAlpha: 0.25,
        elevationOffsetM: 0.5,
        flatHeightM: 6.5,
    },
    forecast: {
        fallbackColor: "#22d3ee",
        gapColor: "#020617",
        gapAlpha: 0.82,
        dashLength: 14,
        dashPattern: 0xe0e0,
        width: 3.2,
        alpha: 0.96,
        elevationOffsetM: 1.2,
        flatHeightM: 7.5,
        tickIntervalSec: 30,
        tickMaxSec: 180,
        tickPixelSize: 6,
        tickOutlineColor: "#020617",
        tickOutlineWidth: 1.5,
    },
    cpa: {
        color: "#f43f5e",
        outlineColor: "#020617",
        width: 5.0,
        alpha: 0.98,
        outlineWidth: 2.0,
        outlineAlpha: 0.92,
        elevationOffsetM: 2.2,
        flatHeightM: 8.5,
        bufferRadiusM: 150,
        bufferFillAlpha: 0.14,
        bufferRingColor: "#fb7185",
        bufferRingWidth: 2.0,
        bufferRingAlpha: 0.85,
    },
    preview: {
        color: "#a3e635",
        outlineColor: "#1a2e05",
        width: 3.8,
        alpha: 0.98,
        outlineWidth: 1.4,
        outlineAlpha: 0.88,
        baselineColor: "#94a3b8",
        baselineWidth: 1.8,
        baselineAlpha: 0.45,
        baselineDashLength: 8,
        baselineDashPattern: 0xaaaa,
    },
    goto: {
        color: "#f59e0b",
        width: 2.6,
        alpha: 0.92,
        dashLength: 12,
        dashPattern: 0xf0f0,
    },
    replayRemaining: {
        color: "#fbbf24",
        width: 1.8,
        alpha: 0.38,
        dashLength: 8,
        dashPattern: 0xaaaa,
    },
    editor: {
        color: "#06b6d4",
        outlineColor: "#071328",
        arrowColor: "#38bdf8",
        width: 3.6,
        outlineWidth: 1.2,
        curtainAlpha: 0.12,
    },
} as const;

const HAZARD_PERMISSIVE_ZONE_TYPES = new Set(["controlled", "hub_corridor", "hub_zone"]);

export function getAirspaceZoneColor(
    zoneType?: string | null,
    restriction?: string | null
): string {
    const normalizedRestriction = restriction?.trim().toLowerCase();
    const normalizedZoneType = zoneType?.trim().toLowerCase();

    if (normalizedRestriction === "prohibited") {
        return MAP_TOKENS.colors.airspace.prohibited;
    }
    if (normalizedRestriction === "conditional") {
        return "#d97706";
    }
    if (
        normalizedRestriction === "req_authorisation" &&
        normalizedZoneType &&
        HAZARD_PERMISSIVE_ZONE_TYPES.has(normalizedZoneType)
    ) {
        return MAP_TOKENS.colors.airspace.restricted;
    }

    if (!normalizedZoneType) return MAP_TOKENS.colors.airspace.warning;
    const normalized = normalizedZoneType as keyof typeof MAP_TOKENS.colors.airspace;
    return MAP_TOKENS.colors.airspace[normalized] ?? "#64748b";
}
