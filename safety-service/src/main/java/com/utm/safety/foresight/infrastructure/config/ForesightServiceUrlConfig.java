package com.utm.safety.foresight.infrastructure.config;

import com.utm.commonlibrary.utils.ClientUrlUtils;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration
@ConfigurationProperties(prefix = "utm.services")
@Getter
@Setter
public class ForesightServiceUrlConfig {

    private String drone = "http://registry-service:8083";
    private String flight = "http://flight-ops-service:8086";
    private String airspace = "http://registry-service:8083";
    private String telemetry = "http://telemetry-gateway-service:8089";

    public String getDroneUrl() {
        return ClientUrlUtils.normalizeBaseUrl(drone, "http://registry-service:8083", "");
    }

    public String getFlightUrl() {
        return ClientUrlUtils.normalizeBaseUrl(flight, "http://flight-ops-service:8086", "");
    }

    public String getAirspaceUrl() {
        return ClientUrlUtils.normalizeBaseUrl(airspace, "http://registry-service:8083", "");
    }

    public String getTelemetryUrl() {
        return ClientUrlUtils.normalizeBaseUrl(telemetry, "http://telemetry-gateway-service:8089", "");
    }
}
