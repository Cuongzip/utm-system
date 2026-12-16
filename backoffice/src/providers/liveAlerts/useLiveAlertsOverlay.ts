import { useCallback, useEffect, useMemo, useState } from "react";
import { usePathname } from "next/navigation";
import type { LiveAlertItem } from "@/types";
import { computeAlertTierStats, hasFreshElevatedAlert } from "./mergeLiveAlerts";

const TRANSIENT_OVERLAY_MS = 8000;

export function useLiveAlertsOverlayState(
    alerts: readonly LiveAlertItem[],
    realtimeMap: ReadonlyMap<string, LiveAlertItem>
) {
    const pathname = usePathname();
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

    return {
        safeIndex,
        totalCount,
        tierCounts,
        highestTier,
        activeAlert,
        isOverlayVisible,
        isOverlayMinimized,
        isDrawerOpen,
        setCurrentIndex,
        setIsOverlayMinimized,
        setTransientAlertId,
        setIsOverlayInteracting,
        setIsDrawerOpen,
        nextAlert,
        prevAlert,
        minimizeOverlay,
        restoreOverlay,
        openDrawer,
        closeDrawer,
    };
}
