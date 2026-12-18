import Link from "next/link";
import { useLocale, useTranslations } from "next-intl";
import {
    CollapsibleFormSection,
    ReadoutGrid,
    StatusBadge,
    type ReadoutGridItem,
} from "@/components/ui";
import { formatStatusFallback, translateStatusLabel, type AppLocale } from "@/i18n";
import { isSeraRuleKey, type Conflict } from "@/types";
import { formatAltitude, formatCoordinates, formatDateTime, formatDistance } from "@/utils";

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

interface MetricEntry {
    label: string;
    value: string;
    mono?: boolean;
}

function splitConflictMetrics(
    conflict: Conflict,
    t: ReturnType<typeof useTranslations<"conflicts">>
): {
    primary: MetricEntry[];
    secondary: MetricEntry[];
} {
    const primaryCandidates: MetricEntry[] = [];
    const secondary: MetricEntry[] = [];

    if (conflict.separationDistance != null) {
        const minSep =
            conflict.minSeparationDistance != null
                ? ` / ${formatDistance(conflict.minSeparationDistance)}`
                : "";
        primaryCandidates.push({
            label: t("detail.cpaSeparation"),
            value: `${formatDistance(conflict.separationDistance)}${minSep}`,
            mono: true,
        });
    }
    if (conflict.timeToConflictSec != null && conflict.timeToConflictSec > 0) {
        primaryCandidates.push({
            label: t("detail.timeToConflict"),
            value: `${conflict.timeToConflictSec}s`,
            mono: true,
        });
    }
    if (conflict.altitude != null) {
        primaryCandidates.push({
            label: t("detail.conflictAltitude"),
            value: formatAltitude(conflict.altitude),
            mono: true,
        });
    }
    if (conflict.verticalSeparation != null) {
        primaryCandidates.push({
            label: t("detail.verticalSeparation"),
            value: formatAltitude(conflict.verticalSeparation),
            mono: true,
        });
    }

    const primary = primaryCandidates.slice(0, 3);
    secondary.push(...primaryCandidates.slice(3));

    if (conflict.sumHorizontalPaddingM != null || conflict.sumVerticalPaddingM != null) {
        secondary.push({
            label: t("detail.sumPadding"),
            value: `+${Math.round(conflict.sumHorizontalPaddingM ?? 0)}m / +${Math.round(conflict.sumVerticalPaddingM ?? 0)}m`,
            mono: true,
        });
    }
    if (conflict.daaPersistenceCount != null && conflict.daaPersistenceCount > 0) {
        secondary.push({
            label: t("detail.daaPersistence"),
            value: String(conflict.daaPersistenceCount),
            mono: true,
        });
    }
    if (conflict.location?.latitude != null && conflict.location?.longitude != null) {
        secondary.push({
            label: t("detail.coordinates"),
            value: formatCoordinates({
                latitude: conflict.location.latitude,
                longitude: conflict.location.longitude,
            }),
            mono: true,
        });
    }

    return { primary, secondary };
}

export function ConflictPrimaryMetricsRow({ conflict }: { conflict: Conflict }) {
    const t = useTranslations("conflicts");
    const { primary } = splitConflictMetrics(conflict, t);

    if (primary.length === 0) return null;

    return (
        <dl className="pt-3.5 border-t border-[var(--color-border-subtle)] flex flex-wrap items-center justify-between gap-4">
            {primary.map((m, idx) => (
                <div key={m.label} className="contents">
                    {idx > 0 && (
                        <div
                            className="hidden sm:block h-7 w-px bg-[var(--color-border-subtle)] shrink-0"
                            aria-hidden="true"
                        />
                    )}
                    <div className="min-w-0">
                        <dt className="text-xs font-sans text-[var(--color-text-muted)]">
                            {m.label}
                        </dt>
                        <dd className="font-mono text-sm font-bold text-[var(--color-text-primary)] tabular-nums mt-1 break-words">
                            {m.value}
                        </dd>
                    </div>
                </div>
            ))}
        </dl>
    );
}

