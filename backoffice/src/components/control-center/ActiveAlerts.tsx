"use client";

import { memo, useMemo } from "react";
import { useLocale, useTranslations } from "next-intl";
import { Check, ShieldCheck } from "lucide-react";
import { ChamferCard, ChamferButton, StatusBadge, EmptyState, Skeleton } from "@/components/ui";
import { useBffLiveAlertsFeed, QUERY_KEYS } from "@/hooks";
import { buildLiveFeedEntityMap } from "@/providers/liveAlerts/liveFeedMappers";
import { acknowledgeAlert } from "@/generated/safety/api/alerts-monitoring/alerts-monitoring";
import { useMutation, useQueryClient } from "@tanstack/react-query";
import { toast } from "sonner";
import { cn } from "@/lib";
import { formatTime, localizeAlertTypeTitle, localizeServerText } from "@/utils";
import type { AppLocale } from "@/i18n";
import { ALERT_SEVERITY, ALERT_STATUS, type AlertVm } from "@/types";

const EMPTY_ALERTS: AlertVm[] = [];

interface ActiveAlertsProps {
    fixedHeight?: boolean;
    className?: string;
}

export const ActiveAlerts = memo(function ActiveAlerts({
    fixedHeight = true,
    className,
}: ActiveAlertsProps) {
    const t = useTranslations("controlCenter");
    const ta = useTranslations("alerts");
    const tc = useTranslations("common");
    const locale = useLocale() as AppLocale;
    const queryClient = useQueryClient();
    const { data: liveFeed, isLoading } = useBffLiveAlertsFeed();
    const alerts = liveFeed?.alerts ?? EMPTY_ALERTS;
    const entityMap = useMemo(() => buildLiveFeedEntityMap(liveFeed), [liveFeed]);

    const acknowledgeMutation = useMutation({
        mutationFn: (alertId: string) => acknowledgeAlert(alertId, {}),
        onSuccess: () => {
            toast.success(ta("alertAcknowledged"));
            queryClient.invalidateQueries({ queryKey: QUERY_KEYS.bffAlertsLiveFeed });
            queryClient.invalidateQueries({ queryKey: QUERY_KEYS.alertsActive });
            queryClient.invalidateQueries({ queryKey: QUERY_KEYS.bffDashboardSnapshot });
        },
        meta: { defaultErrorMessage: ta("failedToAcknowledge") },
    });

    const sortedAlerts = useMemo(() => {
        return [...alerts]
            .filter(
                (a) => a.status !== ALERT_STATUS.RESOLVED && a.status !== ALERT_STATUS.DISMISSED
            )
            .sort((a, b) => {
                const ackA = a.status === ALERT_STATUS.ACKNOWLEDGED ? 1 : 0;
                const ackB = b.status === ALERT_STATUS.ACKNOWLEDGED ? 1 : 0;
                if (ackA !== ackB) return ackA - ackB;
                const timeA = new Date(a.createdOn || 0).getTime();
                const timeB = new Date(b.createdOn || 0).getTime();
                return timeB - timeA;
            });
    }, [alerts]);

    const unacknowledgedCount = useMemo(
        () => sortedAlerts.filter((a) => a.status !== ALERT_STATUS.ACKNOWLEDGED).length,
        [sortedAlerts]
    );
    const totalCount = sortedAlerts.length;

    const headerBadge =
        unacknowledgedCount > 0
            ? { status: "alert" as const, label: t("unackCount", { count: unacknowledgedCount }) }
            : totalCount > 0
              ? { status: ALERT_STATUS.ACKNOWLEDGED, label: t("ackedCount", { count: totalCount }) }
              : { status: "nominal" as const, label: undefined };

    return (
        <ChamferCard
            size={fixedHeight ? "lg" : "md"}
            className={cn("w-full", fixedHeight && "h-[272px]", className)}
        >
            <div className="h-11 px-4 border-b border-[var(--color-border-subtle)] flex items-center justify-between gap-3 shrink-0">
                <h2 className="text-xs font-sans font-bold text-[var(--color-text-primary)] tracking-wide uppercase truncate">
                    {t("activeAlerts")}
                </h2>
                <StatusBadge status={headerBadge.status} label={headerBadge.label} />
            </div>

            <div
                className={cn(
                    "overflow-y-auto utm-scroll overscroll-contain divide-y divide-[var(--color-border-subtle)] flex-1 mr-0.5 my-0.5",
                    fixedHeight ? "max-h-[224px]" : "max-h-[420px]"
                )}
            >
                {isLoading ? (
                    <div
                        role="status"
                        aria-busy="true"
                        aria-label={t("loadingAlerts")}
                        className="divide-y divide-[var(--color-border-subtle)]"
                    >
                        {Array.from({ length: 3 }).map((_, idx) => (
                            <div
                                key={idx}
                                className="px-4 py-3 flex items-center justify-between gap-3"
                            >
                                <div className="flex flex-col gap-1.5 flex-1">
                                    <Skeleton className="h-3.5 w-32" />
                                    <Skeleton className="h-3 w-4/5" />
                                </div>
                                <Skeleton className="h-6 w-12" />
                            </div>
                        ))}
                        <span className="sr-only">{t("loadingAlerts")}</span>
                    </div>
                ) : sortedAlerts.length === 0 ? (
                    <EmptyState
                        compact
                        icon={ShieldCheck}
                        title={t("noActiveAlerts")}
                        description={ta("noActiveAlertsDesc")}
                        className="py-8"
                    />
                ) : (
                    sortedAlerts.map((alert) => {
                        const isAcknowledged = alert.status === ALERT_STATUS.ACKNOWLEDGED;
                        const rawTypeKey = (alert.alertType || "ALERT").trim().toUpperCase();
                        const displayType = localizeAlertTypeTitle(rawTypeKey, locale);
                        const cleanMsg =
                            localizeServerText(alert.message, locale, {
                                entityMap,
                                data: alert.detailsJson,
                            }) || t("anomalyDetected");

                        return (
                            <div
                                key={alert.id}
                                className={cn(
                                    "px-4 py-3 flex flex-col gap-1.5",
                                    isAcknowledged && "bg-[var(--color-surface-subtle)]/65"
                                )}
                            >
                                <div className="flex items-center justify-between gap-2 min-w-0">
                                    <div className="flex items-center gap-2 min-w-0">
                                        <h3 className="text-xs font-bold font-sans text-[var(--color-text-primary)] truncate">
                                            {displayType}
                                        </h3>
                                        <StatusBadge
                                            status={alert.severity || ALERT_SEVERITY.MEDIUM}
                                            className="shrink-0"
                                        />
                                    </div>
                                    <span className="text-[11px] text-[var(--color-text-muted)] font-mono tabular-nums shrink-0">
                                        {alert.createdOn ? formatTime(alert.createdOn) : tc("now")}
                                    </span>
                                </div>

                                <div className="flex items-end justify-between gap-3">
                                    <p
                                        className="text-xs text-[var(--color-text-secondary)] leading-relaxed line-clamp-2 min-w-0 flex-1"
                                        title={cleanMsg}
                                    >
                                        {cleanMsg}
                                    </p>

                                    <div className="min-w-[76px] flex justify-end shrink-0">
                                        {isAcknowledged ? (
                                            <span className="inline-flex items-center gap-1 text-[11px] font-sans font-medium text-[var(--color-text-muted)] whitespace-nowrap">
                                                <Check className="w-3 h-3" aria-hidden="true" />
                                                <span>{t("acked")}</span>
                                            </span>
                                        ) : (
                                            <ChamferButton
                                                variant="dark"
                                                size="xs"
                                                clip="xs"
                                                disabled={acknowledgeMutation.isPending}
                                                onClick={() => acknowledgeMutation.mutate(alert.id)}
                                                className="font-sans text-[11px] font-semibold px-3"
                                            >
                                                {t("ack")}
                                            </ChamferButton>
                                        )}
                                    </div>
                                </div>
                            </div>
                        );
                    })
                )}
            </div>
        </ChamferCard>
    );
});
