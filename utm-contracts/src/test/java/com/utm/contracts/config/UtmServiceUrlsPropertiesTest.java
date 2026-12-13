package com.utm.contracts.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Unit Tests: UtmServiceUrlsProperties")
class UtmServiceUrlsPropertiesTest {

    @Test
    @DisplayName("Should expose default target service URLs and strip trailing slashes on normalization")
    void normalizedUrls_defaultsAndCustomValues_returnsCleanUrls() {
        UtmServiceUrlsProperties props = new UtmServiceUrlsProperties();
        assertThat(props.normalizedRegistryUrl()).isEqualTo("http://registry-service:8083");
        assertThat(props.normalizedTelemetryGatewayUrl()).isEqualTo("http://telemetry-gateway-service:8089");
        assertThat(props.normalizedFlightOpsUrl()).isEqualTo("http://flight-ops-service:8086");
        assertThat(props.normalizedSafetyUrl()).isEqualTo("http://safety-service:8092");
        assertThat(props.normalizedSimulationUrl()).isEqualTo("http://simulation-service:8090/simulation");
        assertThat(props.normalizedExternalAisAiUrl()).isEqualTo("http://external-ais-ai-service:8097");

        props.setRegistry("http://localhost:18083///");
        assertThat(props.normalizedRegistryUrl()).isEqualTo("http://localhost:18083");
        assertThat(UtmServiceUrlsProperties.normalizeBaseUrl(" ", "http://hub:8084", "/hub"))
                .isEqualTo("http://hub:8084/hub");
        assertThat(UtmServiceUrlsProperties.normalizeBaseUrl("http://hub:8084/hub/", "http://hub:8084", "/hub"))
                .isEqualTo("http://hub:8084/hub");
    }
}
