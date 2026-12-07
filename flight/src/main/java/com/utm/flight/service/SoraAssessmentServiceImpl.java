package com.utm.flight.service;

import com.utm.commonlibrary.constants.MessageCode;
import com.utm.commonlibrary.exception.NotFoundException;
import com.utm.flight.model.Flight;
import com.utm.flight.model.enumeration.AirRiskClass;
import com.utm.flight.model.enumeration.AirspaceEncounterCategory;
import com.utm.flight.model.enumeration.FlightType;
import com.utm.flight.model.enumeration.PopulationDensityClass;
import com.utm.flight.model.enumeration.SailLevel;
import com.utm.flight.model.enumeration.VisualLineOfSightMode;
import com.utm.flight.repository.FlightRepository;
import com.utm.flight.service.client.DroneClientService;
import com.utm.flight.viewmodel.client.DroneBriefVm;
import com.utm.flight.viewmodel.flight.SoraAssessmentVm;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class SoraAssessmentServiceImpl implements SoraAssessmentService {

    private static final int[][] IGRC_TABLE = {
            {1, 1, 2, 3, 3},
            {2, 3, 4, 5, 6},
            {3, 4, 5, 6, 7},
            {4, 5, 6, 7, 8},
            {5, 6, 7, 8, 9},
            {6, 7, 8, 9, 10},
            {7, 8, 99, 99, 99}
    };

    private final FlightRepository flightRepository;
    private final DroneClientService droneClientService;

    @Override
    public SoraAssessmentVm assess(Flight flight, DroneBriefVm drone) {
        PopulationDensityClass densityClass = flight.getPopulationDensityClass() != null
                ? flight.getPopulationDensityClass()
                : PopulationDensityClass.SUBURBAN_UNDER_500;
        int requestedGroundMitigation = clamp(
                flight.getGroundMitigationScore() != null ? flight.getGroundMitigationScore() : 0,
                0,
                4
        );

        double actualPayloadKg = flight.getPayloadWeightKg() != null ? Math.max(0.0, flight.getPayloadWeightKg()) : 0.0;
        double structuralPayloadRefKg = (drone != null && drone.maxPayload() != null && drone.maxPayload() > 0)
                ? Math.max(actualPayloadKg, drone.maxPayload())
                : (flight.getPayloadWeightKg() != null ? actualPayloadKg : 2.0);
        double batteryWh = drone != null && drone.batteryCapacityWh() != null ? drone.batteryCapacityWh() : 300.0;
        double uaWeightKg = (drone != null && drone.mtowKg() != null && drone.mtowKg() > 0)
                ? drone.mtowKg()
                : estimateUaWeightKg(actualPayloadKg, structuralPayloadRefKg, batteryWh);
        double dimensionM = estimateCharacteristicDimensionM(uaWeightKg);
        double maxSpeedMs = (drone != null && drone.maxSpeed() != null && drone.maxSpeed() > 0)
                ? drone.maxSpeed()
                : (drone != null && drone.cruiseSpeedMs() != null && drone.cruiseSpeedMs() > 0
                ? drone.cruiseSpeedMs() * 1.25
                : 20.0);
        double cruisingAltitudeM = flight.getCruisingAltitudeM() != null ? flight.getCruisingAltitudeM() : 80.0;
        double peakAltitudeM = computePeakAltitudeM(flight, cruisingAltitudeM);
        VisualLineOfSightMode vlosMode = flight.getVlosMode() != null
                ? flight.getVlosMode()
                : VisualLineOfSightMode.BVLOS;

        int dimSpeedBucket = resolveDimensionSpeedBucket(dimensionM, maxSpeedMs);
        int densityRow = resolveDensityRow(densityClass);
        int controlledGroundAreaFloor = IGRC_TABLE[0][dimSpeedBucket];

        List<String> notes = new ArrayList<>();
        int initialGrc;
        int finalGrc;
        boolean certifiedRequired = false;

        if (uaWeightKg <= 0.25 && maxSpeedMs <= 25.0) {
            initialGrc = 1;
            finalGrc = 1;
            notes.add("UA <= 0.25 kg and <= 25 m/s receives iGRC 1 under SORA v2.5 Table 2.");
        } else {
            initialGrc = IGRC_TABLE[densityRow][dimSpeedBucket];
            if (initialGrc >= 99) {
                initialGrc = 10;
                finalGrc = 10;
                certifiedRequired = true;
                notes.add("Population density and aircraft energy exceed SORA envelope; Certified category required.");
            } else {
                finalGrc = Math.max(controlledGroundAreaFloor, initialGrc - requestedGroundMitigation);
                if (finalGrc > 7) {
                    certifiedRequired = true;
                    notes.add("Final GRC exceeds 7 after mitigations; Certified category required under SORA v2.5.");
                }
            }
        }

        AirspaceEncounterCategory aec = flight.getAirspaceEncounterCategory() != null
                ? flight.getAirspaceEncounterCategory()
                : inferAirspaceEncounterCategory(peakAltitudeM, densityClass);
        AirRiskClass initialArc = aec.getInitialArc();

        int requestedArcMitigation = clamp(
                flight.getArcStrategicMitigation() != null ? flight.getArcStrategicMitigation() : 0,
                0,
                1
        );
        int appliedArcMitigation = (requestedArcMitigation > 0 && aec.isVllEligibleForCommonStructureReduction())
                ? 1
                : 0;
        if (requestedArcMitigation > 0 && appliedArcMitigation == 0) {
            notes.add("Strategic VLL ARC reduction per Annex C Section 6.3 applies only to AEC_7, AEC_8, and AEC_9.");
        }
        AirRiskClass residualArc = reduceArc(initialArc, appliedArcMitigation);

        SailLevel sailLevel = certifiedRequired
                ? SailLevel.CERTIFIED
                : determineSailLevel(finalGrc, residualArc);
        if (sailLevel == SailLevel.CERTIFIED) {
            certifiedRequired = true;
        }

        double adjacentAreaRadiusKm = uaWeightKg <= 0.25
                ? 5.0
                : round2(clampDouble((maxSpeedMs * 180.0) / 1000.0, 5.0, 35.0));
        double groundRiskBufferM = round2(Math.max(15.0, peakAltitudeM));

        String tmprLevel = resolveTmprLevel(vlosMode, residualArc);
        Double tmprRiskRatio = resolveTmprRiskRatio(vlosMode, residualArc);

        String mtowClass = resolveVietnamMtowClass(uaWeightKg);
        boolean specialOp = Boolean.TRUE.equals(flight.getSpecialOperation())
                || flight.getFlightType() == FlightType.EMERGENCY;
        boolean permitExempt = specialOp || (uaWeightKg < 0.25 && vlosMode == VisualLineOfSightMode.VLOS
                && (flight.getFlightType() == FlightType.TRAINING || flight.getFlightType() == FlightType.TEST));
        String requiredPilotLicense = resolveRequiredPilotLicense(uaWeightKg, vlosMode);
        String permitAuthority = resolveVietnamPermitAuthority(peakAltitudeM, permitExempt, specialOp);
        String supervisionAuthority = resolveVietnamSupervisionAuthority(peakAltitudeM);

        return new SoraAssessmentVm(
                densityClass,
                requestedGroundMitigation,
                aec,
                requestedArcMitigation,
                appliedArcMitigation,
                round2(uaWeightKg),
                round2(dimensionM),
                round2(maxSpeedMs),
                round2(peakAltitudeM),
                vlosMode,
                initialGrc,
                finalGrc,
                controlledGroundAreaFloor,
                initialArc,
                residualArc,
                sailLevel,
                sailLevel.getSummaryRiskLevel(),
                certifiedRequired,
                adjacentAreaRadiusKm,
                groundRiskBufferM,
                tmprLevel,
                tmprRiskRatio,
                buildKeyOsoLevels(sailLevel),
                mtowClass,
                requiredPilotLicense,
                permitAuthority,
                supervisionAuthority,
                permitExempt,
                List.copyOf(notes),
                ZonedDateTime.now(ZoneOffset.UTC)
        );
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

    private double computePeakAltitudeM(Flight flight, double cruisingAltitudeM) {
        double peak = cruisingAltitudeM;
        if (flight.getMaxAltitudeM() != null && flight.getMaxAltitudeM() > peak) {
            peak = flight.getMaxAltitudeM();
        }
        if (flight.getPlannedRoute() != null && flight.getPlannedRoute().coordinates() != null) {
            for (List<Double> coord : flight.getPlannedRoute().coordinates()) {
                if (coord != null && coord.size() >= 3 && coord.get(2) != null && coord.get(2) > peak) {
                    peak = coord.get(2);
                }
            }
        }
        return peak;
    }

    private double estimateUaWeightKg(double actualPayloadKg, double structuralPayloadRefKg, double batteryWh) {
        double batteryMassKg = Math.max(0.5, batteryWh / 180.0);
        double dryAirframeKg = 1.5 + (structuralPayloadRefKg * 1.2) + batteryMassKg;
        return Math.max(1.2, dryAirframeKg + actualPayloadKg);
    }

    private double estimateCharacteristicDimensionM(double uaWeightKg) {
        if (uaWeightKg <= 2.0) {
            return 0.65;
        }
        if (uaWeightKg <= 15.0) {
            return 1.5;
        }
        if (uaWeightKg <= 60.0) {
            return 2.6;
        }
        return 4.5;
    }

    private int resolveDimensionSpeedBucket(double dimensionM, double maxSpeedMs) {
        if (dimensionM <= 1.0 && maxSpeedMs <= 25.0) {
            return 0;
        }
        if (dimensionM <= 3.0 && maxSpeedMs <= 35.0) {
            return 1;
        }
        if (dimensionM <= 8.0 && maxSpeedMs <= 75.0) {
            return 2;
        }
        if (dimensionM <= 20.0 && maxSpeedMs <= 120.0) {
            return 3;
        }
        return 4;
    }

    private int resolveDensityRow(PopulationDensityClass densityClass) {
        return switch (densityClass) {
            case CONTROLLED_GROUND_AREA -> 0;
            case SPARSE_UNDER_5 -> 1;
            case RURAL_UNDER_50 -> 2;
            case SUBURBAN_UNDER_500 -> 3;
            case URBAN_UNDER_5000 -> 4;
            case DENSE_URBAN_UNDER_50000 -> 5;
            case GATHERING_OVER_50000 -> 6;
        };
    }

    private AirspaceEncounterCategory inferAirspaceEncounterCategory(
            double cruisingAltitudeM,
            PopulationDensityClass densityClass
    ) {
        boolean urban = densityClass == PopulationDensityClass.URBAN_UNDER_5000
                || densityClass == PopulationDensityClass.DENSE_URBAN_UNDER_50000
                || densityClass == PopulationDensityClass.GATHERING_OVER_50000;
        if (cruisingAltitudeM > 152.4) {
            return urban ? AirspaceEncounterCategory.AEC_4 : AirspaceEncounterCategory.AEC_5;
        }
        return urban ? AirspaceEncounterCategory.AEC_9 : AirspaceEncounterCategory.AEC_10;
    }

    private AirRiskClass reduceArc(AirRiskClass initialArc, int steps) {
        if (steps <= 0) {
            return initialArc;
        }
        return switch (initialArc) {
            case ARC_D -> AirRiskClass.ARC_C;
            case ARC_C -> AirRiskClass.ARC_B;
            case ARC_B, ARC_A -> AirRiskClass.ARC_A;
        };
    }

    private SailLevel determineSailLevel(int finalGrc, AirRiskClass residualArc) {
        if (finalGrc > 7) {
            return SailLevel.CERTIFIED;
        }
        return switch (finalGrc) {
            case 1, 2 -> switch (residualArc) {
                case ARC_A -> SailLevel.SAIL_I;
                case ARC_B -> SailLevel.SAIL_II;
                case ARC_C -> SailLevel.SAIL_IV;
                case ARC_D -> SailLevel.SAIL_VI;
            };
            case 3 -> switch (residualArc) {
                case ARC_A, ARC_B -> SailLevel.SAIL_II;
                case ARC_C -> SailLevel.SAIL_IV;
                case ARC_D -> SailLevel.SAIL_VI;
            };
            case 4 -> switch (residualArc) {
                case ARC_A, ARC_B -> SailLevel.SAIL_III;
                case ARC_C -> SailLevel.SAIL_IV;
                case ARC_D -> SailLevel.SAIL_VI;
            };
            case 5 -> switch (residualArc) {
                case ARC_A, ARC_B, ARC_C -> SailLevel.SAIL_IV;
                case ARC_D -> SailLevel.SAIL_VI;
            };
            case 6 -> residualArc == AirRiskClass.ARC_D ? SailLevel.SAIL_VI : SailLevel.SAIL_V;
            default -> SailLevel.SAIL_VI;
        };
    }

    private String resolveTmprLevel(VisualLineOfSightMode vlosMode, AirRiskClass residualArc) {
        if (vlosMode == VisualLineOfSightMode.VLOS) {
            return "VLOS_DECONFLICTION";
        }
        return switch (residualArc) {
            case ARC_A -> "NONE";
            case ARC_B -> "LOW";
            case ARC_C -> "MEDIUM";
            case ARC_D -> "HIGH";
        };
    }

    private Double resolveTmprRiskRatio(VisualLineOfSightMode vlosMode, AirRiskClass residualArc) {
        if (vlosMode == VisualLineOfSightMode.VLOS) {
            return null;
        }
        return switch (residualArc) {
            case ARC_A -> null;
            case ARC_B -> 0.66;
            case ARC_C -> 0.33;
            case ARC_D -> 0.10;
        };
    }

    private Map<String, String> buildKeyOsoLevels(SailLevel sailLevel) {
        Map<String, String> osos = new LinkedHashMap<>();
        String level = switch (sailLevel) {
            case SAIL_I, SAIL_II -> "L";
            case SAIL_III, SAIL_IV -> "M";
            case SAIL_V, SAIL_VI, CERTIFIED -> "H";
        };
        osos.put("OSO#06", sailLevel == SailLevel.SAIL_I ? "NR" : level);
        osos.put("OSO#07", sailLevel == SailLevel.SAIL_I ? "NR" : level);
        osos.put("OSO#08", level);
        osos.put("OSO#13", sailLevel == SailLevel.SAIL_I ? "NR" : (sailLevel == SailLevel.SAIL_II ? "L" : level));
        osos.put("OSO#23", sailLevel == SailLevel.SAIL_I ? "L" : level);
        return Map.copyOf(osos);
    }

    private String resolveVietnamMtowClass(double uaWeightKg) {
        if (uaWeightKg < 0.25) {
            return "LOAI_1";
        }
        if (uaWeightKg < 2.0) {
            return "LOAI_2";
        }
        if (uaWeightKg < 25.0) {
            return "LOAI_3";
        }
        if (uaWeightKg < 150.0) {
            return "LOAI_4";
        }
        return "LOAI_5";
    }

    private String resolveRequiredPilotLicense(double uaWeightKg, VisualLineOfSightMode vlosMode) {
        if (uaWeightKg < 0.25) {
            return "EXEMPT";
        }
        if (uaWeightKg < 2.0 && vlosMode == VisualLineOfSightMode.VLOS) {
            return "CLASS_A";
        }
        return "CLASS_B";
    }

    private String resolveVietnamPermitAuthority(double cruisingAltitudeM, boolean permitExempt, boolean specialOp) {
        if (permitExempt) {
            return specialOp ? "URGENT_RESCUE_NOTIFICATION" : "EXEMPT_UNDER_250G_VLOS";
        }
        if (cruisingAltitudeM >= 120.0) {
            return "CUC_TAC_CHIEN";
        }
        if (cruisingAltitudeM >= 50.0) {
            return "BO_TU_LENH_QUAN_KHU";
        }
        return "BO_CHQS_TINH";
    }

    private String resolveVietnamSupervisionAuthority(double cruisingAltitudeM) {
        if (cruisingAltitudeM >= 200.0) {
            return "PK_KQ_REGIONAL_CENTER";
        }
        if (cruisingAltitudeM >= 120.0) {
            return "BO_TU_LENH_QUAN_KHU";
        }
        return "BO_CHQS_TINH";
    }

    private int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private double clampDouble(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    private double round2(double value) {
        return Math.round(value * 100.0) / 100.0;
    }
}
