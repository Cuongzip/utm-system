package com.utm.flightops.flight.application;

import com.utm.commonlibrary.exception.NotFoundException;
import com.utm.flightops.flight.api.viewmodel.client.DroneBriefVm;
import com.utm.flightops.flight.api.viewmodel.flight.SoraAssessmentVm;
import com.utm.flightops.flight.domain.model.AirRiskClass;
import com.utm.flightops.flight.domain.model.AirspaceEncounterCategory;
import com.utm.flightops.flight.domain.model.FlightType;
import com.utm.flightops.flight.domain.model.PopulationDensityClass;
import com.utm.flightops.flight.domain.model.RiskAssessmentLevel;
import com.utm.flightops.flight.domain.model.SailLevel;
import com.utm.flightops.flight.domain.model.VisualLineOfSightMode;
import com.utm.flightops.flight.infrastructure.client.DroneClientService;
import com.utm.flightops.flight.infrastructure.persistence.entity.Flight;
import com.utm.flightops.flight.infrastructure.persistence.repository.FlightRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("Unit Tests: SoraAssessmentServiceImpl")
class SoraAssessmentServiceImplTest {

    @Mock
    private FlightRepository flightRepository;

    @Mock
    private DroneClientService droneClientService;

    private SoraAssessmentServiceImpl soraAssessmentService;

    @BeforeEach
    void setUp() {
        soraAssessmentService = SoraAssessmentServiceImpl.createForTest(flightRepository, droneClientService);
    }

    private DroneBriefVm buildDrone(double maxSpeed, double mtowKg) {
        return new DroneBriefVm(
                "drone-1", "VN-SORA-01", "available", 500.0, 2.0,
                320.0, 260.0, 15.0, 98.0, 12.0, 45.0,
                "hub-1", "hub-1", 100.0, 25000.0,
                "SN-SORA-001", maxSpeed, 150.0, mtowKg);
    }

    @Test
    @DisplayName("Sub-250g low-speed UA receives iGRC 1 and EXEMPT license regardless of population density")
    void assess_sub250gLowSpeed_forcesIgrc1AndLowContainment() {
        Flight flight = Flight.builder()
                .id("fl-micro")
                .droneId("drone-micro")
                .flightType(FlightType.TRAINING)
                .vlosMode(VisualLineOfSightMode.VLOS)
                .populationDensityClass(PopulationDensityClass.URBAN_UNDER_5000)
                .airspaceEncounterCategory(AirspaceEncounterCategory.AEC_12)
                .cruisingAltitudeM(30.0)
                .build();

        SoraAssessmentVm result = soraAssessmentService.assess(flight, buildDrone(18.0, 0.22));

        assertThat(result.initialGrc()).isEqualTo(1);
        assertThat(result.finalGrc()).isEqualTo(1);
        assertThat(result.sailLevel()).isEqualTo(SailLevel.SAIL_I);
        assertThat(result.summaryRiskLevel()).isEqualTo(RiskAssessmentLevel.LOW);
        assertThat(result.vietnamMtowClass()).isEqualTo("LOAI_1");
        assertThat(result.requiredPilotLicense()).isEqualTo("EXEMPT");
        assertThat(result.permitExempt()).isTrue();
        assertThat(result.adjacentAreaRadiusKm()).isEqualTo(5.0);
        assertThat(result.groundRiskBufferM()).isEqualTo(30.0);
        assertThat(result.tmprLevel()).isEqualTo("VLOS_DECONFLICTION");
    }

    @Test
    @DisplayName("Clamps mitigated GRC to Controlled Ground Area floor and computes SAIL from Table 7")
    void assess_groundMitigation_clampsAtControlledGroundAreaFloor() {
        Flight flight = Flight.builder()
                .id("fl-std")
                .droneId("drone-1")
                .flightType(FlightType.DELIVERY)
                .vlosMode(VisualLineOfSightMode.BVLOS)
                .populationDensityClass(PopulationDensityClass.SUBURBAN_UNDER_500)
                .groundMitigationScore(4)
                .airspaceEncounterCategory(AirspaceEncounterCategory.AEC_10)
                .cruisingAltitudeM(120.0)
                .build();

        SoraAssessmentVm result = soraAssessmentService.assess(flight, buildDrone(20.0, 5.5));

        assertThat(result.initialGrc()).isEqualTo(5);
        assertThat(result.controlledGroundAreaFloor()).isEqualTo(1);
        assertThat(result.finalGrc()).isEqualTo(1);
        assertThat(result.initialArc()).isEqualTo(AirRiskClass.ARC_B);
        assertThat(result.residualArc()).isEqualTo(AirRiskClass.ARC_B);
        assertThat(result.sailLevel()).isEqualTo(SailLevel.SAIL_II);
        assertThat(result.tmprLevel()).isEqualTo("LOW");
        assertThat(result.tmprMaxRiskRatio()).isEqualTo(0.66);
        assertThat(result.adjacentAreaRadiusKm()).isEqualTo(5.0);
        assertThat(result.groundRiskBufferM()).isEqualTo(120.0);
        assertThat(result.vietnamMtowClass()).isEqualTo("LOAI_3");
        assertThat(result.requiredPilotLicense()).isEqualTo("CLASS_B");
        assertThat(result.permitAuthority()).isEqualTo("CUC_TAC_CHIEN");
    }

