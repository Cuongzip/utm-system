package com.utm.contracts.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "utm.services")
public class UtmServiceUrlsProperties {

    private String registry = "http://registry-service:8083";
    private String telemetryGateway = "http://telemetry-gateway-service:8089";
    private String flightOps = "http://flight-ops-service:8086";
    private String safety = "http://safety-service:8092";
    private String simulation = "http://simulation-service:8090";
    private String externalAisAi = "http://external-ais-ai-service:8097";

    private String organization = "http://registry-service:8083";
    private String hub = "http://registry-service:8083";
    private String drone = "http://registry-service:8083";
    private String flight = "http://flight-ops-service:8086";
    private String airspace = "http://registry-service:8083";
    private String telemetry = "http://telemetry-gateway-service:8089";
    private String conflict = "http://safety-service:8092";
    private String alert = "http://safety-service:8092";
    private String connectivity = "http://telemetry-gateway-service:8089";
    private String mission = "http://flight-ops-service:8086";
    private String emergency = "http://safety-service:8092";
    private String weatherAis = "http://external-ais-ai-service:8097";
    private String fleet = "http://flight-ops-service:8086";
    private String intelligence = "http://external-ais-ai-service:8097";

    public String getRegistry() {
        return registry;
    }

    public void setRegistry(String registry) {
        this.registry = registry;
    }

    public String getTelemetryGateway() {
        return telemetryGateway;
    }

    public void setTelemetryGateway(String telemetryGateway) {
        this.telemetryGateway = telemetryGateway;
    }

    public String getFlightOps() {
        return flightOps;
    }

    public void setFlightOps(String flightOps) {
        this.flightOps = flightOps;
    }

    public String getSafety() {
        return safety;
    }

    public void setSafety(String safety) {
        this.safety = safety;
    }

    public String getSimulation() {
        return simulation;
    }

    public void setSimulation(String simulation) {
        this.simulation = simulation;
    }

    public String getExternalAisAi() {
        return externalAisAi;
    }

    public void setExternalAisAi(String externalAisAi) {
        this.externalAisAi = externalAisAi;
    }

    public String getOrganization() {
        return organization;
    }

    public void setOrganization(String organization) {
        this.organization = organization;
    }

    public String getHub() {
        return hub;
    }

    public void setHub(String hub) {
        this.hub = hub;
    }

    public String getDrone() {
        return drone;
    }

    public void setDrone(String drone) {
        this.drone = drone;
    }

    public String getFlight() {
        return flight;
    }

    public void setFlight(String flight) {
        this.flight = flight;
    }

    public String getAirspace() {
        return airspace;
    }

    public void setAirspace(String airspace) {
        this.airspace = airspace;
    }

    public String getTelemetry() {
        return telemetry;
    }

    public void setTelemetry(String telemetry) {
        this.telemetry = telemetry;
    }

    public String getConflict() {
        return conflict;
    }

    public void setConflict(String conflict) {
        this.conflict = conflict;
    }

    public String getAlert() {
        return alert;
    }

    public void setAlert(String alert) {
        this.alert = alert;
    }

    public String getConnectivity() {
        return connectivity;
    }

    public void setConnectivity(String connectivity) {
        this.connectivity = connectivity;
    }

    public String getMission() {
        return mission;
    }

    public void setMission(String mission) {
        this.mission = mission;
    }

    public String getEmergency() {
        return emergency;
    }

    public void setEmergency(String emergency) {
        this.emergency = emergency;
    }

    public String getWeatherAis() {
        return weatherAis;
    }

    public void setWeatherAis(String weatherAis) {
        this.weatherAis = weatherAis;
    }

    public String getFleet() {
        return fleet;
    }

    public void setFleet(String fleet) {
        this.fleet = fleet;
    }

    public String getIntelligence() {
        return intelligence;
    }

    public void setIntelligence(String intelligence) {
        this.intelligence = intelligence;
    }

    public String normalizedRegistryUrl() {
        return normalizeBaseUrl(registry, "http://registry-service:8083", "");
    }

    public String normalizedTelemetryGatewayUrl() {
        return normalizeBaseUrl(telemetryGateway, "http://telemetry-gateway-service:8089", "");
    }

    public String normalizedFlightOpsUrl() {
        return normalizeBaseUrl(flightOps, "http://flight-ops-service:8086", "");
    }

    public String normalizedSafetyUrl() {
        return normalizeBaseUrl(safety, "http://safety-service:8092", "");
    }

    public String normalizedSimulationUrl() {
        return normalizeBaseUrl(simulation, "http://simulation-service:8090", "");
    }

    public String normalizedExternalAisAiUrl() {
        return normalizeBaseUrl(externalAisAi, "http://external-ais-ai-service:8097", "");
    }

    public static String normalizeBaseUrl(String configuredUrl, String defaultBaseUrl, String contextPath) {
        String candidate = (configuredUrl == null || configuredUrl.isBlank()) ? defaultBaseUrl : configuredUrl.trim();
        while (candidate.endsWith("/")) {
            candidate = candidate.substring(0, candidate.length() - 1);
        }
        if (contextPath != null && !contextPath.isBlank()) {
            String normalizedPath = contextPath.startsWith("/") ? contextPath : "/" + contextPath;
            if (!candidate.endsWith(normalizedPath)) {
                return candidate + normalizedPath;
            }
        }
        return candidate;
    }
}
