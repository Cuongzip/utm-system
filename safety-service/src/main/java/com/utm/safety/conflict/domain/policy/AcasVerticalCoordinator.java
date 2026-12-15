package com.utm.safety.conflict.domain.policy;

import com.utm.safety.conflict.domain.model.AcasVerticalPlan;
import com.utm.safety.conflict.domain.model.CpaResult;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

public class AcasVerticalCoordinator {

    private static final double ACAS_NON_CROSSING_TCPA_SEC = 12.0;

    public AcasVerticalPlan computeCoordinatedVerticalPlan(
            String flightAId, String flightALabel, String droneAId, double altA,
            String flightBId, String flightBLabel, String droneBId, double altB,
            SeraPriorityPolicy.Decision sera, CpaResult cpa, double criticalVerticalM) {
        boolean singleSidedYield = sera != null && sera.giveWayFlightId() != null
                && ("SERA_3210_MANNED_PRIORITY".equals(sera.rightOfWayRule())
                        || "SERA_3210_SPECIAL_OPS".equals(sera.rightOfWayRule())
                        || "SERA_3210_PRIORITY".equals(sera.rightOfWayRule()));
        if (singleSidedYield) {
            return computeSingleSidedYieldPlan(
                    flightAId, flightALabel, droneAId, altA,
                    flightBId, flightBLabel, droneBId, altB,
                    sera, cpa, criticalVerticalM);
        }
        return computeBilateralVerticalPlan(
                flightAId, flightALabel, droneAId, altA,
                flightBId, flightBLabel, droneBId, altB);
    }

    private AcasVerticalPlan computeSingleSidedYieldPlan(
            String flightAId, String flightALabel, String droneAId, double altA,
            String flightBId, String flightBLabel, String droneBId, double altB,
            SeraPriorityPolicy.Decision sera, CpaResult cpa, double criticalVerticalM) {
        boolean aYields = sera.giveWayFlightId().equals(flightAId);
        String yieldFlightId = aYields ? flightAId : flightBId;
        String yieldLabel = aYields ? flightALabel : flightBLabel;
        String yieldDroneId = aYields ? droneAId : droneBId;
        double yieldAlt = aYields ? altA : altB;
        String keeperLabel = aYields ? flightBLabel : flightALabel;
        double keeperAlt = aYields ? altB : altA;

        double effectiveTcpa = cpa == null
                ? 0.0
                : (cpa.acasRaBreachPredicted() ? Math.min(cpa.tcpa(), cpa.acasRaEntrySec()) : cpa.tcpa());
        boolean imminentNonCrossingGuard = effectiveTcpa < ACAS_NON_CROSSING_TCPA_SEC;

        boolean climb = yieldAlt >= keeperAlt;
        double targetAlt = climb
                ? Math.min(145.0, Math.max(Math.round(yieldAlt + 35.0), Math.round(keeperAlt + 45.0)))
                : Math.max(35.0, Math.min(Math.round(yieldAlt - 35.0), Math.round(keeperAlt - 45.0)));
        double nonCrossingSep = Math.abs(targetAlt - keeperAlt);
        boolean blockCrossingDescent = imminentNonCrossingGuard && yieldAlt > keeperAlt
                && nonCrossingSep >= criticalVerticalM;
        boolean blockCrossingClimb = imminentNonCrossingGuard && yieldAlt < keeperAlt
                && nonCrossingSep >= criticalVerticalM;
        if (climb && nonCrossingSep < 40.0 && keeperAlt - 45.0 >= 35.0 && !blockCrossingDescent) {
            climb = false;
            targetAlt = Math.max(35.0, Math.round(keeperAlt - 45.0));
        } else if (!climb && nonCrossingSep < 40.0 && keeperAlt + 45.0 <= 145.0 && !blockCrossingClimb) {
            climb = true;
            targetAlt = Math.min(145.0, Math.round(keeperAlt + 45.0));
        }

        String summary = String.format(Locale.US,
                "ACAS RA active (SERA priority): %s %s to %.0fm (yielding right-of-way to %s)",
                yieldLabel, climb ? "climbing" : "descending", targetAlt, keeperLabel);
        Map<String, Object> actions = new LinkedHashMap<>();
        actions.put("mode", "ACAS_COORDINATED_VERTICAL");
        if (climb) {
            actions.put("climberFlightId", yieldFlightId);
            if (yieldDroneId != null && !yieldDroneId.isBlank()) {
                actions.put("climberDroneId", yieldDroneId);
            }
            actions.put("climberTargetAltM", targetAlt);
        } else {
            actions.put("descenderFlightId", yieldFlightId);
            if (yieldDroneId != null && !yieldDroneId.isBlank()) {
                actions.put("descenderDroneId", yieldDroneId);
            }
            actions.put("descenderTargetAltM", targetAlt);
        }
        actions.put("rightOfWayRule", sera.rightOfWayRule());
        actions.put("summary", summary);
        return climb
                ? new AcasVerticalPlan(yieldFlightId, yieldDroneId, targetAlt, null, null, 0.0, actions)
                : new AcasVerticalPlan(null, null, 0.0, yieldFlightId, yieldDroneId, targetAlt, actions);
    }

    private AcasVerticalPlan computeBilateralVerticalPlan(
            String flightAId, String flightALabel, String droneAId, double altA,
            String flightBId, String flightBLabel, String droneBId, double altB) {
        boolean aClimbs = Math.abs(altA - altB) >= 3.0 ? altA > altB : flightAId.compareTo(flightBId) < 0;
        String climberFlightId = aClimbs ? flightAId : flightBId;
        String climberLabel = aClimbs ? flightALabel : flightBLabel;
        String climberDroneId = aClimbs ? droneAId : droneBId;
        double climberBaseAlt = aClimbs ? altA : altB;
        String descenderFlightId = aClimbs ? flightBId : flightAId;
        String descenderLabel = aClimbs ? flightBLabel : flightALabel;
        String descenderDroneId = aClimbs ? droneBId : droneAId;
        double descenderBaseAlt = aClimbs ? altB : altA;

        double descenderTarget = Math.max(35.0, Math.round(descenderBaseAlt - 30.0));
        double climberTarget = Math.min(145.0, Math.max(Math.round(climberBaseAlt + 30.0), descenderTarget + 45.0));
        if (climberTarget - descenderTarget < 40.0 && descenderTarget > 35.0) {
            descenderTarget = Math.max(35.0, climberTarget - 45.0);
        }
        String summary = String.format(Locale.US,
                "ACAS RA active: %s climbing to %.0fm, %s descending to %.0fm",
                climberLabel, climberTarget, descenderLabel, descenderTarget);
        Map<String, Object> actions = new LinkedHashMap<>();
        actions.put("mode", "ACAS_COORDINATED_VERTICAL");
        actions.put("climberFlightId", climberFlightId);
        if (climberDroneId != null && !climberDroneId.isBlank()) {
            actions.put("climberDroneId", climberDroneId);
        }
        actions.put("climberTargetAltM", climberTarget);
        actions.put("descenderFlightId", descenderFlightId);
        if (descenderDroneId != null && !descenderDroneId.isBlank()) {
            actions.put("descenderDroneId", descenderDroneId);
        }
        actions.put("descenderTargetAltM", descenderTarget);
        actions.put("summary", summary);
        return new AcasVerticalPlan(
                climberFlightId, climberDroneId, climberTarget,
                descenderFlightId, descenderDroneId, descenderTarget, actions);
    }
}
