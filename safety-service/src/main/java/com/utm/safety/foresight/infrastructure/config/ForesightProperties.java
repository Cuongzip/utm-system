package com.utm.safety.foresight.infrastructure.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration
@ConfigurationProperties(prefix = "utm.foresight")
@Getter
@Setter
public class ForesightProperties {

    private UncertaintyTube uncertaintyTube = new UncertaintyTube();
    private AStar astar = new AStar();

    @Getter
    @Setter
    public static class UncertaintyTube {
        private boolean enabled = true;
        private double baseHorizM = 150.0;
        private double baseVertM = 30.0;
        private double baseHorizDriftMps = 0.20;
        private double windCoeff = 0.04;
        private double maxHorizExpansionM = 100.0;
        private double baseVertDriftMps = 0.03;
        private double maxVertExpansionM = 10.0;
    }

    @Getter
    @Setter
    public static class AStar {
        private boolean enabled = true;
        private double cellSizeM = 75.0;
        private double nfzBufferM = 60.0;
    }
}
