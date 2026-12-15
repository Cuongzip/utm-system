package com.utm.telemetrygw.connectivity.application;

import com.utm.commonlibrary.constants.MessageCode;
import com.utm.commonlibrary.exception.NotFoundException;
import com.utm.telemetrygw.connectivity.api.viewmodel.client.DroneBriefVm;
import com.utm.telemetrygw.connectivity.api.viewmodel.client.DroneCreateClientVm;
import com.utm.telemetrygw.connectivity.api.viewmodel.integration.IntegrationDroneRegisteredVm;
import com.utm.telemetrygw.connectivity.api.viewmodel.integration.IntegrationDroneStatusVm;
import com.utm.telemetrygw.connectivity.api.viewmodel.integration.IntegrationRegisterDronePostVm;
import com.utm.telemetrygw.connectivity.api.viewmodel.integration.IntegrationStatusVm;
import com.utm.telemetrygw.connectivity.api.viewmodel.integration.IntegrationTelemetryPostVm;
import com.utm.telemetrygw.connectivity.api.viewmodel.integration.IntegrationTelemetryResultVm;
import com.utm.telemetrygw.connectivity.api.viewmodel.integration.ManufacturerApiKeyCreatedVm;
import com.utm.telemetrygw.connectivity.api.viewmodel.integration.ManufacturerApiKeyPostVm;
import com.utm.telemetrygw.connectivity.api.viewmodel.integration.ManufacturerApiKeyVm;
import com.utm.telemetrygw.connectivity.domain.model.DeviceConnectionStatus;
import com.utm.telemetrygw.connectivity.domain.model.DeviceRegistrationStatus;
import com.utm.telemetrygw.connectivity.domain.policy.CryptoDigestPolicy;
import com.utm.telemetrygw.connectivity.infrastructure.client.DroneClientService;
import com.utm.telemetrygw.connectivity.infrastructure.kafka.ConnectivityDeviceEventPublisher;
import com.utm.telemetrygw.connectivity.infrastructure.mapper.DeviceRegistrationMapper;
import com.utm.telemetrygw.connectivity.infrastructure.persistence.entity.DeviceRegistration;
import com.utm.telemetrygw.connectivity.infrastructure.persistence.entity.ManufacturerApiKey;
import com.utm.telemetrygw.connectivity.infrastructure.persistence.repository.DeviceRegistrationRepository;
import com.utm.telemetrygw.telemetry.api.TelemetryIngestCommand;
import com.utm.telemetrygw.telemetry.api.TelemetryIngestPort;
import lombok.extern.slf4j.Slf4j;
import org.mapstruct.factory.Mappers;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;

@Service
@Slf4j
public class IntegrationServiceImpl implements IntegrationService {

    private static final long DEVICE_TOUCH_INTERVAL_MS = 5_000L;
    private static final long DRONE_RESOLVE_CACHE_TTL_MS = 60_000L;
    private static final int DRONE_RESOLVE_CACHE_MAX_SIZE = 1_000;

    private final ManufacturerApiKeyAuthService apiKeyAuthService;
    private final DeviceRegistrationRepository deviceRegistrationRepository;
    private final DroneClientService droneClientService;
    private final TelemetryIngestPort telemetryIngestPort;
    private final DeviceRegistrationMapper deviceRegistrationMapper;
    private final TransactionTemplate transactionTemplate;
    private final ConnectivityDeviceEventPublisher deviceEventPublisher;
    private final Map<String, Long> lastDeviceTouchAt = new ConcurrentHashMap<>();
    private final Map<String, CachedDroneResolution> resolvedDroneIdCache = new ConcurrentHashMap<>();

    public IntegrationServiceImpl(
            ManufacturerApiKeyAuthService apiKeyAuthService,
            DeviceRegistrationRepository deviceRegistrationRepository,
            DroneClientService droneClientService,
            TelemetryIngestPort telemetryIngestPort,
            DeviceRegistrationMapper deviceRegistrationMapper,
            TransactionTemplate transactionTemplate,
            ConnectivityDeviceEventPublisher deviceEventPublisher) {
        this.apiKeyAuthService = apiKeyAuthService;
        this.deviceRegistrationRepository = deviceRegistrationRepository;
        this.droneClientService = droneClientService;
        this.telemetryIngestPort = telemetryIngestPort;
        this.deviceRegistrationMapper = deviceRegistrationMapper != null
                ? deviceRegistrationMapper
                : Mappers.getMapper(DeviceRegistrationMapper.class);
        this.transactionTemplate = transactionTemplate;
        this.deviceEventPublisher = deviceEventPublisher;
    }

    @Override
    public ManufacturerApiKeyCreatedVm createApiKey(ManufacturerApiKeyPostVm postVm) {
        return apiKeyAuthService.createApiKey(postVm);
    }

