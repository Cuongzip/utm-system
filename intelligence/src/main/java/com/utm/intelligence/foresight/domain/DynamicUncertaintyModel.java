package com.utm.intelligence.foresight.domain;

import com.utm.intelligence.foresight.domain.model.ForesightDomainModels.WindObservation;

import java.util.List;

public final class DynamicUncertaintyModel {

    public static final double DEFAULT_BASE_HORIZ_M = 150.0;
    public static final double DEFAULT_BASE_VERT_M = 30.0;
    public static final double DEFAULT_BASE_HORIZ_DRIFT_MPS = 0.20;
    public static final double DEFAULT_WIND_COEFF = 0.04;
    public static final double DEFAULT_MAX_HORIZ_EXPANSION_M = 100.0;
    public static final double DEFAULT_BASE_VERT_DRIFT_MPS = 0.03;
    public static final double DEFAULT_MAX_VERT_EXPANSION_M = 10.0;
    private static final double MAX_EFFECTIVE_WIND_MPS = 40.0;

    private final boolean enabled;
    private final double baseHorizM;
    private final double baseVertM;
    private final double baseHorizDriftMps;
    private final double windCoeff;
    private final double maxHorizExpansionM;
    private final double baseVertDriftMps;
    private final double maxVertExpansionM;

    public DynamicUncertaintyModel(
            boolean enabled,
            double baseHorizM,
            double baseVertM,
            double baseHorizDriftMps,
            double windCoeff,
            double maxHorizExpansionM,
            double baseVertDriftMps,
            double maxVertExpansionM) {
        this.enabled = enabled;
        this.baseHorizM = Math.max(10.0, baseHorizM);
        this.baseVertM = Math.max(5.0, baseVertM);
        this.baseHorizDriftMps = Math.max(0.0, baseHorizDriftMps);
        this.windCoeff = Math.max(0.0, windCoeff);
        this.maxHorizExpansionM = Math.max(0.0, maxHorizExpansionM);
        this.baseVertDriftMps = Math.max(0.0, baseVertDriftMps);
        this.maxVertExpansionM = Math.max(0.0, maxVertExpansionM);
    }

    public static DynamicUncertaintyModel defaultModel() {
        return new DynamicUncertaintyModel(
                true,
                DEFAULT_BASE_HORIZ_M,
                DEFAULT_BASE_VERT_M,
                DEFAULT_BASE_HORIZ_DRIFT_MPS,
                DEFAULT_WIND_COEFF,
                DEFAULT_MAX_HORIZ_EXPANSION_M,
                DEFAULT_BASE_VERT_DRIFT_MPS,
                DEFAULT_MAX_VERT_EXPANSION_M);
    }

    public boolean isEnabled() {
        return enabled;
    }

    public double getBaseHorizM() {
        return baseHorizM;
    }

    public double getBaseVertM() {
        return baseVertM;
    }

    public double effectiveWindSpeedMs(double lat, double lon, List<WindObservation> reports) {
        if (reports == null || reports.isEmpty()) {
            return 0.0;
        }
        double cosLat = Math.max(0.1, Math.cos(Math.toRadians(lat)));
        WindObservation nearest = null;
        double bestDistSq = Double.MAX_VALUE;
        for (WindObservation report : reports) {
            if (report == null || report.latitude() == null || report.longitude() == null) {
                continue;
            }
            if (report.windSpeedMs() == null && report.windGustMs() == null) {
                continue;
            }
            double dy = (report.latitude() - lat) * 111320.0;
            double dx = (report.longitude() - lon) * 111320.0 * cosLat;
            double distSq = dx * dx + dy * dy;
            if (distSq < bestDistSq) {
                bestDistSq = distSq;
                nearest = report;
            }
        }
        if (nearest == null) {
            return 0.0;
        }
        double steady = nearest.windSpeedMs() != null ? Math.max(0.0, nearest.windSpeedMs()) : 0.0;
        double gust = nearest.windGustMs() != null ? Math.max(0.0, nearest.windGustMs()) : 0.0;
        double eff = Math.max(steady, 0.7 * gust);
        return Math.min(MAX_EFFECTIVE_WIND_MPS, Math.max(0.0, eff));
    }

    public double horizontalThresholdM(int tSec, double effectiveWindMs) {
        if (!enabled) {
            return baseHorizM;
        }
        int clampedT = Math.max(0, tSec);
        double clampedWind = Math.max(0.0, Math.min(MAX_EFFECTIVE_WIND_MPS, effectiveWindMs));
        double expansion = Math.min(maxHorizExpansionM, (baseHorizDriftMps + windCoeff * clampedWind) * clampedT);
        return baseHorizM + expansion;
    }

    public double verticalThresholdM(int tSec) {
        if (!enabled) {
            return baseVertM;
        }
        int clampedT = Math.max(0, tSec);
        double expansion = Math.min(maxVertExpansionM, baseVertDriftMps * clampedT);
        return baseVertM + expansion;
    }
}
