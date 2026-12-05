"use client";

import { useState, useEffect, useRef, useMemo, useCallback } from "react";
import { useTranslations } from "next-intl";
import { useMutation, useQueryClient } from "@tanstack/react-query";
import { RotateCcw } from "lucide-react";
import {
    TacticalMapContainer,
    FlightsLayer,
    HubsLayer,
    AirspaceLayer,
    LiveTelemetryLayer,
    AdsbLayer,
    ForesightLayer,
    MapTrajectoryLegend,
    buildFlightColorMap,
    useCesium,
    getCesium,
    fitCameraToBounds,
    TACTICAL_3D_PITCH_DEG,
} from "@/components/map";
import { ForesightControls, AirTrafficDirectorPanel } from "@/components/foresight";
import { useAdsbAircraft, useForesightPrediction } from "@/hooks";
import { QUERY_KEYS } from "@/hooks/useQueryKeys";
import { intelligenceService } from "@/services";
import { cn } from "@/lib";
import {
    AIRSPACE_ZONE_STATUS,
    HUB_STATUS,
    SCHEDULED_MANEUVER_STATUS,
    type Flight,
    type Hub,
    type AirspaceZone,
    type TelemetryRecord,
    type ForesightPrediction,
    type ForesightPredictedConflict,
} from "@/types";
import { toast } from "sonner";
import { isValidGeoPoint } from "@/utils";

interface DashboardTacticalMapProps {
    activeFlights: Flight[];
    hubs: Hub[];
    airspaceZones: AirspaceZone[];
    telemetryMap: Record<string, TelemetryRecord>;
    trailHistoryMap?: Record<string, TelemetryRecord[]>;
}

type CameraFocusRequest =
    | { kind: "cpa"; seq: number; lat: number; lng: number; altitudeM: number }
    | { kind: "bounds"; seq: number; points: { lat: number; lng: number }[] };

function isRegionalPoint(lat: number, lng: number): boolean {
    return isValidGeoPoint(lat, lng) && lat >= 8 && lat <= 24 && lng >= 100 && lng <= 112;
}

function collectForesightDroneBounds(
    prediction: ForesightPrediction | null | undefined
): { lat: number; lng: number }[] {
    if (!prediction) return [];
    const droneIds = new Set<string>();
    for (const obj of prediction.objects ?? []) {
        if (obj.id && obj.kind !== "manned") {
            droneIds.add(obj.id);
        }
    }
    const pts: { lat: number; lng: number }[] = [];
    for (const frame of prediction.frames ?? []) {
        for (const pt of frame.objects ?? []) {
            if (
                pt.id &&
                droneIds.has(pt.id) &&
                typeof pt.lat === "number" &&
                typeof pt.lon === "number" &&
                isRegionalPoint(pt.lat, pt.lon)
            ) {
                pts.push({ lat: pt.lat, lng: pt.lon });
            }
        }
    }
    for (const c of prediction.predictedConflicts ?? []) {
        if (
            typeof c.location?.lat === "number" &&
            typeof c.location?.lon === "number" &&
            isRegionalPoint(c.location.lat, c.location.lon)
        ) {
            pts.push({ lat: c.location.lat, lng: c.location.lon });
        }
    }
    return pts;
}

