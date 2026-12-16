package com.utm.registry.drone.application;

import com.utm.contracts.constants.MessageCode;
import com.utm.contracts.exception.DuplicatedException;
import com.utm.contracts.exception.NotFoundException;
import com.utm.contracts.generator.BusinessCodeGenerator;
import com.utm.contracts.generator.CodePatternRule;
import com.utm.registry.drone.api.viewmodel.drone.DeviceRegistrationBriefVm;
import com.utm.registry.drone.api.viewmodel.drone.DroneListVm;
import com.utm.registry.drone.api.viewmodel.drone.DronePostVm;
import com.utm.registry.drone.api.viewmodel.drone.DronePutVm;
import com.utm.registry.drone.api.viewmodel.drone.DroneVm;
import com.utm.registry.drone.api.viewmodel.drone.HubBriefVm;
import com.utm.registry.drone.api.viewmodel.drone.OrganizationBriefVm;
import com.utm.registry.drone.domain.model.DroneStatus;
import com.utm.registry.drone.domain.model.RegistrationAuthority;
import com.utm.registry.drone.domain.policy.DroneIdentifierComplianceValidator;
import com.utm.registry.drone.domain.policy.DroneOperationalPolicy;
import com.utm.registry.drone.infrastructure.mapper.DroneMapper;
import com.utm.registry.drone.infrastructure.persistence.entity.Drone;
import com.utm.registry.drone.infrastructure.persistence.entity.DroneDeviceLinkProjection;
import com.utm.registry.drone.infrastructure.persistence.repository.DroneDeviceLinkProjectionRepository;
import com.utm.registry.drone.infrastructure.persistence.repository.DroneRepository;
import com.utm.registry.hub.api.HubQueryPort;
import com.utm.registry.hub.api.HubSummary;
import com.utm.registry.org.api.OrganizationQueryPort;
import com.utm.registry.org.api.OrganizationSummary;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;

@Service
@RequiredArgsConstructor
@Slf4j
public class DroneServiceImpl implements DroneService {

    private final DroneRepository droneRepository;
    private final DroneMapper droneMapper;
    private final HubQueryPort hubQueryPort;
    private final OrganizationQueryPort organizationQueryPort;
    private final DroneDeviceLinkProjectionRepository deviceLinkProjectionRepository;

    @Override
    @Transactional(readOnly = true)
    public DroneListVm getDrones(DroneStatus status, String homeHubId, String currentHubId, String ownerId,
            String search, int limit, int offset) {
        Specification<Drone> spec = DroneRepository.filterBy(status, homeHubId, currentHubId, ownerId, search);
        if (limit <= 0) {
            List<Drone> all = droneRepository.findAll(spec, Sort.by(Sort.Direction.DESC, "createdOn"));
            List<DroneVm> items = droneMapper.toVmList(all);
            return DroneListVm.of(items, items.size());
        }
        int pageNumber = offset > 0 ? (offset / limit) : 0;
        Pageable pageable = PageRequest.of(pageNumber, limit, Sort.by(Sort.Direction.DESC, "createdOn"));
        Page<Drone> page = droneRepository.findAll(spec, pageable);
        return DroneListVm.of(droneMapper.toVmList(page.getContent()), page.getTotalElements());
    }

    @Override
    @Transactional(readOnly = true)
    public DroneVm getDroneById(String id) {
        return loadDroneById(id, true);
    }

    @Override
    @Transactional(readOnly = true)
    public DroneVm getDroneById(String id, boolean enrich) {
        return loadDroneById(id, enrich);
    }

    @Override @Transactional(readOnly = true)
    public DroneListVm getDronesByIds(List<String> ids) {
        List<DroneVm> items = DroneService.loadOrderedBatch(ids, droneRepository::findAllById, Drone::getId, droneMapper::toVmList);
        return DroneListVm.of(items, items.size());
    }

