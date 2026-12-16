import { useMemo, useCallback } from "react";
import { useLocale, useTranslations } from "next-intl";
import type { LiveAltitudeTracePoint } from "@/components/map";
import { buildFlightFitBoundsPoints, buildRouteDistanceNodes } from "../routeProgressUtils";
import { getRecordTimestampMs, useBffFlightReplayDossier, useFlightDeckTelemetry } from "@/hooks";
import type { AppLocale } from "@/i18n";
import { localizeAlertTypeTitle, localizeResponseAction, localizeServerText } from "@/utils";
import {
    EMERGENCY_TYPES,
    FLIGHT_STATUS,
    type Drone,
    type EmergencyType,
    type Flight,
    type Hub,
    type TelemetryRecord,
} from "@/types";
import { extractReplayDossierAssets } from "./dossierMappers";
import {
    buildFlightCallsignMap,
    buildLiveAltitudeProgress,
    buildReplayTimelineMarkers,
    classifyEventWindowStatus,
    computeStaticDebriefMetrics,
    findTimelineIndexForDistance,
    projectTimelineOntoRoute,
    type ReplayDebriefMetrics,
    type ReplayEventWindowStatus,
    type ReplayTimelineMarker,
} from "./computeReplayDebrief";

export type { ReplayDebriefMetrics, ReplayEventWindowStatus, ReplayTimelineMarker };

interface UseFlightReplayDossierDataParams {
    flight: Flight;
    hubs: Hub[];
    drones: Drone[];
}

