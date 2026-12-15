package com.utm.registry.hub.domain.policy;

import com.utm.commonlibrary.exception.BadRequestException;
import com.utm.registry.hub.domain.model.HubGeometrySpec;
import com.utm.registry.hub.domain.model.VertiportClass;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class HubGeometryComplianceEvaluator {

    private static final double EPS = 1e-6;

    public record EvaluationResult(Boolean compliant, List<String> violations) {
    }

    private HubGeometryComplianceEvaluator() {
    }

    public static void validateInputs(HubGeometrySpec spec) {
        if (spec == null) {
            return;
        }
        assertPositive(spec.controllingDimensionDM(), "Controlling dimension D");
        assertPositive(spec.propulsionDimensionRdM(), "Propulsion dimension RD");
        assertPositive(spec.tlofDiameterM(), "TLOF diameter");
        assertPositive(spec.fatoDiameterM(), "FATO diameter");
        assertPositive(spec.safetyAreaWidthM(), "Safety area width");
        assertPositive(spec.dcaRadiusM(), "Downwash caution area radius");

        if (spec.surfaceSlopePct() != null && (spec.surfaceSlopePct() < 0.0 || spec.surfaceSlopePct() > 100.0)) {
            throw new BadRequestException("Vertiport surface slope percentage must be between 0 and 100");
        }
        assertBearing(spec.approachBearingDeg(), "Approach bearing");
        assertBearing(spec.departureBearingDeg(), "Departure bearing");
    }

    public static EvaluationResult evaluate(HubGeometrySpec spec) {
        if (spec == null) {
            return new EvaluationResult(null, List.of());
        }
        Double d = spec.controllingDimensionDM();
        Double rd = spec.propulsionDimensionRdM();
        boolean hasD = d != null && d > 0.0;
        boolean hasRd = rd != null && rd > 0.0;
        if (!hasD && !hasRd) {
            return new EvaluationResult(null, List.of());
        }

        double dVal = hasD ? d : 0.0;
        double rdVal = hasRd ? rd : 0.0;
        VertiportClass vClass = spec.vertiportClass() != null ? spec.vertiportClass() : VertiportClass.CARGO_UAS;

        List<String> violations = new ArrayList<>();

        double minTlof = Math.max(0.83 * dVal, rdVal);
        if (vClass == VertiportClass.TRANSPORT) {
            minTlof = Math.max(minTlof, 15.2);
        } else if (vClass == VertiportClass.HOSPITAL) {
            minTlof = Math.max(minTlof, 12.2);
        }
        if (spec.tlofDiameterM() == null) {
            violations.add("TLOF diameter is required when controlling dimension D or RD is specified");
        } else if (spec.tlofDiameterM() + EPS < minTlof) {
            violations.add(String.format(Locale.ROOT,
                    "TLOF diameter %.2f m is below minimum %.2f m", spec.tlofDiameterM(), minTlof));
        }

        double fatoFactor = vClass == VertiportClass.TRANSPORT ? 1.66 : 1.50;
        double minFato = Math.max(fatoFactor * dVal, 2.0 * rdVal);
        if (vClass == VertiportClass.TRANSPORT) {
            minFato = Math.max(minFato, 30.5);
        }
        if (spec.fatoDiameterM() == null) {
            violations.add("FATO diameter is required when controlling dimension D or RD is specified");
        } else if (spec.fatoDiameterM() + EPS < minFato) {
            violations.add(String.format(Locale.ROOT,
                    "FATO diameter %.2f m is below minimum %.2f m", spec.fatoDiameterM(), minFato));
        }

        if (hasD && spec.fatoDiameterM() != null && spec.tlofDiameterM() != null) {
            double delta = spec.fatoDiameterM() - spec.tlofDiameterM();
            double minDelta = 0.68 * dVal;
            if (delta + EPS < minDelta) {
                violations.add(String.format(Locale.ROOT,
                        "FATO-to-TLOF clearance %.2f m is below minimum 0.68*D (%.2f m)", delta, minDelta));
            }
        }

        double saFactor = switch (vClass) {
            case TRANSPORT -> 0.42;
            case EVTOL_VERTIPORT -> 0.50;
            default -> 0.25;
        };
        double saFloor = vClass == VertiportClass.TRANSPORT ? 9.1 : 3.0;
        double minSa = Math.max(saFloor, saFactor * dVal);
        if (spec.safetyAreaWidthM() == null) {
            violations.add("Safety area width is required when controlling dimension D or RD is specified");
        } else if (spec.safetyAreaWidthM() + EPS < minSa) {
            violations.add(String.format(Locale.ROOT,
                    "Safety area width %.2f m is below minimum %.2f m", spec.safetyAreaWidthM(), minSa));
        }

        if (spec.dcaRadiusM() != null && spec.fatoDiameterM() != null && spec.safetyAreaWidthM() != null) {
            double minDca = (spec.fatoDiameterM() / 2.0) + spec.safetyAreaWidthM();
            if (spec.dcaRadiusM() <= minDca + EPS) {
                violations.add(String.format(Locale.ROOT,
                        "Downwash caution area radius %.2f m must exceed FATO/2 + SA (%.2f m)",
                        spec.dcaRadiusM(), minDca));
            }
        }

        if (spec.surfaceSlopePct() != null && spec.surfaceSlopePct() > 2.0 + EPS) {
            violations.add(String.format(Locale.ROOT,
                    "Surface slope %.2f%% exceeds maximum 2.00%%", spec.surfaceSlopePct()));
        }

        if (Boolean.FALSE.equals(spec.windConeInstalled())) {
            violations.add("Wind cone indicator is required for vertiport operations");
        }

        if (Boolean.TRUE.equals(spec.emiHazardPresent())) {
            violations.add("Active EMI hazard reported at vertiport site");
        }

        if (spec.approachBearingDeg() != null && spec.departureBearingDeg() != null) {
            double rawDiff = Math.abs(spec.approachBearingDeg() - spec.departureBearingDeg()) % 360.0;
            double angularSep = rawDiff > 180.0 ? 360.0 - rawDiff : rawDiff;
            if (angularSep + EPS < 90.0) {
                violations.add(String.format(Locale.ROOT,
                        "Approach and departure bearings separation %.1f deg is below minimum 90.0 deg",
                        angularSep));
            }
        }

        return new EvaluationResult(violations.isEmpty(), List.copyOf(violations));
    }

    private static void assertPositive(Double value, String label) {
        if (value != null && value <= 0.0) {
            throw new BadRequestException(label + " must be positive (> 0)");
        }
    }

    private static void assertBearing(Double value, String label) {
        if (value != null && (value < 0.0 || value >= 360.0)) {
            throw new BadRequestException(label + " must be in range [0, 360) degrees");
        }
    }
}
