"use client";

import { useCallback, useEffect, useRef, type MutableRefObject } from "react";
import { useQueryClient } from "@tanstack/react-query";
import { QUERY_KEYS, useStomp, useStompSubscription } from "@/hooks";
import {
    ALERT_STATUS,
    CLOSED_INCIDENT_STATUSES,
    type AlertVm,
    type EmergencyIncidentVm,
    type FlightStatus,
    type LiveAlertItem,
    type PendingConfirmationVm,
} from "@/types";
import { normalizeAlertItem, normalizeIncidentItem, normalizePendingItem } from "./normalizers";

const INVALIDATE_DEBOUNCE_MS = 1_000;

interface UseLiveAlertsRealtimeOptions {
    dismissedIdsRef: MutableRefObject<Set<string>>;
    flightStatusMapRef: MutableRefObject<ReadonlyMap<string, FlightStatus | undefined>>;
    onUpsertRealtime: (item: LiveAlertItem) => void;
    onMarkRemoved: (id: string) => void;
}

export function useLiveAlertsRealtime({
    dismissedIdsRef,
    flightStatusMapRef,
    onUpsertRealtime,
    onMarkRemoved,
}: UseLiveAlertsRealtimeOptions) {
    const queryClient = useQueryClient();
    const { isConnected: alertConnected } = useStomp({ service: "alert" });
    const { isConnected: emergencyConnected } = useStomp({ service: "emergency" });
    const pendingTimersRef = useRef<Map<string, ReturnType<typeof setTimeout>>>(new Map());

    useEffect(() => {
        const timers = pendingTimersRef.current;
        return () => {
            for (const timer of timers.values()) {
                clearTimeout(timer);
            }
            timers.clear();
        };
    }, []);

    const scheduleInvalidate = useCallback(
        (keyId: string, queryKey: readonly unknown[]) => {
            const timers = pendingTimersRef.current;
            if (timers.has(keyId)) return;
            const timer = setTimeout(() => {
                timers.delete(keyId);
                queryClient.invalidateQueries({ queryKey });
            }, INVALIDATE_DEBOUNCE_MS);
            timers.set(keyId, timer);
        },
        [queryClient]
    );

    const handleAlertMessage = useCallback(
        (incoming: AlertVm) => {
            if (!incoming || !incoming.id) return;
            scheduleInvalidate("bffAlertsLiveFeed", QUERY_KEYS.bffAlertsLiveFeed);
            scheduleInvalidate("bffDashboardSnapshot", QUERY_KEYS.bffDashboardSnapshot);
            scheduleInvalidate("alertsActive", QUERY_KEYS.alertsActive);

            if (
                incoming.status === ALERT_STATUS.RESOLVED ||
                incoming.status === ALERT_STATUS.DISMISSED ||
                incoming.status === ALERT_STATUS.ACKNOWLEDGED
            ) {
                onMarkRemoved(incoming.id);
                return;
            }

            if (dismissedIdsRef.current.has(incoming.id)) return;
            onUpsertRealtime(normalizeAlertItem(incoming, flightStatusMapRef.current));
        },
        [scheduleInvalidate, dismissedIdsRef, flightStatusMapRef, onMarkRemoved, onUpsertRealtime]
    );

    const handleEmergencyIncident = useCallback(
        (incoming: EmergencyIncidentVm) => {
            if (!incoming || !incoming.id) return;
            scheduleInvalidate("bffAlertsLiveFeed", QUERY_KEYS.bffAlertsLiveFeed);
            scheduleInvalidate("bffDashboardSnapshot", QUERY_KEYS.bffDashboardSnapshot);
            scheduleInvalidate("emergencyActive", QUERY_KEYS.emergencyActive);
            scheduleInvalidate("emergencyStats", QUERY_KEYS.emergencyStats);
            scheduleInvalidate("emergencyIncidents", QUERY_KEYS.emergencyIncidents());

            if (CLOSED_INCIDENT_STATUSES.includes(incoming.status)) {
                onMarkRemoved(incoming.id);
                return;
            }

            if (dismissedIdsRef.current.has(incoming.id)) return;
            onUpsertRealtime(normalizeIncidentItem(incoming));
        },
        [scheduleInvalidate, dismissedIdsRef, onMarkRemoved, onUpsertRealtime]
    );

    const handleEmergencyPending = useCallback(
        (incoming: PendingConfirmationVm) => {
            if (!incoming) return;
            scheduleInvalidate("bffAlertsLiveFeed", QUERY_KEYS.bffAlertsLiveFeed);
            scheduleInvalidate("emergencyActive", QUERY_KEYS.emergencyActive);
            scheduleInvalidate("emergencyPending", QUERY_KEYS.emergencyPending);

            const normalized = normalizePendingItem(incoming);
            if (dismissedIdsRef.current.has(normalized.id)) return;
            onUpsertRealtime(normalized);
        },
        [scheduleInvalidate, dismissedIdsRef, onUpsertRealtime]
    );

    useStompSubscription<AlertVm>("/topic/alerts/live", handleAlertMessage, true, "alert");
    useStompSubscription<EmergencyIncidentVm>(
        "/topic/emergency/incidents",
        handleEmergencyIncident,
        true,
        "emergency"
    );
    useStompSubscription<PendingConfirmationVm>(
        "/topic/emergency/pending",
        handleEmergencyPending,
        true,
        "emergency"
    );

    return { alertConnected, emergencyConnected };
}
