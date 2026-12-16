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
import { usePathname } from "next/navigation";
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
import { isElevatedAlert } from "@/components/alerts/alertUtils";
import { buildLiveFeedEntityMap, buildLiveFeedFlightStatusMap } from "./liveAlerts/liveFeedMappers";
import {
    buildAlertLocalizeContext,
    computeAlertTierStats,
    hasFreshElevatedAlert,
    mergeLiveAlertsList,
    type LiveAlertsContextValue,
} from "./liveAlerts/mergeLiveAlerts";
import { useDismissedAlerts } from "./liveAlerts/useDismissedAlerts";
import { useLiveAlertsRealtime } from "./liveAlerts/useLiveAlertsRealtime";

const TRANSIENT_OVERLAY_MS = 8000;
const EMPTY_ALERTS: AlertVm[] = [];
const EMPTY_INCIDENTS: EmergencyIncidentVm[] = [];
const EMPTY_PENDING: PendingConfirmationVm[] = [];

const LiveAlertsContext = createContext<LiveAlertsContextValue | null>(null);

export function LiveAlertsProvider({ children }: { children: ReactNode }) {
    const t = useTranslations("alerts");
    const pathname = usePathname();
    const locale = useAppLocale();
    const queryClient = useQueryClient();

    const [realtimeMap, setRealtimeMap] = useState<Map<string, LiveAlertItem>>(() => new Map());
    const [removedIds, setRemovedIds] = useState<Set<string>>(() => new Set());
    const [currentIndex, setCurrentIndex] = useState(0);
    const [isOverlayMinimized, setIsOverlayMinimized] = useState(false);
    const [isOverlayPinned, setIsOverlayPinned] = useState(false);
    const [transientAlertId, setTransientAlertId] = useState<string | null>(null);
    const [isOverlayInteracting, setIsOverlayInteracting] = useState(false);
    const [isDrawerOpen, setIsDrawerOpen] = useState(false);
    const [prevPathname, setPrevPathname] = useState(pathname);

    if (prevPathname !== pathname) {
        setPrevPathname(pathname);
        if (isDrawerOpen) setIsDrawerOpen(false);
    }

    const handleSingleDismissCleanup = useCallback((id: string) => {
        setTransientAlertId((prev) => (prev === id ? null : prev));
        setCurrentIndex(0);
    }, []);
    const handleAllDismissCleanup = useCallback(() => {
        setTransientAlertId(null);
        setCurrentIndex(0);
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
        setTransientAlertId((prev) => (prev === id ? null : prev));
    }, []);

    const upsertRealtime = useCallback((normalized: LiveAlertItem) => {
        setRemovedIds((prev) => {
            if (!prev.has(normalized.id)) return prev;
            const next = new Set(prev);
            next.delete(normalized.id);
            return next;
        });
        setRealtimeMap((prev) => new Map(prev).set(normalized.id, normalized));
        setIsOverlayMinimized(false);
        setCurrentIndex(0);
        if (!isElevatedAlert(normalized)) setTransientAlertId(normalized.id);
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

    useEffect(() => {
        if (!transientAlertId || isOverlayInteracting) return;
        const timer = window.setTimeout(() => setTransientAlertId(null), TRANSIENT_OVERLAY_MS);
        return () => window.clearTimeout(timer);
    }, [transientAlertId, isOverlayInteracting]);

    const totalCount = alerts.length;
    const { tierCounts, highestTier } = useMemo(() => computeAlertTierStats(alerts), [alerts]);
    const hasFreshElevated = useMemo(
        () => hasFreshElevatedAlert(alerts, realtimeMap),
        [alerts, realtimeMap]
    );
    const hasActiveTransient = Boolean(
        transientAlertId && alerts.some((a) => a.id === transientAlertId)
    );
    const isOverlayVisible =
        totalCount > 0 &&
        !isOverlayMinimized &&
        (hasFreshElevated || isOverlayPinned || hasActiveTransient);
    const safeIndex = totalCount === 0 || currentIndex >= totalCount ? 0 : currentIndex;

    const activeAlert = useMemo(() => {
        if (totalCount === 0) return null;
        if (!hasFreshElevated && !isOverlayPinned && transientAlertId) {
            const found = alerts.find((a) => a.id === transientAlertId);
            if (found) return found;
        }
        return alerts[safeIndex] ?? null;
    }, [alerts, totalCount, hasFreshElevated, isOverlayPinned, transientAlertId, safeIndex]);

    const nextAlert = useCallback(() => {
        if (totalCount > 1) setCurrentIndex((prev) => (prev + 1) % totalCount);
    }, [totalCount]);
    const prevAlert = useCallback(() => {
        if (totalCount > 1) setCurrentIndex((prev) => (prev - 1 + totalCount) % totalCount);
    }, [totalCount]);
    const minimizeOverlay = useCallback(() => {
        setIsOverlayMinimized(true);
        setIsOverlayPinned(false);
        setTransientAlertId(null);
    }, []);
    const restoreOverlay = useCallback(() => {
        setIsOverlayMinimized(false);
        setIsOverlayPinned(true);
        setIsDrawerOpen(false);
        setCurrentIndex(0);
    }, []);
    const openDrawer = useCallback(() => setIsDrawerOpen(true), []);
    const closeDrawer = useCallback(() => setIsDrawerOpen(false), []);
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
            activeAlert,
            currentIndex: safeIndex,
            totalCount,
            highestTier,
            tierCounts,
            entityMap,
            isOverlayVisible,
            isOverlayMinimized,
            isDrawerOpen,
            acknowledgingId,
            alertConnected,
            emergencyConnected,
            nextAlert,
            prevAlert,
            minimizeOverlay,
            restoreOverlay,
            setOverlayInteracting: setIsOverlayInteracting,
            openDrawer,
            closeDrawer,
            setDrawerOpen: setIsDrawerOpen,
            acknowledgeAlert,
            dismissAlert,
            dismissAll,
        }),
        [
            alerts,
            activeAlert,
            safeIndex,
            totalCount,
            highestTier,
            tierCounts,
            entityMap,
            isOverlayVisible,
            isOverlayMinimized,
            isDrawerOpen,
            acknowledgingId,
            alertConnected,
            emergencyConnected,
            nextAlert,
            prevAlert,
            minimizeOverlay,
            restoreOverlay,
            openDrawer,
            closeDrawer,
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