    @Override
    public List<ManufacturerApiKeyVm> listApiKeys() {
        return apiKeyAuthService.listApiKeys();
    }

    @Override
    public ManufacturerApiKeyVm revokeApiKey(String id) {
        return apiKeyAuthService.revokeApiKey(id);
    }

    @Override
    public IntegrationTelemetryResultVm ingestManufacturerTelemetry(String rawApiKey, IntegrationTelemetryPostVm postVm) {
        apiKeyAuthService.verifyAndTouchKey(rawApiKey, "telemetry:write");
        ZonedDateTime now = ZonedDateTime.now(ZoneOffset.UTC);

        String resolvedDroneId = resolveDroneId(postVm.droneId());
        long nowMs = System.currentTimeMillis();
        Optional<DeviceRegistration> regOpt = deviceRegistrationRepository
                .findByDroneIdAndRegistrationStatusNot(resolvedDroneId, DeviceRegistrationStatus.REVOKED);
        String deviceId = null;
        if (regOpt.isPresent()) {
            DeviceRegistration reg = regOpt.get();
            deviceId = reg.getId();
            boolean needsOnlineTransition = reg.getConnectionStatus() != DeviceConnectionStatus.ONLINE;
            if (needsOnlineTransition
                    || ManufacturerApiKeyAuthService.claimTouchIfDue(lastDeviceTouchAt, deviceId, nowMs, DEVICE_TOUCH_INTERVAL_MS)) {
                if (needsOnlineTransition) {
                    lastDeviceTouchAt.put(deviceId, nowMs);
                }
                final String targetDeviceId = deviceId;
                runInTransactionResult(() -> {
                    DeviceRegistration target = deviceRegistrationRepository.findById(targetDeviceId).orElse(reg);
                    if (target.getRegistrationStatus() == DeviceRegistrationStatus.REVOKED) {
                        return null;
                    }
                    if (target.getConnectionStatus() != DeviceConnectionStatus.ONLINE) {
                        target.setConnectionStatus(DeviceConnectionStatus.ONLINE);
                        target.setLastSeenAt(now);
                        DeviceRegistration saved = deviceRegistrationRepository.save(target);
                        if (deviceEventPublisher != null) {
                            deviceEventPublisher.publishDeviceConnected(saved != null ? saved : target);
                        }
                    } else {
                        deviceRegistrationRepository.touchPresence(targetDeviceId, DeviceConnectionStatus.ONLINE, now);
                    }
                    return null;
                });
            }
        }

        telemetryIngestPort.ingestFromGateway(new TelemetryIngestCommand(
                resolvedDroneId, postVm.flightId(), postVm.latitude(), postVm.longitude(), postVm.altitude(),
                postVm.speed(), postVm.heading(), postVm.pitch(), postVm.roll(), postVm.yaw(),
                postVm.batteryLevel(), now, postVm.signalStrength(), postVm.flightMode(), "oem_api"));

        return new IntegrationTelemetryResultVm(true, resolvedDroneId, deviceId, now);
    }

    @Override
    public IntegrationDroneRegisteredVm registerManufacturerDrone(String rawApiKey, IntegrationRegisterDronePostVm postVm) {
        ManufacturerApiKey apiKey = runInTransactionResult(
                () -> apiKeyAuthService.verifyAndTouchKey(rawApiKey, "drone:register"));
        String manufacturer = (postVm.manufacturer() != null && !postVm.manufacturer().isBlank())
                ? postVm.manufacturer().trim()
                : apiKey.getManufacturerName();
        String regNum = postVm.registrationNumber().trim().toUpperCase(Locale.ROOT);

        DroneBriefVm drone = droneClientService.getAllDrones().stream()
                .filter(d -> regNum.equalsIgnoreCase(d.registrationNumber()))
                .findFirst()
                .orElseGet(() -> droneClientService.createDrone(new DroneCreateClientVm(
                        regNum, manufacturer, postVm.model().trim(), postVm.ownerId(), postVm.homeHubId(),
                        postVm.batteryCapacityWh() != null ? postVm.batteryCapacityWh() : 500.0,
                        postVm.maxPayload() != null ? postVm.maxPayload() : 2.5,
                        postVm.maxSpeed() != null ? postVm.maxSpeed() : 15.0,
                        postVm.maxFlightTime() != null ? postVm.maxFlightTime() : 40,
                        postVm.maxRange() != null ? postVm.maxRange() : 20000.0,
                        postVm.serialNumber())).orElseThrow(
                                () -> new NotFoundException(MessageCode.DRONE_NOT_FOUND, "registrationNumber", regNum)));

        DeviceRegistration device = runInTransactionResult(() -> deviceRegistrationRepository
                .findByDroneIdAndRegistrationStatusNot(drone.id(), DeviceRegistrationStatus.REVOKED)
                .orElseGet(() -> {
                    DeviceRegistration created = deviceRegistrationMapper.toOemEntity(
                            drone.id(), postVm.homeHubId(), "OEM-" + regNum,
                            Map.of("manufacturer", manufacturer), ZonedDateTime.now(ZoneOffset.UTC));
                    DeviceRegistration saved = deviceRegistrationRepository.saveAndFlush(created);
                    if (deviceEventPublisher != null) {
                        deviceEventPublisher.publishDeviceBound(saved);
                    }
                    return saved;
                }));

        long nowMs = System.currentTimeMillis();
        cacheDroneResolution(drone.id(), drone.id(), nowMs);
        cacheDroneResolution(regNum, drone.id(), nowMs);
        return new IntegrationDroneRegisteredVm(
                drone.id(), drone.registrationNumber(), manufacturer, drone.model(),
                postVm.serialNumber(), drone.status(), device.getId(), device.getDeviceIdentifier());
    }

