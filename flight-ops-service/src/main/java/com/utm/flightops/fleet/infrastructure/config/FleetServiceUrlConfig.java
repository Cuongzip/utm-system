package com.utm.flightops.fleet.infrastructure.config;

import com.utm.commonlibrary.utils.ClientUrlUtils;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;

@ConfigurationProperties(prefix = "utm.services")
public record FleetServiceUrlConfig(
        String hub,
        String drone,
        String telemetry
) {
    private static final String DEFAULT_HUB_URL = "http://registry-service:8083";
    private static final String DEFAULT_DRONE_URL = "http://registry-service:8083";
    private static final String DEFAULT_TELEMETRY_URL = "http://telemetry-gateway-service:8089";

    @ConstructorBinding
    public FleetServiceUrlConfig {
    }

    public String getHubUrl() {
        return ClientUrlUtils.normalizeBaseUrl(hub, DEFAULT_HUB_URL, "");
    }

    public String getDroneUrl() {
        return ClientUrlUtils.normalizeBaseUrl(drone, DEFAULT_DRONE_URL, "");
    }

    public String getTelemetryUrl() {
        return ClientUrlUtils.normalizeBaseUrl(telemetry, DEFAULT_TELEMETRY_URL, "");
    }
}
