package com.utm.connectivity.service;

import com.utm.commonlibrary.constants.MessageCode;
import com.utm.commonlibrary.exception.AccessDeniedException;
import com.utm.commonlibrary.exception.NotFoundException;
import com.utm.connectivity.kafka.ConnectivityDeviceEventPublisher;
import com.utm.connectivity.mapper.DeviceRegistrationMapper;
import com.utm.connectivity.mapper.ManufacturerApiKeyMapper;
import com.utm.connectivity.model.DeviceRegistration;
import com.utm.connectivity.model.ManufacturerApiKey;
import com.utm.connectivity.model.enumeration.DeviceConnectionStatus;
import com.utm.connectivity.model.enumeration.DeviceRegistrationStatus;
import com.utm.connectivity.repository.DeviceRegistrationRepository;
import com.utm.connectivity.repository.ManufacturerApiKeyRepository;
import com.utm.connectivity.service.client.DroneClientService;
import com.utm.connectivity.service.client.TelemetryClientService;
import com.utm.connectivity.viewmodel.client.DroneBriefVm;
import com.utm.connectivity.viewmodel.client.DroneCreateClientVm;
import com.utm.connectivity.viewmodel.client.TelemetryIngestClientVm;
import com.utm.connectivity.viewmodel.integration.IntegrationDroneRegisteredVm;
import com.utm.connectivity.viewmodel.integration.IntegrationDroneStatusVm;
import com.utm.connectivity.viewmodel.integration.IntegrationRegisterDronePostVm;
import com.utm.connectivity.viewmodel.integration.IntegrationStatusVm;
import com.utm.connectivity.viewmodel.integration.IntegrationTelemetryPostVm;
import com.utm.connectivity.viewmodel.integration.IntegrationTelemetryResultVm;
import com.utm.connectivity.viewmodel.integration.ManufacturerApiKeyCreatedVm;
import com.utm.connectivity.viewmodel.integration.ManufacturerApiKeyPostVm;
import com.utm.connectivity.viewmodel.integration.ManufacturerApiKeyVm;
import lombok.extern.slf4j.Slf4j;
import org.mapstruct.factory.Mappers;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@Slf4j
public class IntegrationServiceImpl implements IntegrationService {

    private static final String KEY_CHARS = "0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ";
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final List<String> DEFAULT_SCOPES = List.of("telemetry:write", "drone:register", "status:read");
    private static final long KEY_TOUCH_INTERVAL_MS = 60_000L;
    private static final long DEVICE_TOUCH_INTERVAL_MS = 5_000L;
    private static final long DRONE_RESOLVE_CACHE_TTL_MS = 60_000L;
    private static final int DRONE_RESOLVE_CACHE_MAX_SIZE = 1_000;
    private static final int TOUCH_TRACKER_MAX_SIZE = 2_000;

    private final ManufacturerApiKeyRepository apiKeyRepository;
    private final DeviceRegistrationRepository deviceRegistrationRepository;
    private final DroneClientService droneClientService;
    private final TelemetryClientService telemetryClientService;
    private final ManufacturerApiKeyMapper apiKeyMapper;
    private final DeviceRegistrationMapper deviceRegistrationMapper;
    private final TransactionTemplate transactionTemplate;
    private final ConnectivityDeviceEventPublisher deviceEventPublisher;
    private final Map<String, Long> lastKeyTouchAt = new ConcurrentHashMap<>();
    private final Map<String, Long> lastDeviceTouchAt = new ConcurrentHashMap<>();
    private final Map<String, CachedDroneResolution> resolvedDroneIdCache = new ConcurrentHashMap<>();

    public IntegrationServiceImpl(
            ManufacturerApiKeyRepository apiKeyRepository,
            DeviceRegistrationRepository deviceRegistrationRepository,
            DroneClientService droneClientService,
            TelemetryClientService telemetryClientService) {
        this(apiKeyRepository, deviceRegistrationRepository, droneClientService, telemetryClientService,
                Mappers.getMapper(ManufacturerApiKeyMapper.class),
                Mappers.getMapper(DeviceRegistrationMapper.class),
                null,
                null);
    }

    @Autowired
    public IntegrationServiceImpl(
            ManufacturerApiKeyRepository apiKeyRepository,
            DeviceRegistrationRepository deviceRegistrationRepository,
            DroneClientService droneClientService,
            TelemetryClientService telemetryClientService,
            @Autowired(required = false) ManufacturerApiKeyMapper apiKeyMapper,
            @Autowired(required = false) DeviceRegistrationMapper deviceRegistrationMapper,
            @Autowired(required = false) TransactionTemplate transactionTemplate,
            @Autowired(required = false) ConnectivityDeviceEventPublisher deviceEventPublisher) {
        this.apiKeyRepository = apiKeyRepository;
        this.deviceRegistrationRepository = deviceRegistrationRepository;
        this.droneClientService = droneClientService;
        this.telemetryClientService = telemetryClientService;
        this.apiKeyMapper = apiKeyMapper != null ? apiKeyMapper : Mappers.getMapper(ManufacturerApiKeyMapper.class);
        this.deviceRegistrationMapper = deviceRegistrationMapper != null
                ? deviceRegistrationMapper
                : Mappers.getMapper(DeviceRegistrationMapper.class);
        this.transactionTemplate = transactionTemplate;
        this.deviceEventPublisher = deviceEventPublisher;
    }

