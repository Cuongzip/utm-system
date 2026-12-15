package com.utm.mission.infrastructure.config;

import com.utm.commonlibrary.utils.ClientUrlUtils;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "utm.services")
public record ServiceUrlConfig(
        String hub,
        String airspace,
        String drone,
        String flight
) {

    public String getHubUrl() {
        return ClientUrlUtils.normalizeBaseUrl(hub, "http://registry-service:8083", "");
    }

    public String getAirspaceUrl() {
        return ClientUrlUtils.normalizeBaseUrl(airspace, "http://registry-service:8083", "");
    }

    public String getDroneUrl() {
        return ClientUrlUtils.normalizeBaseUrl(drone, "http://registry-service:8083", "");
    }

    public String getFlightUrl() {
        return ClientUrlUtils.normalizeBaseUrl(flight, "http://flight:8086", "flight");
    }
}