    @Override
    @Transactional
    public DroneVm createDrone(DronePostVm dronePostVm) {
        String registrationNumber = resolveRegistrationNumber(dronePostVm.registrationNumber());

        OrganizationBriefVm owner = null;
        if (dronePostVm.ownerId() != null && !dronePostVm.ownerId().trim().isBlank()) {
            String ownerId = dronePostVm.ownerId().trim();
            OrganizationSummary org = organizationQueryPort.findById(ownerId)
                    .orElseThrow(() -> new NotFoundException(MessageCode.ORGANIZATION_NOT_FOUND, "id", ownerId));
            DroneOperationalPolicy.validateOrganizationActive(org.id(), org.status());
            owner = toOrganizationBriefVm(org);
        }

        HubBriefVm homeHub = null;
        String trimmedHomeHub = trimToNull(dronePostVm.homeHubId());
        if (trimmedHomeHub != null) {
            HubSummary hub = requireActiveHub(trimmedHomeHub);
            homeHub = toHubBriefVm(hub);
        }

        String trimmedCurrentHub = trimToNull(dronePostVm.currentHubId());
        if (trimmedCurrentHub != null && !trimmedCurrentHub.equals(trimmedHomeHub)) {
            requireActiveHub(trimmedCurrentHub);
        }

        Drone drone = droneMapper.toEntity(dronePostVm);
        drone.setRegistrationNumber(registrationNumber);
        if (drone.getCurrentHubId() == null || drone.getCurrentHubId().isBlank()) {
            drone.setCurrentHubId(drone.getHomeHubId());
        }
        drone.applyComplianceSpec(DroneIdentifierComplianceValidator.validateAndNormalize(drone.toComplianceSpec()));
        Drone savedDrone = droneRepository.saveAndFlush(drone);
        log.info("Created new drone with ID: {} and registration number: {}", savedDrone.getId(),
                savedDrone.getRegistrationNumber());
        return droneMapper.toVm(savedDrone, owner, homeHub, null);
    }

    @Override
    @Transactional
    public DroneVm updateDrone(String id, DronePutVm dronePutVm) {
        Drone drone = droneRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(MessageCode.DRONE_NOT_FOUND, "id", id));

        DroneOperationalPolicy.validateInFlightUpdate(
                drone.getStatus(), labelOf(drone), drone.getHomeHubId(), drone.getCurrentHubId(),
                drone.getMaxPayload(), dronePutVm.homeHubId(), dronePutVm.currentHubId(),
                dronePutVm.maxPayload(), dronePutVm.status());

        String trimmedCurrentHub = trimToNull(dronePutVm.currentHubId());
        if (trimmedCurrentHub != null) {
            requireActiveHub(trimmedCurrentHub);
        }

        HubBriefVm hub = null;
        String trimmedHomeHub = trimToNull(dronePutVm.homeHubId());
        if (trimmedHomeHub != null) {
            hub = toHubBriefVm(requireActiveHub(trimmedHomeHub));
        } else if (drone.getHomeHubId() != null && !drone.getHomeHubId().isBlank()) {
            hub = hubQueryPort.findById(drone.getHomeHubId()).map(DroneServiceImpl::toHubBriefVm).orElse(null);
        }

        applyPutVmAndNormalize(drone, dronePutVm);
        Drone updatedDrone = droneRepository.saveAndFlush(drone);
        log.info("Updated drone with ID: {}", id);

