package com.utm.externalais.weather.infrastructure.config;

import com.utm.contracts.utils.ClientUrlUtils;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "utm.services")
public record WeatherServiceUrlConfig(String hub) {

    public String getHubUrl() {
        return ClientUrlUtils.normalizeBaseUrl(hub, "http://registry-service:8083", "");
    }
}
