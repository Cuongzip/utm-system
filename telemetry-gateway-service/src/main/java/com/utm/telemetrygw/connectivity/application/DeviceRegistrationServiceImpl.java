package com.utm.telemetrygw.connectivity.application;

import com.utm.commonlibrary.constants.MessageCode;
import com.utm.commonlibrary.exception.BadRequestException;
import com.utm.commonlibrary.exception.DuplicatedException;
import com.utm.commonlibrary.exception.NotFoundException;
import com.utm.telemetrygw.connectivity.api.viewmodel.client.DroneBriefVm;
import com.utm.telemetrygw.connectivity.api.viewmodel.device.DeviceHeartbeatPostVm;
import com.utm.telemetrygw.connectivity.api.viewmodel.device.DeviceRegistrationListVm;
import com.utm.telemetrygw.connectivity.api.viewmodel.device.DeviceRegistrationPostVm;
import com.utm.telemetrygw.connectivity.api.viewmodel.device.DeviceRegistrationVm;
import com.utm.telemetrygw.connectivity.api.viewmodel.device.HeartbeatResultVm;
import com.utm.telemetrygw.connectivity.api.viewmodel.device.RevokeResultVm;
import com.utm.telemetrygw.connectivity.domain.model.DeviceConnectionStatus;
import com.utm.telemetrygw.connectivity.domain.model.DeviceRegistrationStatus;
import com.utm.telemetrygw.connectivity.domain.model.DeviceType;
import com.utm.telemetrygw.connectivity.infrastructure.client.DroneClientService;
import com.utm.telemetrygw.connectivity.infrastructure.client.HubClientService;
import com.utm.telemetrygw.connectivity.infrastructure.kafka.ConnectivityDeviceEventPublisher;
import com.utm.telemetrygw.connectivity.infrastructure.mapper.DeviceRegistrationMapper;
import com.utm.telemetrygw.connectivity.infrastructure.persistence.entity.DeviceRegistration;
import com.utm.telemetrygw.connectivity.infrastructure.persistence.repository.DeviceRegistrationRepository;
import lombok.extern.slf4j.Slf4j;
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
import java.util.Optional;
import java.util.function.Supplier;

@Service
@Slf4j
public class DeviceRegistrationServiceImpl implements DeviceRegistrationService {

    private final DeviceRegistrationRepository deviceRegistrationRepository;
    private final DeviceLookupSupport lookupSupport;
    private final DroneClientService droneClientService;
    private final HubClientService hubClientService;
    private final DeviceRegistrationMapper mapper;
    private final TransactionTemplate transactionTemplate;
    private final ProtocolGatewayService protocolGatewayService;
    private final ConnectivityDeviceEventPublisher deviceEventPublisher;