function PerspectiveResetHandler({
    hubs,
    activeFlights,
    trigger,
}: {
    hubs: Hub[];
    activeFlights: Flight[];
    trigger: number;
}) {
    const { viewer, isLoaded } = useCesium();
    const hasInitialFitRef = useRef(false);
    const lastTriggerRef = useRef(0);

    useEffect(() => {
        if (!viewer || !isLoaded) return;
        const isExplicitReset = trigger !== lastTriggerRef.current;
        if (!isExplicitReset && hasInitialFitRef.current) return;
        lastTriggerRef.current = trigger;

        const flightPoints = activeFlights.flatMap((f) => {
            const route = f.plannedRoute;
            if (
                route &&
                typeof route === "object" &&
                "coordinates" in route &&
                Array.isArray((route as { coordinates?: unknown }).coordinates)
            ) {
                return ((route as { coordinates: number[][] }).coordinates ?? [])
                    .filter((pt) => Array.isArray(pt) && pt.length >= 2)
                    .map((pt) => ({ lng: Number(pt[0]), lat: Number(pt[1]) }))
                    .filter((pt) => isRegionalPoint(pt.lat, pt.lng));
            }
            return [];
        });

        const hubPoints = hubs.flatMap((h) =>
            h.location &&
            h.location.latitude !== undefined &&
            h.location.longitude !== undefined &&
            isRegionalPoint(h.location.latitude, h.location.longitude)
                ? [{ lat: h.location.latitude, lng: h.location.longitude }]
                : []
        );

        const points = flightPoints.length > 0 ? [...flightPoints, ...hubPoints] : hubPoints;
        if (points.length > 0 || isExplicitReset) {
            hasInitialFitRef.current = true;
            fitCameraToBounds(viewer, points.length ? points : [{ lat: 10.7769, lng: 106.7009 }], {
                animate: isExplicitReset,
                duration: 1.0,
                minHeight: 2500,
                maxHeight: 80000,
            });
        }
    }, [viewer, isLoaded, trigger, hubs, activeFlights]);

    return null;
}

function ForesightCameraFocusHandler({ request }: { request: CameraFocusRequest | null }) {
    const { viewer, isLoaded } = useCesium();
    const lastSeqRef = useRef<number>(0);

    useEffect(() => {
        if (!viewer || !isLoaded || viewer.isDestroyed() || !request) return;
        if (request.seq === lastSeqRef.current) return;
        lastSeqRef.current = request.seq;

        if (request.kind === "bounds") {
            if (request.points.length > 0) {
                fitCameraToBounds(viewer, request.points, {
                    animate: true,
                    duration: 1.0,
                    minHeight: 2200,
                    maxHeight: 16000,
                });
            }
            return;
        }

        let cancelled = false;
        async function flyToCpaTarget(lat: number, lng: number, altitudeM: number) {
            const Cesium = await getCesium();
            if (cancelled || !viewer || viewer.isDestroyed()) return;

            const target = Cesium.Cartesian3.fromDegrees(lng, lat, altitudeM);
            const sphere = new Cesium.BoundingSphere(target, 80);
            const is3D = viewer.scene.mode === Cesium.SceneMode.SCENE3D;
            const currentPitchDeg = Cesium.Math.toDegrees(viewer.camera.pitch);
            const pitchRad = is3D
                ? Cesium.Math.toRadians(
                      currentPitchDeg > -78 ? currentPitchDeg : TACTICAL_3D_PITCH_DEG
                  )
                : Cesium.Math.toRadians(-89);

            viewer.camera.flyToBoundingSphere(sphere, {
                offset: new Cesium.HeadingPitchRange(viewer.camera.heading, pitchRad, 1500),
                duration: 0.85,
                complete: () => {
                    if (!viewer.isDestroyed()) viewer.scene.requestRender();
                },
            });
            viewer.scene.requestRender();
        }

        void flyToCpaTarget(request.lat, request.lng, request.altitudeM);

        return () => {
            cancelled = true;
        };
    }, [viewer, isLoaded, request]);

    return null;
}

const EMPTY_FLIGHTS: Flight[] = [];
const EMPTY_HUBS: Hub[] = [];
const EMPTY_ZONES: AirspaceZone[] = [];
const EMPTY_TELEMETRY_MAP: Record<string, TelemetryRecord> = {};
const EMPTY_TRAIL_HISTORY_MAP: Record<string, TelemetryRecord[]> = {};

