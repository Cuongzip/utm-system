package com.utm.connectivity.service;

import com.utm.commonlibrary.constants.MessageCode;
import com.utm.commonlibrary.exception.BadRequestException;
import com.utm.commonlibrary.exception.DuplicatedException;
import com.utm.commonlibrary.exception.NotFoundException;
import com.utm.commonlibrary.generator.BusinessCodeGenerator;
import com.utm.commonlibrary.generator.CodePatternRule;
import com.utm.connectivity.kafka.ConnectivityDeviceEventPublisher;
import com.utm.connectivity.mapper.DeviceRegistrationMapper;
import com.utm.connectivity.model.DeviceRegistration;
import com.utm.connectivity.model.enumeration.DeviceConnectionStatus;
import com.utm.connectivity.model.enumeration.DeviceRegistrationStatus;
import com.utm.connectivity.model.enumeration.DeviceType;
import com.utm.connectivity.model.enumeration.TelemetryMode;
import com.utm.connectivity.protocol.ProtocolGatewayService;
import com.utm.connectivity.repository.DeviceRegistrationRepository;
import com.utm.connectivity.service.client.DroneClientService;
import com.utm.connectivity.service.client.HubClientService;
import com.utm.connectivity.viewmodel.client.DroneBriefVm;
import com.utm.connectivity.viewmodel.device.DeviceHeartbeatPostVm;
import com.utm.connectivity.viewmodel.device.DeviceRegistrationListVm;
import com.utm.connectivity.viewmodel.device.DeviceRegistrationPostVm;
import com.utm.connectivity.viewmodel.device.DeviceRegistrationVm;
import com.utm.connectivity.viewmodel.device.HeartbeatResultVm;
import com.utm.connectivity.viewmodel.device.RevokeResultVm;
import jakarta.persistence.criteria.Predicate;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

@Service
@Slf4j
public class DeviceRegistrationServiceImpl implements DeviceRegistrationService {

    private static final long NEGATIVE_LOOKUP_TTL_MS = 10_000L;
    private static final int NEGATIVE_LOOKUP_MAX_SIZE = 2_000;

    private final DeviceRegistrationRepository deviceRegistrationRepository;
    private final Map<String, Long> negativeLookupCache = new ConcurrentHashMap<>();
    private final DroneClientService droneClientService;
    private final HubClientService hubClientService;
    private final DeviceRegistrationMapper mapper;
    private final TransactionTemplate transactionTemplate;
    private final ProtocolGatewayService protocolGatewayService;
    private final ConnectivityDeviceEventPublisher deviceEventPublisher;

    public DeviceRegistrationServiceImpl(
            DeviceRegistrationRepository deviceRegistrationRepository,
            DroneClientService droneClientService,
            DeviceRegistrationMapper mapper) {
        this(deviceRegistrationRepository, droneClientService, null, mapper, null, null, null);
    }

    public DeviceRegistrationServiceImpl(
            DeviceRegistrationRepository deviceRegistrationRepository,
            DroneClientService droneClientService,
            HubClientService hubClientService,
            DeviceRegistrationMapper mapper) {
        this(deviceRegistrationRepository, droneClientService, hubClientService, mapper, null, null, null);
    }

    @Autowired
    public DeviceRegistrationServiceImpl(
            DeviceRegistrationRepository deviceRegistrationRepository,
            DroneClientService droneClientService,
            @Autowired(required = false) HubClientService hubClientService,
            DeviceRegistrationMapper mapper,
            @Autowired(required = false) TransactionTemplate transactionTemplate,
            @Autowired(required = false) ProtocolGatewayService protocolGatewayService,
            @Autowired(required = false) ConnectivityDeviceEventPublisher deviceEventPublisher) {
        this.deviceRegistrationRepository = deviceRegistrationRepository;
        this.droneClientService = droneClientService;
        this.hubClientService = hubClientService;
        this.mapper = mapper;
        this.transactionTemplate = transactionTemplate;
        this.protocolGatewayService = protocolGatewayService;
        this.deviceEventPublisher = deviceEventPublisher;
    }

