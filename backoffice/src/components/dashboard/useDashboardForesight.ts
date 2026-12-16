import { useState, useEffect, useRef, useMemo, useCallback } from "react";
import { useTranslations } from "next-intl";
import { useMutation, useQueryClient } from "@tanstack/react-query";
import { toast } from "sonner";
import { useForesightPrediction } from "@/hooks";
import { QUERY_KEYS } from "@/hooks/useQueryKeys";
import { setAutoResolveConfig } from "@/generated/safety/api/4d-foresight-deconfliction/4d-foresight-deconfliction";
import {
    resetDemo,
    startDemo,
} from "@/generated/simulation/api/4d-foresight-demo/4d-foresight-demo";
import {
    SCHEDULED_MANEUVER_STATUS,
    type ForesightPredictedConflict,
    type ForesightPrediction,
} from "@/types";
import {
    collectForesightDroneBounds,
    isRegionalPoint,
    type CameraFocusRequest,
} from "./DashboardMapCameraControllers";

export function useDashboardForesight(onEnsureTrafficVisible: () => void) {
    const t = useTranslations("dashboard");
    const tf = useTranslations("foresight");
    const queryClient = useQueryClient();

    const [foresightOpen, setForesightOpen] = useState(false);
    const [horizonSec, setHorizonSec] = useState(300);
    const [frameIndex, setFrameIndex] = useState(0);
    const [isPlaying, setIsPlaying] = useState(false);
    const [selectedConflictId, setSelectedConflictId] = useState<string | null>(null);
    const [dismissedConflictId, setDismissedConflictId] = useState<string | null>(null);
    const [rawIsResolved, setRawIsResolved] = useState(false);
    const [dismissedAutoResolvedId, setDismissedAutoResolvedId] = useState<string | null>(null);
    const [rawSimulatedPrediction, setRawSimulatedPrediction] =
        useState<ForesightPrediction | null>(null);
    const [rawPreviewIndex, setRawPreviewIndex] = useState<number | null>(null);
    const [rawPreviewTargetObjectId, setRawPreviewTargetObjectId] = useState<string | null>(null);
    const [previewOriginAutoId, setPreviewOriginAutoId] = useState<string | null>(null);
    const [focusRequest, setFocusRequest] = useState<CameraFocusRequest | null>(null);

    const focusSeqRef = useRef(0);
    const pendingDemoFitRef = useRef(false);
    const lastSeenAutoResolutionIdRef = useRef<string | null>(null);
    const demoFollowUpTimerRef = useRef<ReturnType<typeof setTimeout> | null>(null);

    const clearDemoFollowUpTimer = useCallback(() => {
        if (demoFollowUpTimerRef.current !== null) {
            clearTimeout(demoFollowUpTimerRef.current);
            demoFollowUpTimerRef.current = null;
        }
    }, []);

    useEffect(() => clearDemoFollowUpTimer, [clearDemoFollowUpTimer]);

    const {
        data: foresightData,
        isFetching: foresightLoading,
        refetch: refetchForesight,
    } = useForesightPrediction(horizonSec, 10, foresightOpen);

    const currentAutoEventId = foresightData?.lastAutoResolution?.id ?? null;
    const simulatedPrediction =
        rawSimulatedPrediction !== null && previewOriginAutoId === currentAutoEventId
            ? rawSimulatedPrediction
            : null;
    const activePreviewIndex = simulatedPrediction !== null ? rawPreviewIndex : null;
    const activePreviewTargetObjectId =
        simulatedPrediction !== null ? rawPreviewTargetObjectId : null;
    const isResolved =
        rawIsResolved ||
        (currentAutoEventId !== null &&
            currentAutoEventId !== dismissedAutoResolvedId &&
            (foresightData?.predictedConflicts?.length ?? 0) === 0);

    const activeForesight = simulatedPrediction ?? foresightData ?? null;
    const totalFrames = activeForesight?.frames?.length ?? 0;

    const foresightTrackedIds = useMemo(() => {
        if (!foresightOpen || !activeForesight?.objects) return undefined;
        const ids = new Set<string>();
        for (const obj of activeForesight.objects) {
            if (obj.id && obj.id.startsWith("flight:")) ids.add(obj.id.slice("flight:".length));
        }
        return ids;
    }, [foresightOpen, activeForesight]);

    const selectedConflict: ForesightPredictedConflict | null = useMemo(() => {
        const list = foresightData?.predictedConflicts ?? [];
        if (list.length === 0) return null;
        if (selectedConflictId) {
            const explicit = list.find((c) => c.id === selectedConflictId);
            if (explicit) return explicit;
        }
        const first = list[0];
        if (first && first.id && first.id === dismissedConflictId) return null;
        return first ?? null;
    }, [foresightData?.predictedConflicts, selectedConflictId, dismissedConflictId]);

    useEffect(() => {
        if (!pendingDemoFitRef.current || !foresightData) return;
        const pts = collectForesightDroneBounds(foresightData);
        if (pts.length >= 2) {
            pendingDemoFitRef.current = false;
            focusSeqRef.current += 1;
            setFocusRequest({ kind: "bounds", seq: focusSeqRef.current, points: pts });
        }
    }, [foresightData]);

    const jumpTimelineAndFocusCpa = useCallback(
        (conflict: ForesightPredictedConflict) => {
            setIsPlaying(false);
            const frames = (simulatedPrediction ?? foresightData)?.frames ?? [];
            if (frames.length > 0 && typeof conflict.timeToConflictSec === "number") {
                let bestIdx = 0;
                let bestDiff = Number.POSITIVE_INFINITY;
                frames.forEach((fr, idx) => {
                    const diff = Math.abs((fr.tOffsetSec ?? 0) - conflict.timeToConflictSec!);
                    if (diff < bestDiff) {
                        bestDiff = diff;
                        bestIdx = idx;
                    }
                });
                setFrameIndex(bestIdx);
            }
            if (
                typeof conflict.location?.lat === "number" &&
                typeof conflict.location?.lon === "number" &&
                isRegionalPoint(conflict.location.lat, conflict.location.lon)
            ) {
                focusSeqRef.current += 1;
                setFocusRequest({
                    kind: "cpa",
                    seq: focusSeqRef.current,
                    lat: conflict.location.lat,
                    lng: conflict.location.lon,
                    altitudeM: conflict.altitudeM ?? 100,
                });
            }
        },
        [simulatedPrediction, foresightData]
    );

    const handleEntityClick = useCallback(
        (entityId: string) => {
            if (!entityId.startsWith("foresight-conflict-")) return;
            const rawId = entityId.slice("foresight-conflict-".length);
            const list = foresightData?.predictedConflicts ?? [];
            const matched = list.find((c) => c.id === rawId) ?? list[0];
            if (matched) {
                setDismissedConflictId(null);
                setSelectedConflictId(matched.id ?? null);
                jumpTimelineAndFocusCpa(matched);
            }
        },
        [foresightData?.predictedConflicts, jumpTimelineAndFocusCpa]
    );

    const clearPreviewSimulation = useCallback(() => {
        setRawSimulatedPrediction(null);
        setRawPreviewIndex(null);
        setRawPreviewTargetObjectId(null);
        setPreviewOriginAutoId(null);
    }, []);

    const resetForesightUiState = useCallback(() => {
        clearDemoFollowUpTimer();
        clearPreviewSimulation();
        setRawIsResolved(false);
        setSelectedConflictId(null);
        setDismissedConflictId(null);
    }, [clearDemoFollowUpTimer, clearPreviewSimulation]);

    const refreshLiveOperationalState = useCallback(async () => {
        const keys = [
            QUERY_KEYS.bffDashboardSnapshot,
            QUERY_KEYS.bffAlertsLiveFeed,
            QUERY_KEYS.flights,
            QUERY_KEYS.drones,
            QUERY_KEYS.conflicts,
            QUERY_KEYS.alertsActive,
            ["emergency"],
            QUERY_KEYS.simulation,
            ["telemetry", "flight"],
            ["intelligence", "foresight"],
        ];
        await Promise.all(keys.map((queryKey) => queryClient.invalidateQueries({ queryKey })));
    }, [queryClient]);

    const autoResolveMutation = useMutation({
        mutationFn: (enabled: boolean) => setAutoResolveConfig({ enabled }),
        meta: { defaultErrorMessage: tf("autoConfigFailed") },
        onSuccess: (cfg) => {
            queryClient.setQueryData<ForesightPrediction | undefined>(
                QUERY_KEYS.foresightPredict(horizonSec, 10),
                (prev) => (prev ? { ...prev, autoResolveEnabled: cfg.enabled } : prev)
            );
            void refetchForesight();
            toast.info(cfg.enabled ? tf("autoEnabledToast") : tf("autoDisabledToast"));
        },
    });

    useEffect(() => {
        const autoEvent = foresightData?.lastAutoResolution;
        if (!foresightOpen || !autoEvent?.id) return;
        if (lastSeenAutoResolutionIdRef.current === autoEvent.id) return;
        lastSeenAutoResolutionIdRef.current = autoEvent.id;

        const executedMs = autoEvent.executedAt ? Date.parse(autoEvent.executedAt) : Number.NaN;
        if (!Number.isFinite(executedMs) || Date.now() - executedMs > 30_000) return;

        toast.success(
            tf("autoResolvedToast", {
                flight: autoEvent.targetFlightLabel || "UAV",
                label: autoEvent.label || autoEvent.kind || "",
            })
        );
        void refreshLiveOperationalState();
    }, [foresightOpen, foresightData?.lastAutoResolution, refreshLiveOperationalState, tf]);

    const runDemoMutation = useMutation({
        mutationFn: () => startDemo(),
        meta: { defaultErrorMessage: tf("demoStartFailed") },
        onSuccess: async () => {
            onEnsureTrafficVisible();
            resetForesightUiState();
            lastSeenAutoResolutionIdRef.current = null;
            setDismissedAutoResolvedId(currentAutoEventId);
            setFrameIndex(0);
            pendingDemoFitRef.current = true;
            await refreshLiveOperationalState();
            const fresh = await refetchForesight();
            const pts = collectForesightDroneBounds(fresh.data);
            if (pendingDemoFitRef.current && pts.length >= 2) {
                pendingDemoFitRef.current = false;
                focusSeqRef.current += 1;
                setFocusRequest({ kind: "bounds", seq: focusSeqRef.current, points: pts });
            }
            toast.success(tf("demoStartedToast"));
            demoFollowUpTimerRef.current = setTimeout(() => {
                demoFollowUpTimerRef.current = null;
                void refreshLiveOperationalState();
                void refetchForesight();
            }, 1600);
        },
    });

    const resetDemoMutation = useMutation({
        mutationFn: () => resetDemo(),
        meta: { defaultErrorMessage: tf("demoResetFailed") },
        onSuccess: async () => {
            resetForesightUiState();
            pendingDemoFitRef.current = false;
            lastSeenAutoResolutionIdRef.current = null;
            setIsPlaying(false);
            setDismissedAutoResolvedId(currentAutoEventId);
            setFrameIndex(0);
            await refreshLiveOperationalState();
            await refetchForesight();
            toast.info(tf("demoResetToast"));
        },
    });

    useEffect(() => {
        if (!isPlaying || !foresightOpen || totalFrames <= 1) return;
        const timer = setInterval(() => {
            setFrameIndex((prev) => (prev + 1 >= totalFrames ? 0 : prev + 1));
        }, 700);
        return () => clearInterval(timer);
    }, [isPlaying, foresightOpen, totalFrames]);

    const handleToggleForesight = useCallback(() => {
        if (foresightOpen) {
            resetForesightUiState();
            pendingDemoFitRef.current = false;
            setIsPlaying(false);
        }
        setDismissedAutoResolvedId(currentAutoEventId);
        setForesightOpen((prev) => !prev);
    }, [foresightOpen, resetForesightUiState, currentAutoEventId]);

    const handlePreviewSimulated = useCallback(
        (sim: ForesightPrediction, optionIdx: number, targetObjectId: string | null) => {
            setRawSimulatedPrediction(sim);
            setRawPreviewIndex(optionIdx);
            setRawPreviewTargetObjectId(targetObjectId);
            setPreviewOriginAutoId(currentAutoEventId);
            toast.success(
                t("resolutionPreviewToast", { count: sim.predictedConflicts?.length ?? 0 })
            );
        },
        [currentAutoEventId, t]
    );

    const handleAppliedResolution = useCallback(
        (updated: ForesightPrediction) => {
            clearPreviewSimulation();
            setFrameIndex(0);
            queryClient.setQueryData(QUERY_KEYS.foresightPredict(horizonSec, 10), updated);
            const cleared = (updated.predictedConflicts?.length ?? 0) === 0;
            setRawIsResolved(cleared);
            if (cleared) {
                setSelectedConflictId(null);
                const scheduled = updated.scheduledManeuvers?.[0];
                if (scheduled?.status === SCHEDULED_MANEUVER_STATUS.ARMED) {
                    toast.success(
                        tf("director.appliedArmedToast", {
                            flight: scheduled.objectLabel ?? scheduled.objectId ?? "UAV",
                            alt: Math.round(scheduled.targetAltitudeM ?? 0),
                            sec: Math.max(0, Math.round(scheduled.activatesInSec ?? 0)),
                        })
                    );
                } else if ((scheduled?.kind ?? "").toLowerCase() === "speed") {
                    toast.success(
                        tf("director.appliedSpeedToast", {
                            flight: scheduled?.objectLabel ?? scheduled?.objectId ?? "UAV",
                            speed: Math.round(scheduled?.targetSpeedMps ?? 0),
                            cruise: Math.round(
                                scheduled?.returnCruiseSpeedMps ?? scheduled?.targetSpeedMps ?? 0
                            ),
                        })
                    );
                } else {
                    toast.success(tf("director.appliedResolvedToast"));
                }
            } else {
                setSelectedConflictId(updated.predictedConflicts?.[0]?.id ?? null);
            }
            void refreshLiveOperationalState();
        },
        [clearPreviewSimulation, queryClient, horizonSec, tf, refreshLiveOperationalState]
    );

    const handleSelectConflict = useCallback(
        (conflict: ForesightPredictedConflict | null) => {
            if (conflict) {
                setDismissedConflictId(null);
                setSelectedConflictId(conflict.id ?? null);
                jumpTimelineAndFocusCpa(conflict);
            } else {
                if (selectedConflict?.id) setDismissedConflictId(selectedConflict.id);
                setSelectedConflictId(null);
            }
        },
        [jumpTimelineAndFocusCpa, selectedConflict]
    );

    const handleDismissDirector = useCallback(() => {
        clearPreviewSimulation();
        if (selectedConflict?.id) setDismissedConflictId(selectedConflict.id);
        setSelectedConflictId(null);
    }, [clearPreviewSimulation, selectedConflict]);

    const handleHorizonChange = useCallback(
        (h: number) => {
            setHorizonSec(h);
            setFrameIndex(0);
            setRawIsResolved(false);
            setDismissedAutoResolvedId(currentAutoEventId);
            clearPreviewSimulation();
        },
        [currentAutoEventId, clearPreviewSimulation]
    );

    return {
        foresightOpen,
        horizonSec,
        frameIndex,
        setFrameIndex,
        isPlaying,
        togglePlay: () => setIsPlaying((p) => !p),
        foresightData: foresightData ?? null,
        foresightLoading,
        simulatedPrediction,
        activePreviewIndex,
        activePreviewTargetObjectId,
        isResolved,
        foresightTrackedIds,
        selectedConflict,
        focusRequest,
        handleEntityClick,
        handleToggleForesight,
        handleHorizonChange,
        handlePreviewSimulated,
        clearPreviewSimulation,
        handleAppliedResolution,
        handleSelectConflict,
        handleDismissDirector,
        jumpTimelineAndFocusCpa,
        toggleAutoResolve: () =>
            autoResolveMutation.mutate(!(foresightData?.autoResolveEnabled ?? true)),
        isUpdatingAutoResolve: autoResolveMutation.isPending,
        runDemo: () => runDemoMutation.mutate(),
        resetDemo: () => resetDemoMutation.mutate(),
        isRunningDemo: runDemoMutation.isPending,
        isResettingDemo: resetDemoMutation.isPending,
    };
}
