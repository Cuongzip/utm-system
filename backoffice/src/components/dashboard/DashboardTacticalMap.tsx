import { memo, useState, useMemo, useCallback } from "react";
import { useTranslations } from "next-intl";
import { toast } from "sonner";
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
} from "@/components/map";
import { ForesightControls, AirTrafficDirectorPanel } from "@/components/foresight";
import { useAdsbAircraft, useBffDashboardSnapshot } from "@/hooks";
import {
    AIRSPACE_ZONE_STATUS,
    HUB_STATUS,
    type AdsbAircraft,
    type Flight,
    type Hub,
    type AirspaceZone,
    type TelemetryRecord,
} from "@/types";
import {
    ForesightCameraFocusHandler,
    PerspectiveResetHandler,
} from "./DashboardMapCameraControllers";
import { DashboardMapHeader } from "./DashboardMapHeader";
import { useDashboardForesight } from "./useDashboardForesight";

interface DashboardTacticalMapProps {
    activeFlights?: Flight[];
    hubs?: Hub[];
    airspaceZones?: AirspaceZone[];
    telemetryMap?: Record<string, TelemetryRecord>;
    trailHistoryMap?: Record<string, TelemetryRecord[]>;
}

const EMPTY_FLIGHTS: Flight[] = [];
const EMPTY_HUBS: Hub[] = [];
const EMPTY_ZONES: AirspaceZone[] = [];
const EMPTY_AIRCRAFT: AdsbAircraft[] = [];
const EMPTY_TELEMETRY_MAP: Record<string, TelemetryRecord> = {};
const EMPTY_TRAIL_HISTORY_MAP: Record<string, TelemetryRecord[]> = {};