        OrganizationBriefVm owner = (updatedDrone.getOwnerId() != null && !updatedDrone.getOwnerId().isBlank())
                ? organizationQueryPort.findById(updatedDrone.getOwnerId())
                        .map(DroneServiceImpl::toOrganizationBriefVm).orElse(null)
                : null;
        return droneMapper.toVm(updatedDrone, owner, hub, resolveDeviceRegistration(updatedDrone.getId()));
    }

    @Override
    @Transactional
    public DroneVm updateDroneStatus(String id, DroneStatus newStatus) {
        Drone drone = droneRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(MessageCode.DRONE_NOT_FOUND, "id", id));
        DroneOperationalPolicy.validateInFlightStatusChange(drone.getStatus(), labelOf(drone), newStatus);
        if (newStatus != null) {
            drone.setStatus(newStatus);
        }
        Drone updatedDrone = droneRepository.saveAndFlush(drone);
        log.info("Updated drone status for ID: {} to {}", id, updatedDrone.getStatus());
        return droneMapper.toVm(updatedDrone);
    }

    @Override
    @Transactional
    public DroneVm updateDroneHub(String id, String homeHubId, String currentHubId) {
        Drone drone = droneRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(MessageCode.DRONE_NOT_FOUND, "id", id));
        DroneOperationalPolicy.validateInFlightHubChange(
                drone.getStatus(), labelOf(drone), drone.getHomeHubId(), drone.getCurrentHubId(),
                homeHubId, currentHubId);

        String trimmedHomeHub = trimToNull(homeHubId);
        String trimmedCurrentHub = trimToNull(currentHubId);
        String validatedHubId = null;
        if (trimmedCurrentHub != null && !trimmedCurrentHub.equals(drone.getCurrentHubId())) {
            requireActiveHub(trimmedCurrentHub);
            validatedHubId = trimmedCurrentHub;
        }
        if (trimmedHomeHub != null && !trimmedHomeHub.equals(drone.getHomeHubId())
                && !trimmedHomeHub.equals(validatedHubId)) {
            requireActiveHub(trimmedHomeHub);
        }
        if (trimmedHomeHub != null) {
            drone.setHomeHubId(trimmedHomeHub);
        }
        if (trimmedCurrentHub != null) {
            drone.setCurrentHubId(trimmedCurrentHub);
        }
        Drone updatedDrone = droneRepository.saveAndFlush(drone);
        log.info("Updated drone hub assignment for ID: {}", id);
        return droneMapper.toVm(updatedDrone);
    }

    @Override
    @Transactional
    public void deleteDrone(String id) {
        Drone drone = droneRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(MessageCode.DRONE_NOT_FOUND, "id", id));
        DroneOperationalPolicy.validateCanDelete(drone.getStatus(), labelOf(drone));
        drone.setStatus(DroneStatus.RETIRED);
        droneRepository.save(drone);
        log.info("Retired drone with ID: {}", id);
    }

    private DroneVm loadDroneById(String id, boolean enrich) {
        Drone drone = droneRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(MessageCode.DRONE_NOT_FOUND, "id", id));
        if (!enrich) {
            return droneMapper.toVm(drone);
        }
        OrganizationBriefVm owner = (drone.getOwnerId() != null && !drone.getOwnerId().isBlank())
                ? organizationQueryPort.findById(drone.getOwnerId())
                        .map(DroneServiceImpl::toOrganizationBriefVm).orElse(null)
                : null;
        HubBriefVm hub = (drone.getHomeHubId() != null && !drone.getHomeHubId().isBlank())
                ? hubQueryPort.findById(drone.getHomeHubId())
                        .map(DroneServiceImpl::toHubBriefVm).orElse(null)
                : null;
        return droneMapper.toVm(drone, owner, hub, resolveDeviceRegistration(drone.getId()));
    }

    private String resolveRegistrationNumber(String raw) {
        if (raw == null || raw.trim().isBlank()) {
            return BusinessCodeGenerator.generateUnique(
                    CodePatternRule.DRONE_REGISTRATION, droneRepository::existsByRegistrationNumber);
        }
        String normalized = raw.trim().toUpperCase(Locale.ROOT);
        if (droneRepository.existsByRegistrationNumber(normalized)) {
            throw new DuplicatedException(
                    MessageCode.REGISTRATION_NUMBER_ALREADY_EXISTED, "registrationNumber", normalized);
        }
        return normalized;
    }

    private HubSummary requireActiveHub(String hubId) {
        HubSummary hub = hubQueryPort.findById(hubId)
                .orElseThrow(() -> new NotFoundException(MessageCode.HUB_NOT_FOUND, "id", hubId));
        DroneOperationalPolicy.validateHubActive(hub.id(), hub.status());
        return hub;
    }

    private void applyPutVmAndNormalize(Drone target, DronePutVm putVm) {
        if (putVm.mtowKg() != null && putVm.mtowClass() == null) {
            target.setMtowClass(null);
        }
        RegistrationAuthority currentAuth = target.getRegistrationAuthority();
        if ((putVm.vnRegistrationId() != null || putVm.mtowKg() != null)
                && putVm.registrationAuthority() == null
                && !DroneIdentifierComplianceValidator.isExternalOrExempt(currentAuth)) {
            target.setRegistrationAuthority(null);
        }
        droneMapper.updateEntityFromPutVm(target, putVm);
        target.applyComplianceSpec(DroneIdentifierComplianceValidator.validateAndNormalize(target.toComplianceSpec()));
    }

    private DeviceRegistrationBriefVm resolveDeviceRegistration(String droneId) {
        if (droneId == null || droneId.isBlank()) {
            return null;
        }
        return deviceLinkProjectionRepository.findById(droneId.trim())
                .filter(p -> !"REVOKED".equalsIgnoreCase(p.getRegistrationStatus())
                        && !"UNBOUND".equalsIgnoreCase(p.getRegistrationStatus()))
                .map(DroneServiceImpl::toDeviceBriefVm)
                .orElse(null);
    }

    private static DeviceRegistrationBriefVm toDeviceBriefVm(DroneDeviceLinkProjection p) {
        String connStatus = p.getConnectionStatus() != null
                ? p.getConnectionStatus().toLowerCase(Locale.ROOT)
                : "offline";
        return new DeviceRegistrationBriefVm(p.getDeviceId(), p.getDeviceIdentifier(), connStatus, p.getLastSeenAt());
    }

    private static OrganizationBriefVm toOrganizationBriefVm(OrganizationSummary org) {
        return new OrganizationBriefVm(org.id(), org.name(), org.registrationNumber(), org.type(), org.status());
    }

    private static HubBriefVm toHubBriefVm(HubSummary hub) {
        return new HubBriefVm(hub.id(), hub.code(), hub.name(), hub.status());
    }

    private static String labelOf(Drone drone) {
        return drone.getRegistrationNumber() != null ? drone.getRegistrationNumber() : drone.getId();
    }

    private static String trimToNull(String value) {
        return (value != null && !value.isBlank()) ? value.trim() : null;
    }
}
