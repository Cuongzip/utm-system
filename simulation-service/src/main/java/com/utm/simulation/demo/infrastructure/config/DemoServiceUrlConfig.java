package com.utm.simulation.demo.infrastructure.config;

import com.utm.contracts.utils.ClientUrlUtils;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration
@ConfigurationProperties(prefix = "utm.services")
@Getter
@Setter
public class DemoServiceUrlConfig {

    private String hub = "http://registry-service:8083";
    private String drone = "http://registry-service:8083";
    private String flight = "http://flight-ops-service:8086";
    private String safety = "http://safety-service:8092";
    private String conflict = "http://safety-service:8092";
    private String alert = "http://safety-service:8092";
    private String emergency = "http://safety-service:8092";

    public String getHubUrl() {
        return ClientUrlUtils.normalizeBaseUrl(hub, "http://registry-service:8083", "");
    }

    public String getDroneUrl() {
        return ClientUrlUtils.normalizeBaseUrl(drone, "http://registry-service:8083", "");
    }

    public String getFlightUrl() {
        return ClientUrlUtils.normalizeBaseUrl(flight, "http://flight-ops-service:8086", "");
    }

    public String getSafetyUrl() {
        return ClientUrlUtils.normalizeBaseUrl(safety, "http://safety-service:8092", "");
    }

    public String getConflictUrl() {
        return ClientUrlUtils.normalizeBaseUrl(conflict, "http://safety-service:8092", "");
    }

    public String getAlertUrl() {
        return ClientUrlUtils.normalizeBaseUrl(alert, "http://safety-service:8092", "");
    }

    public String getEmergencyUrl() {
        return ClientUrlUtils.normalizeBaseUrl(emergency, "http://safety-service:8092", "");
    }
}
