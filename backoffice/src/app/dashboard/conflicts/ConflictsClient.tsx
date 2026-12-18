"use client";

import { useEffect, useMemo, useRef, useState } from "react";
import dynamic from "next/dynamic";
import { useTranslations } from "next-intl";
import { useQueryClient, useMutation } from "@tanstack/react-query";
import { toast } from "sonner";
import { RotateCcw } from "lucide-react";
import { PageHeader, ChamferButton, ErrorState } from "@/components/ui";
import {
    TacticalMapContainer,
    FlightsLayer,
    AirspaceLayer,
    HubsLayer,
    ConflictsLayer,
    MapTrajectoryLegend,
    MapLayerToggle,
    useCesium,
    fitCameraToBounds,
} from "@/components/map";
import { ActiveConflictsList } from "@/components/conflicts/ActiveConflictsList";
import { ResolvedConflictsTable } from "@/components/conflicts/ResolvedConflictsTable";

const ResolveConflictModal = dynamic(
    () => import("@/components/conflicts/ResolveConflictModal").then((m) => m.ResolveConflictModal),
    { ssr: false }
);
const ConflictDetailModal = dynamic(
    () => import("@/components/conflicts/ConflictDetailModal").then((m) => m.ConflictDetailModal),
    { ssr: false }
);
import {
    acknowledgeConflict,
    evaluateConflicts,
    resolveConflict,
} from "@/generated/safety/api/conflicts/conflicts";
import {
    useConflictsActive,
    useConflictsAll,
    useFlightsAll,
    useHubsAll,
    useAirspaceAll,
    usePermissions,
    QUERY_KEYS,
} from "@/hooks";
import { isValidGeoPoint } from "@/utils";
import {
    AIRSPACE_ZONE_STATUS,
    CONFLICT_STATUS,
    HUB_STATUS,
    type Conflict,
    type ResolveConflictPayload,
} from "@/types";

function ConflictsCameraResetHandler({
    points,
    trigger,
}: {
    points: { lat: number; lng: number }[];
    trigger: number;
}) {
    const { viewer, isLoaded } = useCesium();
    const lastTriggerRef = useRef(trigger);

    useEffect(() => {
        if (!viewer || !isLoaded || viewer.isDestroyed()) return;
        if (trigger === lastTriggerRef.current) return;
        lastTriggerRef.current = trigger;
        if (points.length === 0) return;

        fitCameraToBounds(viewer, points, {
            animate: true,
            duration: 0.8,
            minHeight: 2000,
        });
    }, [viewer, isLoaded, points, trigger]);

    return null;
}

