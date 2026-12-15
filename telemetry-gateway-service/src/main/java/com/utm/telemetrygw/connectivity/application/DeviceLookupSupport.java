package com.utm.telemetrygw.connectivity.application;

import com.utm.commonlibrary.constants.MessageCode;
import com.utm.commonlibrary.exception.DuplicatedException;
import com.utm.commonlibrary.exception.NotFoundException;
import com.utm.commonlibrary.generator.BusinessCodeGenerator;
import com.utm.commonlibrary.generator.CodePatternRule;
import com.utm.telemetrygw.connectivity.api.viewmodel.client.DroneBriefVm;
import com.utm.telemetrygw.connectivity.api.viewmodel.device.DeviceRegistrationPostVm;
import com.utm.telemetrygw.connectivity.api.viewmodel.device.DeviceRegistrationVm;
import com.utm.telemetrygw.connectivity.domain.model.DeviceConnectionStatus;
import com.utm.telemetrygw.connectivity.domain.model.DeviceRegistrationStatus;
import com.utm.telemetrygw.connectivity.domain.model.DeviceType;
import com.utm.telemetrygw.connectivity.domain.model.TelemetryMode;
import com.utm.telemetrygw.connectivity.infrastructure.client.DroneClientService;
import com.utm.telemetrygw.connectivity.infrastructure.mapper.DeviceRegistrationMapper;
import com.utm.telemetrygw.connectivity.infrastructure.persistence.entity.DeviceRegistration;
import com.utm.telemetrygw.connectivity.infrastructure.persistence.repository.DeviceRegistrationRepository;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

@Component
public class DeviceLookupSupport {

    private static final long NEGATIVE_LOOKUP_TTL_MS = 10_000L;
    private static final int NEGATIVE_LOOKUP_MAX_SIZE = 2_000;

    private final DeviceRegistrationRepository deviceRegistrationRepository;
    private final DroneClientService droneClientService;
    private final DeviceRegistrationMapper mapper;
    private final Map<String, Long> negativeLookupCache = new ConcurrentHashMap<>();

    public DeviceLookupSupport(
            DeviceRegistrationRepository deviceRegistrationRepository,
            DroneClientService droneClientService,
            DeviceRegistrationMapper mapper) {
        this.deviceRegistrationRepository = deviceRegistrationRepository;
        this.droneClientService = droneClientService;
        this.mapper = mapper;
    }

    @Transactional(readOnly = true)
    public DeviceRegistration requireEntityByKey(String idOrIdentifier) {
        String trimmedKey = idOrIdentifier != null ? idOrIdentifier.trim() : "";
        return findDeviceByKey(trimmedKey)
                .orElseThrow(() -> new NotFoundException(MessageCode.DEVICE_REGISTRATION_NOT_FOUND, "id", trimmedKey));
    }

    public Specification<DeviceRegistration> buildFilterSpec(
            DeviceConnectionStatus connectionStatus, String hubId, String search) {
        return (root, query, cb) -> {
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
    }

    public String resolveDeviceIdentifier(DeviceRegistrationPostVm postVm, DeviceType effectiveType, String trimmedHubId) {
        if (postVm.deviceIdentifier() == null || postVm.deviceIdentifier().trim().isBlank()) {
            if (effectiveType == DeviceType.GATEWAY) {
                return "GATEWAY-" + trimmedHubId.toUpperCase(Locale.ROOT);
            }
            if (effectiveType == DeviceType.GCS) {
                return "GCS-" + System.currentTimeMillis();
            }
            return BusinessCodeGenerator.generateUnique(
                    CodePatternRule.DEVICE_IDENTIFIER,
                    id -> deviceRegistrationRepository
                            .findByDeviceIdentifierAndRegistrationStatusNot(id, DeviceRegistrationStatus.REVOKED)
                            .isPresent());
        }
        String trimmedIdentifier = postVm.deviceIdentifier().trim().toUpperCase(Locale.ROOT);
        if (deviceRegistrationRepository
                .findByDeviceIdentifierAndRegistrationStatusNot(trimmedIdentifier, DeviceRegistrationStatus.REVOKED)
                .isPresent()) {
            throw new DuplicatedException(MessageCode.DEVICE_IDENTIFIER_ALREADY_EXISTED, "identifier", trimmedIdentifier);
        }
        return trimmedIdentifier;
    }

    public DeviceRegistration createOrReactivate(
            DeviceRegistrationPostVm postVm,
            DeviceType effectiveType,
            String droneId,
            String hubId,
            String identifier,
            Optional<DeviceRegistration> revokedMatch) {
        if (revokedMatch.isPresent()) {
            DeviceRegistration registration = revokedMatch.get();
            mapper.reactivateEntity(registration, postVm, effectiveType, droneId, hubId, identifier);
            if (registration.getTelemetryMode() == null) {
                registration.setTelemetryMode(TelemetryMode.NORMAL);
            }
            return registration;
        }
        DeviceRegistration registration = mapper.toEntity(postVm);
        registration.setDeviceType(effectiveType);
        registration.setDroneId(droneId);
        registration.setHubId(hubId);
        registration.setDeviceIdentifier(identifier);
        if (registration.getRegistrationStatus() == null) {
            registration.setRegistrationStatus(DeviceRegistrationStatus.ACTIVE);
        }
        if (registration.getTelemetryMode() == null) {
            registration.setTelemetryMode(TelemetryMode.NORMAL);
        }
        return registration;
    }

    public List<DeviceRegistrationVm> enrichWithDrones(List<DeviceRegistration> registrations) {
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

    public void invalidateNegativeLookupCache(DeviceRegistration reg) {
        if (reg == null) {
            return;
        }
        invalidateNegativeKey(reg.getId());
        invalidateNegativeKey(reg.getDroneId());
        invalidateNegativeKey(reg.getDeviceIdentifier());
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

    private void invalidateNegativeKey(String raw) {
        if (raw != null && !raw.isBlank()) {
            negativeLookupCache.remove(raw.trim().toLowerCase(Locale.ROOT));
        }
    }
}
