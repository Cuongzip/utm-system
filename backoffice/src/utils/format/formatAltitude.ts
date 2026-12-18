export function formatAltitude(altitudeMsl?: number | null, fallback = "--"): string {
    if (altitudeMsl === undefined || altitudeMsl === null || !Number.isFinite(altitudeMsl)) {
        return fallback;
    }
    const rounded = Math.round(altitudeMsl * 10) / 10;
    const normalized = Object.is(rounded, -0) ? 0 : rounded;
    return `${normalized} m`;
}
