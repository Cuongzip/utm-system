package com.utm.registry.hub.application;

import com.utm.contracts.constants.MessageCode;
import com.utm.contracts.exception.BadRequestException;
import com.utm.contracts.exception.DuplicatedException;
import com.utm.contracts.exception.NotFoundException;
import com.utm.contracts.generator.BusinessCodeGenerator;
import com.utm.contracts.generator.CodePatternRule;
import com.utm.registry.hub.api.HubDeletionGuard;
import com.utm.registry.hub.api.HubOccupancyProvider;
import com.utm.registry.hub.api.viewmodel.HubListVm;
import com.utm.registry.hub.api.viewmodel.HubOperationalStatusVm;
import com.utm.registry.hub.api.viewmodel.HubPostVm;
import com.utm.registry.hub.api.viewmodel.HubPutVm;
import com.utm.registry.hub.api.viewmodel.HubVm;
import com.utm.registry.hub.domain.model.HubStatus;
import com.utm.registry.hub.domain.model.VertiportClass;
import com.utm.registry.hub.domain.policy.HubGeometryComplianceEvaluator;
import com.utm.registry.hub.domain.policy.HubOperationalPolicy;
import com.utm.registry.hub.infrastructure.mapper.HubMapper;
import com.utm.registry.hub.infrastructure.persistence.entity.Hub;
import com.utm.registry.hub.infrastructure.persistence.repository.HubActiveFlightProjectionRepository;
import com.utm.registry.hub.infrastructure.persistence.repository.HubRepository;
import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
@Slf4j
public class HubServiceImpl implements HubService {

    private final HubRepository hubRepository;
    private final HubMapper hubMapper;
    private final HubActiveFlightProjectionRepository activeFlightProjectionRepository;
    private final HubOccupancyProvider hubOccupancyProvider;
    private final HubDeletionGuard hubDeletionGuard;

