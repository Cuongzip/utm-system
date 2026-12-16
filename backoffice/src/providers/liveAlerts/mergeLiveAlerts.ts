import type { useTranslations } from "next-intl";
import type { AppLocale } from "@/i18n";
import {
    ALERT_STATUS,
    CLOSED_INCIDENT_STATUSES,
    INCIDENT_STATUS,
    type AlertVm,
    type EmergencyIncidentVm,
    type FlightStatus,
    type LiveAlertItem,
    type PendingConfirmationVm,
} from "@/types";

export interface LiveAlertsContextValue {
    alerts: LiveAlertItem[];
    activeAlert: LiveAlertItem | null;
    currentIndex: number;
    totalCount: number;
    highestTier: AlertSeverityTier | null;
    tierCounts: AlertTierCounts;
    entityMap: ReadonlyMap<string, string>;
    isOverlayVisible: boolean;
    isOverlayMinimized: boolean;
    isDrawerOpen: boolean;
    acknowledgingId: string | null;
    alertConnected: boolean;
    emergencyConnected: boolean;
    nextAlert: () => void;
    prevAlert: () => void;
    minimizeOverlay: () => void;
    restoreOverlay: () => void;
    setOverlayInteracting: (interacting: boolean) => void;
    openDrawer: () => void;
    closeDrawer: () => void;
    setDrawerOpen: (open: boolean) => void;
    acknowledgeAlert: (id: string) => void;
    dismissAlert: (id: string) => void;
    dismissAll: () => void;
}
import {
    getAlertPriorityRank,
    getAlertSeverityTier,
    isElevatedAlert,
    type AlertSeverityTier,
    type AlertTierCounts,
} from "@/components/alerts/alertUtils";
import {
    isFreshAlert,
    normalizeAlertItem,
    normalizeIncidentItem,
    normalizePendingItem,
    relocalizeLiveItem,
    type AlertLocalizeContext,
} from "./normalizers";

export function mergeLiveAlertsList(params: {
    initialAlerts: readonly AlertVm[];
    initialIncidents: readonly EmergencyIncidentVm[];
    initialPending: readonly PendingConfirmationVm[];
    realtimeMap: ReadonlyMap<string, LiveAlertItem>;
    dismissedIds: ReadonlySet<string>;
    removedIds: ReadonlySet<string>;
    flightStatusMap: ReadonlyMap<string, FlightStatus | undefined>;
    localizeCtx: AlertLocalizeContext;
}): LiveAlertItem[] {
    const {
        initialAlerts,
        initialIncidents,
        initialPending,
        realtimeMap,
        dismissedIds,
        removedIds,
        flightStatusMap,
        localizeCtx,
    } = params;
    const merged = new Map<string, LiveAlertItem>();
    const activeIncidentIds = new Set<string>();

    for (const inc of initialIncidents) {
        if (!inc.id || dismissedIds.has(inc.id) || removedIds.has(inc.id)) continue;
        if (CLOSED_INCIDENT_STATUSES.includes(inc.status)) continue;
        activeIncidentIds.add(inc.id);
        merged.set(inc.id, normalizeIncidentItem(inc, localizeCtx));
    }

    for (const pending of initialPending) {
        const pendingItem = normalizePendingItem(pending, localizeCtx);
        if (
            dismissedIds.has(pendingItem.id) ||
            removedIds.has(pendingItem.id) ||
            activeIncidentIds.has(pendingItem.id)
        ) {
            continue;
        }
        activeIncidentIds.add(pendingItem.id);
        merged.set(pendingItem.id, pendingItem);
    }

    for (const [id, item] of realtimeMap.entries()) {
        if (dismissedIds.has(id) || removedIds.has(id)) continue;
        if (item.source === "emergency") activeIncidentIds.add(id);
    }

    for (const a of initialAlerts) {
        if (!a.id || dismissedIds.has(a.id) || removedIds.has(a.id)) continue;
        if (
            a.status === ALERT_STATUS.RESOLVED ||
            a.status === ALERT_STATUS.DISMISSED ||
            a.status === ALERT_STATUS.ACKNOWLEDGED
        ) {
            continue;
        }
        if (a.incidentId && activeIncidentIds.has(a.incidentId)) continue;
        merged.set(a.id, normalizeAlertItem(a, flightStatusMap, localizeCtx));
    }

    for (const [id, item] of realtimeMap.entries()) {
        if (dismissedIds.has(id) || removedIds.has(id)) continue;
        if (item.source === "alert" && item.raw && typeof item.raw === "object") {
            const linkedIncidentId = (item.raw as AlertVm).incidentId;
            if (linkedIncidentId && activeIncidentIds.has(linkedIncidentId)) continue;
        }
        merged.set(id, relocalizeLiveItem(item, flightStatusMap, localizeCtx));
    }

    return Array.from(merged.values())
        .sort((a, b) => {
            const rankDiff = getAlertPriorityRank(a) - getAlertPriorityRank(b);
            if (rankDiff !== 0) return rankDiff;
            return new Date(b.timestamp).getTime() - new Date(a.timestamp).getTime();
        })
        .slice(0, 50);
}

export function computeAlertTierStats(alerts: readonly LiveAlertItem[]): {
    tierCounts: AlertTierCounts;
    highestTier: AlertSeverityTier | null;
} {
    const tierCounts: AlertTierCounts = { critical: 0, warning: 0, advisory: 0 };
    for (const item of alerts) {
        tierCounts[getAlertSeverityTier(item)] += 1;
    }
    return {
        tierCounts,
        highestTier: alerts.length > 0 ? getAlertSeverityTier(alerts[0]) : null,
    };
}

export function hasFreshElevatedAlert(
    alerts: readonly LiveAlertItem[],
    realtimeMap: ReadonlyMap<string, LiveAlertItem>
): boolean {
    return alerts.some((item) => {
        if (!isElevatedAlert(item)) return false;
        if (realtimeMap.has(item.id)) return true;
        return isFreshAlert(item.timestamp, item.status === INCIDENT_STATUS.PENDING_CONFIRMATION);
    });
}

export function buildAlertLocalizeContext(
    locale: AppLocale,
    entityMap: ReadonlyMap<string, string>,
    t: ReturnType<typeof useTranslations<"alerts">>
): AlertLocalizeContext {
    return {
        locale,
        entityMap,
        fallbackAlertTitle: t("fallbackAlertTitle"),
        fallbackAirspaceAnomaly: t("fallbackAirspaceAnomaly"),
        fallbackEmergencyTitle: t("fallbackEmergencyTitle"),
        formatAlertDetected: (type: string) => t("fallbackAlertDetected", { type }),
        formatFailsafeRequired: (drone: string, action: string) =>
            t("fallbackFailsafeRequired", { drone, action }),
        formatConfirmTitle: (protocol: string) => t("fallbackConfirmTitle", { protocol }),
        formatConfirmMessage: (action: string, drone: string) =>
            t("fallbackConfirmMessage", { action, drone }),
        actionViewFlight: t("actionViewFlight"),
        actionViewDrone: t("actionViewDrone"),
        actionViewConflicts: t("actionViewConflicts"),
        actionConfirmAction: t("actionConfirmAction"),
        actionManageIncident: t("actionManageIncident"),
    };
}
