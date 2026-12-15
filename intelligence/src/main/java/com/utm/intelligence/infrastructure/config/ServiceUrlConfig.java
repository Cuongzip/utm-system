package com.utm.intelligence.infrastructure.config;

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

    private String hub = "http://registry-service:8083";
    private String drone = "http://registry-service:8083";
    private String flight = "http://flight-ops-service:8086";
    private String airspace = "http://registry-service:8083";
    private String telemetry = "http://telemetry-gateway-service:8089";
    private String simulation = "http://simulation:8090";
    private String safety = "http://safety-service:8092";
    private String conflict = "http://safety-service:8092";
    private String alert = "http://safety-service:8092";
    private String emergency = "http://safety-service:8092";
    private String weatherAis = "http://weather-ais:8097";
    private String fleet = "http://flight-ops-service:8086";
    private String organization = "http://registry-service:8083";

    public String getHubUrl() {
        return ClientUrlUtils.normalizeBaseUrl(hub, "http://registry-service:8083", "");
    }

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

    public String getSimulationUrl() {
        return ClientUrlUtils.normalizeBaseUrl(simulation, "http://simulation:8090", "/simulation");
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

    public String getWeatherAisUrl() {
        return ClientUrlUtils.normalizeBaseUrl(weatherAis, "http://weather-ais:8097", "/weather-ais");
    }

    public String getFleetUrl() {
        return ClientUrlUtils.normalizeBaseUrl(fleet, "http://flight-ops-service:8086", "");
    }

    public String getOrganizationUrl() {
        return ClientUrlUtils.normalizeBaseUrl(organization, "http://registry-service:8083", "");
    }
}
