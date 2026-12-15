package com.utm.intelligence.foresight.domain.model;

import com.utm.intelligence.foresight.domain.model.ForesightDomainModels.AgentState;
import com.utm.intelligence.foresight.domain.model.ForesightDomainModels.ForesightAgent;

import java.util.List;

public record EnuFrame(double refLat, double refLon, double metersPerDegLon) {

    public static EnuFrame fromStates(List<AgentState> states) {
        double sumLat = 0.0;
        double sumLon = 0.0;
        int droneCount = 0;
        double allSumLat = 0.0;
        double allSumLon = 0.0;
        int allCount = 0;
        if (states != null) {
            for (AgentState s : states) {
                if (s == null || s.object() == null) {
                    continue;
                }
                ForesightAgent o = s.object();
                allSumLat += o.lat();
                allSumLon += o.lon();
                allCount++;
                if (!"manned".equals(o.kind())) {
                    sumLat += o.lat();
                    sumLon += o.lon();
                    droneCount++;
                }
            }
        }
        double rLat = droneCount > 0 ? sumLat / droneCount : (allCount > 0 ? allSumLat / allCount : 10.77);
        double rLon = droneCount > 0 ? sumLon / droneCount : (allCount > 0 ? allSumLon / allCount : 106.70);
        double cosRef = Math.max(0.1, Math.cos(Math.toRadians(rLat)));
        return new EnuFrame(rLat, rLon, ForesightConstants.METERS_PER_DEG_LAT * cosRef);
    }

    public double toX(double lon) {
        return (lon - refLon) * metersPerDegLon;
    }

    public double toY(double lat) {
        return (lat - refLat) * ForesightConstants.METERS_PER_DEG_LAT;
    }

    public double toLat(double y) {
        return refLat + y / ForesightConstants.METERS_PER_DEG_LAT;
    }

    public double toLon(double x) {
        return refLon + x / metersPerDegLon;
    }
}
