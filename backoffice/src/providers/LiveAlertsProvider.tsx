"use client";

import {
    createContext,
    useCallback,
    useContext,
    useEffect,
    useMemo,
    useRef,
    useState,
    type ReactNode,
} from "react";
import { useMutation, useQueryClient } from "@tanstack/react-query";
import { useTranslations } from "next-intl";
import { toast } from "sonner";
import { useAppLocale } from "@/i18n";
import { QUERY_KEYS, useBffLiveAlertsFeed } from "@/hooks/useQueries";
import { acknowledgeAlert as acknowledgeAlertApi } from "@/generated/safety/api/alerts-monitoring/alerts-monitoring";
import type {
    AlertVm,
    EmergencyIncidentVm,
    FlightStatus,
    LiveAlertItem,
    PendingConfirmationVm,
} from "@/types";
import { getAlertSeverityTier, isElevatedAlert } from "@/components/alerts/alertUtils";
import { buildLiveFeedEntityMap, buildLiveFeedFlightStatusMap } from "./liveAlerts/liveFeedMappers";
import {
    buildAlertLocalizeContext,
    mergeLiveAlertsList,
    type LiveAlertsContextValue,
} from "./liveAlerts/mergeLiveAlerts";
import { useDismissedAlerts } from "./liveAlerts/useDismissedAlerts";
import { useLiveAlertsOverlayState } from "./liveAlerts/useLiveAlertsOverlay";
import { useLiveAlertsRealtime } from "./liveAlerts/useLiveAlertsRealtime";

const EMPTY_ALERTS: AlertVm[] = [];
const EMPTY_INCIDENTS: EmergencyIncidentVm[] = [];
const EMPTY_PENDING: PendingConfirmationVm[] = [];

const LiveAlertsContext = createContext<LiveAlertsContextValue | null>(null);