    @Override
    public DeviceRegistrationVm registerDevice(DeviceRegistrationPostVm postVm) {
        DeviceType effectiveType = postVm.deviceType() != null ? postVm.deviceType() : DeviceType.DRONE;
        DroneBriefVm drone = null;
        String trimmedDroneId = null;
        String trimmedHubId = postVm.hubId() != null && !postVm.hubId().isBlank() ? postVm.hubId().trim() : null;

        if (effectiveType == DeviceType.DRONE) {
            if (postVm.droneId() == null || postVm.droneId().isBlank()) {
                throw new BadRequestException(MessageCode.DEVICE_TYPE_INVALID_TARGET, "droneId", "required");
            }
            trimmedDroneId = postVm.droneId().trim();
            String lookupDroneId = trimmedDroneId;
            drone = droneClientService.getDroneById(lookupDroneId)
                    .orElseThrow(() -> new NotFoundException(MessageCode.DRONE_NOT_FOUND, "id", lookupDroneId));
        } else if (effectiveType == DeviceType.GATEWAY) {
            if (trimmedHubId == null) {
                throw new BadRequestException(MessageCode.DEVICE_TYPE_INVALID_TARGET, "hubId", "required");
            }
            if (hubClientService != null && hubClientService.getHubById(trimmedHubId).isEmpty()) {
                throw new NotFoundException(MessageCode.HUB_NOT_FOUND, "id", trimmedHubId);
            }
        }

        final DroneBriefVm resolvedDrone = drone;
        final String finalDroneId = trimmedDroneId;
        return runInTransactionResult(() -> {
            if (effectiveType == DeviceType.DRONE && deviceRegistrationRepository
                    .findByDroneIdAndRegistrationStatusNot(finalDroneId, DeviceRegistrationStatus.REVOKED).isPresent()) {
                throw new DuplicatedException(MessageCode.DRONE_ALREADY_HAS_DEVICE_REGISTRATION, "registrationNumber",
                        resolvedDrone.registrationNumber() != null ? resolvedDrone.registrationNumber() : finalDroneId);
            }

            String trimmedIdentifier;
            if (postVm.deviceIdentifier() == null || postVm.deviceIdentifier().trim().isBlank()) {
                if (effectiveType == DeviceType.GATEWAY) {
                    trimmedIdentifier = "GATEWAY-" + trimmedHubId.toUpperCase(Locale.ROOT);
                } else if (effectiveType == DeviceType.GCS) {
                    trimmedIdentifier = "GCS-" + System.currentTimeMillis();
                } else {
                    trimmedIdentifier = BusinessCodeGenerator.generateUnique(
                            CodePatternRule.DEVICE_IDENTIFIER,
                            id -> deviceRegistrationRepository
                                    .findByDeviceIdentifierAndRegistrationStatusNot(id, DeviceRegistrationStatus.REVOKED)
                                    .isPresent());
                }
            } else {
                trimmedIdentifier = postVm.deviceIdentifier().trim().toUpperCase(Locale.ROOT);
                if (deviceRegistrationRepository
                        .findByDeviceIdentifierAndRegistrationStatusNot(trimmedIdentifier, DeviceRegistrationStatus.REVOKED)
                        .isPresent()) {
                    throw new DuplicatedException(MessageCode.DEVICE_IDENTIFIER_ALREADY_EXISTED, "identifier",
                            trimmedIdentifier);
                }
            }

            Optional<DeviceRegistration> revokedMatch = deviceRegistrationRepository
                    .findFirstByDeviceIdentifierIgnoreCaseOrderByCreatedOnDesc(trimmedIdentifier)
                    .filter(existing -> existing.getRegistrationStatus() == DeviceRegistrationStatus.REVOKED);

            DeviceRegistration registration;
            if (revokedMatch.isPresent()) {
                registration = revokedMatch.get();
                mapper.reactivateEntity(registration, postVm, effectiveType, finalDroneId, trimmedHubId,
                        trimmedIdentifier);
                if (registration.getTelemetryMode() == null) {
                    registration.setTelemetryMode(TelemetryMode.NORMAL);
                }
            } else {
                registration = mapper.toEntity(postVm);
                registration.setDeviceType(effectiveType);
                registration.setDroneId(finalDroneId);
                registration.setHubId(trimmedHubId);
                registration.setDeviceIdentifier(trimmedIdentifier);
                if (registration.getRegistrationStatus() == null) {
                    registration.setRegistrationStatus(DeviceRegistrationStatus.ACTIVE);
                }
                if (registration.getTelemetryMode() == null) {
                    registration.setTelemetryMode(TelemetryMode.NORMAL);
                }
            }

            DeviceRegistration saved = deviceRegistrationRepository.save(registration);
            if (deviceEventPublisher != null) {
                deviceEventPublisher.publishDeviceBound(saved);
            }
            invalidateNegativeLookupCache(saved);
            log.info("Registered {} device {} (drone={}, hub={}, reactivated={})",
                    effectiveType, trimmedIdentifier, finalDroneId, trimmedHubId, revokedMatch.isPresent());
            return mapper.toVm(saved, resolvedDrone);
        });
    }