    public DeviceRegistrationServiceImpl(
            DeviceRegistrationRepository deviceRegistrationRepository,
            DeviceLookupSupport lookupSupport,
            DroneClientService droneClientService,
            HubClientService hubClientService,
            DeviceRegistrationMapper mapper,
            TransactionTemplate transactionTemplate,
            ProtocolGatewayService protocolGatewayService,
            ConnectivityDeviceEventPublisher deviceEventPublisher) {
        this.deviceRegistrationRepository = deviceRegistrationRepository;
        this.lookupSupport = lookupSupport != null
                ? lookupSupport
                : new DeviceLookupSupport(deviceRegistrationRepository, droneClientService, mapper);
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

            String trimmedIdentifier = lookupSupport.resolveDeviceIdentifier(postVm, effectiveType, trimmedHubId);
            Optional<DeviceRegistration> revokedMatch = deviceRegistrationRepository
                    .findFirstByDeviceIdentifierIgnoreCaseOrderByCreatedOnDesc(trimmedIdentifier)
                    .filter(existing -> existing.getRegistrationStatus() == DeviceRegistrationStatus.REVOKED);

            DeviceRegistration registration = lookupSupport.createOrReactivate(
                    postVm, effectiveType, finalDroneId, trimmedHubId, trimmedIdentifier, revokedMatch);

            DeviceRegistration saved = deviceRegistrationRepository.save(registration);
            if (deviceEventPublisher != null) {
                deviceEventPublisher.publishDeviceBound(saved);
            }
            lookupSupport.invalidateNegativeLookupCache(saved);
            log.info("Registered {} device {} (drone={}, hub={}, reactivated={})",
                    effectiveType, trimmedIdentifier, finalDroneId, trimmedHubId, revokedMatch.isPresent());
            return mapper.toVm(saved, resolvedDrone);
        });
    }

    @Override
    public DeviceRegistrationListVm getDevices(
            DeviceConnectionStatus connectionStatus, String search, int limit, int offset) {
        return getDevices(connectionStatus, null, search, limit, offset);
    }

    @Override
    public DeviceRegistrationListVm getDevices(
            DeviceConnectionStatus connectionStatus, String hubId, String search, int limit, int offset) {
        Specification<DeviceRegistration> spec = lookupSupport.buildFilterSpec(connectionStatus, hubId, search);
        if (limit <= 0) {
            List<DeviceRegistration> all = deviceRegistrationRepository.findAll(spec, Sort.by(Sort.Direction.DESC, "createdOn"));
            List<DeviceRegistrationVm> items = lookupSupport.enrichWithDrones(all);
            return DeviceRegistrationListVm.of(items, items.size());
        }
        Pageable pageable = PageRequest.of(Math.max(0, offset) / limit, limit, Sort.by(Sort.Direction.DESC, "createdOn"));
        Page<DeviceRegistration> page = deviceRegistrationRepository.findAll(spec, pageable);
        return DeviceRegistrationListVm.of(lookupSupport.enrichWithDrones(page.getContent()), page.getTotalElements());
    }

    @Override
    public List<DeviceRegistrationVm> getOnlineDevices() {
        ZonedDateTime cutoff = ZonedDateTime.now().minusSeconds(30);
        List<DeviceRegistration> allOnline = deviceRegistrationRepository.findByConnectionStatus(DeviceConnectionStatus.ONLINE);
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
        return lookupSupport.enrichWithDrones(activeOnline);
    }

    @Scheduled(fixedDelay = 10000)
    @Transactional
    public void sweepExpiredDevices() {
        ZonedDateTime cutoff = ZonedDateTime.now().minusSeconds(30);
        List<DeviceRegistration> expired = deviceRegistrationRepository
                .findExpiredByConnectionStatus(DeviceConnectionStatus.ONLINE, cutoff).stream()
                .filter(dev -> dev.getLastSeenAt() == null || dev.getLastSeenAt().isBefore(cutoff))
                .peek(dev -> dev.setConnectionStatus(DeviceConnectionStatus.OFFLINE))
                .toList();
        if (!expired.isEmpty()) {
            deviceRegistrationRepository.saveAll(expired);
            if (deviceEventPublisher != null) {
                expired.forEach(deviceEventPublisher::publishDeviceDisconnected);
            }
            log.info("Connectivity sweeper marked {} stale device(s) OFFLINE (cutoff: 30s)", expired.size());
        }
    }

    @Override
    public DeviceRegistration requireEntityByKey(String idOrIdentifier) {
        return lookupSupport.requireEntityByKey(idOrIdentifier);
    }

    @Override
    public DeviceRegistrationVm getDeviceById(String id) {
        return getDeviceById(id, true);
    }

    @Override
    public DeviceRegistrationVm getDeviceById(String id, boolean enrich) {
        DeviceRegistration reg = lookupSupport.requireEntityByKey(id);
        Optional<DroneBriefVm> droneOpt = (enrich && reg.getDroneId() != null)
                ? droneClientService.getDroneById(reg.getDroneId())
                : Optional.empty();
        return mapper.toVm(reg, droneOpt.orElse(null));
    }

    @Override
    @Transactional
    public HeartbeatResultVm processHeartbeat(String idOrIdentifier, DeviceHeartbeatPostVm heartbeatVm) {
        DeviceRegistration reg = lookupSupport.requireEntityByKey(idOrIdentifier);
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
        lookupSupport.invalidateNegativeLookupCache(reg);
        return new HeartbeatResultVm(true, ZonedDateTime.now());
    }

    @Override
    @Transactional
    public HeartbeatResultVm disconnectDevice(String idOrIdentifier) {
        DeviceRegistration reg = lookupSupport.requireEntityByKey(idOrIdentifier);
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
        DeviceRegistration reg = lookupSupport.requireEntityByKey(id);
        if (reg.getDroneId() != null) {
            droneClientService.getDroneById(reg.getDroneId()).ifPresent(drone -> {
                String status = drone.status();
                if (status != null && (status.equalsIgnoreCase("in_flight") || status.equalsIgnoreCase("in_mission"))) {
                    throw new BadRequestException(MessageCode.DRONE_IN_FLIGHT_CANNOT_REVOKE, "registrationNumber",
                            drone.registrationNumber() != null ? drone.registrationNumber() : reg.getDroneId());
                }
            });
        }
        runInTransactionResult(() -> {
            reg.setRegistrationStatus(DeviceRegistrationStatus.REVOKED);
            reg.setConnectionStatus(DeviceConnectionStatus.OFFLINE);
            reg.setSocketId(null);
            deviceRegistrationRepository.save(reg);
            if (deviceEventPublisher != null) {
                deviceEventPublisher.publishDeviceRevoked(reg);
            }
            lookupSupport.invalidateNegativeLookupCache(reg);
            return null;
        });
        if (protocolGatewayService != null) {
            protocolGatewayService.evictDeviceState(reg.getId());
        }
        log.info("Soft-revoked device registration for ID: {}", reg.getId());
        return new RevokeResultVm("Device registration revoked successfully");
    }

    private <T> T runInTransactionResult(Supplier<T> supplier) {
        return transactionTemplate != null ? transactionTemplate.execute(status -> supplier.get()) : supplier.get();
    }
}