interface ConflictTechnicalDetailsSectionProps {
    conflict: Conflict;
    flightMap: ReadonlyMap<string, string>;
    entityMap: ReadonlyMap<string, string>;
    open: boolean;
    onToggle: () => void;
}

export function ConflictTechnicalDetailsSection({
    conflict,
    flightMap,
    entityMap,
    open,
    onToggle,
}: ConflictTechnicalDetailsSectionProps) {
    const locale = useLocale() as AppLocale;
    const t = useTranslations("conflicts");
    const { secondary } = splitConflictMetrics(conflict, t);

    const hasDistinctPeakSeverity = Boolean(
        conflict.maxSeverity && conflict.maxSeverity !== conflict.severity
    );
    const isTwoAircraftGeometry = Boolean(
        conflict.encounterGeometry &&
        conflict.encounterGeometry !== "unknown" &&
        conflict.encounterGeometry !== "airspace_or_single"
    );
    const hasSeraDetails = isTwoAircraftGeometry;
    const hasDetectionAudit = Boolean(conflict.detectionMethod || conflict.detectedAt);

    if (
        secondary.length === 0 &&
        !hasDistinctPeakSeverity &&
        !hasSeraDetails &&
        !hasDetectionAudit
    ) {
        return null;
    }

    const giveWayLabel = formatConflictFlightCode(conflict.giveWayFlightId, flightMap, entityMap);
    const localizedDetectionMethod = conflict.detectionMethod
        ? (translateStatusLabel(conflict.detectionMethod, locale) ??
          formatStatusFallback(conflict.detectionMethod))
        : null;

    const localizedGeometry =
        hasSeraDetails && conflict.encounterGeometry
            ? (translateStatusLabel(conflict.encounterGeometry, locale) ??
              formatStatusFallback(conflict.encounterGeometry))
            : null;

    const items: ReadoutGridItem[] = secondary.map((m) => ({
        key: m.label,
        label: m.label,
        value: m.value,
        mono: m.mono,
    }));

    if (hasDistinctPeakSeverity && conflict.maxSeverity) {
        items.push({
            key: "maxSeverity",
            label: t("detail.maxSeverity"),
            value: <StatusBadge status={conflict.maxSeverity} />,
        });
    }
    if (localizedDetectionMethod) {
        items.push({
            key: "detectionMethod",
            label: t("detail.detectionMethod"),
            value: localizedDetectionMethod,
        });
    }
    if (conflict.detectedAt) {
        items.push({
            key: "detectedAt",
            label: t("detail.detectedAt"),
            value: formatDateTime(conflict.detectedAt),
            mono: true,
        });
    }
    if (localizedGeometry) {
        items.push({
            key: "encounterGeometry",
            label: t("detail.encounterGeometry"),
            value: (
                <span className="inline-flex flex-wrap items-center gap-1.5">
                    <span>{localizedGeometry}</span>
                    {conflict.giveWayFlightId && giveWayLabel && (
                        <>
                            <span className="text-[var(--color-border-strong)]" aria-hidden="true">
                                ·
                            </span>
                            <Link
                                href={`/dashboard/flights/${conflict.giveWayFlightId}`}
                                className="font-mono font-semibold text-[var(--color-text-primary)] hover:underline underline-offset-2 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--color-accent)] rounded-[2px]"
                            >
                                {giveWayLabel}
                            </Link>
                        </>
                    )}
                </span>
            ),
        });
    }
    if (hasSeraDetails && conflict.rightOfWayRule) {
        items.push({
            key: "rightOfWayRule",
            label: t("detail.rightOfWayRule"),
            value: isSeraRuleKey(conflict.rightOfWayRule)
                ? t(`seraRules.${conflict.rightOfWayRule}`)
                : conflict.rightOfWayRule,
            fullWidth: true,
        });
    }

    return (
        <CollapsibleFormSection
            title={t("detail.technicalSection")}
            open={open}
            onToggle={onToggle}
            className="pt-3.5"
            contentClassName="mt-3"
        >
            <ReadoutGrid items={items} />
        </CollapsibleFormSection>
    );
}
