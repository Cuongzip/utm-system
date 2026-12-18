import { useTranslations } from "next-intl";
import { StatusBadge } from "@/components/ui";
import { CONFORMANCE_STATUS, type Flight, type FlightConformance } from "@/types";
import { formatDateTime } from "@/utils";

export function FlightAuthorizationSummary({ flight }: { flight: Flight }) {
    const t = useTranslations("flights");
    if (!flight.authorizationUuid && !flight.activationDeadline) return null;

    return (
        <dl className="space-y-2 text-xs font-sans">
            {flight.authorizationUuid && (
                <div className="flex items-baseline justify-between gap-4 min-w-0">
                    <dt className="text-[var(--color-text-muted)] shrink-0">
                        {t("details.authorizationUuidLabel")}
                    </dt>
                    <dd
                        className="font-mono text-[var(--color-text-primary)] truncate"
                        title={flight.authorizationUuid}
                    >
                        {flight.authorizationUuid}
                    </dd>
                </div>
            )}
            {flight.activationDeadline && (
                <div className="flex items-baseline justify-between gap-4">
                    <dt className="text-[var(--color-text-muted)] shrink-0">
                        {t("details.activationWindowLabel")}
                    </dt>
                    <dd className="font-mono text-[var(--color-text-primary)] tabular-nums">
                        {formatDateTime(flight.activationDeadline)}
                    </dd>
                </div>
            )}
            {flight.activationConfirmedAt && (
                <div className="flex items-baseline justify-between gap-4">
                    <dt className="text-[var(--color-text-muted)] shrink-0">
                        {t("details.activationConfirmedLabel")}
                    </dt>
                    <dd className="font-mono text-[var(--color-text-primary)] tabular-nums">
                        {formatDateTime(flight.activationConfirmedAt)}
                    </dd>
                </div>
            )}
        </dl>
    );
}

export function FlightConformanceCard({
    conformance,
    fallbackLateralLimit,
    fallbackVerticalLimit,
}: {
    conformance?: FlightConformance | null;
    fallbackLateralLimit: number;
    fallbackVerticalLimit: number;
}) {
    const t = useTranslations("flights");
    if (!conformance?.status || conformance.status === CONFORMANCE_STATUS.UNKNOWN) return null;

    const lateralErr = conformance.crossTrackErrorM;
    const lateralLimit = conformance.corridorRadiusM ?? fallbackLateralLimit;
    const verticalErr = conformance.verticalErrorM;
    const verticalLimit = conformance.altitudeBufferM ?? fallbackVerticalLimit;

    return (
        <section className="flex items-center justify-between gap-3 text-xs">
            <div className="min-w-0">
                <div className="flex flex-wrap items-baseline gap-1.5">
                    <span className="font-sans text-[var(--color-text-muted)]">
                        {t("details.corridor4d")}
                    </span>
                    {conformance.conformanceRatePct != null && (
                        <>
                            <span className="text-[var(--color-text-muted)]" aria-hidden="true">
                                ·
                            </span>
                            <span className="font-mono font-semibold text-[var(--color-text-primary)] tabular-nums">
                                SLA {conformance.conformanceRatePct.toFixed(0)}%
                            </span>
                        </>
                    )}
                </div>
                {(lateralErr != null || verticalErr != null) && (
                    <span className="text-[11px] font-sans text-[var(--color-text-muted)] mt-0.5 block tabular-nums truncate">
                        {t("details.corridorMetrics", {
                            lat: (lateralErr ?? 0).toFixed(1),
                            latLimit: lateralLimit,
                            vert: (verticalErr ?? 0).toFixed(1),
                            vertLimit: verticalLimit,
                        })}
                    </span>
                )}
            </div>
            <span className="shrink-0">
                <StatusBadge status={conformance.status} />
            </span>
        </section>
    );
}
