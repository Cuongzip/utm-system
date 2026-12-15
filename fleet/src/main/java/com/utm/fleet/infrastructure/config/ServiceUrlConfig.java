package com.utm.fleet.infrastructure.config;

import com.utm.commonlibrary.utils.ClientUrlUtils;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration
@ConfigurationProperties(prefix = "utm.services")
@Getter
@Setter
public class ServiceUrlConfig {

    private static final String DEFAULT_HUB_URL = "http://registry-service:8083";
    private static final String DEFAULT_DRONE_URL = "http://registry-service:8083";
    private static final String DEFAULT_MISSION_URL = "http://mission:8095";
    private static final String DEFAULT_FLIGHT_URL = "http://flight:8086";
    private static final String DEFAULT_TELEMETRY_URL = "http://telemetry-gateway-service:8089";

    private String hub = DEFAULT_HUB_URL;
    private String drone = DEFAULT_DRONE_URL;
    private String mission = DEFAULT_MISSION_URL;
    private String flight = DEFAULT_FLIGHT_URL;
    private String telemetry = DEFAULT_TELEMETRY_URL;

    public String getHubUrl() {
        return ClientUrlUtils.normalizeBaseUrl(hub, DEFAULT_HUB_URL, "");
    }

    public String getDroneUrl() {
        return ClientUrlUtils.normalizeBaseUrl(drone, DEFAULT_DRONE_URL, "");
    }

    public String getMissionUrl() {
        return ClientUrlUtils.normalizeBaseUrl(mission, DEFAULT_MISSION_URL, "/mission");
    }

    public String getFlightUrl() {
        return ClientUrlUtils.normalizeBaseUrl(flight, DEFAULT_FLIGHT_URL, "/flight");
    }

    public String getTelemetryUrl() {
        return ClientUrlUtils.normalizeBaseUrl(telemetry, DEFAULT_TELEMETRY_URL, "");
    }
}
