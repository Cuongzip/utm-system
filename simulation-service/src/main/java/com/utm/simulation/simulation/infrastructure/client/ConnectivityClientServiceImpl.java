package com.utm.simulation.simulation.infrastructure.client;

import com.utm.contracts.constants.MessageCode;
import com.utm.contracts.exception.NotFoundException;
import com.utm.contracts.utils.ClientUrlUtils;
import com.utm.simulation.simulation.api.viewmodel.client.ConnectivityDeviceBriefVm;
import com.utm.simulation.simulation.infrastructure.config.ServiceUrlConfig;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;

@Service
@Slf4j
public class ConnectivityClientServiceImpl implements ConnectivityClientService {

    private static final long EXTERNAL_HEARTBEAT_STALE_SEC = 30L;
    private static final ParameterizedTypeReference<List<ConnectivityDeviceBriefVm>> DEVICE_LIST_TYPE =
            new ParameterizedTypeReference<>() {};

    private final RestClient restClient;
    private final ServiceUrlConfig serviceUrlConfig;

    public ConnectivityClientServiceImpl(RestClient restClient, ServiceUrlConfig serviceUrlConfig) {
        this.restClient = restClient;
        this.serviceUrlConfig = serviceUrlConfig;
    }

    @Override
    public boolean sendHeartbeat(String deviceId) {
        if (deviceId == null || deviceId.isBlank()) {
            return false;
        }

        String baseUrl = resolveBaseUrl();
        if (baseUrl == null) {
            log.warn("Connectivity service URL is not configured");
            return false;
        }

        String endpoint = baseUrl + "/api/v1/connectivity/devices/" + deviceId.trim() + "/heartbeat";

        try {
            var response = restClient.post()
                    .uri(endpoint)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body("{}")
                    .retrieve()
                    .toBodilessEntity();

            return response.getStatusCode().is2xxSuccessful();
        } catch (HttpClientErrorException.NotFound ex) {
            log.warn("Device registration not found in connectivity service: {}", deviceId);
            throw new NotFoundException(MessageCode.DEVICE_REGISTRATION_NOT_FOUND, "id", deviceId);
        } catch (Exception ex) {
            log.warn("Failed to send heartbeat to connectivity service for device '{}': {}", deviceId, ex.getMessage());
            return false;
        }
    }

    @Override
    public boolean disconnectDevice(String deviceId) {
        String baseUrl = resolveBaseUrl();
        if (deviceId == null || deviceId.isBlank() || baseUrl == null) {
            return false;
        }
        String endpoint = baseUrl + "/api/v1/connectivity/devices/" + deviceId.trim() + "/disconnect";
        try {
            var response = restClient.post()
                    .uri(endpoint)
                    .retrieve()
                    .toBodilessEntity();
            return response.getStatusCode().is2xxSuccessful();
        } catch (Exception ex) {
            log.warn("Failed to mark device '{}' offline in connectivity service: {}", deviceId, ex.getMessage());
            return false;
        }
    }

    @Override
    public boolean hasActiveExternalConnection(String droneId) {
        String baseUrl = resolveBaseUrl();
        if (droneId == null || droneId.isBlank() || baseUrl == null) {
            return false;
        }
        String cleanDroneId = droneId.trim();
        try {
            ConnectivityDeviceBriefVm device = restClient.get()
                    .uri(baseUrl + "/api/v1/connectivity/devices/{id}?enrich=false", cleanDroneId)
                    .retrieve()
                    .body(ConnectivityDeviceBriefVm.class);
            if (device == null
                    || "revoked".equalsIgnoreCase(device.registrationStatus())
                    || !"online".equalsIgnoreCase(device.connectionStatus())
                    || device.socketId() == null || device.socketId().isBlank()
                    || device.lastSeenAt() == null) {
                return false;
            }
            return Duration.between(device.lastSeenAt(), ZonedDateTime.now()).abs().toSeconds()
                    <= EXTERNAL_HEARTBEAT_STALE_SEC;
        } catch (HttpClientErrorException.NotFound ex) {
            return false;
        } catch (Exception ex) {
            log.debug("Failed to check external connectivity for drone '{}': {}", cleanDroneId, ex.getMessage());
            return false;
        }
    }

    @Override
    public boolean supportsBulkOnlineDevices() {
        return true;
    }

    @Override
    public Optional<List<ConnectivityDeviceBriefVm>> getOnlineDevices() {
        String baseUrl = resolveBaseUrl();
        if (baseUrl == null) {
            return Optional.of(List.of());
        }
        try {
            List<ConnectivityDeviceBriefVm> devices = restClient.get()
                    .uri(baseUrl + "/api/v1/connectivity/devices/online")
                    .retrieve()
                    .body(DEVICE_LIST_TYPE);
            return Optional.of(devices != null ? devices : List.of());
        } catch (Exception ex) {
            log.debug("Failed to fetch online devices snapshot from connectivity service: {}", ex.getMessage());
            return Optional.empty();
        }
    }

    private String resolveBaseUrl() {
        if (serviceUrlConfig.connectivity() == null
                || serviceUrlConfig.connectivity().url() == null
                || serviceUrlConfig.connectivity().url().isBlank()) {
            return null;
        }
        return ClientUrlUtils.normalizeBaseUrl(
                serviceUrlConfig.connectivity().url(), "http://telemetry-gateway-service:8089", "");
    }
}