export function useFlightReplayDossierData({
    flight,
    hubs,
    drones,
}: UseFlightReplayDossierDataParams) {
    const tEmergency = useTranslations("emergency");
    const tConflicts = useTranslations("conflicts");
    const locale = useLocale() as AppLocale;

    const isTerminal =
        flight.status === FLIGHT_STATUS.COMPLETED ||
        flight.status === FLIGHT_STATUS.EMERGENCY_LANDING ||
        flight.status === FLIGHT_STATUS.CANCELLED;
    const { data: dossier } = useBffFlightReplayDossier(
        flight.id,
        Boolean(flight.id),
        isTerminal ? false : 5000
    );

    const dossierAssets = useMemo(
        () => extractReplayDossierAssets(dossier, flight, hubs, drones),
        [dossier, flight, hubs, drones]
    );
    const conformance = dossier?.conformance ?? null;
    const {
        flight: effectiveFlight,
        activeZones,
        drone,
        allHubs: dossierHubs,
        departureHub,
        arrivalHub,
        relevantHubs,
        hubCodeMap,
        sortedCommands,
        recordedConflicts,
        recordedIncidents,
    } = dossierAssets;

    const telemetryState = useFlightDeckTelemetry(effectiveFlight, true, {
        externalHistory: dossier?.telemetry,
        skipHistoryFetch: true,
    });
    const { timeline, activeRecord, cursorIndex, seekTo } = telemetryState;

    const flightCallsignMap = useMemo(
        () => buildFlightCallsignMap(hubCodeMap, flight, drone),
        [hubCodeMap, flight, drone]
    );
    const humanizeAuditText = useCallback(
        (raw: string, data?: Record<string, unknown> | null): string =>
            localizeServerText(raw, locale, { entityMap: flightCallsignMap, data }),
        [flightCallsignMap, locale]
    );

    const singleFlightList = useMemo(() => [flight], [flight]);
    const hasActiveRecord = Boolean(activeRecord);
    const telemetryFlights = useMemo(
        () => (hasActiveRecord ? singleFlightList : []),
        [hasActiveRecord, singleFlightList]
    );
    const telemetryMap = useMemo<Record<string, TelemetryRecord>>(
        () => (activeRecord ? { [flight.id]: activeRecord } : {}),
        [flight.id, activeRecord]
    );

    const fitBoundsPoints = useMemo(
        () => buildFlightFitBoundsPoints(flight, departureHub, arrivalHub, timeline[0] ?? null),
        [flight, departureHub, arrivalHub, timeline]
    );
    const routeDistanceNodes = useMemo(
        () => buildRouteDistanceNodes(flight, departureHub, arrivalHub),
        [flight, departureHub, arrivalHub]
    );
    const projectedTimeline = useMemo(
        () => projectTimelineOntoRoute(timeline, routeDistanceNodes),
        [timeline, routeDistanceNodes]
    );
    const fullAltitudeTrace = useMemo<LiveAltitudeTracePoint[]>(
        () =>
            timeline.length < 2 || routeDistanceNodes.length === 0 ? [] : projectedTimeline.trace,
        [timeline.length, routeDistanceNodes.length, projectedTimeline.trace]
    );
    const liveAltitudeProgress = useMemo(
        () => buildLiveAltitudeProgress(activeRecord, cursorIndex, projectedTimeline),
        [activeRecord, cursorIndex, projectedTimeline]
    );
    const handleSeekByDistance = useCallback(
        (targetDistanceM: number) => {
            if (timeline.length === 0 || routeDistanceNodes.length === 0) return;
            seekTo(findTimelineIndexForDistance(projectedTimeline, targetDistanceM));
        },
        [timeline.length, routeDistanceNodes.length, projectedTimeline, seekTo]
    );

    const staticDebriefMetrics = useMemo(
        () => computeStaticDebriefMetrics(timeline, flight.actualDeparture, flight.actualArrival),
        [timeline, flight.actualDeparture, flight.actualArrival]
    );
    const debriefMetrics = useMemo<ReplayDebriefMetrics>(() => {
        const currentTs = activeRecord ? getRecordTimestampMs(activeRecord) : 0;
        const elapsedSec =
            staticDebriefMetrics.firstTs > 0 && currentTs >= staticDebriefMetrics.firstTs
                ? (currentTs - staticDebriefMetrics.firstTs) / 1000
                : 0;
        return { ...staticDebriefMetrics, elapsedSec };
    }, [staticDebriefMetrics, activeRecord]);

    const getEventWindowStatus = useCallback(
        (iso?: string | null): ReplayEventWindowStatus =>
            classifyEventWindowStatus(
                iso,
                staticDebriefMetrics.firstTs,
                staticDebriefMetrics.lastTs
            ),
        [staticDebriefMetrics.firstTs, staticDebriefMetrics.lastTs]
    );

    const timelineMarkers = useMemo<ReplayTimelineMarker[]>(
        () =>
            buildReplayTimelineMarkers(
                staticDebriefMetrics.firstTs,
                staticDebriefMetrics.lastTs,
                timeline.length,
                sortedCommands,
                recordedIncidents,
                recordedConflicts,
                {
                    formatCommand: (cmd) =>
                        localizeResponseAction(cmd.commandType || "CMD", locale, true),
                    formatIncident: (inc) =>
                        inc.emergencyType &&
                        (EMERGENCY_TYPES as readonly string[]).includes(inc.emergencyType)
                            ? tEmergency(
                                  `types.${inc.emergencyType as EmergencyType}`
                              ).toUpperCase()
                            : localizeAlertTypeTitle(inc.emergencyType || "INCIDENT", locale),
                    formatConflict: (c) =>
                        c.conflictType && tConflicts.has(`types.${c.conflictType}`)
                            ? tConflicts(`types.${c.conflictType}`)
                            : localizeAlertTypeTitle(c.conflictType || "CONFLICT", locale),
                }
            ),
        [
            staticDebriefMetrics.firstTs,
            staticDebriefMetrics.lastTs,
            timeline.length,
            sortedCommands,
            recordedIncidents,
            recordedConflicts,
            locale,
            tEmergency,
            tConflicts,
        ]
    );

    return {
        conformance,
        activeZones,
        drone,
        dossierHubs,
        departureHub,
        arrivalHub,
        relevantHubs,
        hubCodeMap,
        humanizeAuditText,
        singleFlightList,
        telemetryFlights,
        telemetryMap,
        fitBoundsPoints,
        fullAltitudeTrace,
        liveAltitudeProgress,
        handleSeekByDistance,
        debriefMetrics,
        sortedCommands,
        recordedConflicts,
        recordedIncidents,
        getEventWindowStatus,
        timelineMarkers,
        auditBadgeCount: recordedConflicts.length + recordedIncidents.length,
        ...telemetryState,
    };
}
