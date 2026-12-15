package com.utm.flightops.flight.application;

import com.utm.commonlibrary.constants.MessageCode;
import com.utm.commonlibrary.exception.NotFoundException;
import com.utm.flightops.flight.api.viewmodel.client.DroneBriefVm;
import com.utm.flightops.flight.api.viewmodel.flight.SoraAssessmentVm;
import com.utm.flightops.flight.domain.engine.SoraAssessmentEngine;
import com.utm.flightops.flight.domain.model.FlightDomainModels.SoraAssessmentResult;
import com.utm.flightops.flight.domain.model.FlightDomainModels.SoraInput;
import com.utm.flightops.flight.infrastructure.client.DroneClientService;
import com.utm.flightops.flight.infrastructure.persistence.entity.Flight;
import com.utm.flightops.flight.infrastructure.persistence.repository.FlightRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class SoraAssessmentServiceImpl implements SoraAssessmentService {

    private final FlightRepository flightRepository;
    private final DroneClientService droneClientService;
    private final SoraAssessmentEngine soraAssessmentEngine;

    public static SoraAssessmentServiceImpl createForTest(
            FlightRepository flightRepository,
            DroneClientService droneClientService) {
        return new SoraAssessmentServiceImpl(flightRepository, droneClientService, new SoraAssessmentEngine());
    }

    @Override
    public SoraAssessmentVm assess(Flight flight, DroneBriefVm drone) {
        SoraAssessmentResult result = soraAssessmentEngine.assess(new SoraInput(
                flight.getPopulationDensityClass(),
                flight.getGroundMitigationScore(),
                flight.getAirspaceEncounterCategory(),
                flight.getArcStrategicMitigation(),
                flight.getPayloadWeightKg(),
                flight.getCruisingAltitudeM(),
                flight.getMaxAltitudeM(),
                flight.getPlannedRoute() != null ? flight.getPlannedRoute().coordinates() : null,
                flight.getVlosMode(),
                flight.getSpecialOperation(),
                flight.getFlightType(),
                drone != null ? drone.maxPayload() : null,
                drone != null ? drone.batteryCapacityWh() : null,
                drone != null ? drone.mtowKg() : null,
                drone != null ? drone.maxSpeed() : null,
                drone != null ? drone.cruiseSpeedMs() : null));
        return toVm(result);
    }

    @Override
    public SoraAssessmentVm applyAssessment(Flight flight, DroneBriefVm drone) {
        return applyAssessment(flight, assess(flight, drone));
    }

    @Override
    public SoraAssessmentVm applyAssessment(Flight flight, SoraAssessmentVm vm) {
        if (vm == null) {
            return null;
        }
        flight.setPopulationDensityClass(vm.populationDensityClass());
        flight.setGroundMitigationScore(vm.groundMitigationScore());
        flight.setAirspaceEncounterCategory(vm.airspaceEncounterCategory());
        flight.setArcStrategicMitigation(vm.arcStrategicMitigationApplied());
        flight.setInitialGrc(vm.initialGrc());
        flight.setFinalGrc(vm.finalGrc());
        flight.setInitialArc(vm.initialArc());
        flight.setResidualArc(vm.residualArc());
        flight.setSailLevel(vm.sailLevel());
        flight.setAdjacentAreaRadiusKm(vm.adjacentAreaRadiusKm());
        flight.setGroundRiskBufferM(vm.groundRiskBufferM());
        flight.setSoraAssessmentJson(vm);
        flight.setRiskAssessment(vm.summaryRiskLevel());
        return vm;
    }

    @Override
    @Transactional
    public SoraAssessmentVm assessAndPersistFlight(String flightId) {
        Flight flight = flightRepository.findById(flightId)
                .orElseThrow(() -> new NotFoundException(MessageCode.FLIGHT_NOT_FOUND, "id", flightId));
        DroneBriefVm drone = flight.getDroneId() != null
                ? droneClientService.getDroneById(flight.getDroneId()).orElse(null)
                : null;
        SoraAssessmentVm vm = applyAssessment(flight, drone);
        flightRepository.saveAndFlush(flight);
        return vm;
    }

    private static SoraAssessmentVm toVm(SoraAssessmentResult r) {
        return new SoraAssessmentVm(
                r.populationDensityClass(),
                r.groundMitigationScore(),
                r.airspaceEncounterCategory(),
                r.arcStrategicMitigationRequested(),
                r.arcStrategicMitigationApplied(),
                r.uaWeightKg(),
                r.characteristicDimensionM(),
                r.maxSpeedMs(),
                r.peakAltitudeM(),
                r.vlosMode(),
                r.initialGrc(),
                r.finalGrc(),
                r.controlledGroundAreaFloor(),
                r.initialArc(),
                r.residualArc(),
                r.sailLevel(),
                r.summaryRiskLevel(),
                r.certifiedCategoryRequired(),
                r.adjacentAreaRadiusKm(),
                r.groundRiskBufferM(),
                r.tmprLevel(),
                r.tmprMaxRiskRatio(),
                r.keyOsoLevels(),
                r.vietnamMtowClass(),
                r.requiredPilotLicense(),
                r.permitAuthority(),
                r.supervisionAuthority(),
                r.permitExempt(),
                r.notes(),
                r.assessedAt());
    }
}
