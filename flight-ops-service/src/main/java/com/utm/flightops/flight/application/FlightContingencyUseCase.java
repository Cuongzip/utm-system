package com.utm.flightops.flight.application;

import com.utm.commonlibrary.constants.MessageCode;
import com.utm.commonlibrary.exception.BadRequestException;
import com.utm.commonlibrary.exception.NotFoundException;
import com.utm.commonlibrary.viewmodel.common.LocalizedMessageVm;
import com.utm.flightops.flight.api.viewmodel.client.DroneBriefVm;
import com.utm.flightops.flight.api.viewmodel.client.HubBriefVm;
import com.utm.flightops.flight.api.viewmodel.client.TelemetryBriefVm;
import com.utm.flightops.flight.api.viewmodel.flight.FlightContingencyActionVm;
import com.utm.flightops.flight.api.viewmodel.flight.FlightDivertPostVm;
import com.utm.flightops.flight.api.viewmodel.flight.FlightRthPostVm;
import com.utm.flightops.flight.application.FlightContingencySupport.AirspaceEval;
import com.utm.flightops.flight.application.FlightContingencySupport.AlternateHubCandidate;
import com.utm.flightops.flight.application.FlightContingencySupport.DeconflictionResult;
import com.utm.flightops.flight.domain.engine.FlightContingencyCalculator;
import com.utm.flightops.flight.domain.engine.FlightStateMachine;
import com.utm.flightops.flight.domain.model.FlightDomainModels.ContingencyEnergyCheck;
import com.utm.flightops.flight.domain.model.FlightDomainModels.PlannedCorridor;
import com.utm.flightops.flight.infrastructure.mapper.FlightMapper;
import com.utm.flightops.flight.infrastructure.persistence.entity.Flight;
import com.utm.flightops.flight.infrastructure.persistence.repository.FlightRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class FlightContingencyUseCase {

    private final FlightRepository flightRepository;
    private final FlightMapper flightMapper;
    private final FlightStateMachine stateMachine;
    private final FlightContingencyCalculator contingencyCalculator;
    private final FlightContingencySupport support;

    public FlightContingencyActionVm executeReturnToHome(String id, FlightRthPostVm request) {
        Flight flight = flightRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(MessageCode.FLIGHT_NOT_FOUND, "id", id));
        if (!stateMachine.canDivert(flight.getStatus())) {
            throw new BadRequestException(MessageCode.INVALID_FLIGHT_STATE,
                    "Only active or diverted flights can initiate return-to-home");
        }

        boolean allowSafeFallback = request == null || request.isSafeFallbackAllowed();
        String reason = request != null && request.reason() != null && !request.reason().isBlank()
                ? request.reason().trim()
                : "Operator initiated standards-compliant RTH";
        String declaredProcedure = flight.getLostC2LinkProcedure() != null
                ? flight.getLostC2LinkProcedure().getValue() : null;

        Optional<TelemetryBriefVm> latestTelOpt = support.resolveLiveTelemetry(flight);
        Optional<DroneBriefVm> droneOpt = support.resolveDroneBrief(flight.getDroneId());
        Optional<HubBriefVm> depHubOpt = support.resolveHubBrief(flight.getDepartureHubId());
        List<List<Double>> plannedCoords = FlightRouteAndTelemetrySupport.parseRouteCoordinates(flight.getPlannedRoute());

        double baseCruiseAlt = FlightContingencyCommandSupport.resolveCruiseAlt(flight);
        double speedMps = FlightContingencyCommandSupport.resolveSpeedMps(droneOpt);
        Double windSpeedMs = support.resolveHubWindSpeedMs(flight.getDepartureHubId());

        Double depLat = depHubOpt.filter(FlightRouteAndTelemetrySupport::hasValidCoordinates).map(h -> h.location().lat()).orElse(null);
        Double depLon = depHubOpt.filter(FlightRouteAndTelemetrySupport::hasValidCoordinates).map(h -> h.location().lng()).orElse(null);
        if ((depLat == null || depLon == null) && !plannedCoords.isEmpty() && plannedCoords.getFirst().size() >= 2) {
            depLon = plannedCoords.getFirst().get(0);
            depLat = plannedCoords.getFirst().get(1);
        }

        Double curLat = latestTelOpt.map(TelemetryBriefVm::latitude).orElse(depLat);
        Double curLon = latestTelOpt.map(TelemetryBriefVm::longitude).orElse(depLon);
        double curAlt = latestTelOpt.map(TelemetryBriefVm::getEffectiveAltitudeAgl).filter(a -> a != null && a > 0.0).orElse(baseCruiseAlt);
        double safeRtlAlt = Math.max(curAlt, Math.max(baseCruiseAlt, 40.0));
        ZonedDateTime now = ZonedDateTime.now();
        String depHubCode = depHubOpt.map(FlightContingencyCommandSupport::resolveHubCode)
                .orElse(flight.getDepartureHubId() != null ? flight.getDepartureHubId() : "HOME");

        List<List<Double>> selectedCorridor = null;
        double selectedDistM = 0.0;
        String selectedRouteMode = "backtrack";
        boolean rthAirspaceVerified = false;
        boolean reroutedFromBacktrack = false;
        String airspaceBlockedZones = null;
        ContingencyEnergyCheck energyCheck = new ContingencyEnergyCheck(true, null, null, null);

        if (depLat != null && depLon != null && curLat != null && curLon != null) {
            PlannedCorridor primary = contingencyCalculator.buildBacktrackRthCorridor(
                    plannedCoords, curLat, curLon, curAlt, safeRtlAlt, depLat, depLon);
            double primaryDistM = contingencyCalculator.calculateCorridorDistanceMeters(primary.coordinates());
            AirspaceEval primaryAirspace = support.evaluateCorridorAirspace(primary.coordinates(), primaryDistM, safeRtlAlt, now, speedMps);
            if (primaryAirspace.clear()) {
                selectedCorridor = primary.coordinates();
                selectedDistM = primaryDistM;
                selectedRouteMode = primary.backtracked() ? "backtrack" : "direct";
                rthAirspaceVerified = primaryAirspace.verified();
            } else {
                airspaceBlockedZones = primaryAirspace.blockingZones();
                if (primary.backtracked()) {
                    List<List<Double>> directCorridor = contingencyCalculator.buildTwoPhaseContingencyCorridor(
                            curLat, curLon, safeRtlAlt, depLat, depLon);
                    double directDistM = contingencyCalculator.calculateCorridorDistanceMeters(directCorridor);
                    AirspaceEval directAirspace = support.evaluateCorridorAirspace(directCorridor, directDistM, safeRtlAlt, now, speedMps);
                    if (directAirspace.clear()) {
                        selectedCorridor = directCorridor;
                        selectedDistM = directDistM;
                        selectedRouteMode = "direct";
                        rthAirspaceVerified = directAirspace.verified();
                        reroutedFromBacktrack = true;
                    }
                }
            }
            if (selectedCorridor != null) {
                energyCheck = support.evaluateContingencyEnergy(
                        flight, droneOpt.orElse(null), latestTelOpt.orElse(null), selectedDistM, windSpeedMs);
            }
        }

        if (selectedCorridor != null && energyCheck.feasible()) {
            return dispatchPrimaryRth(id, flight, selectedCorridor, selectedDistM, selectedRouteMode,
                    rthAirspaceVerified, reroutedFromBacktrack, depHubCode, depLat, depLon,
                    safeRtlAlt, droneOpt.orElse(null), now, speedMps, energyCheck, declaredProcedure, reason);
        }

        boolean blockedByAirspace = selectedCorridor == null && airspaceBlockedZones != null;
        if (!allowSafeFallback) {
            if (blockedByAirspace) {
                throw new BadRequestException(MessageCode.AIRSPACE_VIOLATION, "zones", airspaceBlockedZones);
            }
            throw FlightContingencyCommandSupport.insufficientBatteryException(energyCheck);
        }

        return executeSafeFallback(id, flight, curLat, curLon, curAlt, safeRtlAlt, droneOpt.orElse(null),
                latestTelOpt.orElse(null), now, speedMps, blockedByAirspace, airspaceBlockedZones,
                energyCheck, declaredProcedure, reason);
    }

    public FlightContingencyActionVm executeDivert(String id, FlightDivertPostVm request) {
        Flight flight = flightRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(MessageCode.FLIGHT_NOT_FOUND, "id", id));
        if (!stateMachine.canDivert(flight.getStatus())) {
            throw new BadRequestException(MessageCode.INVALID_FLIGHT_STATE,
                    "Only active or diverted flights can be diverted");
        }
        String targetHubId = request.targetHubId().trim();
        HubBriefVm targetHub = support.resolveHubBrief(targetHubId)
                .filter(FlightRouteAndTelemetrySupport::hasValidCoordinates)
                .orElseThrow(() -> new NotFoundException(MessageCode.HUB_NOT_FOUND, "id", targetHubId));

        String reason = request.reason() != null && !request.reason().isBlank()
                ? request.reason().trim() : "Operator initiated alternate-hub diversion";
        String declaredProcedure = flight.getLostC2LinkProcedure() != null
                ? flight.getLostC2LinkProcedure().getValue() : null;

        Optional<TelemetryBriefVm> latestTelOpt = support.resolveLiveTelemetry(flight);
        Optional<DroneBriefVm> droneOpt = support.resolveDroneBrief(flight.getDroneId());
        List<List<Double>> plannedCoords = FlightRouteAndTelemetrySupport.parseRouteCoordinates(flight.getPlannedRoute());

        double baseCruiseAlt = FlightContingencyCommandSupport.resolveCruiseAlt(flight);
        double speedMps = FlightContingencyCommandSupport.resolveSpeedMps(droneOpt);
        Double windSpeedMs = support.resolveHubWindSpeedMs(targetHubId);

        boolean hasPlannedOrigin = !plannedCoords.isEmpty() && plannedCoords.getFirst().size() >= 2;
        double curLat = latestTelOpt.map(TelemetryBriefVm::latitude)
                .orElse(hasPlannedOrigin ? plannedCoords.getFirst().get(1) : targetHub.location().lat());
        double curLon = latestTelOpt.map(TelemetryBriefVm::longitude)
                .orElse(hasPlannedOrigin ? plannedCoords.getFirst().get(0) : targetHub.location().lng());
        double curAlt = latestTelOpt.map(TelemetryBriefVm::getEffectiveAltitudeAgl).filter(a -> a != null && a > 0.0).orElse(baseCruiseAlt);
        double safeDivertAlt = Math.max(curAlt, Math.max(baseCruiseAlt, 40.0));
        ZonedDateTime now = ZonedDateTime.now();

        List<List<Double>> corridor = contingencyCalculator.buildTwoPhaseContingencyCorridor(
                curLat, curLon, safeDivertAlt, targetHub.location().lat(), targetHub.location().lng());
        double distM = contingencyCalculator.calculateCorridorDistanceMeters(corridor);
        AirspaceEval airspaceEval = support.evaluateCorridorAirspace(corridor, distM, safeDivertAlt, now, speedMps);
        if (!airspaceEval.clear()) {
            throw new BadRequestException(MessageCode.AIRSPACE_VIOLATION, "zones", airspaceEval.blockingZones());
        }
        ContingencyEnergyCheck energyCheck = support.evaluateContingencyEnergy(
                flight, droneOpt.orElse(null), latestTelOpt.orElse(null), distM, windSpeedMs);
        if (!energyCheck.feasible()) {
            throw FlightContingencyCommandSupport.insufficientBatteryException(energyCheck);
        }

        DeconflictionResult deconflicted = support.deconflictCorridorVertically(
                flight, corridor, distM, safeDivertAlt, droneOpt.orElse(null), now, speedMps);
        double effectiveCruiseAlt = Math.max(40.0, safeDivertAlt + deconflicted.altitudeOffsetM());
        String hubCode = FlightContingencyCommandSupport.resolveHubCode(targetHub);
        Flight savedFlight = support.persistContingencyCorridor(
                id, flight, targetHubId, deconflicted.corridor(), "Diverted to " + hubCode + ": " + reason, targetHubId, reason);

        String cmdPayload = FlightContingencyCommandSupport.serializeContingencyCommandPayload(
                "flight-divert", "DIVERT", targetHubId, targetHub.location().lat(), targetHub.location().lng(),
                effectiveCruiseAlt, deconflicted.altitudeOffsetM(), deconflicted.corridor(), reason);
        boolean dispatched = support.dispatchContingencyCommand(flight, "goto", cmdPayload);

        String marginText = contingencyCalculator.formatSignedMargin(energyCheck.marginPct());
        LocalizedMessageVm msg = FlightContingencyCommandSupport.buildDivertMessage(
                contingencyCalculator, deconflicted.altitudeOffsetM(), hubCode, marginText);

        return new FlightContingencyActionVm(
                flightMapper.toVm(savedFlight), "divert", "divert", targetHubId, hubCode,
                airspaceEval.verified(), deconflicted.clear(), deconflicted.altitudeOffsetM(),
                energyCheck.marginPct(), declaredProcedure, dispatched, msg.defaultMessage(), msg);
    }

    private FlightContingencyActionVm dispatchPrimaryRth(
            String id, Flight flight, List<List<Double>> selectedCorridor, double selectedDistM,
            String selectedRouteMode, boolean airspaceVerified, boolean reroutedFromBacktrack,
            String depHubCode, Double depLat, Double depLon, double safeRtlAlt, DroneBriefVm drone,
            ZonedDateTime now, double speedMps, ContingencyEnergyCheck energyCheck,
            String declaredProcedure, String reason) {
        DeconflictionResult deconflicted = support.deconflictCorridorVertically(
                flight, selectedCorridor, selectedDistM, safeRtlAlt, drone, now, speedMps);
        double effectiveCruiseAlt = Math.max(40.0, safeRtlAlt + deconflicted.altitudeOffsetM());
        String note = "RTH (" + selectedRouteMode
                + (Math.abs(deconflicted.altitudeOffsetM()) >= 0.1
                        ? ", altOffset=" + contingencyCalculator.formatSignedOffset(deconflicted.altitudeOffsetM()) + "m"
                        : "")
                + "): " + reason;

        Flight savedFlight = support.persistContingencyCorridor(
                id, flight, null, deconflicted.corridor(), note, flight.getDepartureHubId(), reason);
        String cmdPayload = FlightContingencyCommandSupport.serializeContingencyCommandPayload(
                "flight-rth", "backtrack".equals(selectedRouteMode) ? "BACKTRACK" : "DIRECT",
                flight.getDepartureHubId(), depLat, depLon, effectiveCruiseAlt,
                deconflicted.altitudeOffsetM(), deconflicted.corridor(), reason);
        boolean dispatched = support.dispatchContingencyCommand(flight, "rtl", cmdPayload);

        String marginText = contingencyCalculator.formatSignedMargin(energyCheck.marginPct());
        LocalizedMessageVm msg = FlightContingencyCommandSupport.buildPrimaryRthMessage(
                contingencyCalculator, reroutedFromBacktrack, selectedRouteMode,
                deconflicted.altitudeOffsetM(), depHubCode, marginText);

        return new FlightContingencyActionVm(
                flightMapper.toVm(savedFlight), "rth", selectedRouteMode, flight.getDepartureHubId(), depHubCode,
                airspaceVerified, deconflicted.clear(), deconflicted.altitudeOffsetM(),
                energyCheck.marginPct(), declaredProcedure, dispatched, msg.defaultMessage(), msg);
    }

    private FlightContingencyActionVm executeSafeFallback(
            String id, Flight flight, Double curLat, Double curLon, double curAlt, double safeRtlAlt,
            DroneBriefVm drone, TelemetryBriefVm tel, ZonedDateTime now, double speedMps,
            boolean blockedByAirspace, String airspaceBlockedZones, ContingencyEnergyCheck energyCheck,
            String declaredProcedure, String reason) {
        if (curLat != null && curLon != null) {
            Optional<AlternateHubCandidate> altOpt = support.findSafeAlternateHub(
                    flight, flight.getDepartureHubId(), curLat, curLon, safeRtlAlt, drone, tel, now, speedMps);
            if (altOpt.isPresent()) {
                AlternateHubCandidate alt = altOpt.get();
                HubBriefVm altHub = alt.hub();
                String altCode = FlightContingencyCommandSupport.resolveHubCode(altHub);
                DeconflictionResult deconflicted = support.deconflictCorridorVertically(
                        flight, alt.corridor(), alt.corridorDistanceM(), safeRtlAlt, drone, now, speedMps);
                double effectiveCruiseAlt = Math.max(40.0, safeRtlAlt + deconflicted.altitudeOffsetM());
                String fallbackCause = blockedByAirspace
                        ? "RTH airspace blocked (" + airspaceBlockedZones + ")"
                        : "Insufficient battery for RTH to departure hub";
                String note = "RTH safe fallback -> DIVERT to " + altCode + " (" + fallbackCause + "): " + reason;
                Flight savedFlight = support.persistContingencyCorridor(
                        id, flight, altHub.id(), deconflicted.corridor(), note, altHub.id(), note);
                String cmdPayload = FlightContingencyCommandSupport.serializeContingencyCommandPayload(
                        "flight-rth-fallback", "DIVERT", altHub.id(), altHub.location().lat(), altHub.location().lng(),
                        effectiveCruiseAlt, deconflicted.altitudeOffsetM(), deconflicted.corridor(), fallbackCause);
                boolean dispatched = support.dispatchContingencyCommand(flight, "goto", cmdPayload);
                LocalizedMessageVm msg = FlightContingencyCommandSupport.buildFallbackDivertMessage(
                        blockedByAirspace, airspaceBlockedZones, altCode,
                        contingencyCalculator.formatSignedMargin(alt.energy().marginPct()));
                return new FlightContingencyActionVm(
                        flightMapper.toVm(savedFlight), "divert", "divert", altHub.id(), altCode,
                        alt.airspaceVerified(), deconflicted.clear(), deconflicted.altitudeOffsetM(),
                        alt.energy().marginPct(), declaredProcedure, dispatched, msg.defaultMessage(), msg);
            }
        }
        List<List<Double>> landCorridor = (curLat != null && curLon != null)
                ? List.of(List.of(curLon, curLat, curAlt), List.of(curLon, curLat, 0.0)) : List.of();
        String landReason = blockedByAirspace
                ? "dynamic airspace restriction (" + airspaceBlockedZones + ")"
                : "insufficient battery for return or diversion";
        String note = "RTH safe fallback -> LAND (" + landReason + "): " + reason;
        Flight savedFlight = support.persistContingencyCorridor(id, flight, null, landCorridor, note, null, note);
        String cmdPayload = FlightContingencyCommandSupport.serializeContingencyCommandPayload(
                "flight-rth-fallback", "LAND", null, curLat, curLon, curAlt, 0.0, landCorridor, landReason);
        boolean dispatched = support.dispatchContingencyCommand(flight, "land", cmdPayload);
        LocalizedMessageVm msg = FlightContingencyCommandSupport.buildFallbackLandMessage(landReason);
        return new FlightContingencyActionVm(flightMapper.toVm(savedFlight), "land", "land", null, null, false, true,
                0.0, energyCheck.marginPct(), declaredProcedure, dispatched, msg.defaultMessage(), msg);
    }
}