export function ConflictsClient() {
    const t = useTranslations("conflicts");
    const tCtrl = useTranslations("controlCenter");
    const tMap = useTranslations("map");
    const queryClient = useQueryClient();
    const { canResolveConflict } = usePermissions();

    const [showLiveTraffic, setShowLiveTraffic] = useState(true);
    const [showAirspace, setShowAirspace] = useState(true);
    const [showHubs, setShowHubs] = useState(true);
    const [resetTrigger, setResetTrigger] = useState(0);
    const [selectedConflictId, setSelectedConflictId] = useState<string | null>(null);
    const [resolvingConflict, setResolvingConflict] = useState<Conflict | null>(null);
    const [inspectingConflict, setInspectingConflict] = useState<Conflict | null>(null);

    const {
        data: activeConflicts = [],
        isError: isActiveError,
        refetch: refetchActive,
    } = useConflictsActive();
    const {
        data: resolvedConflicts = [],
        isLoading: isLoadingResolved,
        isError: isResolvedError,
        refetch: refetchResolved,
    } = useConflictsAll(
        {
            status: CONFLICT_STATUS.RESOLVED,
        },
        false
    );
    const { data: flights = [] } = useFlightsAll();
    const { data: hubs = [] } = useHubsAll();
    const { data: airspaces = [] } = useAirspaceAll();

    const activeAirspaces = useMemo(
        () => airspaces.filter((z) => z.status === AIRSPACE_ZONE_STATUS.ACTIVE),
        [airspaces]
    );
    const activeHubs = useMemo(
        () => hubs.filter((h) => (h.status ?? "").toLowerCase() !== HUB_STATUS.INACTIVE),
        [hubs]
    );

    const conflictingFlightIds = useMemo(() => {
        const ids = new Set<string>();
        for (const c of activeConflicts) {
            if (c.primaryFlightId) ids.add(c.primaryFlightId);
            if (c.secondaryFlightId) ids.add(c.secondaryFlightId);
        }
        return ids;
    }, [activeConflicts]);

    const focusPoints = useMemo(() => {
        const pts: { lat: number; lng: number }[] = [];
        for (const c of activeConflicts) {
            if (
                typeof c.location?.latitude === "number" &&
                typeof c.location?.longitude === "number" &&
                isValidGeoPoint(c.location.latitude, c.location.longitude)
            ) {
                pts.push({ lat: c.location.latitude, lng: c.location.longitude });
            }
        }
        if (pts.length > 0) return pts;

        for (const f of flights) {
            if (!conflictingFlightIds.has(f.id)) continue;
            const route = f.plannedRoute;
            const coords =
                route && typeof route === "object" && "coordinates" in route
                    ? (route as { coordinates?: unknown }).coordinates
                    : null;
            if (Array.isArray(coords)) {
                for (const pt of coords) {
                    if (
                        Array.isArray(pt) &&
                        pt.length >= 2 &&
                        isValidGeoPoint(Number(pt[1]), Number(pt[0]))
                    ) {
                        pts.push({ lat: Number(pt[1]), lng: Number(pt[0]) });
                    }
                }
            }
        }
        if (pts.length > 0) return pts;

        return activeHubs
            .filter(
                (h) =>
                    h.location?.latitude !== undefined &&
                    h.location?.longitude !== undefined &&
                    isValidGeoPoint(h.location.latitude, h.location.longitude)
            )
            .map((h) => ({ lat: h.location!.latitude, lng: h.location!.longitude }));
    }, [activeConflicts, flights, conflictingFlightIds, activeHubs]);

    const acknowledgeMutation = useMutation({
        mutationFn: (id: string) => acknowledgeConflict(id),
        onSuccess: () => {
            toast.success(t("ackedToast"));
            queryClient.invalidateQueries({ queryKey: QUERY_KEYS.conflicts });
            queryClient.invalidateQueries({ queryKey: QUERY_KEYS.conflictsActive });
        },
        meta: { defaultErrorMessage: t("ackFailed") },
    });

    const resolveMutation = useMutation({
        mutationFn: ({ id, payload }: { id: string; payload: ResolveConflictPayload }) =>
            resolveConflict(id, payload),
        onSuccess: () => {
            toast.success(t("resolvedToast"));
            setResolvingConflict(null);
            queryClient.invalidateQueries({ queryKey: QUERY_KEYS.conflicts });
            queryClient.invalidateQueries({ queryKey: QUERY_KEYS.conflictsActive });
        },
        meta: { defaultErrorMessage: t("resolveFailed") },
    });

    const evaluateMutation = useMutation({
        mutationFn: () => evaluateConflicts(),
        onSuccess: (data) => {
            toast.success(
                t("scanCompletedToast", {
                    newCount: data.newConflictsDetected ?? 0,
                    clearedCount: data.resolvedConflictsCount ?? 0,
                })
            );
            queryClient.invalidateQueries({ queryKey: QUERY_KEYS.conflicts });
            queryClient.invalidateQueries({ queryKey: QUERY_KEYS.conflictsActive });
        },
        meta: { defaultErrorMessage: t("scanFailed") },
    });

    return (
        <div className="p-4 sm:p-6 lg:p-8 flex flex-col gap-6 w-full">
            <PageHeader title={t("title")}>
                <ChamferButton
                    variant="outline"
                    size="sm"
                    clip="xs"
                    onClick={() => evaluateMutation.mutate()}
                    disabled={evaluateMutation.isPending}
                >
                    <RotateCcw
                        className={`w-3.5 h-3.5 text-[#334155] ${
                            evaluateMutation.isPending ? "animate-spin" : ""
                        }`}
                        aria-hidden="true"
                    />
                    <span>{evaluateMutation.isPending ? t("scanning") : t("runScan")}</span>
                </ChamferButton>
            </PageHeader>

            <div className="w-full h-[420px] sm:h-[460px]">
                <TacticalMapContainer
                    initialLayerType="satellite-hybrid"
                    className="w-full"
                    onResetView={() => setResetTrigger((n) => n + 1)}
                    resetViewTitle={tMap("resetView")}
                    resetViewDisabled={focusPoints.length === 0}
                    legendSlot={<MapTrajectoryLegend items={["plan", "cpa"]} />}
                    onEntityClick={(entityId) => {
                        if (entityId.startsWith("conflict-marker-")) {
                            setSelectedConflictId(entityId.replace("conflict-marker-", ""));
                        } else if (entityId.startsWith("conflict-drop-")) {
                            setSelectedConflictId(entityId.replace("conflict-drop-", ""));
                        }
                    }}
                    header={
                        <div className="px-4 py-2 flex flex-wrap items-center justify-between gap-2 border-b border-[var(--color-border-subtle)] bg-[var(--color-surface-panel)]">
                            <span className="text-xs font-bold font-sans tracking-wide text-[var(--color-text-primary)] uppercase">
                                {t("radarHeader")}
                            </span>

                            <div className="flex flex-wrap items-center gap-1.5">
                                <MapLayerToggle
                                    tone="traffic"
                                    label={t("liveTraffic")}
                                    active={showLiveTraffic}
                                    onToggle={() => setShowLiveTraffic((prev) => !prev)}
                                />
                                <MapLayerToggle
                                    tone="airspace"
                                    label={t("airspaceLayer")}
                                    active={showAirspace}
                                    onToggle={() => setShowAirspace((prev) => !prev)}
                                />
                                <MapLayerToggle
                                    tone="hubs"
                                    label={tCtrl("layerHubs")}
                                    active={showHubs}
                                    onToggle={() => setShowHubs((prev) => !prev)}
                                />
                            </div>
                        </div>
                    }
                >
                    {showLiveTraffic && (
                        <FlightsLayer
                            flights={flights}
                            activeOnly
                            highlightedFlightIds={conflictingFlightIds}
                            dimUnselected
                            showRouteLabels="focused"
                        />
                    )}
                    <ConflictsLayer
                        conflicts={activeConflicts}
                        flights={flights}
                        selectedConflictId={selectedConflictId}
                    />
                    {showAirspace && <AirspaceLayer zones={activeAirspaces} />}
                    {showHubs && activeHubs.length > 0 && (
                        <HubsLayer hubs={activeHubs} autoFitBounds={false} />
                    )}
                    <ConflictsCameraResetHandler points={focusPoints} trigger={resetTrigger} />
                </TacticalMapContainer>
            </div>

            <div className="flex flex-col gap-3">
                <div className="flex items-center justify-between gap-2">
                    <h2 className="text-sm font-sans font-semibold text-[var(--color-text-primary)]">
                        {t("activeHeading")}
                    </h2>
                    {activeConflicts.length > 0 && (
                        <span className="text-xs font-mono text-[var(--color-text-muted)] tabular-nums">
                            {t("activeCount", { count: activeConflicts.length })}
                        </span>
                    )}
                </div>

                {isActiveError && activeConflicts.length === 0 ? (
                    <ErrorState
                        compact
                        title={t("activeLoadErrorTitle")}
                        description={t("activeLoadErrorDesc")}
                        onRetry={() => refetchActive()}
                    />
                ) : (
                    <ActiveConflictsList
                        conflicts={activeConflicts}
                        selectedConflictId={selectedConflictId}
                        onSelectConflict={(conflict) => setSelectedConflictId(conflict.id)}
                        onViewDetail={setInspectingConflict}
                        onAcknowledge={(id) => acknowledgeMutation.mutate(id)}
                        onResolve={(conflict) => setResolvingConflict(conflict)}
                        isAcknowledging={acknowledgeMutation.isPending}
                        canResolve={canResolveConflict}
                    />
                )}
            </div>

            <div className="flex flex-col gap-3 pt-1">
                <div className="flex items-center justify-between gap-2">
                    <h2 className="text-sm font-sans font-semibold text-[var(--color-text-primary)]">
                        {t("historyHeading")}
                    </h2>
                    {resolvedConflicts.length > 0 && (
                        <span className="text-xs font-mono text-[var(--color-text-muted)] tabular-nums">
                            {t("resolvedCount", { count: resolvedConflicts.length })}
                        </span>
                    )}
                </div>

                {isResolvedError && resolvedConflicts.length === 0 ? (
                    <ErrorState
                        compact
                        title={t("historyLoadErrorTitle")}
                        onRetry={() => refetchResolved()}
                    />
                ) : (
                    <ResolvedConflictsTable
                        conflicts={resolvedConflicts}
                        isLoading={isLoadingResolved}
                        onSelectConflict={setInspectingConflict}
                    />
                )}
            </div>

            {inspectingConflict && (
                <ConflictDetailModal
                    isOpen
                    conflict={inspectingConflict}
                    flights={flights}
                    airspaces={airspaces}
                    canResolve={canResolveConflict}
                    onClose={() => setInspectingConflict(null)}
                    onResolve={(conflict) => {
                        setInspectingConflict(null);
                        setResolvingConflict(conflict);
                    }}
                />
            )}

            {resolvingConflict && (
                <ResolveConflictModal
                    isOpen
                    conflict={resolvingConflict}
                    onClose={() => setResolvingConflict(null)}
                    onResolve={(id, payload) => resolveMutation.mutate({ id, payload })}
                    isSubmitting={resolveMutation.isPending}
                />
            )}
        </div>
    );
}