export const DashboardTacticalMap = memo(function DashboardTacticalMap({
    activeFlights: activeFlightsProp,
    hubs: hubsProp,
    airspaceZones: airspaceZonesProp,
    telemetryMap = EMPTY_TELEMETRY_MAP,
    trailHistoryMap = EMPTY_TRAIL_HISTORY_MAP,
}: DashboardTacticalMapProps) {
    const needsSnapshot =
        activeFlightsProp === undefined ||
        hubsProp === undefined ||
        airspaceZonesProp === undefined;
    const { data: snapshot } = useBffDashboardSnapshot(needsSnapshot);
    const activeFlights = activeFlightsProp ?? snapshot?.activeFlights ?? EMPTY_FLIGHTS;
    const hubs = hubsProp ?? snapshot?.hubs ?? EMPTY_HUBS;
    const airspaceZones = airspaceZonesProp ?? snapshot?.airspaceZones ?? EMPTY_ZONES;
    const t = useTranslations("dashboard");

    const [filterTraffic, setFilterTraffic] = useState(true);
    const [filterAirspace, setFilterAirspace] = useState(true);
    const [filterHubs, setFilterHubs] = useState(true);
    const [filterAdsb, setFilterAdsb] = useState(false);
    const [resetTrigger, setResetTrigger] = useState(0);

    const ensureTrafficVisible = useCallback(() => setFilterTraffic(true), []);
    const foresight = useDashboardForesight(ensureTrafficVisible);

    const activeHubs = useMemo(
        () => hubs.filter((h) => (h.status || "").toLowerCase() !== HUB_STATUS.INACTIVE),
        [hubs]
    );
    const activeZones = useMemo(
        () => airspaceZones.filter((z) => z.status === AIRSPACE_ZONE_STATUS.ACTIVE),
        [airspaceZones]
    );
    const { data: adsbData } = useAdsbAircraft(filterAdsb, 15000);
    const flightColorMap = useMemo(
        () => buildFlightColorMap(activeFlights, foresight.foresightData?.predictedConflicts),
        [activeFlights, foresight.foresightData?.predictedConflicts]
    );

    const handleReset = () => {
        setResetTrigger((prev) => prev + 1);
        toast.info(t("resetMapToast"));
    };

    return (
        <TacticalMapContainer
            initialLayerType="satellite-hybrid"
            className="w-full h-[520px] sm:h-[580px]"
            hideBottomHud={foresight.foresightOpen}
            onResetView={handleReset}
            resetViewTitle={t("resetMap")}
            legendSlot={
                filterTraffic ? <MapTrajectoryLegend items={["plan", "flown"]} /> : undefined
            }
            onEntityClick={foresight.handleEntityClick}
            header={
                <DashboardMapHeader
                    activeFlightsCount={activeFlights.length}
                    adsbCount={adsbData?.aircraft?.length}
                    filterTraffic={filterTraffic}
                    filterAirspace={filterAirspace}
                    filterHubs={filterHubs}
                    filterAdsb={filterAdsb}
                    foresightOpen={foresight.foresightOpen}
                    onToggleTraffic={() => setFilterTraffic((prev) => !prev)}
                    onToggleAirspace={() => setFilterAirspace((prev) => !prev)}
                    onToggleHubs={() => setFilterHubs((prev) => !prev)}
                    onToggleAdsb={() => setFilterAdsb((prev) => !prev)}
                    onToggleForesight={foresight.handleToggleForesight}
                />
            }
            overlay={
                foresight.foresightOpen ? (
                    <>
                        {foresight.selectedConflict && (
                            <AirTrafficDirectorPanel
                                conflict={foresight.selectedConflict}
                                horizonSec={foresight.horizonSec}
                                autoResolveEnabled={
                                    foresight.foresightData?.autoResolveEnabled ?? true
                                }
                                isUpdatingAutoResolve={foresight.isUpdatingAutoResolve}
                                onToggleAutoResolve={foresight.toggleAutoResolve}
                                simulatedPrediction={foresight.simulatedPrediction}
                                activePreviewIndex={foresight.activePreviewIndex}
                                onPreviewSimulated={foresight.handlePreviewSimulated}
                                onClearPreview={foresight.clearPreviewSimulation}
                                onAppliedResolution={foresight.handleAppliedResolution}
                                onFocusCpa={() =>
                                    foresight.jumpTimelineAndFocusCpa(foresight.selectedConflict!)
                                }
                                onClose={foresight.handleDismissDirector}
                            />
                        )}

                        <ForesightControls
                            prediction={foresight.foresightData}
                            simulatedPrediction={foresight.simulatedPrediction}
                            loading={foresight.foresightLoading}
                            horizonSec={foresight.horizonSec}
                            onHorizonChange={foresight.handleHorizonChange}
                            frameIndex={foresight.frameIndex}
                            onFrameIndexChange={foresight.setFrameIndex}
                            isPlaying={foresight.isPlaying}
                            onTogglePlay={foresight.togglePlay}
                            onRunDemo={foresight.runDemo}
                            onResetDemo={foresight.resetDemo}
                            isRunningDemo={foresight.isRunningDemo}
                            isResettingDemo={foresight.isResettingDemo}
                            isResolved={foresight.isResolved}
                            hasOpenDirector={Boolean(foresight.selectedConflict)}
                            lastAutoResolution={foresight.foresightData?.lastAutoResolution ?? null}
                            scheduledManeuvers={foresight.foresightData?.scheduledManeuvers}
                            selectedConflict={foresight.selectedConflict}
                            onSelectConflict={foresight.handleSelectConflict}
                            onClose={foresight.handleToggleForesight}
                        />
                    </>
                ) : undefined
            }
        >
            {filterTraffic && (
                <>
                    <FlightsLayer
                        flights={activeFlights}
                        hubs={activeHubs}
                        foresightTrackedIds={foresight.foresightTrackedIds}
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
            {filterAdsb && <AdsbLayer aircraft={adsbData?.aircraft ?? EMPTY_AIRCRAFT} />}
            {foresight.foresightOpen && (
                <ForesightLayer
                    prediction={foresight.foresightData}
                    simulatedPrediction={foresight.simulatedPrediction}
                    frameIndex={foresight.frameIndex}
                    selectedConflictId={foresight.selectedConflict?.id}
                    flightColorMap={flightColorMap}
                    previewTargetObjectId={foresight.activePreviewTargetObjectId}
                    hideGhostAtZero={filterTraffic}
                />
            )}
            <PerspectiveResetHandler
                hubs={activeHubs}
                activeFlights={activeFlights}
                trigger={resetTrigger}
            />
            <ForesightCameraFocusHandler request={foresight.focusRequest} />
        </TacticalMapContainer>
    );
});