    @Override
    @Transactional
    public ManufacturerApiKeyCreatedVm createApiKey(ManufacturerApiKeyPostVm postVm) {
        String rawKey = generateRawApiKey();
        String keyPrefix = rawKey.substring(0, 14);
        String keyHash = sha256Hex(rawKey);
        List<String> scopes = (postVm.scopes() != null && !postVm.scopes().isEmpty())
                ? postVm.scopes()
                : DEFAULT_SCOPES;

        ZonedDateTime expiresAt = postVm.expiresAt();
        if (expiresAt == null && postVm.expiresInDays() != null) {
            expiresAt = ZonedDateTime.now(ZoneOffset.UTC).plusDays(postVm.expiresInDays());
        }

        ManufacturerApiKey entity = apiKeyMapper.toEntity(postVm, keyPrefix, keyHash, scopes, expiresAt);
        ManufacturerApiKey saved = apiKeyRepository.saveAndFlush(entity);
        return new ManufacturerApiKeyCreatedVm(rawKey, apiKeyMapper.toVm(saved));
    }

    @Override
    @Transactional(readOnly = true)
    public List<ManufacturerApiKeyVm> listApiKeys() {
        return apiKeyMapper.toVmList(apiKeyRepository.findAllByOrderByCreatedOnDesc());
    }

