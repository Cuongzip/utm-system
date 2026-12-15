package com.utm.flight.infrastructure.config;

import com.utm.commonlibrary.utils.ClientUrlUtils;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;

@ConfigurationProperties(prefix = "utm.services")
public record ServiceUrlConfig(
        String drone,
        String hub,
        String airspace,
        String telemetry,
        String mission
) {
    @ConstructorBinding
    public ServiceUrlConfig {
    }

    public String getDroneUrl() {
        return ClientUrlUtils.normalizeBaseUrl(drone, "http://registry-service:8083", "");
    }

    public String getHubUrl() {
        return ClientUrlUtils.normalizeBaseUrl(hub, "http://registry-service:8083", "");
    }

    public String getAirspaceUrl() {
        return ClientUrlUtils.normalizeBaseUrl(airspace, "http://registry-service:8083", "");
    }

    public String getTelemetryUrl() {
        return ClientUrlUtils.normalizeBaseUrl(telemetry, "http://telemetry-gateway-service:8089", "");
    }

    public String getMissionUrl() {
        return ClientUrlUtils.normalizeBaseUrl(mission, "http://mission:8095", "mission");
    }
}
