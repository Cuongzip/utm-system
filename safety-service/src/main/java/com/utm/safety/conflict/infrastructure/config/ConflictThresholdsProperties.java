package com.utm.safety.conflict.infrastructure.config;

import com.utm.safety.conflict.domain.model.SeparationThresholds;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "utm.conflict")
@Getter
@Setter
public class ConflictThresholdsProperties {

    private Threshold threshold = new Threshold();
    private Daa daa = new Daa();

    @Getter
    @Setter
    public static class Threshold {
        private double horizontalM = 150.0;
        private double verticalM = 30.0;
        private double criticalHorizontalM = 50.0;
        private double criticalVerticalM = 15.0;
        private double predictedTcpaSec = 90.0;
        private double predictedDistanceM = 1000.0;
        private double acasRaTcpaSec = 18.0;
        private double acasRaDistanceM = 500.0;
    }

    @Getter
    @Setter
    public static class Daa {
        private double sumHorizZScore = 1.5;
        private double sumVertZScore = 0.75;
        private int persistenceM = 2;
        private int persistenceN = 4;
        private double persistenceTimeSec = 4.0;
        private double hysteresisTimeSec = 5.0;
    }

    public SeparationThresholds toSeparationThresholds() {
        return new SeparationThresholds(
                threshold.horizontalM,
                threshold.verticalM,
                threshold.criticalHorizontalM,
                threshold.criticalVerticalM,
                threshold.predictedTcpaSec,
                threshold.predictedDistanceM,
                threshold.acasRaTcpaSec,
                threshold.acasRaDistanceM,
                daa.sumHorizZScore,
                daa.sumVertZScore,
                daa.persistenceM,
                daa.persistenceN,
                daa.persistenceTimeSec,
                daa.hysteresisTimeSec);
    }
}