    @Override
    public IntegrationStatusVm getManufacturerStatus(String rawApiKey) {
        ManufacturerApiKey apiKey = runInTransactionResult(
                () -> apiKeyAuthService.verifyAndTouchKey(rawApiKey, "status:read"));
        String manufacturer = apiKey.getManufacturerName();

        List<DroneBriefVm> matchingDrones = droneClientService.getAllDrones().stream()
                .filter(d -> d.manufacturer() != null && d.manufacturer().equalsIgnoreCase(manufacturer))
                .toList();

        List<String> droneIds = matchingDrones.stream().map(DroneBriefVm::id).toList();
        Map<String, DeviceRegistration> regMap = droneIds.isEmpty()
                ? Map.of()
                : deviceRegistrationRepository
                        .findByDroneIdInAndRegistrationStatusNot(droneIds, DeviceRegistrationStatus.REVOKED)
                        .stream()
                        .collect(Collectors.toMap(DeviceRegistration::getDroneId, Function.identity(), (a, b) -> a));

        int onlineCount = 0;
        List<IntegrationDroneStatusVm> items = new ArrayList<>();
        for (DroneBriefVm d : matchingDrones) {
            DeviceRegistration reg = regMap.get(d.id());
            String conn = (reg != null && reg.getConnectionStatus() != null)
                    ? reg.getConnectionStatus().getValue()
                    : "unregistered";
            if (reg != null && reg.getConnectionStatus() == DeviceConnectionStatus.ONLINE) {
                onlineCount++;
            }
            items.add(new IntegrationDroneStatusVm(
                    d.id(), d.registrationNumber(), d.model(), d.status(), conn,
                    reg != null ? reg.getLastSeenAt() : null));
        }

        return new IntegrationStatusVm(manufacturer, items.size(), onlineCount, items);
    }

    public static String sha256Hex(String raw) {
        return CryptoDigestPolicy.sha256Hex(raw);
    }

    private <T> T runInTransactionResult(Supplier<T> supplier) {
        return transactionTemplate != null ? transactionTemplate.execute(status -> supplier.get()) : supplier.get();
    }

    private String resolveDroneId(String idOrRegistrationNumber) {
        String trimmed = idOrRegistrationNumber.trim();
        String cacheKey = trimmed.toLowerCase(Locale.ROOT);
        long nowMs = System.currentTimeMillis();
        CachedDroneResolution cached = resolvedDroneIdCache.get(cacheKey);
        if (cached != null) {
            if (nowMs < cached.expiresAtMs()) {
                return cached.droneId();
            }
            resolvedDroneIdCache.remove(cacheKey, cached);
        }
        Optional<DroneBriefVm> direct = droneClientService.getDroneById(trimmed);
        String resolved = direct.map(DroneBriefVm::id).orElseGet(() -> droneClientService.getAllDrones().stream()
                .filter(d -> trimmed.equalsIgnoreCase(d.registrationNumber()))
                .map(DroneBriefVm::id)
                .findFirst()
                .orElse(trimmed));
        cacheDroneResolution(trimmed, resolved, nowMs);
        return resolved;
    }

    private void cacheDroneResolution(String rawKey, String droneId, long nowMs) {
        if (rawKey == null || rawKey.isBlank() || droneId == null) {
            return;
        }
        if (resolvedDroneIdCache.size() >= DRONE_RESOLVE_CACHE_MAX_SIZE) {
            resolvedDroneIdCache.entrySet().removeIf(e -> e.getValue().expiresAtMs() <= nowMs);
            if (resolvedDroneIdCache.size() >= DRONE_RESOLVE_CACHE_MAX_SIZE) {
                resolvedDroneIdCache.clear();
            }
        }
        resolvedDroneIdCache.put(rawKey.trim().toLowerCase(Locale.ROOT),
                new CachedDroneResolution(droneId, nowMs + DRONE_RESOLVE_CACHE_TTL_MS));
    }

    private record CachedDroneResolution(String droneId, long expiresAtMs) {
    }
}
