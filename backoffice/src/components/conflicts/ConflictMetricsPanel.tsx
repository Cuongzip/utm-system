import Link from "next/link";
import { useTranslations } from "next-intl";
import { StatusBadge } from "@/components/ui";
import { isSeraRuleKey, type Conflict } from "@/types";
import { formatAltitude, formatCoordinates, formatDistance } from "@/utils";

export function formatConflictFlightCode(
    flightId: string | undefined,
    flightMap: ReadonlyMap<string, string>,
    entityMap: ReadonlyMap<string, string>
): string | null {
    if (!flightId) return null;
    return (
        flightMap.get(flightId) ||
        entityMap.get(flightId) ||
        `FLT-${flightId.slice(0, 8).toUpperCase()}`
    );
}

interface ConflictMetricsPanelProps {
    conflict: Conflict;
    flightMap: ReadonlyMap<string, string>;
    entityMap: ReadonlyMap<string, string>;
}

export function ConflictMetricsPanel({
    conflict,
    flightMap,
    entityMap,
}: ConflictMetricsPanelProps) {
    const t = useTranslations("conflicts");
    const coordsText =
        conflict.location?.latitude != null && conflict.location?.longitude != null
            ? formatCoordinates({
                  latitude: conflict.location.latitude,
                  longitude: conflict.location.longitude,
              })
            : null;

    const metrics: Array<{ label: string; value: string }> = [];
    if (conflict.separationDistance != null) {
        const minSep =
            conflict.minSeparationDistance != null
                ? ` / ${formatDistance(conflict.minSeparationDistance)}`
                : "";
        metrics.push({
            label: t("detail.cpaSeparation"),
            value: `${formatDistance(conflict.separationDistance)}${minSep}`,
        });
    }
    if (conflict.verticalSeparation != null) {
        metrics.push({
            label: t("detail.verticalSeparation"),
            value: formatAltitude(conflict.verticalSeparation),
        });
    }
    if (conflict.timeToConflictSec != null && conflict.timeToConflictSec > 0) {
        metrics.push({
            label: t("detail.timeToConflict"),
            value: `${conflict.timeToConflictSec}s`,
        });
    }
    if (conflict.sumHorizontalPaddingM != null || conflict.sumVerticalPaddingM != null) {
        metrics.push({
            label: t("detail.sumPadding"),
            value: `+${Math.round(conflict.sumHorizontalPaddingM ?? 0)}m / +${Math.round(conflict.sumVerticalPaddingM ?? 0)}m`,
        });
    }
    if (conflict.daaPersistenceCount != null && conflict.daaPersistenceCount > 0) {
        metrics.push({
            label: t("detail.daaPersistence"),
            value: String(conflict.daaPersistenceCount),
        });
    }
    if (conflict.altitude != null) {
        metrics.push({
            label: t("detail.conflictAltitude"),
            value: formatAltitude(conflict.altitude),
        });
    }
    if (coordsText) {
        metrics.push({ label: t("detail.coordinates"), value: coordsText });
    }

    const isTwoAircraftGeometry = Boolean(
        conflict.encounterGeometry &&
        conflict.encounterGeometry !== "unknown" &&
        conflict.encounterGeometry !== "airspace_or_single"
    );
    const hasSeraDetails = Boolean(
        isTwoAircraftGeometry || conflict.giveWayFlightId || conflict.rightOfWayRule
    );
    const giveWayLabel = formatConflictFlightCode(conflict.giveWayFlightId, flightMap, entityMap);

    return (
        <>
            {(metrics.length > 0 ||
                (conflict.maxSeverity && conflict.maxSeverity !== conflict.severity)) && (
                <dl className="grid grid-cols-2 sm:grid-cols-3 gap-x-4 gap-y-2.5 rounded-md border border-[var(--color-border-default)] bg-white px-3.5 py-3">
                    {metrics.map((m) => (
                        <div key={m.label} className="min-w-0">
                            <dt className="text-[11px] font-sans font-medium text-[var(--color-text-muted)]">
                                {m.label}
                            </dt>
                            <dd className="font-mono text-xs font-semibold text-[var(--color-text-primary)] tabular-nums mt-0.5 break-words">
                                {m.value}
                            </dd>
                        </div>
                    ))}
                    {conflict.maxSeverity && conflict.maxSeverity !== conflict.severity && (
                        <div className="min-w-0">
                            <dt className="text-[11px] font-sans font-medium text-[var(--color-text-muted)]">
                                {t("detail.maxSeverity")}
                            </dt>
                            <dd className="mt-1">
                                <StatusBadge status={conflict.maxSeverity} />
                            </dd>
                        </div>
                    )}
                </dl>
            )}

            {hasSeraDetails && (
                <div className="rounded-md border border-[var(--color-border-default)] bg-white px-3.5 py-3 space-y-2">
                    <h4 className="font-sans text-[11px] font-bold uppercase tracking-wider text-[var(--color-text-primary)]">
                        {t("detail.seraHeading")}
                    </h4>
                    <dl className="grid grid-cols-1 sm:grid-cols-2 gap-x-4 gap-y-2 text-xs font-sans">
                        {isTwoAircraftGeometry && conflict.encounterGeometry && (
                            <div>
                                <dt className="text-[11px] text-[var(--color-text-muted)]">
                                    {t("detail.encounterGeometry")}
                                </dt>
                                <dd className="mt-0.5">
                                    <StatusBadge status={conflict.encounterGeometry} />
                                </dd>
                            </div>
                        )}
                        {conflict.giveWayFlightId && giveWayLabel && (
                            <div>
                                <dt className="text-[11px] text-[var(--color-text-muted)]">
                                    {t("detail.giveWayFlight")}
                                </dt>
                                <dd className="mt-0.5">
                                    <Link
                                        href={`/dashboard/flights/${conflict.giveWayFlightId}`}
                                        className="font-mono font-semibold text-[var(--color-text-primary)] hover:underline underline-offset-2 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--color-accent)] rounded"
                                    >
                                        {giveWayLabel}
                                    </Link>
                                </dd>
                            </div>
                        )}
                        {conflict.rightOfWayRule && (
                            <div className="sm:col-span-2">
                                <dt className="text-[11px] text-[var(--color-text-muted)]">
                                    {t("detail.rightOfWayRule")}
                                </dt>
                                <dd className="text-[var(--color-text-primary)] font-medium mt-0.5 break-words">
                                    {isSeraRuleKey(conflict.rightOfWayRule)
                                        ? t(`seraRules.${conflict.rightOfWayRule}`)
                                        : conflict.rightOfWayRule}
                                </dd>
                            </div>
                        )}
                    </dl>
                </div>
            )}
        </>
    );
}
