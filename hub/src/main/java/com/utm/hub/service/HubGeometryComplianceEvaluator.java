package com.utm.hub.service;

import com.utm.commonlibrary.exception.BadRequestException;
import com.utm.hub.model.Hub;
import com.utm.hub.model.enumeration.VertiportClass;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class HubGeometryComplianceEvaluator {

    private static final double EPS = 1e-6;

    public record EvaluationResult(Boolean compliant, List<String> violations) {}

    private HubGeometryComplianceEvaluator() {}

    public static void validateInputs(Hub hub) {
        if (hub == null) {
            return;
        }
        assertPositive(hub.getControllingDimensionDM(), "Controlling dimension D");
        assertPositive(hub.getPropulsionDimensionRdM(), "Propulsion dimension RD");
        assertPositive(hub.getTlofDiameterM(), "TLOF diameter");
        assertPositive(hub.getFatoDiameterM(), "FATO diameter");
        assertPositive(hub.getSafetyAreaWidthM(), "Safety area width");
        assertPositive(hub.getDcaRadiusM(), "Downwash caution area radius");

        if (hub.getSurfaceSlopePct() != null && (hub.getSurfaceSlopePct() < 0.0 || hub.getSurfaceSlopePct() > 100.0)) {
            throw new BadRequestException("Vertiport surface slope percentage must be between 0 and 100");
        }
        assertBearing(hub.getApproachBearingDeg(), "Approach bearing");
        assertBearing(hub.getDepartureBearingDeg(), "Departure bearing");
    }

    public static EvaluationResult evaluate(Hub hub) {
        if (hub == null) {
            return new EvaluationResult(null, List.of());
        }
        Double d = hub.getControllingDimensionDM();
        Double rd = hub.getPropulsionDimensionRdM();
        boolean hasD = d != null && d > 0.0;
        boolean hasRd = rd != null && rd > 0.0;
        if (!hasD && !hasRd) {
            return new EvaluationResult(null, List.of());
        }

        double dVal = hasD ? d : 0.0;
        double rdVal = hasRd ? rd : 0.0;
        VertiportClass vClass = hub.getVertiportClass() != null ? hub.getVertiportClass() : VertiportClass.CARGO_UAS;

        List<String> violations = new ArrayList<>();

        double minTlof = Math.max(0.83 * dVal, rdVal);
        if (vClass == VertiportClass.TRANSPORT) {
            minTlof = Math.max(minTlof, 15.2);
        } else if (vClass == VertiportClass.HOSPITAL) {
            minTlof = Math.max(minTlof, 12.2);
        }
        if (hub.getTlofDiameterM() == null) {
            violations.add("TLOF diameter is required when controlling dimension D or RD is specified");
        } else if (hub.getTlofDiameterM() + EPS < minTlof) {
            violations.add(String.format(Locale.ROOT,
                    "TLOF diameter %.2f m is below minimum %.2f m", hub.getTlofDiameterM(), minTlof));
        }

        double fatoFactor = vClass == VertiportClass.TRANSPORT ? 1.66 : 1.50;
        double minFato = Math.max(fatoFactor * dVal, 2.0 * rdVal);
        if (vClass == VertiportClass.TRANSPORT) {
            minFato = Math.max(minFato, 30.5);
        }
        if (hub.getFatoDiameterM() == null) {
            violations.add("FATO diameter is required when controlling dimension D or RD is specified");
        } else if (hub.getFatoDiameterM() + EPS < minFato) {
            violations.add(String.format(Locale.ROOT,
                    "FATO diameter %.2f m is below minimum %.2f m", hub.getFatoDiameterM(), minFato));
        }

        if (hasD && hub.getFatoDiameterM() != null && hub.getTlofDiameterM() != null) {
            double delta = hub.getFatoDiameterM() - hub.getTlofDiameterM();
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
        if (hub.getSafetyAreaWidthM() == null) {
            violations.add("Safety area width is required when controlling dimension D or RD is specified");
        } else if (hub.getSafetyAreaWidthM() + EPS < minSa) {
            violations.add(String.format(Locale.ROOT,
                    "Safety area width %.2f m is below minimum %.2f m", hub.getSafetyAreaWidthM(), minSa));
        }

        if (hub.getDcaRadiusM() != null && hub.getFatoDiameterM() != null && hub.getSafetyAreaWidthM() != null) {
            double minDca = (hub.getFatoDiameterM() / 2.0) + hub.getSafetyAreaWidthM();
            if (hub.getDcaRadiusM() <= minDca + EPS) {
                violations.add(String.format(Locale.ROOT,
                        "Downwash caution area radius %.2f m must exceed FATO/2 + SA (%.2f m)",
                        hub.getDcaRadiusM(), minDca));
            }
        }

        if (hub.getSurfaceSlopePct() != null && hub.getSurfaceSlopePct() > 2.0 + EPS) {
            violations.add(String.format(Locale.ROOT,
                    "Surface slope %.2f%% exceeds maximum 2.00%%", hub.getSurfaceSlopePct()));
        }

        if (Boolean.FALSE.equals(hub.getWindConeInstalled())) {
            violations.add("Wind cone indicator is required for vertiport operations");
        }

        if (Boolean.TRUE.equals(hub.getEmiHazardPresent())) {
            violations.add("Active EMI hazard reported at vertiport site");
        }

        if (hub.getApproachBearingDeg() != null && hub.getDepartureBearingDeg() != null) {
            double rawDiff = Math.abs(hub.getApproachBearingDeg() - hub.getDepartureBearingDeg()) % 360.0;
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
