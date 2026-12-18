"use client";

import { useEffect, useState, useMemo, useRef } from "react";
import { useSearchParams } from "next/navigation";
import { useTranslations } from "next-intl";
import { Radio } from "lucide-react";
import { PageHeader } from "@/components/ui";
import {
    LiveTelemetry,
    FlightControl,
    RecentCommands,
    ActiveAlerts,
} from "@/components/control-center";
import {
    AirspaceLayer,
    HubsLayer,
    LiveTelemetryLayer,
    FlightsLayer,
    AdsbLayer,
    MapTrajectoryLegend,
    MapLayerToggle,
    MapCameraButton,
    TacticalMapContainer,
    useCesium,
    fitCameraToBounds,
    syncViewerTrackedEntity,
} from "@/components/map";
import {
    isTelemetryFresh,
    useLiveTelemetry,
    useFlightsByStatuses,
    useStomp,
    useHubsAll,
    useDronesAll,
    useAirspaceAll,
    useAdsbAircraft,
} from "@/hooks";
import { compareCreatedDesc } from "@/utils";
import {
    type AdsbAircraft,
    type Flight,
    type Hub,
    ACTIVE_FLIGHT_STATUSES,
    CONTROLLABLE_FLIGHT_STATUSES,
    AIRSPACE_ZONE_STATUS,
} from "@/types";

const EMPTY_AIRCRAFT: AdsbAircraft[] = [];
const EMPTY_HUBS: Hub[] = [];

function PerspectiveResetHandler({
    hubs,
    flights,
    trigger,
}: {
    hubs: Hub[];
    flights: Flight[];
    trigger: number;
}) {
    const { viewer, isLoaded } = useCesium();
    const hasInitialFitRef = useRef(false);
    const lastTriggerRef = useRef(trigger);

    useEffect(() => {
        if (!viewer || !isLoaded) return;
        const isExplicitReset = trigger !== lastTriggerRef.current;
        if (!isExplicitReset && hasInitialFitRef.current) return;
        lastTriggerRef.current = trigger;

        const hubPoints = hubs
            .filter(
                (h) => h.location?.latitude !== undefined && h.location?.longitude !== undefined
            )
            .map((h) => ({ lat: h.location!.latitude, lng: h.location!.longitude }))
            .filter((pt) => pt.lat >= 8 && pt.lat <= 24 && pt.lng >= 100 && pt.lng <= 112);

        const flightPoints = flights
            .flatMap((f) => {
                const route = f.plannedRoute;
                if (
                    route &&
                    typeof route === "object" &&
                    "coordinates" in route &&
                    Array.isArray((route as { coordinates?: unknown }).coordinates)
                ) {
                    return (route as { coordinates: number[][] }).coordinates;
                }
                return [];
            })
            .filter((pt) => Array.isArray(pt) && pt.length >= 2 && !isNaN(pt[0]) && !isNaN(pt[1]))
            .map((pt) => ({ lng: Number(pt[0]), lat: Number(pt[1]) }))
            .filter((pt) => pt.lat >= 8 && pt.lat <= 24 && pt.lng >= 100 && pt.lng <= 112);

        const points = [...hubPoints, ...flightPoints];

        if (points.length > 0) {
            hasInitialFitRef.current = true;
            fitCameraToBounds(viewer, points, {
                animate: isExplicitReset,
                duration: isExplicitReset ? 0.8 : 1.0,
                minHeight: 2500,
                paddingMultiplier: 1.4,
            });
        }
    }, [viewer, isLoaded, hubs, flights, trigger]);

    return null;
}

function ControlCenterFollowHandler({
    flightId,
    enabled,
}: {
    flightId: string | null;
    enabled: boolean;
}) {
    const { viewer, isLoaded } = useCesium();

    useEffect(() => {
        if (!viewer || !isLoaded || viewer.isDestroyed()) return;
        const targetEntityId = flightId ? `drone-live-${flightId}` : "";
        syncViewerTrackedEntity(viewer, targetEntityId, enabled && Boolean(flightId));
        return () => {
            if (targetEntityId) {
                syncViewerTrackedEntity(viewer, targetEntityId, false);
            }
        };
    }, [viewer, isLoaded, flightId, enabled]);

    return null;
}