    @Override
    @Transactional
    public ManufacturerApiKeyVm revokeApiKey(String id) {
        ManufacturerApiKey key = apiKeyRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(MessageCode.API_KEY_NOT_FOUND, "id", id));
        key.setActive(false);
        key.setRevokedAt(ZonedDateTime.now(ZoneOffset.UTC));
        lastKeyTouchAt.remove(id);
        return apiKeyMapper.toVm(apiKeyRepository.saveAndFlush(key));
    }

    @Override
    public IntegrationTelemetryResultVm ingestManufacturerTelemetry(String rawApiKey, IntegrationTelemetryPostVm postVm) {
        verifyAndTouchKey(rawApiKey, "telemetry:write");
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
            if (needsOnlineTransition || claimTouchIfDue(lastDeviceTouchAt, deviceId, nowMs, DEVICE_TOUCH_INTERVAL_MS)) {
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

        telemetryClientService.forwardTelemetry(new TelemetryIngestClientVm(
                resolvedDroneId,
                postVm.flightId(),
                postVm.latitude(),
                postVm.longitude(),
                postVm.altitude(),
                postVm.speed(),
                postVm.heading(),
                postVm.pitch(),
                postVm.roll(),
                postVm.yaw(),
                postVm.batteryLevel(),
                now,
                postVm.signalStrength(),
                postVm.flightMode(),
                "oem_api"
        ));

        return new IntegrationTelemetryResultVm(true, resolvedDroneId, deviceId, now);
    }

    @Override
    public IntegrationDroneRegisteredVm registerManufacturerDrone(String rawApiKey, IntegrationRegisterDronePostVm postVm) {
        ManufacturerApiKey apiKey = runInTransactionResult(() -> verifyAndTouchKey(rawApiKey, "drone:register"));
        String manufacturer = (postVm.manufacturer() != null && !postVm.manufacturer().isBlank())
                ? postVm.manufacturer().trim()
                : apiKey.getManufacturerName();
        String regNum = postVm.registrationNumber().trim().toUpperCase(Locale.ROOT);

        DroneBriefVm drone = droneClientService.getAllDrones().stream()
                .filter(d -> regNum.equalsIgnoreCase(d.registrationNumber()))
                .findFirst()
                .orElseGet(() -> droneClientService.createDrone(new DroneCreateClientVm(
                        regNum,
                        manufacturer,
                        postVm.model().trim(),
                        postVm.ownerId(),
                        postVm.homeHubId(),
                        postVm.batteryCapacityWh() != null ? postVm.batteryCapacityWh() : 500.0,
                        postVm.maxPayload() != null ? postVm.maxPayload() : 2.5,
                        postVm.maxSpeed() != null ? postVm.maxSpeed() : 15.0,
                        postVm.maxFlightTime() != null ? postVm.maxFlightTime() : 40,
                        postVm.maxRange() != null ? postVm.maxRange() : 20000.0,
                        postVm.serialNumber()
                )).orElseThrow(() -> new NotFoundException(MessageCode.DRONE_NOT_FOUND, "registrationNumber", regNum)));

        DeviceRegistration device = runInTransactionResult(() -> deviceRegistrationRepository
                .findByDroneIdAndRegistrationStatusNot(drone.id(), DeviceRegistrationStatus.REVOKED)
                .orElseGet(() -> {
                    DeviceRegistration created = deviceRegistrationMapper.toOemEntity(
                            drone.id(),
                            postVm.homeHubId(),
                            "OEM-" + regNum,
                            Map.of("manufacturer", manufacturer),
                            ZonedDateTime.now(ZoneOffset.UTC));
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
                drone.id(),
                drone.registrationNumber(),
                manufacturer,
                drone.model(),
                postVm.serialNumber(),
                drone.status(),
                device.getId(),
                device.getDeviceIdentifier()
        );
    }

    @Override
    public IntegrationStatusVm getManufacturerStatus(String rawApiKey) {
        ManufacturerApiKey apiKey = runInTransactionResult(() -> verifyAndTouchKey(rawApiKey, "status:read"));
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
        List<IntegrationDroneStatusVm> items = new java.util.ArrayList<>();
        for (DroneBriefVm d : matchingDrones) {
            DeviceRegistration reg = regMap.get(d.id());
            String conn = (reg != null && reg.getConnectionStatus() != null)
                    ? reg.getConnectionStatus().getValue()
                    : "unregistered";
            if (reg != null && reg.getConnectionStatus() == DeviceConnectionStatus.ONLINE) {
                onlineCount++;
            }
            items.add(new IntegrationDroneStatusVm(
                    d.id(),
                    d.registrationNumber(),
                    d.model(),
                    d.status(),
                    conn,
                    reg != null ? reg.getLastSeenAt() : null
            ));
        }

        return new IntegrationStatusVm(manufacturer, items.size(), onlineCount, items);
    }

    private <T> T runInTransactionResult(java.util.function.Supplier<T> supplier) {
        if (transactionTemplate != null) {
            return transactionTemplate.execute(status -> supplier.get());
        }
        return supplier.get();
    }

    private ManufacturerApiKey verifyAndTouchKey(String rawApiKey, String requiredScope) {
        if (rawApiKey == null || rawApiKey.isBlank()) {
            throw new AccessDeniedException(MessageCode.API_KEY_INVALID_OR_REVOKED);
        }
        String hash = sha256Hex(rawApiKey.trim());
        ManufacturerApiKey key = apiKeyRepository.findByKeyHash(hash)
                .orElseThrow(() -> new AccessDeniedException(MessageCode.API_KEY_INVALID_OR_REVOKED));

        ZonedDateTime now = ZonedDateTime.now(ZoneOffset.UTC);
        if (!key.isActive() || key.getRevokedAt() != null
                || (key.getExpiresAt() != null && now.isAfter(key.getExpiresAt()))) {
            throw new AccessDeniedException(MessageCode.API_KEY_INVALID_OR_REVOKED);
        }
        if (requiredScope != null && (key.getScopes() == null || !key.getScopes().contains(requiredScope))) {
            throw new AccessDeniedException(MessageCode.API_KEY_SCOPE_FORBIDDEN);
        }

        String touchKey = key.getId() != null ? key.getId() : hash;
        if (claimTouchIfDue(lastKeyTouchAt, touchKey, System.currentTimeMillis(), KEY_TOUCH_INTERVAL_MS)) {
            key.setLastUsedAt(now);
            runInTransactionResult(() -> {
                if (key.getId() != null) {
                    apiKeyRepository.touchLastUsedAt(key.getId(), now);
                } else {
                    apiKeyRepository.save(key);
                }
                return null;
            });
        }
        return key;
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
        String resolved;
        if (direct.isPresent()) {
            resolved = direct.get().id();
        } else {
            resolved = droneClientService.getAllDrones().stream()
                    .filter(d -> trimmed.equalsIgnoreCase(d.registrationNumber()))
                    .map(DroneBriefVm::id)
                    .findFirst()
                    .orElse(trimmed);
        }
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

    private boolean claimTouchIfDue(Map<String, Long> tracker, String key, long nowMs, long intervalMs) {
        if (key == null || key.isBlank()) {
            return false;
        }
        if (tracker.size() >= TOUCH_TRACKER_MAX_SIZE) {
            tracker.entrySet().removeIf(e -> nowMs - e.getValue() >= intervalMs);
        }
        Long prev = tracker.get(key);
        if (prev != null && (nowMs - prev) < intervalMs) {
            return false;
        }
        return prev == null
                ? tracker.putIfAbsent(key, nowMs) == null
                : tracker.replace(key, prev, nowMs);
    }

    private record CachedDroneResolution(String droneId, long expiresAtMs) {
    }

    private static String generateRawApiKey() {
        StringBuilder sb = new StringBuilder("utm_live_");
        for (int i = 0; i < 32; i++) {
            sb.append(KEY_CHARS.charAt(RANDOM.nextInt(KEY_CHARS.length())));
        }
        return sb.toString();
    }

    public static String sha256Hex(String raw) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(raw.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }
}
