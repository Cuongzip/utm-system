package com.utm.simulation.simulation.infrastructure.client;

import com.utm.simulation.simulation.infrastructure.config.ServiceUrlConfig;
import com.utm.simulation.simulation.api.viewmodel.client.ConnectivityDeviceBriefVm;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import java.nio.charset.StandardCharsets;
import java.time.ZonedDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("Unit Tests: ConnectivityClientServiceImpl (Specification-Driven)")
class ConnectivityClientServiceImplTest {

    private static final String DRONE_ID = "drone-hw-001";
    private static final String CONNECTIVITY_URL = "http://telemetry-gateway-service:8089";
    private static final String DEVICE_LOOKUP_URI =
            CONNECTIVITY_URL + "/api/v1/connectivity/devices/{id}?enrich=false";

    @Mock
    private RestClient restClient;

    @Mock
    private ServiceUrlConfig serviceUrlConfig;

    @Mock
    private RestClient.RequestHeadersUriSpec<?> requestHeadersUriSpec;

    @Mock
    private RestClient.RequestHeadersSpec<?> requestHeadersSpec;

    @Mock
    private RestClient.ResponseSpec responseSpec;

    @InjectMocks
    private ConnectivityClientServiceImpl connectivityClientService;

    private void stubDeviceLookupResponse(ConnectivityDeviceBriefVm body) {
        when(serviceUrlConfig.connectivity())
                .thenReturn(new ServiceUrlConfig.ConnectivityUrlConfig(CONNECTIVITY_URL));
        doReturn(requestHeadersUriSpec).when(restClient).get();
        doReturn(requestHeadersSpec).when(requestHeadersUriSpec)
                .uri(eq(DEVICE_LOOKUP_URI), eq(DRONE_ID));
        doReturn(responseSpec).when(requestHeadersSpec).retrieve();
        when(responseSpec.body(ConnectivityDeviceBriefVm.class)).thenReturn(body);
    }

    @Nested
    @DisplayName("hasActiveExternalConnection")
    class HasActiveExternalConnection {

        @Test
        @DisplayName("whenDroneIdBlank_returnsFalseWithoutHttpCall")
        void whenDroneIdBlank_returnsFalseWithoutHttpCall() {
            assertThat(connectivityClientService.hasActiveExternalConnection(null)).isFalse();
            assertThat(connectivityClientService.hasActiveExternalConnection("   ")).isFalse();
            verify(restClient, never()).get();
        }

        @Test
        @DisplayName("whenConnectivityUrlMissing_returnsFalseWithoutHttpCall")
        void whenConnectivityUrlMissing_returnsFalseWithoutHttpCall() {
            when(serviceUrlConfig.connectivity()).thenReturn(null);

            assertThat(connectivityClientService.hasActiveExternalConnection(DRONE_ID)).isFalse();
            verify(restClient, never()).get();
        }

        @Test
        @DisplayName("whenOnlineWithActiveSocketAndFreshHeartbeat_returnsTrue")
        void whenOnlineWithActiveSocketAndFreshHeartbeat_returnsTrue() {
            ConnectivityDeviceBriefVm device = new ConnectivityDeviceBriefVm(
                    "dev-1", DRONE_ID, "PX4-1", "ACTIVE", "ONLINE",
                    "udp://172.18.0.1:14557 (sysId=1)", ZonedDateTime.now().minusSeconds(3));
            stubDeviceLookupResponse(device);

            assertThat(connectivityClientService.hasActiveExternalConnection(DRONE_ID)).isTrue();
            verify(responseSpec).body(ConnectivityDeviceBriefVm.class);
        }

        @Test
        @DisplayName("whenOnlineWithoutSocketId_returnsFalse")
        void whenOnlineWithoutSocketId_returnsFalse() {
            ConnectivityDeviceBriefVm device = new ConnectivityDeviceBriefVm(
                    "dev-2", DRONE_ID, "DEV-HEARTBEAT", "ACTIVE", "ONLINE",
                    null, ZonedDateTime.now().minusSeconds(2));
            stubDeviceLookupResponse(device);

            assertThat(connectivityClientService.hasActiveExternalConnection(DRONE_ID)).isFalse();
            verify(responseSpec).body(ConnectivityDeviceBriefVm.class);
        }

        @Test
        @DisplayName("whenOnlineWithBlankSocketId_returnsFalse")
        void whenOnlineWithBlankSocketId_returnsFalse() {
            ConnectivityDeviceBriefVm device = new ConnectivityDeviceBriefVm(
                    "dev-2b", DRONE_ID, "DEV-HEARTBEAT", "ACTIVE", "ONLINE",
                    "   ", ZonedDateTime.now().minusSeconds(2));
            stubDeviceLookupResponse(device);

            assertThat(connectivityClientService.hasActiveExternalConnection(DRONE_ID)).isFalse();
            verify(responseSpec).body(ConnectivityDeviceBriefVm.class);
        }