export function ControlCenterClient() {
    const t = useTranslations("controlCenter");
    const tDeck = useTranslations("flights.deck");
    const tMap = useTranslations("map");
    const searchParams = useSearchParams();
    const queryFlightId = searchParams.get("flightId");
    const { isConnected: isTelemetryConnected } = useStomp({
        service: "telemetry",
        autoConnect: false,
    });
    const { data: allFlights = [] } = useFlightsByStatuses(
        CONTROLLABLE_FLIGHT_STATUSES,
        isTelemetryConnected ? 10_000 : 5_000
    );
    const { data: hubs = [] } = useHubsAll();
    const { data: drones = [] } = useDronesAll();
    const { data: airspaceZones = [] } = useAirspaceAll();
    const [rawSelectedFlightId, setSelectedFlightId] = useState<string | null>(queryFlightId);
    const [autoFocusSelected, setAutoFocusSelected] = useState<boolean>(Boolean(queryFlightId));
    const [filterAirspace, setFilterAirspace] = useState(true);
    const [filterHubs, setFilterHubs] = useState(true);
    const [filterAdsb, setFilterAdsb] = useState(false);
    const [followUav, setFollowUav] = useState(false);
    const [resetTrigger, setResetTrigger] = useState(0);

    const { data: adsbData } = useAdsbAircraft(filterAdsb, 15000);

    const activeZones = useMemo(
        () => airspaceZones.filter((z) => z.status === AIRSPACE_ZONE_STATUS.ACTIVE),
        [airspaceZones]
    );

    const flights = useMemo(() => {
        return allFlights
            .filter((f) => f.status && CONTROLLABLE_FLIGHT_STATUSES.includes(f.status))
            .sort((a, b) => {
                const aAirborne = a.status && ACTIVE_FLIGHT_STATUSES.includes(a.status) ? 0 : 1;
                const bAirborne = b.status && ACTIVE_FLIGHT_STATUSES.includes(b.status) ? 0 : 1;
                if (aAirborne !== bAirborne) return aAirborne - bAirborne;
                return compareCreatedDesc(a, b);
            });
    }, [allFlights]);

    const relevantHubIdsKey = useMemo(() => {
        if (flights.length === 0) return "";
        const activeHubIds = new Set<string>();
        for (const f of flights) {
            if (f.departureHubId) activeHubIds.add(f.departureHubId);
            if (f.arrivalHubId) activeHubIds.add(f.arrivalHubId);
        }
        return Array.from(activeHubIds).sort().join(",");
    }, [flights]);

    const relevantHubs = useMemo(() => {
        if (!relevantHubIdsKey) return EMPTY_HUBS;
        const activeHubIds = new Set(relevantHubIdsKey.split(","));
        return hubs.filter((h) => activeHubIds.has(h.id));
    }, [relevantHubIdsKey, hubs]);

    const selectedFlightId = useMemo(() => {
        if (flights.length === 0) return null;
        return rawSelectedFlightId && flights.some((f) => f.id === rawSelectedFlightId)
            ? rawSelectedFlightId
            : flights[0].id;
    }, [flights, rawSelectedFlightId]);

    const { telemetryMap, trailHistoryMap } = useLiveTelemetry(flights);

    const selectedFlight = flights.find((f) => f.id === selectedFlightId) ?? null;
    const isSelectedAirborne = Boolean(
        selectedFlight?.status && ACTIVE_FLIGHT_STATUSES.includes(selectedFlight.status)
    );
    const selectedTelemetry =
        selectedFlightId && isSelectedAirborne ? (telemetryMap[selectedFlightId] ?? null) : null;
    const hasFreshLink = isSelectedAirborne && isTelemetryFresh(selectedTelemetry);
    const rtlParameters = useMemo(() => {
        if (!selectedFlight?.departureHubId) return undefined;
        const depHub = hubs.find((h) => h.id === selectedFlight.departureHubId);
        if (depHub?.location?.latitude === undefined || depHub.location.longitude === undefined) {
            return undefined;
        }
        const alt = Math.max(
            40,
            Math.round(
                selectedTelemetry?.altitudeAgl ??
                    selectedTelemetry?.altitude ??
                    selectedFlight.cruisingAltitudeM ??
                    80
            )
        );
        return JSON.stringify({
            latitude: depHub.location.latitude,
            longitude: depHub.location.longitude,
            altitude: alt,
            targetHubId: depHub.id,
        });
    }, [selectedFlight, hubs, selectedTelemetry]);
    const airborneFlights = useMemo(
        () => flights.filter((f) => f.status && ACTIVE_FLIGHT_STATUSES.includes(f.status)),
        [flights]
    );
    const handleSelectFlight = (nextFlightId: string) => {
        setSelectedFlightId(nextFlightId);
        setAutoFocusSelected(true);
    };

    return (
        <div className="p-4 sm:p-6 lg:p-8 space-y-5 shrink-0">
            <PageHeader title={t("title")} />

            <div className="grid grid-cols-1 lg:grid-cols-12 gap-5">
                <div className="lg:col-span-8 h-[520px]">
                    <TacticalMapContainer
                        initialLayerType="satellite-hybrid"
                        className="w-full"
                        onResetView={() => {
                            setFollowUav(false);
                            setAutoFocusSelected(false);
                            setResetTrigger((n) => n + 1);
                        }}
                        resetViewTitle={tMap("resetView")}
                        resetViewDisabled={flights.length === 0 && relevantHubs.length === 0}
                        legendSlot={<MapTrajectoryLegend items={["plan", "live"]} />}
                        header={
                            <div className="px-4 py-2 flex flex-wrap items-center justify-between gap-2 border-b border-[var(--color-border-subtle)] bg-[var(--color-surface-panel)] z-10">
                                <h2 className="text-xs font-sans font-bold tracking-wide text-[var(--color-text-primary)] uppercase">
                                    {t("operationsRadar")}
                                </h2>
                                <div className="flex items-center gap-1.5 overflow-x-auto max-w-full flex-nowrap utm-scroll pb-0.5">
                                    <MapCameraButton
                                        icon={Radio}
                                        label={tDeck("followUav")}
                                        active={followUav && isSelectedAirborne}
                                        disabled={!selectedFlightId || !isSelectedAirborne}
                                        onClick={() => setFollowUav((prev) => !prev)}
                                    />
                                    <span
                                        className="h-4 w-px bg-[var(--color-border-default)] shrink-0"
                                        aria-hidden="true"
                                    />
                                    <MapLayerToggle
                                        tone="airspace"
                                        label={t("layerAirspace")}
                                        active={filterAirspace}
                                        onToggle={() => setFilterAirspace((prev) => !prev)}
                                    />
                                    <MapLayerToggle
                                        tone="hubs"
                                        label={t("layerHubs")}
                                        active={filterHubs}
                                        onToggle={() => setFilterHubs((prev) => !prev)}
                                    />
                                    <MapLayerToggle
                                        tone="adsb"
                                        label={t("layerAdsb")}
                                        count={
                                            filterAdsb && adsbData?.aircraft
                                                ? adsbData.aircraft.length
                                                : undefined
                                        }
                                        active={filterAdsb}
                                        onToggle={() => setFilterAdsb((prev) => !prev)}
                                    />
                                </div>
                            </div>
                        }
                        onEntityClick={(entityId) => {
                            const rawId = entityId
                                .replace(/^drone-live-/, "")
                                .replace(/^drone-trail-/, "")
                                .replace(/^drone-tether-/, "")
                                .replace(/^drone-heading-/, "")
                                .replace(/^flight-route-/, "")
                                .replace(/^flight-heading-/, "")
                                .replace(/^flight-curtain-/, "")
                                .replace(/^flight-label-/, "");
                            const found = flights.find((f) => f.id === rawId);
                            if (found) {
                                handleSelectFlight(found.id);
                            }
                        }}
                    >
                        {filterAirspace && <AirspaceLayer zones={activeZones} />}
                        <FlightsLayer
                            flights={flights}
                            selectedFlightId={selectedFlightId}
                            dimUnselected
                            autoFocusSelected={autoFocusSelected}
                            showRouteLabels={selectedTelemetry ? "none" : "focused"}
                            hubs={hubs}
                        />
                        <LiveTelemetryLayer
                            flights={airborneFlights}
                            telemetryMap={telemetryMap}
                            trailHistoryMap={trailHistoryMap}
                            selectedFlightId={selectedFlightId}
                            autoFollowSelected={false}
                            autoFitInitialBounds={false}
                        />
                        {filterHubs && <HubsLayer hubs={relevantHubs} autoFitBounds={false} />}
                        {filterAdsb && (
                            <AdsbLayer aircraft={adsbData?.aircraft ?? EMPTY_AIRCRAFT} />
                        )}
                        <PerspectiveResetHandler
                            hubs={relevantHubs}
                            flights={flights}
                            trigger={resetTrigger}
                        />
                        <ControlCenterFollowHandler
                            flightId={selectedFlightId}
                            enabled={followUav && isSelectedAirborne}
                        />
                    </TacticalMapContainer>
                </div>

                <div className="lg:col-span-4">
                    <LiveTelemetry
                        telemetry={selectedTelemetry}
                        flight={selectedFlight}
                        flights={flights}
                        drones={drones}
                        selectedFlightId={selectedFlightId}
                        onSelectFlight={handleSelectFlight}
                        telemetryMap={telemetryMap}
                    />
                </div>
            </div>

            <div className="grid grid-cols-1 md:grid-cols-2 xl:grid-cols-3 gap-5">
                <FlightControl
                    droneId={selectedFlight?.droneId}
                    flightId={selectedFlight?.id}
                    flightStatus={selectedFlight?.status}
                    altitudeM={
                        selectedTelemetry?.altitudeAgl ?? selectedTelemetry?.altitude ?? null
                    }
                    hasLiveLink={hasFreshLink}
                    rtlParameters={rtlParameters}
                />
                <RecentCommands droneId={selectedFlight?.droneId} flightId={selectedFlight?.id} />
                <ActiveAlerts />
            </div>
        </div>
    );
}