    @Override
    public DeviceRegistrationListVm getDevices(DeviceConnectionStatus connectionStatus, String search, int limit,
            int offset) {
        return getDevices(connectionStatus, null, search, limit, offset);
    }

    @Override
    public DeviceRegistrationListVm getDevices(
            DeviceConnectionStatus connectionStatus,
            String hubId,
            String search,
            int limit,
            int offset) {
        Specification<DeviceRegistration> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.notEqual(root.get("registrationStatus"), DeviceRegistrationStatus.REVOKED));
            if (connectionStatus != null) {
                predicates.add(cb.equal(root.get("connectionStatus"), connectionStatus));
            }
            if (hubId != null && !hubId.trim().isBlank()) {
                predicates.add(cb.equal(root.get("hubId"), hubId.trim()));
            }
            if (search != null && !search.trim().isBlank()) {
                String searchPattern = "%" + search.trim().toLowerCase() + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(root.get("deviceIdentifier")), searchPattern),
                        cb.like(cb.lower(root.get("droneId")), searchPattern)));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };

        if (limit <= 0) {
            List<DeviceRegistration> all = deviceRegistrationRepository.findAll(spec,
                    Sort.by(Sort.Direction.DESC, "createdOn"));
            List<DeviceRegistrationVm> items = enrichWithDrones(all);
            return DeviceRegistrationListVm.of(items, items.size());
        }

        int pageSize = limit;
        int pageNumber = Math.max(0, offset) / pageSize;
        Pageable pageable = PageRequest.of(pageNumber, pageSize, Sort.by(Sort.Direction.DESC, "createdOn"));

        Page<DeviceRegistration> page = deviceRegistrationRepository.findAll(spec, pageable);
        List<DeviceRegistrationVm> items = enrichWithDrones(page.getContent());

        return DeviceRegistrationListVm.of(items, page.getTotalElements());
    }

    @Override
    public List<DeviceRegistrationVm> getOnlineDevices() {
        ZonedDateTime cutoff = ZonedDateTime.now().minusSeconds(30);
        List<DeviceRegistration> allOnline = deviceRegistrationRepository
                .findByConnectionStatus(DeviceConnectionStatus.ONLINE);
        List<DeviceRegistration> expired = new ArrayList<>();
        List<DeviceRegistration> activeOnline = new ArrayList<>();

        for (DeviceRegistration dev : allOnline) {
            if (dev.getRegistrationStatus() == DeviceRegistrationStatus.REVOKED
                    || dev.getLastSeenAt() == null
                    || dev.getLastSeenAt().isBefore(cutoff)) {
                dev.setConnectionStatus(DeviceConnectionStatus.OFFLINE);
                expired.add(dev);
            } else {
                activeOnline.add(dev);
            }
        }
        if (!expired.isEmpty()) {
            runInTransactionResult(() -> {
                List<DeviceRegistration> savedExpired = deviceRegistrationRepository.saveAll(expired);
                if (deviceEventPublisher != null) {
                    for (DeviceRegistration dev : (savedExpired != null ? savedExpired : expired)) {
                        deviceEventPublisher.publishDeviceDisconnected(dev);
                    }
                }
                return savedExpired;
            });
        }
        return enrichWithDrones(activeOnline);
    }

    private List<DeviceRegistrationVm> enrichWithDrones(List<DeviceRegistration> registrations) {
        if (registrations.isEmpty()) {
            return List.of();
        }
        Set<String> droneIds = registrations.stream()
                .map(DeviceRegistration::getDroneId)
                .filter(id -> id != null && !id.isBlank())
                .collect(Collectors.toSet());
        Map<String, DroneBriefVm> droneMap = droneIds.isEmpty() ? Map.of() : droneClientService.getDronesByIds(droneIds);
        return registrations.stream()
                .map(reg -> mapper.toVm(reg, reg.getDroneId() != null ? droneMap.get(reg.getDroneId()) : null))
                .toList();
    }

    @Scheduled(fixedDelay = 10000)
    @Transactional
    public void sweepExpiredDevices() {
        ZonedDateTime cutoff = ZonedDateTime.now().minusSeconds(30);
        List<DeviceRegistration> allOnline = deviceRegistrationRepository
                .findExpiredByConnectionStatus(DeviceConnectionStatus.ONLINE, cutoff);
        List<DeviceRegistration> expired = new ArrayList<>();
        for (DeviceRegistration dev : allOnline) {
            if (dev.getLastSeenAt() == null || dev.getLastSeenAt().isBefore(cutoff)) {
                dev.setConnectionStatus(DeviceConnectionStatus.OFFLINE);
                expired.add(dev);
            }
        }
        if (!expired.isEmpty()) {
            deviceRegistrationRepository.saveAll(expired);
            if (deviceEventPublisher != null) {
                for (DeviceRegistration dev : expired) {
                    deviceEventPublisher.publishDeviceDisconnected(dev);
                }
            }
            log.info("Connectivity sweeper marked {} stale device(s) OFFLINE (cutoff: 30s)", expired.size());
        }
    }

    @Override
    @Transactional(readOnly = true)
    public DeviceRegistration requireEntityByKey(String idOrIdentifier) {
        String trimmedKey = idOrIdentifier != null ? idOrIdentifier.trim() : "";
        return findDeviceByKey(trimmedKey)
                .orElseThrow(() -> new NotFoundException(MessageCode.DEVICE_REGISTRATION_NOT_FOUND, "id", trimmedKey));
    }

    private Optional<DeviceRegistration> findDeviceByKey(String trimmedKey) {
        if (trimmedKey.isEmpty()) {
            return Optional.empty();
        }
        String cacheKey = trimmedKey.toLowerCase(Locale.ROOT);
        long nowMs = System.currentTimeMillis();
        Long expiresAt = negativeLookupCache.get(cacheKey);
        if (expiresAt != null) {
            if (nowMs < expiresAt) {
                return Optional.empty();
            }
            negativeLookupCache.remove(cacheKey, expiresAt);
        }
        Optional<DeviceRegistration> byId = deviceRegistrationRepository.findById(trimmedKey);
        if (byId.isPresent()) {
            return byId;
        }
        Optional<DeviceRegistration> byActiveDrone = deviceRegistrationRepository
                .findByDroneIdAndRegistrationStatusNot(trimmedKey, DeviceRegistrationStatus.REVOKED);
        if (byActiveDrone.isPresent()) {
            return byActiveDrone;
        }
        Optional<DeviceRegistration> byActiveIdentifier = deviceRegistrationRepository
                .findByDeviceIdentifierIgnoreCaseAndRegistrationStatusNot(trimmedKey, DeviceRegistrationStatus.REVOKED);
        if (byActiveIdentifier.isPresent()) {
            return byActiveIdentifier;
        }
        String upper = trimmedKey.toUpperCase(Locale.ROOT);
        Optional<DeviceRegistration> fallback = deviceRegistrationRepository
                .findFirstByIdOrDeviceIdentifierOrDroneIdOrderByCreatedOnDesc(trimmedKey, upper, trimmedKey);
        if (fallback.isEmpty()) {
            recordNegativeLookup(cacheKey, nowMs);
        }
        return fallback;
    }

    private void recordNegativeLookup(String cacheKey, long nowMs) {
        if (negativeLookupCache.size() >= NEGATIVE_LOOKUP_MAX_SIZE) {
            negativeLookupCache.entrySet().removeIf(e -> e.getValue() <= nowMs);
            if (negativeLookupCache.size() >= NEGATIVE_LOOKUP_MAX_SIZE) {
                negativeLookupCache.clear();
            }
        }
        negativeLookupCache.put(cacheKey, nowMs + NEGATIVE_LOOKUP_TTL_MS);
    }

    private void invalidateNegativeLookupCache(DeviceRegistration reg) {
        if (reg == null) {
            return;
        }
        invalidateNegativeKey(reg.getId());
        invalidateNegativeKey(reg.getDroneId());
        invalidateNegativeKey(reg.getDeviceIdentifier());
    }

    private void invalidateNegativeKey(String raw) {
        if (raw != null && !raw.isBlank()) {
            negativeLookupCache.remove(raw.trim().toLowerCase(Locale.ROOT));
        }
    }

    @Override
    public DeviceRegistrationVm getDeviceById(String id) {
        return getDeviceById(id, true);
    }

    @Override
    public DeviceRegistrationVm getDeviceById(String id, boolean enrich) {
        DeviceRegistration reg = requireEntityByKey(id);
        Optional<DroneBriefVm> droneOpt = (enrich && reg.getDroneId() != null)
                ? droneClientService.getDroneById(reg.getDroneId())
                : Optional.empty();
        return mapper.toVm(reg, droneOpt.orElse(null));
    }

    @Override
    @Transactional
    public HeartbeatResultVm processHeartbeat(String idOrIdentifier, DeviceHeartbeatPostVm heartbeatVm) {
        DeviceRegistration reg = requireEntityByKey(idOrIdentifier);

        if (reg.getRegistrationStatus() == DeviceRegistrationStatus.REVOKED) {
            throw new BadRequestException(MessageCode.DEVICE_REGISTRATION_REVOKED);
        }

        DeviceConnectionStatus previousStatus = reg.getConnectionStatus();
        reg.setConnectionStatus(DeviceConnectionStatus.ONLINE);
        reg.setLastSeenAt(ZonedDateTime.now());
        if (heartbeatVm != null && heartbeatVm.socketId() != null && !heartbeatVm.socketId().isBlank()) {
            reg.setSocketId(heartbeatVm.socketId().trim());
        }

        deviceRegistrationRepository.save(reg);
        if (deviceEventPublisher != null && previousStatus != DeviceConnectionStatus.ONLINE) {
            deviceEventPublisher.publishDeviceConnected(reg);
        }
        invalidateNegativeLookupCache(reg);
        return new HeartbeatResultVm(true, ZonedDateTime.now());
    }

    @Override
    @Transactional
    public HeartbeatResultVm disconnectDevice(String idOrIdentifier) {
        DeviceRegistration reg = requireEntityByKey(idOrIdentifier);
        reg.setConnectionStatus(DeviceConnectionStatus.OFFLINE);
        reg.setSocketId(null);
        deviceRegistrationRepository.save(reg);
        if (deviceEventPublisher != null) {
            deviceEventPublisher.publishDeviceDisconnected(reg);
        }
        if (protocolGatewayService != null) {
            protocolGatewayService.evictDeviceState(reg.getId());
        }
        return new HeartbeatResultVm(true, ZonedDateTime.now());
    }

    @Override
    public RevokeResultVm revokeDeviceRegistration(String id) {
        DeviceRegistration reg = requireEntityByKey(id);

        if (reg.getDroneId() != null) {
            Optional<DroneBriefVm> droneOpt = droneClientService.getDroneById(reg.getDroneId());
            if (droneOpt.isPresent()) {
                String status = droneOpt.get().status();
                if (status != null && (status.equalsIgnoreCase("in_flight")
                        || status.equalsIgnoreCase("in_mission"))) {
                    throw new BadRequestException(MessageCode.DRONE_IN_FLIGHT_CANNOT_REVOKE, "registrationNumber",
                            droneOpt.get().registrationNumber() != null ? droneOpt.get().registrationNumber() : reg.getDroneId());
                }
            }
        }

        runInTransactionResult(() -> {
            reg.setRegistrationStatus(DeviceRegistrationStatus.REVOKED);
            reg.setConnectionStatus(DeviceConnectionStatus.OFFLINE);
            reg.setSocketId(null);
            deviceRegistrationRepository.save(reg);
            if (deviceEventPublisher != null) {
                deviceEventPublisher.publishDeviceRevoked(reg);
            }
            invalidateNegativeLookupCache(reg);
            return null;
        });
        if (protocolGatewayService != null) {
            protocolGatewayService.evictDeviceState(reg.getId());
        }
        log.info("Soft-revoked device registration for ID: {}", reg.getId());
        return new RevokeResultVm("Device registration revoked successfully");
    }

    private <T> T runInTransactionResult(java.util.function.Supplier<T> supplier) {
        if (transactionTemplate != null) {
            return transactionTemplate.execute(status -> supplier.get());
        }
        return supplier.get();
    }
}