export function LiveAlertsProvider({ children }: { children: ReactNode }) {
    const t = useTranslations("alerts");
    const locale = useAppLocale();
    const queryClient = useQueryClient();

    const [realtimeMap, setRealtimeMap] = useState<Map<string, LiveAlertItem>>(() => new Map());
    const [removedIds, setRemovedIds] = useState<Set<string>>(() => new Set());
    const overlayResetRef = useRef<{
        onSingle: (id: string) => void;
        onAll: () => void;
        onRealtime: (item: LiveAlertItem) => void;
    }>({
        onSingle: () => {},
        onAll: () => {},
        onRealtime: () => {},
    });

    const handleSingleDismissCleanup = useCallback((id: string) => {
        overlayResetRef.current.onSingle(id);
    }, []);
    const handleAllDismissCleanup = useCallback(() => {
        overlayResetRef.current.onAll();
    }, []);

    const { dismissedIds, dismissedIdsRef, dismissAlert, dismissAllForList } = useDismissedAlerts(
        handleSingleDismissCleanup,
        handleAllDismissCleanup
    );

    const { data: liveFeed } = useBffLiveAlertsFeed();
    const initialAlerts = liveFeed?.alerts ?? EMPTY_ALERTS;
    const initialIncidents = liveFeed?.activeIncidents ?? EMPTY_INCIDENTS;
    const initialPending = liveFeed?.pendingIncidents ?? EMPTY_PENDING;
    const entityMap = useMemo(() => buildLiveFeedEntityMap(liveFeed), [liveFeed]);
    const flightStatusMap = useMemo(() => buildLiveFeedFlightStatusMap(liveFeed), [liveFeed]);

    const flightStatusMapRef =
        useRef<ReadonlyMap<string, FlightStatus | undefined>>(flightStatusMap);
    useEffect(() => {
        flightStatusMapRef.current = flightStatusMap;
    }, [flightStatusMap]);

    const localizeCtx = useMemo(
        () => buildAlertLocalizeContext(locale, entityMap, t),
        [locale, entityMap, t]
    );

    const markRemoved = useCallback((id: string) => {
        setRemovedIds((prev) => new Set(prev).add(id));
        setRealtimeMap((prev) => {
            if (!prev.has(id)) return prev;
            const next = new Map(prev);
            next.delete(id);
            return next;
        });
        overlayResetRef.current.onSingle(id);
    }, []);

    const upsertRealtime = useCallback((normalized: LiveAlertItem) => {
        setRemovedIds((prev) => {
            if (!prev.has(normalized.id)) return prev;
            const next = new Set(prev);
            next.delete(normalized.id);
            return next;
        });
        setRealtimeMap((prev) => new Map(prev).set(normalized.id, normalized));
        overlayResetRef.current.onRealtime(normalized);
    }, []);

    const { alertConnected, emergencyConnected } = useLiveAlertsRealtime({
        dismissedIdsRef,
        flightStatusMapRef,
        onUpsertRealtime: upsertRealtime,
        onMarkRemoved: markRemoved,
    });

    const acknowledgeMutation = useMutation({
        mutationFn: (id: string) => acknowledgeAlertApi(id, {}),
        onSuccess: (_data, id) => {
            markRemoved(id);
            toast.success(t("alertAcknowledged"));
            queryClient.invalidateQueries({ queryKey: QUERY_KEYS.bffAlertsLiveFeed });
            queryClient.invalidateQueries({ queryKey: QUERY_KEYS.alertsActive });
            queryClient.invalidateQueries({ queryKey: QUERY_KEYS.bffDashboardSnapshot });
        },
        meta: { defaultErrorMessage: t("failedToAcknowledge") },
    });

    const alerts = useMemo(
        () =>
            mergeLiveAlertsList({
                initialAlerts,
                initialIncidents,
                initialPending,
                realtimeMap,
                dismissedIds,
                removedIds,
                flightStatusMap,
                localizeCtx,
            }),
        [
            initialAlerts,
            initialIncidents,
            initialPending,
            realtimeMap,
            dismissedIds,
            removedIds,
            flightStatusMap,
            localizeCtx,
        ]
    );

    const overlay = useLiveAlertsOverlayState(alerts, realtimeMap);
    const { setCurrentIndex, setIsOverlayMinimized, setTransientAlertId } = overlay;
    useEffect(() => {
        overlayResetRef.current = {
            onSingle: (id) => {
                setTransientAlertId((prev) => (prev === id ? null : prev));
                setCurrentIndex(0);
            },
            onAll: () => {
                setTransientAlertId(null);
                setCurrentIndex(0);
            },
            onRealtime: (normalized) => {
                if (!isElevatedAlert(normalized)) {
                    return;
                }
                const isCritical = getAlertSeverityTier(normalized) === "critical";
                setIsOverlayMinimized(false);
                if (isCritical) {
                    setCurrentIndex(0);
                }
            },
        };
    }, [setCurrentIndex, setIsOverlayMinimized, setTransientAlertId]);

    const { mutate: acknowledgeMutate } = acknowledgeMutation;
    const acknowledgeAlert = useCallback(
        (id: string) => acknowledgeMutate(id),
        [acknowledgeMutate]
    );
    const dismissAll = useCallback(() => dismissAllForList(alerts), [dismissAllForList, alerts]);
    const acknowledgingId = acknowledgeMutation.isPending
        ? (acknowledgeMutation.variables ?? null)
        : null;

    const value = useMemo<LiveAlertsContextValue>(
        () => ({
            alerts,
            activeAlert: overlay.activeAlert,
            currentIndex: overlay.safeIndex,
            totalCount: overlay.totalCount,
            highestTier: overlay.highestTier,
            tierCounts: overlay.tierCounts,
            entityMap,
            isOverlayVisible: overlay.isOverlayVisible,
            isOverlayMinimized: overlay.isOverlayMinimized,
            isDrawerOpen: overlay.isDrawerOpen,
            acknowledgingId,
            alertConnected,
            emergencyConnected,
            nextAlert: overlay.nextAlert,
            prevAlert: overlay.prevAlert,
            minimizeOverlay: overlay.minimizeOverlay,
            restoreOverlay: overlay.restoreOverlay,
            setOverlayInteracting: overlay.setIsOverlayInteracting,
            openDrawer: overlay.openDrawer,
            closeDrawer: overlay.closeDrawer,
            setDrawerOpen: overlay.setIsDrawerOpen,
            acknowledgeAlert,
            dismissAlert,
            dismissAll,
        }),
        [
            alerts,
            overlay,
            entityMap,
            acknowledgingId,
            alertConnected,
            emergencyConnected,
            acknowledgeAlert,
            dismissAlert,
            dismissAll,
        ]
    );

    return <LiveAlertsContext.Provider value={value}>{children}</LiveAlertsContext.Provider>;
}

export function useLiveAlerts(): LiveAlertsContextValue {
    const context = useContext(LiveAlertsContext);
    if (!context) throw new Error("useLiveAlerts must be used within LiveAlertsProvider");
    return context;
}