export function DashboardTacticalMap({
    activeFlights = EMPTY_FLIGHTS,
    hubs = EMPTY_HUBS,
    airspaceZones = EMPTY_ZONES,
    telemetryMap = EMPTY_TELEMETRY_MAP,
    trailHistoryMap = EMPTY_TRAIL_HISTORY_MAP,
}: DashboardTacticalMapProps) {
    const t = useTranslations("dashboard");
    const tc = useTranslations("controlCenter");
    const tf = useTranslations("foresight");
    const queryClient = useQueryClient();
    const [filterTraffic, setFilterTraffic] = useState(true);
    const [filterAirspace, setFilterAirspace] = useState(true);
    const [filterHubs, setFilterHubs] = useState(true);
    const [filterAdsb, setFilterAdsb] = useState(false);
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
    const [resetTrigger, setResetTrigger] = useState(0);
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

    const activeHubs = useMemo(
        () => hubs.filter((h) => (h.status || "").toLowerCase() !== HUB_STATUS.INACTIVE),
        [hubs]
    );

    const activeZones = useMemo(
        () => airspaceZones.filter((z) => z.status === AIRSPACE_ZONE_STATUS.ACTIVE),
        [airspaceZones]
    );

    const { data: adsbData } = useAdsbAircraft(filterAdsb, 15000);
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

    const flightColorMap = useMemo(
        () => buildFlightColorMap(activeFlights, foresightData?.predictedConflicts),
        [activeFlights, foresightData?.predictedConflicts]
    );

    const foresightTrackedIds = useMemo(() => {
        if (!foresightOpen || !activeForesight?.objects) {
            return undefined;
        }
        const ids = new Set<string>();
        for (const obj of activeForesight.objects) {
            if (obj.id && obj.id.startsWith("flight:")) {
                ids.add(obj.id.slice("flight:".length));
            }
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
        if (first && first.id && first.id === dismissedConflictId) {
            return null;
        }
        return first ?? null;
    }, [foresightData?.predictedConflicts, selectedConflictId, dismissedConflictId]);

    useEffect(() => {
        if (!pendingDemoFitRef.current || !foresightData) return;
        const pts = collectForesightDroneBounds(foresightData);
        if (pts.length >= 2) {
            pendingDemoFitRef.current = false;
            focusSeqRef.current += 1;
            setFocusRequest({
                kind: "bounds",
                seq: focusSeqRef.current,
                points: pts,
            });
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

    const refreshLiveOperationalState = useCallback(async () => {
        await Promise.all([
            queryClient.invalidateQueries({ queryKey: QUERY_KEYS.flights }),
            queryClient.invalidateQueries({ queryKey: QUERY_KEYS.drones }),
            queryClient.invalidateQueries({ queryKey: QUERY_KEYS.conflicts }),
            queryClient.invalidateQueries({ queryKey: QUERY_KEYS.alertsActive }),
            queryClient.invalidateQueries({ queryKey: ["emergency"] }),
            queryClient.invalidateQueries({ queryKey: QUERY_KEYS.simulation }),
            queryClient.invalidateQueries({ queryKey: ["telemetry", "flight"] }),
            queryClient.invalidateQueries({ queryKey: ["intelligence", "foresight"] }),
        ]);
    }, [queryClient]);

    const autoResolveMutation = useMutation({
        mutationFn: (enabled: boolean) =>
            intelligenceService.setForesightAutoResolveConfig(enabled),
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
        if (!Number.isFinite(executedMs) || Date.now() - executedMs > 30_000) {
            return;
        }

        toast.success(
            tf("autoResolvedToast", {
                flight: autoEvent.targetFlightLabel || "UAV",
                label: autoEvent.label || autoEvent.kind || "",
            })
        );
        void refreshLiveOperationalState();
    }, [foresightOpen, foresightData?.lastAutoResolution, refreshLiveOperationalState, tf]);

    const runDemoMutation = useMutation({
        mutationFn: () => intelligenceService.startForesightDemo(),
        meta: { defaultErrorMessage: tf("demoStartFailed") },
        onSuccess: async () => {
            clearDemoFollowUpTimer();
            setFilterTraffic(true);
            clearPreviewSimulation();
            lastSeenAutoResolutionIdRef.current = null;
            setRawIsResolved(false);
            setDismissedAutoResolvedId(currentAutoEventId);
            setSelectedConflictId(null);
            setDismissedConflictId(null);
            setFrameIndex(0);
            pendingDemoFitRef.current = true;
            await refreshLiveOperationalState();
            const fresh = await refetchForesight();
            const pts = collectForesightDroneBounds(fresh.data);
            if (pendingDemoFitRef.current && pts.length >= 2) {
                pendingDemoFitRef.current = false;
                focusSeqRef.current += 1;
                setFocusRequest({
                    kind: "bounds",
                    seq: focusSeqRef.current,
                    points: pts,
                });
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
        mutationFn: () => intelligenceService.resetForesightDemo(),
        meta: { defaultErrorMessage: tf("demoResetFailed") },
        onSuccess: async () => {
            clearDemoFollowUpTimer();
            pendingDemoFitRef.current = false;
            lastSeenAutoResolutionIdRef.current = null;
            setIsPlaying(false);
            clearPreviewSimulation();
            setRawIsResolved(false);
            setDismissedAutoResolvedId(currentAutoEventId);
            setSelectedConflictId(null);
            setDismissedConflictId(null);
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

    const handleReset = () => {
        setResetTrigger((prev) => prev + 1);
        toast.info(t("resetMapToast"));
    };

    const handleToggleForesight = () => {
        if (foresightOpen) {
            clearDemoFollowUpTimer();
            pendingDemoFitRef.current = false;
            setIsPlaying(false);
            setRawIsResolved(false);
            setSelectedConflictId(null);
            setDismissedConflictId(null);
            clearPreviewSimulation();
        }
        setDismissedAutoResolvedId(currentAutoEventId);
        setForesightOpen((prev) => !prev);
    };

    return (
        <TacticalMapContainer
            initialLayerType="satellite-hybrid"
            className="w-full h-[520px] sm:h-[580px]"
            hideBottomHud={foresightOpen}
            legendSlot={
                filterTraffic ? <MapTrajectoryLegend items={["plan", "flown"]} /> : undefined
            }
            onEntityClick={handleEntityClick}
            header={
                <div className="px-4 py-2.5 flex flex-wrap items-center justify-between gap-3 border-b border-[var(--color-border-subtle)] bg-[var(--color-surface-panel)] z-10">
                    <h2 className="text-xs font-sans font-bold tracking-wide text-[var(--color-text-primary)] uppercase">
                        {t("tacticalMapTitle")}
                    </h2>

                    <div className="flex items-center gap-1.5 overflow-x-auto max-w-full flex-nowrap utm-scroll pb-0.5">
                        <button
                            type="button"
                            aria-pressed={filterTraffic}
                            onClick={() => setFilterTraffic((prev) => !prev)}
                            className={cn(
                                "inline-flex items-center gap-1.5 h-8 px-2.5 text-xs font-sans font-semibold transition-colors shrink-0 whitespace-nowrap focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-[var(--color-accent)]",
                                filterTraffic
                                    ? "chamfer-xs bg-[var(--color-accent)] hover:bg-[var(--color-accent-hover)] text-white"
                                    : "chamfer-border-xs [--chamfer-bg:#ffffff] hover:[--chamfer-bg:var(--color-surface-card)] hover:[--chamfer-border:var(--color-border-dark)] text-[var(--color-text-secondary)]"
                            )}
                        >
                            <span
                                aria-hidden="true"
                                className={cn(
                                    "w-2 h-2 rounded-full shrink-0",
                                    filterTraffic ? "bg-emerald-300" : "bg-[#047857]"
                                )}
                            />
                            <span>{t("liveTrafficCount", { count: activeFlights.length })}</span>
                        </button>
                        <button
                            type="button"
                            aria-pressed={filterAirspace}
                            onClick={() => setFilterAirspace((prev) => !prev)}
                            className={cn(
                                "inline-flex items-center gap-1.5 h-8 px-2.5 text-xs font-sans font-semibold transition-colors shrink-0 whitespace-nowrap focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-[var(--color-accent)]",
                                filterAirspace
                                    ? "chamfer-xs bg-[var(--color-accent)] hover:bg-[var(--color-accent-hover)] text-white"
                                    : "chamfer-border-xs [--chamfer-bg:#ffffff] hover:[--chamfer-bg:var(--color-surface-card)] hover:[--chamfer-border:var(--color-border-dark)] text-[var(--color-text-secondary)]"
                            )}
                        >
                            <span
                                aria-hidden="true"
                                className={cn(
                                    "w-2 h-2 rounded-full shrink-0",
                                    filterAirspace ? "bg-rose-300" : "bg-[#B91C1C]"
                                )}
                            />
                            <span>{tc("layerAirspace")}</span>
                        </button>
                        <button
                            type="button"
                            aria-pressed={filterHubs}
                            onClick={() => setFilterHubs((prev) => !prev)}
                            className={cn(
                                "inline-flex items-center gap-1.5 h-8 px-2.5 text-xs font-sans font-semibold transition-colors shrink-0 whitespace-nowrap focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-[var(--color-accent)]",
                                filterHubs
                                    ? "chamfer-xs bg-[var(--color-accent)] hover:bg-[var(--color-accent-hover)] text-white"
                                    : "chamfer-border-xs [--chamfer-bg:#ffffff] hover:[--chamfer-bg:var(--color-surface-card)] hover:[--chamfer-border:var(--color-border-dark)] text-[var(--color-text-secondary)]"
                            )}
                        >
                            <span
                                aria-hidden="true"
                                className={cn(
                                    "w-2 h-2 rounded-full shrink-0",
                                    filterHubs ? "bg-sky-300" : "bg-[var(--color-accent)]"
                                )}
                            />
                            <span>{tc("layerHubs")}</span>
                        </button>
                        <button
                            type="button"
                            aria-pressed={filterAdsb}
                            onClick={() => setFilterAdsb((prev) => !prev)}
                            className={cn(
                                "inline-flex items-center gap-1.5 h-8 px-2.5 text-xs font-sans font-semibold transition-colors shrink-0 whitespace-nowrap focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-[var(--color-accent)]",
                                filterAdsb
                                    ? "chamfer-xs bg-[var(--color-accent)] hover:bg-[var(--color-accent-hover)] text-white"
                                    : "chamfer-border-xs [--chamfer-bg:#ffffff] hover:[--chamfer-bg:var(--color-surface-card)] hover:[--chamfer-border:var(--color-border-dark)] text-[var(--color-text-secondary)]"
                            )}
                        >
                            <span
                                aria-hidden="true"
                                className={cn(
                                    "w-2 h-2 rounded-full shrink-0",
                                    filterAdsb ? "bg-amber-300" : "bg-[#B45309]"
                                )}
                            />
                            <span>
                                {tc("layerAdsb")}
                                {filterAdsb && adsbData?.aircraft
                                    ? ` (${adsbData.aircraft.length})`
                                    : ""}
                            </span>
                        </button>
                        <button
                            type="button"
                            aria-pressed={foresightOpen}
                            onClick={handleToggleForesight}
                            className={cn(
                                "inline-flex items-center gap-1.5 h-8 px-2.5 text-xs font-sans font-semibold transition-colors shrink-0 whitespace-nowrap focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-[var(--color-accent)]",
                                foresightOpen
                                    ? "chamfer-xs bg-[var(--color-accent)] hover:bg-[var(--color-accent-hover)] text-white"
                                    : "chamfer-border-xs [--chamfer-bg:#ffffff] hover:[--chamfer-bg:var(--color-surface-card)] hover:[--chamfer-border:var(--color-border-dark)] text-[var(--color-text-secondary)]"
                            )}
                        >
                            <span
                                aria-hidden="true"
                                className={cn(
                                    "w-2 h-2 rounded-full shrink-0",
                                    foresightOpen ? "bg-sky-200" : "bg-[var(--color-accent)]"
                                )}
                            />
                            <span>{t("foresightBtn")}</span>
                        </button>
                    </div>
                </div>
            }
            overlay={
                <>
                    <div className="absolute top-3.5 left-3.5 z-30 pointer-events-auto">
                        <button
                            type="button"
                            onClick={handleReset}
                            aria-label={t("resetMap")}
                            title={t("resetMap")}
                            className="min-h-11 min-w-11 sm:min-w-0 lg:min-h-0 lg:h-8 px-2.5 inline-flex items-center justify-center gap-1.5 rounded-md bg-[#1E293B]/95 border border-slate-500/75 shadow-sm text-[11px] font-mono font-semibold text-slate-200 hover:text-white hover:bg-[#334155] transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-slate-300"
                        >
                            <RotateCcw className="w-3.5 h-3.5 text-slate-300" aria-hidden="true" />
                            <span className="sr-only sm:not-sr-only">{t("resetMap")}</span>
                        </button>
                    </div>

                    {foresightOpen && selectedConflict && (
                        <AirTrafficDirectorPanel
                            conflict={selectedConflict}
                            horizonSec={horizonSec}
                            autoResolveEnabled={foresightData?.autoResolveEnabled ?? true}
                            isUpdatingAutoResolve={autoResolveMutation.isPending}
                            onToggleAutoResolve={() =>
                                autoResolveMutation.mutate(
                                    !(foresightData?.autoResolveEnabled ?? true)
                                )
                            }
                            simulatedPrediction={simulatedPrediction}
                            activePreviewIndex={activePreviewIndex}
                            onPreviewSimulated={(sim, optionIdx, targetObjectId) => {
                                setRawSimulatedPrediction(sim);
                                setRawPreviewIndex(optionIdx);
                                setRawPreviewTargetObjectId(targetObjectId);
                                setPreviewOriginAutoId(currentAutoEventId);
                                toast.success(
                                    t("resolutionPreviewToast", {
                                        count: sim.predictedConflicts?.length ?? 0,
                                    })
                                );
                            }}
                            onClearPreview={clearPreviewSimulation}
                            onAppliedResolution={(updated) => {
                                clearPreviewSimulation();
                                setFrameIndex(0);
                                queryClient.setQueryData(
                                    QUERY_KEYS.foresightPredict(horizonSec, 10),
                                    updated
                                );
                                const cleared = (updated.predictedConflicts?.length ?? 0) === 0;
                                setRawIsResolved(cleared);
                                if (cleared) {
                                    setSelectedConflictId(null);
                                    const scheduled = updated.scheduledManeuvers?.[0];
                                    if (scheduled?.status === SCHEDULED_MANEUVER_STATUS.ARMED) {
                                        toast.success(
                                            tf("director.appliedArmedToast", {
                                                flight:
                                                    scheduled.objectLabel ??
                                                    scheduled.objectId ??
                                                    "UAV",
                                                alt: Math.round(scheduled.targetAltitudeM ?? 0),
                                                sec: Math.max(
                                                    0,
                                                    Math.round(scheduled.activatesInSec ?? 0)
                                                ),
                                            })
                                        );
                                    } else if ((scheduled?.kind ?? "").toLowerCase() === "speed") {
                                        toast.success(
                                            tf("director.appliedSpeedToast", {
                                                flight:
                                                    scheduled?.objectLabel ??
                                                    scheduled?.objectId ??
                                                    "UAV",
                                                speed: Math.round(scheduled?.targetSpeedMps ?? 0),
                                                cruise: Math.round(
                                                    scheduled?.returnCruiseSpeedMps ??
                                                        scheduled?.targetSpeedMps ??
                                                        0
                                                ),
                                            })
                                        );
                                    } else {
                                        toast.success(tf("director.appliedResolvedToast"));
                                    }
                                } else {
                                    setSelectedConflictId(
                                        updated.predictedConflicts?.[0]?.id ?? null
                                    );
                                }
                                void refreshLiveOperationalState();
                            }}
                            onFocusCpa={() => jumpTimelineAndFocusCpa(selectedConflict)}
                            onClose={() => {
                                clearPreviewSimulation();
                                if (selectedConflict.id) {
                                    setDismissedConflictId(selectedConflict.id);
                                }
                                setSelectedConflictId(null);
                            }}
                        />
                    )}

                    {foresightOpen && (
                        <ForesightControls
                            prediction={foresightData ?? null}
                            simulatedPrediction={simulatedPrediction}
                            loading={foresightLoading}
                            horizonSec={horizonSec}
                            onHorizonChange={(h) => {
                                setHorizonSec(h);
                                setFrameIndex(0);
                                setRawIsResolved(false);
                                setDismissedAutoResolvedId(currentAutoEventId);
                                clearPreviewSimulation();
                            }}
                            frameIndex={frameIndex}
                            onFrameIndexChange={setFrameIndex}
                            isPlaying={isPlaying}
                            onTogglePlay={() => setIsPlaying((p) => !p)}
                            onRunDemo={() => runDemoMutation.mutate()}
                            onResetDemo={() => resetDemoMutation.mutate()}
                            isRunningDemo={runDemoMutation.isPending}
                            isResettingDemo={resetDemoMutation.isPending}
                            isResolved={isResolved}
                            hasOpenDirector={Boolean(selectedConflict)}
                            lastAutoResolution={foresightData?.lastAutoResolution ?? null}
                            scheduledManeuvers={foresightData?.scheduledManeuvers}
                            selectedConflict={selectedConflict}
                            onSelectConflict={(conflict) => {
                                if (conflict) {
                                    setDismissedConflictId(null);
                                    setSelectedConflictId(conflict.id ?? null);
                                    jumpTimelineAndFocusCpa(conflict);
                                } else {
                                    if (selectedConflict?.id) {
                                        setDismissedConflictId(selectedConflict.id);
                                    }
                                    setSelectedConflictId(null);
                                }
                            }}
                            onClose={handleToggleForesight}
                        />
                    )}
                </>
            }
        >
            {filterTraffic && (
                <>
                    <FlightsLayer
                        flights={activeFlights}
                        hubs={activeHubs}
                        foresightTrackedIds={foresightTrackedIds}
                        showRouteLabels="focused"
                    />
                    <LiveTelemetryLayer
                        flights={activeFlights}
                        telemetryMap={telemetryMap}
                        trailHistoryMap={trailHistoryMap}
                        flightColorMap={flightColorMap}
                        autoFitInitialBounds={false}
                    />
                </>
            )}
            {filterHubs && <HubsLayer hubs={activeHubs} autoFitBounds={false} />}
            {filterAirspace && <AirspaceLayer zones={activeZones} />}
            {filterAdsb && <AdsbLayer aircraft={adsbData?.aircraft ?? []} />}
            {foresightOpen && (
                <ForesightLayer
                    prediction={foresightData ?? null}
                    simulatedPrediction={simulatedPrediction}
                    frameIndex={frameIndex}
                    selectedConflictId={selectedConflict?.id}
                    flightColorMap={flightColorMap}
                    previewTargetObjectId={activePreviewTargetObjectId}
                    hideGhostAtZero={filterTraffic}
                />
            )}
            <PerspectiveResetHandler
                hubs={activeHubs}
                activeFlights={activeFlights}
                trigger={resetTrigger}
            />
            <ForesightCameraFocusHandler request={focusRequest} />
        </TacticalMapContainer>
    );
}
