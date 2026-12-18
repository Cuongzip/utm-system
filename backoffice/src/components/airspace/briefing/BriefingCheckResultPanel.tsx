import { useLocale, useTranslations } from "next-intl";
import {
    StatusBadge,
    Table,
    TableHeader,
    TableBody,
    TableRow,
    TableHead,
    TableCell,
} from "@/components/ui";
import { translateStatusLabel, type AppLocale } from "@/i18n";
import { formatCoordinates, formatAltitude, formatNullable } from "@/utils";
import {
    AIRSPACE_REASONS,
    AIRSPACE_ZONE_TYPES,
    DEFAULT_AIRSPACE_ZONE_TYPE,
    DEFAULT_VERTICAL_REFERENCE,
    type AirspaceReason,
    type AirspaceZoneType,
    type CheckPathResult,
} from "@/types";

const isKnownReason = (value: string): value is AirspaceReason =>
    (AIRSPACE_REASONS as readonly string[]).includes(value);

const isKnownZoneType = (value: string): value is AirspaceZoneType =>
    (AIRSPACE_ZONE_TYPES as readonly string[]).includes(value);

interface BriefingCheckResultPanelProps {
    checkResult: CheckPathResult;
}

export function BriefingCheckResultPanel({ checkResult }: BriefingCheckResultPanelProps) {
    const locale = useLocale() as AppLocale;
    const t = useTranslations("airspace");

    const resolveZoneTypeBadge = (zoneType?: string | null) => {
        const effective = zoneType ?? DEFAULT_AIRSPACE_ZONE_TYPE;
        if (translateStatusLabel(effective, locale)) return undefined;
        if (effective === "hub_zone") return t("zoneTypeBadges.hub_zone");
        if (effective === "temporary_restriction") return t("zoneTypeBadges.temporary_restriction");
        return undefined;
    };

    const resolveReasonLabel = (zoneReason?: string | null) => {
        if (!zoneReason) return null;
        return isKnownReason(zoneReason) ? t(`reasons.${zoneReason}`) : zoneReason;
    };

    const violations = checkResult.violations || [];
    const isSafe = checkResult.safe === true && violations.length === 0;

    return (
        <div className="pt-3.5 border-t border-[var(--color-border-subtle)] flex flex-col gap-3">
            {isSafe ? (
                <div className="space-y-1">
                    <div className="flex items-center justify-between gap-3">
                        <span className="text-[13px] font-sans font-semibold text-[var(--color-text-primary)]">
                            {t("briefing.routeClearTitle")}
                        </span>
                        <StatusBadge status="go" label={t("briefing.clearBadge")} />
                    </div>
                    <p className="text-xs font-sans text-[var(--color-text-secondary)] leading-relaxed">
                        {t("briefing.routeClearDesc")}
                    </p>
                </div>
            ) : (
                <>
                    <div className="space-y-1">
                        <div className="flex items-center justify-between gap-3">
                            <span className="text-[13px] font-sans font-semibold text-[var(--color-text-primary)]">
                                {violations.length === 1
                                    ? t("briefing.routeCompromisedSingle")
                                    : t("briefing.routeCompromisedPlural", {
                                          count: violations.length,
                                      })}
                            </span>
                            <StatusBadge status="no_go" label={t("briefing.conflictBadge")} />
                        </div>
                        <p className="text-xs font-sans text-[var(--color-text-secondary)] leading-relaxed">
                            {t("briefing.routeCompromisedDesc")}
                        </p>
                    </div>

                    <div className="border-t border-[var(--color-border-subtle)] max-h-48 overflow-y-auto utm-scroll">
                        <Table fixed={false}>
                            <TableHeader className="sticky top-0 z-10">
                                <TableRow>
                                    <TableHead className="pl-0 pr-3 py-2.5">
                                        {t("briefing.colZoneName")}
                                    </TableHead>
                                    <TableHead className="px-3 py-2.5">
                                        {t("briefing.colRestriction")}
                                    </TableHead>
                                    <TableHead className="pl-3 pr-0 py-2.5">
                                        {t("briefing.colConflictCoord")}
                                    </TableHead>
                                </TableRow>
                            </TableHeader>
                            <TableBody>
                                {violations.map((v, i) => (
                                    <TableRow key={`${v.zoneId || "violation"}-${i}`}>
                                        <TableCell
                                            bold
                                            darkText
                                            className="pl-0 pr-3 py-2.5 text-xs"
                                        >
                                            <div className="min-w-0 space-y-0.5">
                                                <span className="block truncate">
                                                    {formatNullable(
                                                        v.name ?? v.zoneId,
                                                        undefined,
                                                        t("briefing.unnamedZone")
                                                    )}
                                                </span>
                                                {v.zoneReason && (
                                                    <span className="block text-[11px] font-normal text-[var(--color-text-muted)]">
                                                        {resolveReasonLabel(v.zoneReason)}
                                                    </span>
                                                )}
                                            </div>
                                        </TableCell>
                                        <TableCell className="px-3 py-2.5 text-xs">
                                            <div className="space-y-0.5">
                                                <StatusBadge
                                                    status={
                                                        v.restriction ??
                                                        v.zoneType ??
                                                        DEFAULT_AIRSPACE_ZONE_TYPE
                                                    }
                                                    label={resolveZoneTypeBadge(
                                                        v.restriction ?? v.zoneType
                                                    )}
                                                />
                                                {v.restriction && v.zoneType && (
                                                    <span className="block text-[11px] text-[var(--color-text-muted)]">
                                                        {isKnownZoneType(v.zoneType)
                                                            ? t(`zoneTypes.${v.zoneType}`)
                                                            : v.zoneType}
                                                    </span>
                                                )}
                                            </div>
                                        </TableCell>
                                        <TableCell mono className="pl-3 pr-0 py-2.5 text-xs">
                                            {formatNullable(
                                                v.conflictPoint,
                                                (pt) =>
                                                    `${formatCoordinates({ latitude: pt.lat, longitude: pt.lon }, 4)} (${formatAltitude(pt.alt !== undefined ? Math.round(pt.alt * 10) / 10 : undefined)} ${v.verticalReference ?? DEFAULT_VERTICAL_REFERENCE})`
                                            )}
                                        </TableCell>
                                    </TableRow>
                                ))}
                            </TableBody>
                        </Table>
                    </div>
                </>
            )}
        </div>
    );
}
