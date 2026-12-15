package com.utm.simulation.simulation.infrastructure.config;

import com.utm.contracts.utils.ClientUrlUtils;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;

@ConfigurationProperties(prefix = "service")
public record ServiceUrlConfig(
        TelemetryUrlConfig telemetry,
        FlightUrlConfig flight,
        ConnectivityUrlConfig connectivity,
        MissionUrlConfig mission
) {
    @ConstructorBinding
    public ServiceUrlConfig {
    }

    public record TelemetryUrlConfig(String url) {}
    public record FlightUrlConfig(String url) {}
    public record ConnectivityUrlConfig(String url) {}
    public record MissionUrlConfig(String url) {}

    public String getTelemetryUrl() {
        String configured = telemetry != null ? telemetry.url() : null;
        return ClientUrlUtils.normalizeBaseUrl(configured, "http://telemetry-gateway-service:8089", "");
    }

    public String getFlightUrl() {
        String configured = flight != null ? flight.url() : null;
        return ClientUrlUtils.normalizeBaseUrl(configured, "http://flight-ops-service:8086", "");
    }

    public String getConnectivityUrl() {
        String configured = connectivity != null ? connectivity.url() : null;
        return ClientUrlUtils.normalizeBaseUrl(configured, "http://telemetry-gateway-service:8089", "");
    }

    public String getMissionUrl() {
        String configured = mission != null ? mission.url() : null;
        return ClientUrlUtils.normalizeBaseUrl(configured, "http://flight-ops-service:8086", "");
    }
}