    @Override
    @Transactional(readOnly = true)
    public HubListVm getHubs(String search, HubStatus status, int limit, int offset) {
        Specification<Hub> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (search != null && !search.trim().isBlank()) {
                String pattern = "%" + search.trim().toLowerCase() + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(root.get("name")), pattern),
                        cb.like(cb.lower(root.get("code")), pattern)));
            }
            if (status != null) {
                predicates.add(cb.equal(root.get("status"), status));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };

        if (limit <= 0) {
            List<Hub> all = hubRepository.findAll(spec, Sort.by(Sort.Direction.DESC, "createdOn"));
            return HubListVm.of(hubMapper.toVmList(all), all.size());
        }

        int pageNumber = offset > 0 ? (offset / limit) : 0;
        Pageable pageable = PageRequest.of(pageNumber, limit, Sort.by(Sort.Direction.DESC, "createdOn"));
        Page<Hub> page = hubRepository.findAll(spec, pageable);
        return HubListVm.of(hubMapper.toVmList(page.getContent()), page.getTotalElements());
    }

    @Override
    @Transactional(readOnly = true)
    public HubVm getHubById(String id) {
        Hub hub = hubRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(MessageCode.HUB_NOT_FOUND, "id", id));
        return hubMapper.toVm(hub);
    }

    @Override
    @Transactional(readOnly = true)
    public HubListVm getHubsByIds(List<String> ids) {
        if (ids == null || ids.isEmpty()) {
            return HubListVm.of(List.of(), 0);
        }
        LinkedHashSet<String> distinct = new LinkedHashSet<>(ids.size());
        for (String raw : ids) {
            if (raw != null && !raw.isBlank()) {
                distinct.add(raw.trim());
            }
        }
        if (distinct.isEmpty()) {
            return HubListVm.of(List.of(), 0);
        }
        List<Hub> found = hubRepository.findAllById(distinct);
        Map<String, Hub> byId = HashMap.newHashMap(found.size());
        for (Hub hub : found) {
            if (hub != null && hub.getId() != null) {
                byId.put(hub.getId(), hub);
            }
        }
        List<Hub> ordered = new ArrayList<>(byId.size());
        for (String id : distinct) {
            Hub match = byId.get(id);
            if (match != null) {
                ordered.add(match);
            }
        }
        List<HubVm> items = hubMapper.toVmList(ordered);
        return HubListVm.of(items, items.size());
    }

    @Override
    @Transactional(readOnly = true)
    public HubOperationalStatusVm getHubOperationalStatus(String id) {
        Hub hub = hubRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(MessageCode.HUB_NOT_FOUND, "id", id));
        int maxCap = hub.getMaxSimultaneousDrones() != null ? hub.getMaxSimultaneousDrones() : 10;
        int stationed = hubOccupancyProvider.countStationedDronesAtHub(id);
        int activeFlights = activeFlightProjectionRepository.countActiveFlightsAtHub(id);
        int occupied = Math.max(stationed, activeFlights);
        int available = Math.max(0, maxCap - occupied);
        double utilPct = HubOperationalPolicy.calculateUtilizationPct(occupied, maxCap);

        return new HubOperationalStatusVm(
                hub.getId(),
                hub.getCode(),
                hub.getName(),
                hub.getStatus(),
                maxCap,
                stationed,
                activeFlights,
                available,
                utilPct,
                ZonedDateTime.now(ZoneOffset.UTC)
        );
    }

    @Override
    @Transactional
    public HubVm createHub(HubPostVm hubPostVm) {
        String hubCode;
        if (hubPostVm.code() != null && !hubPostVm.code().isBlank()) {
            hubCode = hubPostVm.code().trim().toUpperCase();
            if (hubRepository.existsByCode(hubCode)) {
                throw new DuplicatedException(MessageCode.HUB_CODE_ALREADY_EXISTED, "code", hubCode);
            }
        } else {
            hubCode = BusinessCodeGenerator.generateUnique(CodePatternRule.HUB_CODE, hubRepository::existsByCode);
        }

        Hub hub = hubMapper.toEntity(hubPostVm);
        hub.setCode(hubCode);
        if (hub.getTimezone() == null || hub.getTimezone().isBlank()) {
            hub.setTimezone("Asia/Ho_Chi_Minh");
        }
        HubOperationalPolicy.validateAirspaceBounds(hub.getAirspaceFloor(), hub.getAirspaceCeiling());
        if (hub.getVertiportClass() == null) {
            hub.setVertiportClass(VertiportClass.CARGO_UAS);
        }
        if (hub.getEmiHazardPresent() == null) {
            hub.setEmiHazardPresent(false);
        }
        if (hub.getWindConeInstalled() == null) {
            hub.setWindConeInstalled(true);
        }
        HubGeometryComplianceEvaluator.validateInputs(hub.toGeometrySpec());
        hub.setGeometryCompliant(HubGeometryComplianceEvaluator.evaluate(hub.toGeometrySpec()).compliant());
        Hub savedHub = hubRepository.saveAndFlush(hub);
        log.info("Created new Hub with ID: {} and code: {}", savedHub.getId(), savedHub.getCode());
        return hubMapper.toVm(savedHub);
    }

    @Override
    @Transactional
    public HubVm updateHub(String id, HubPutVm hubPutVm) {
        Hub hub = hubRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(MessageCode.HUB_NOT_FOUND, "id", id));

        Double effectiveFloor = hubPutVm.airspaceFloor() != null ? hubPutVm.airspaceFloor() : hub.getAirspaceFloor();
        Double effectiveCeiling = hubPutVm.airspaceCeiling() != null ? hubPutVm.airspaceCeiling()
                : hub.getAirspaceCeiling();
        HubOperationalPolicy.validateAirspaceBounds(effectiveFloor, effectiveCeiling);

        if (HubOperationalPolicy.isClosingActiveHub(hub.getStatus(), hubPutVm.status())
                && hasActiveOperations(id)) {
            throw new BadRequestException(MessageCode.HUB_HAS_ACTIVE_FLIGHTS);
        }

        hubMapper.updateEntityFromPutVm(hub, hubPutVm);
        HubGeometryComplianceEvaluator.validateInputs(hub.toGeometrySpec());
        hub.setGeometryCompliant(HubGeometryComplianceEvaluator.evaluate(hub.toGeometrySpec()).compliant());
        Hub updatedHub = hubRepository.saveAndFlush(hub);
        log.info("Updated Hub with ID: {}", id);
        return hubMapper.toVm(updatedHub);
    }

    @Override
    @Transactional
    public void deactivateHub(String id) {
        Hub hub = hubRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(MessageCode.HUB_NOT_FOUND, "id", id));

        if (hasActiveOperations(id)) {
            throw new BadRequestException(MessageCode.HUB_HAS_ACTIVE_FLIGHTS);
        }

        hub.setStatus(HubStatus.INACTIVE);
        hubRepository.save(hub);
        log.info("Deactivated Hub with ID: {}", id);
    }

    private boolean hasActiveOperations(String hubId) {
        return activeFlightProjectionRepository.hasActiveFlightsAtHub(hubId)
                || hubDeletionGuard.hasActiveDronesAtHub(hubId);
    }
}