        @Test
        @DisplayName("whenOfflineWithStaleSocketId_returnsFalse")
        void whenOfflineWithStaleSocketId_returnsFalse() {
            ConnectivityDeviceBriefVm device = new ConnectivityDeviceBriefVm(
                    "dev-3", DRONE_ID, "PX4-1", "ACTIVE", "OFFLINE",
                    "udp://172.18.0.1:14557 (sysId=1)", ZonedDateTime.now().minusSeconds(2));
            stubDeviceLookupResponse(device);

            assertThat(connectivityClientService.hasActiveExternalConnection(DRONE_ID)).isFalse();
            verify(responseSpec).body(ConnectivityDeviceBriefVm.class);
        }

        @Test
        @DisplayName("whenRevokedEvenWithOnlineFields_returnsFalse")
        void whenRevokedEvenWithOnlineFields_returnsFalse() {
            ConnectivityDeviceBriefVm device = new ConnectivityDeviceBriefVm(
                    "dev-4", DRONE_ID, "PX4-1", "REVOKED", "ONLINE",
                    "ws-session-1", ZonedDateTime.now());
            stubDeviceLookupResponse(device);

            assertThat(connectivityClientService.hasActiveExternalConnection(DRONE_ID)).isFalse();
            verify(responseSpec).body(ConnectivityDeviceBriefVm.class);
        }

        @Test
        @DisplayName("whenLastSeenOlderThanThirtySeconds_returnsFalse")
        void whenLastSeenOlderThanThirtySeconds_returnsFalse() {
            ConnectivityDeviceBriefVm device = new ConnectivityDeviceBriefVm(
                    "dev-5", DRONE_ID, "PX4-1", "ACTIVE", "ONLINE",
                    "udp://172.18.0.1:14557 (sysId=1)", ZonedDateTime.now().minusSeconds(35));
            stubDeviceLookupResponse(device);

            assertThat(connectivityClientService.hasActiveExternalConnection(DRONE_ID)).isFalse();
            verify(responseSpec).body(ConnectivityDeviceBriefVm.class);
        }

        @Test
        @DisplayName("whenDeviceNotFound_returnsFalse")
        void whenDeviceNotFound_returnsFalse() {
            when(serviceUrlConfig.connectivity())
                    .thenReturn(new ServiceUrlConfig.ConnectivityUrlConfig(CONNECTIVITY_URL));
            doReturn(requestHeadersUriSpec).when(restClient).get();
            doReturn(requestHeadersSpec).when(requestHeadersUriSpec).uri(eq(DEVICE_LOOKUP_URI), eq(DRONE_ID));
            doReturn(responseSpec).when(requestHeadersSpec).retrieve();
            when(responseSpec.body(ConnectivityDeviceBriefVm.class))
                    .thenThrow(HttpClientErrorException.create(
                            HttpStatus.NOT_FOUND, "Not Found", HttpHeaders.EMPTY, new byte[0], StandardCharsets.UTF_8));

            assertThat(connectivityClientService.hasActiveExternalConnection(DRONE_ID)).isFalse();
            verify(responseSpec).body(ConnectivityDeviceBriefVm.class);
        }

        @Test
        @DisplayName("whenUpstreamThrowsRuntimeError_returnsFalse")
        void whenUpstreamThrowsRuntimeError_returnsFalse() {
            when(serviceUrlConfig.connectivity())
                    .thenReturn(new ServiceUrlConfig.ConnectivityUrlConfig(CONNECTIVITY_URL));
            doReturn(requestHeadersUriSpec).when(restClient).get();
            doReturn(requestHeadersSpec).when(requestHeadersUriSpec).uri(eq(DEVICE_LOOKUP_URI), eq(DRONE_ID));
            doReturn(responseSpec).when(requestHeadersSpec).retrieve();
            when(responseSpec.body(ConnectivityDeviceBriefVm.class))
                    .thenThrow(new RuntimeException("Connectivity service unavailable"));

            assertThat(connectivityClientService.hasActiveExternalConnection(DRONE_ID)).isFalse();
            verify(responseSpec).body(ConnectivityDeviceBriefVm.class);
        }

        @Test
        @DisplayName("getOnlineDevices returns parsed list on 200 and empty optional on failure")
        @SuppressWarnings("unchecked")
        void getOnlineDevices_returnsListOrEmptyOnError() {
            assertThat(connectivityClientService.supportsBulkOnlineDevices()).isTrue();
            ConnectivityDeviceBriefVm device = new ConnectivityDeviceBriefVm(
                    "dev-1", DRONE_ID, "PX4-1", "ACTIVE", "ONLINE", "ws-1", ZonedDateTime.now());
            when(serviceUrlConfig.connectivity())
                    .thenReturn(new ServiceUrlConfig.ConnectivityUrlConfig(CONNECTIVITY_URL));
            doReturn(requestHeadersUriSpec).when(restClient).get();
            doReturn(requestHeadersSpec).when(requestHeadersUriSpec)
                    .uri(eq(CONNECTIVITY_URL + "/api/v1/connectivity/devices/online"));
            doReturn(responseSpec).when(requestHeadersSpec).retrieve();
            when(responseSpec.body(org.mockito.ArgumentMatchers.any(ParameterizedTypeReference.class)))
                    .thenReturn(List.of(device))
                    .thenThrow(new RuntimeException("down"));

            assertThat(connectivityClientService.getOnlineDevices()).contains(List.of(device));
            assertThat(connectivityClientService.getOnlineDevices()).isEmpty();
        }
    }
}