    @Test
    @DisplayName("Applies VLL strategic ARC reduction only for AEC_7..9 and refuses double reduction outside VLL")
    void assess_strategicArcReduction_appliesOnlyForAec7To9() {
        Flight vllFlight = Flight.builder()
                .id("fl-vll")
                .populationDensityClass(PopulationDensityClass.RURAL_UNDER_50)
                .groundMitigationScore(1)
                .airspaceEncounterCategory(AirspaceEncounterCategory.AEC_9)
                .arcStrategicMitigation(1)
                .cruisingAltitudeM(80.0)
                .build();

        SoraAssessmentVm vllResult = soraAssessmentService.assess(vllFlight, buildDrone(30.0, 8.0));

        assertThat(vllResult.initialArc()).isEqualTo(AirRiskClass.ARC_C);
        assertThat(vllResult.arcStrategicMitigationApplied()).isEqualTo(1);
        assertThat(vllResult.residualArc()).isEqualTo(AirRiskClass.ARC_B);
        assertThat(vllResult.permitAuthority()).isEqualTo("BO_TU_LENH_QUAN_KHU");

        Flight nonVllFlight = Flight.builder()
                .id("fl-non-vll")
                .populationDensityClass(PopulationDensityClass.RURAL_UNDER_50)
                .airspaceEncounterCategory(AirspaceEncounterCategory.AEC_5)
                .arcStrategicMitigation(1)
                .cruisingAltitudeM(210.0)
                .build();

        SoraAssessmentVm nonVllResult = soraAssessmentService.assess(nonVllFlight, buildDrone(30.0, 8.0));

        assertThat(nonVllResult.initialArc()).isEqualTo(AirRiskClass.ARC_C);
        assertThat(nonVllResult.arcStrategicMitigationApplied()).isEqualTo(0);
        assertThat(nonVllResult.residualArc()).isEqualTo(AirRiskClass.ARC_C);
        assertThat(nonVllResult.adjacentAreaRadiusKm()).isEqualTo(5.4);
        assertThat(nonVllResult.supervisionAuthority()).isEqualTo("PK_KQ_REGIONAL_CENTER");
    }

    @Test
    @DisplayName("Marks SAIL as CERTIFIED when Final GRC exceeds 7 or gathering exceeds SORA envelope")
    void assess_highDensityFinalGrcAbove7_requiresCertifiedCategory() {
        Flight flight = Flight.builder()
                .id("fl-cert")
                .populationDensityClass(PopulationDensityClass.GATHERING_OVER_50000)
                .groundMitigationScore(0)
                .airspaceEncounterCategory(AirspaceEncounterCategory.AEC_8)
                .cruisingAltitudeM(60.0)
                .build();

        SoraAssessmentVm result = soraAssessmentService.assess(flight, buildDrone(30.0, 10.0));

        assertThat(result.finalGrc()).isGreaterThan(7);
        assertThat(result.sailLevel()).isEqualTo(SailLevel.CERTIFIED);
        assertThat(result.certifiedCategoryRequired()).isTrue();
        assertThat(result.summaryRiskLevel()).isEqualTo(RiskAssessmentLevel.HIGH);
    }

    @Test
    @DisplayName("Persists computed SORA columns and JSONB snapshot onto flight")
    void assessAndPersistFlight_existingFlight_savesUpdatedFields() {
        Flight flight = Flight.builder()
                .id("fl-persist")
                .droneId("drone-1")
                .populationDensityClass(PopulationDensityClass.SUBURBAN_UNDER_500)
                .groundMitigationScore(1)
                .airspaceEncounterCategory(AirspaceEncounterCategory.AEC_10)
                .cruisingAltitudeM(90.0)
                .build();
        when(flightRepository.findById("fl-persist")).thenReturn(Optional.of(flight));
        when(droneClientService.getDroneById("drone-1")).thenReturn(Optional.of(buildDrone(22.0, 4.0)));
        when(flightRepository.saveAndFlush(any(Flight.class))).thenAnswer(inv -> inv.getArgument(0));

        SoraAssessmentVm result = soraAssessmentService.assessAndPersistFlight("fl-persist");

        assertThat(result.sailLevel()).isNotNull();
        assertThat(flight.getInitialGrc()).isEqualTo(result.initialGrc());
        assertThat(flight.getFinalGrc()).isEqualTo(result.finalGrc());
        assertThat(flight.getSailLevel()).isEqualTo(result.sailLevel());
        assertThat(flight.getSoraAssessmentJson()).isEqualTo(result);
        verify(flightRepository).saveAndFlush(flight);
    }

    @Test
    @DisplayName("Throws NotFoundException when flight ID does not exist")
    void assessAndPersistFlight_unknownFlight_throwsNotFoundException() {
        when(flightRepository.findById("missing")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> soraAssessmentService.assessAndPersistFlight("missing"))
                .isInstanceOf(NotFoundException.class);
    }
}
