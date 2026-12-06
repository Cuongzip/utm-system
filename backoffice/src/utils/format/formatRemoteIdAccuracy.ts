const HORIZONTAL_ACCURACY_LABELS: Record<string, string> = {
    HA10NMPlus: "H ≥ 10 NM",
    HA10NM: "H < 10 NM",
    HA4NM: "H < 4 NM",
    HA2NM: "H < 2 NM",
    HA1NM: "H < 1 NM",
    HA05NM: "H < 0.5 NM",
    HA03NM: "H < 0.3 NM",
    HA01NM: "H < 0.1 NM",
    HA005NM: "H < 0.05 NM",
    HA30m: "H < 30 m",
    HA10m: "H < 10 m",
    HA3m: "H < 3 m",
    HA1m: "H < 1 m",
};

const VERTICAL_ACCURACY_LABELS: Record<string, string> = {
    VA150mPlus: "V ≥ 150 m",
    VA150m: "V < 150 m",
    VA45m: "V < 45 m",
    VA25m: "V < 25 m",
    VA10m: "V < 10 m",
    VA3m: "V < 3 m",
    VA1m: "V < 1 m",
};

const SPEED_ACCURACY_LABELS: Record<string, string> = {
    SA10mpsPlus: "S ≥ 10 m/s",
    SA10mps: "S < 10 m/s",
    SA3mps: "S < 3 m/s",
    SA1mps: "S < 1 m/s",
    SA03mps: "S < 0.3 m/s",
};

function mapAccuracyToken(
    value: string | null | undefined,
    labels: Record<string, string>
): string | null {
    const trimmed = value?.trim();
    if (!trimmed || trimmed.endsWith("Unknown")) {
        return null;
    }
    return labels[trimmed] ?? trimmed;
}

export function formatRemoteIdAccuracy(
    horizontal?: string | null,
    vertical?: string | null,
    speed?: string | null
): string | null {
    const parts = [
        mapAccuracyToken(horizontal, HORIZONTAL_ACCURACY_LABELS),
        mapAccuracyToken(vertical, VERTICAL_ACCURACY_LABELS),
        mapAccuracyToken(speed, SPEED_ACCURACY_LABELS),
    ].filter((part): part is string => Boolean(part));

    return parts.length > 0 ? parts.join(" · ") : null;
}
