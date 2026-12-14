package com.utm.airspace.application;

import com.utm.airspace.api.viewmodel.zone.AirspaceZoneListVm;
import com.utm.airspace.api.viewmodel.zone.AirspaceZonePostVm;
import com.utm.airspace.api.viewmodel.zone.AirspaceZonePutVm;
import com.utm.airspace.api.viewmodel.zone.AirspaceZoneVm;
import com.utm.airspace.domain.engine.Ed269RestrictionPolicy;
import com.utm.airspace.domain.model.AirspaceZoneStatus;
import com.utm.airspace.domain.model.AirspaceZoneType;
import com.utm.airspace.domain.model.VerticalReferenceType;
import com.utm.airspace.infrastructure.cache.AirspacePolygonCache;
import com.utm.airspace.infrastructure.client.HubClientService;
import com.utm.airspace.infrastructure.mapper.AirspaceZoneMapper;
import com.utm.airspace.infrastructure.persistence.entity.AirspaceZone;
import com.utm.airspace.infrastructure.persistence.repository.AirspaceZoneRepository;
import com.utm.commonlibrary.constants.MessageCode;
import com.utm.commonlibrary.exception.BadRequestException;
import com.utm.commonlibrary.exception.DuplicatedException;
import com.utm.commonlibrary.exception.NotFoundException;
import com.utm.commonlibrary.generator.BusinessCodeGenerator;
import com.utm.commonlibrary.generator.CodePatternRule;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.ZonedDateTime;
import java.util.List;

@Slf4j
@Service
public class AirspaceZoneCrudUseCase {

    private final AirspaceZoneRepository airspaceZoneRepository;
    private final AirspaceZoneMapper airspaceZoneMapper;
    private final SpatialCalculationService spatialCalculationService;
    private final HubClientService hubClientService;
    private final Ed269RestrictionPolicy restrictionPolicy;
    private final AirspacePolygonCache polygonCache;
    private final TransactionTemplate transactionTemplate;

    public AirspaceZoneCrudUseCase(
            AirspaceZoneRepository airspaceZoneRepository,
            AirspaceZoneMapper airspaceZoneMapper,
            SpatialCalculationService spatialCalculationService,
            HubClientService hubClientService,
            Ed269RestrictionPolicy restrictionPolicy,
            AirspacePolygonCache polygonCache,
            ObjectProvider<TransactionTemplate> transactionTemplateProvider) {
        this.airspaceZoneRepository = airspaceZoneRepository;
        this.airspaceZoneMapper = airspaceZoneMapper;
        this.spatialCalculationService = spatialCalculationService;
        this.hubClientService = hubClientService;
        this.restrictionPolicy = restrictionPolicy;
        this.polygonCache = polygonCache;
        this.transactionTemplate = transactionTemplateProvider != null
                ? transactionTemplateProvider.getIfAvailable()
                : null;
    }

    @Transactional(readOnly = true)
    public AirspaceZoneListVm getAllZones(
            String hubId, String zoneType, String status, String restriction, String reason, int limit, int offset) {
        var spec = AirspaceZoneRepository.filterBy(hubId, zoneType, status, restriction, reason);
        if (limit <= 0) {
            List<AirspaceZone> all = airspaceZoneRepository.findAll(spec, Sort.by(Sort.Direction.DESC, "createdOn"));
            List<AirspaceZoneVm> items = airspaceZoneMapper.toVmList(all);
            return AirspaceZoneListVm.of(items, items.size());
        }
        int pageNumber = Math.max(0, offset) / limit;
        Pageable pageable = PageRequest.of(pageNumber, limit, Sort.by(Sort.Direction.DESC, "createdOn"));
        Page<AirspaceZone> page = airspaceZoneRepository.findAll(spec, pageable);
        List<AirspaceZoneVm> items = airspaceZoneMapper.toVmList(page.getContent());
        return AirspaceZoneListVm.of(items, page.getTotalElements());
    }

    @Transactional(readOnly = true)
    public AirspaceZoneVm getZoneById(String id) {
        AirspaceZone zone = airspaceZoneRepository.findById(id)
                .or(() -> airspaceZoneRepository.findByCode(id.trim().toUpperCase()))
                .orElseThrow(() -> new NotFoundException(MessageCode.AIRSPACE_ZONE_NOT_FOUND, "id", id));
        return airspaceZoneMapper.toVm(zone);
    }

    public AirspaceZoneVm createZone(AirspaceZonePostVm postVm) {
        String trimmedName = postVm.name().trim();
        if (airspaceZoneRepository.existsByName(trimmedName)) {
            throw new DuplicatedException(MessageCode.AIRSPACE_ZONE_NAME_ALREADY_EXISTED, "name", trimmedName);
        }
        String code = resolveUniqueCode(postVm.code());
        verifyHubIfPresent(postVm.hubId());
        validateZoneConstraints(
                postVm.altitudeFloor(), postVm.altitudeCeiling(),
                postVm.effectiveStart(), postVm.effectiveEnd(),
                postVm.conditionExpression());
        spatialCalculationService.validatePolygon(postVm.geometry());

        AirspaceZone saved = persistCreatedZone(postVm, trimmedName, code);
        polygonCache.invalidateActiveZonesCache();
        log.info("Created new AirspaceZone with ID: {}, code: {} and name: {}", saved.getId(), saved.getCode(),
                saved.getName());
        return airspaceZoneMapper.toVm(saved);
    }

    public AirspaceZoneVm updateZone(String id, AirspaceZonePutVm putVm) {
        AirspaceZone zone = airspaceZoneRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(MessageCode.AIRSPACE_ZONE_NOT_FOUND, "id", id));
        if (putVm.name() != null) {
            String trimmedName = putVm.name().trim();
            if (airspaceZoneRepository.existsByNameAndIdNot(trimmedName, id)) {
                throw new DuplicatedException(MessageCode.AIRSPACE_ZONE_NAME_ALREADY_EXISTED, "name", trimmedName);
            }
        }
        verifyHubIfPresent(putVm.hubId());
        Double effectiveFloor = putVm.altitudeFloor() != null ? putVm.altitudeFloor() : zone.getAltitudeFloor();
        Double effectiveCeiling = putVm.altitudeCeiling() != null ? putVm.altitudeCeiling() : zone.getAltitudeCeiling();
        ZonedDateTime effectiveStart = putVm.effectiveStart() != null ? putVm.effectiveStart() : zone.getEffectiveStart();
        ZonedDateTime effectiveEnd = putVm.effectiveEnd() != null ? putVm.effectiveEnd() : zone.getEffectiveEnd();
        validateZoneConstraints(effectiveFloor, effectiveCeiling, effectiveStart, effectiveEnd,
                putVm.conditionExpression());
        if (putVm.geometry() != null) {
            spatialCalculationService.validatePolygon(putVm.geometry());
        }

        AirspaceZone updated = persistUpdatedZone(id, zone, putVm);
        polygonCache.invalidateActiveZonesCache();
        log.info("Updated AirspaceZone with ID: {}", updated.getId());
        return airspaceZoneMapper.toVm(updated);
    }

    @Transactional
    public void deleteZone(String id) {
        AirspaceZone zone = airspaceZoneRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(MessageCode.AIRSPACE_ZONE_NOT_FOUND, "id", id));
        zone.setStatus(AirspaceZoneStatus.INACTIVE);
        airspaceZoneRepository.save(zone);
        polygonCache.invalidateActiveZonesCache();
        log.info("Soft deleted (deactivated) AirspaceZone with ID: {}", id);
    }

    private String resolveUniqueCode(String rawCode) {
        if (rawCode != null && !rawCode.isBlank()) {
            String code = rawCode.trim().toUpperCase();
            if (airspaceZoneRepository.existsByCode(code)) {
                throw new DuplicatedException(MessageCode.AIRSPACE_ZONE_CODE_ALREADY_EXISTED, "code", code);
            }
            return code;
        }
        return BusinessCodeGenerator.generateUnique(CodePatternRule.AIRSPACE_ZONE, airspaceZoneRepository::existsByCode);
    }

    private void verifyHubIfPresent(String hubId) {
        if (hubId != null && !hubId.isBlank() && !hubClientService.existsById(hubId.trim())) {
            throw new NotFoundException(MessageCode.HUB_NOT_FOUND, "id", hubId.trim());
        }
    }

    private void validateZoneConstraints(
            Double floor, Double ceiling, ZonedDateTime start, ZonedDateTime end, String conditionExpression) {
        if (!restrictionPolicy.areAltitudeBoundsValid(floor, ceiling)) {
            throw new BadRequestException(MessageCode.INVALID_AIRSPACE_BOUNDS);
        }
        if (!restrictionPolicy.isEffectiveWindowValid(start, end)) {
            throw new BadRequestException(MessageCode.INVALID_EFFECTIVE_WINDOW);
        }
        if (!restrictionPolicy.isConditionExpressionValid(conditionExpression)) {
            throw new BadRequestException("Condition expression must not exceed 10000 characters");
        }
    }

    private AirspaceZone persistCreatedZone(AirspaceZonePostVm postVm, String trimmedName, String code) {
        if (transactionTemplate != null) {
            return transactionTemplate.execute(status -> {
                AirspaceZone zone = airspaceZoneMapper.toEntity(postVm);
                prepareCreatedZone(zone, postVm, trimmedName, code);
                return airspaceZoneRepository.saveAndFlush(zone);
            });
        }
        AirspaceZone zone = airspaceZoneMapper.toEntity(postVm);
        prepareCreatedZone(zone, postVm, trimmedName, code);
        return airspaceZoneRepository.saveAndFlush(zone);
    }

    private AirspaceZone persistUpdatedZone(String id, AirspaceZone existing, AirspaceZonePutVm putVm) {
        if (transactionTemplate != null) {
            return transactionTemplate.execute(status -> {
                AirspaceZone managed = airspaceZoneRepository.findById(id)
                        .orElseThrow(() -> new NotFoundException(MessageCode.AIRSPACE_ZONE_NOT_FOUND, "id", id));
                AirspaceZoneType previousZoneType = managed.getZoneType();
                airspaceZoneMapper.updateEntityFromPutVm(putVm, managed);
                prepareUpdatedZone(managed, putVm, previousZoneType);
                return airspaceZoneRepository.saveAndFlush(managed);
            });
        }
        AirspaceZoneType previousZoneType = existing.getZoneType();
        airspaceZoneMapper.updateEntityFromPutVm(putVm, existing);
        prepareUpdatedZone(existing, putVm, previousZoneType);
        return airspaceZoneRepository.saveAndFlush(existing);
    }

    private void prepareCreatedZone(AirspaceZone zone, AirspaceZonePostVm postVm, String trimmedName, String code) {
        zone.setName(trimmedName);
        zone.setCode(code);
        if (zone.getHubId() != null && zone.getHubId().isBlank()) {
            zone.setHubId(null);
        }
        if (zone.getRestriction() == null) {
            zone.setRestriction(postVm.restriction() != null
                    ? postVm.restriction()
                    : restrictionPolicy.resolveEffectiveRestriction(zone.getRestriction(), zone.getZoneType(), zone.getRules()));
        }
        if (zone.getReason() == null) {
            zone.setReason(postVm.reason() != null
                    ? postVm.reason()
                    : restrictionPolicy.resolveEffectiveReason(zone.getReason(), zone.getZoneType()));
        }
        if (zone.getVerticalReference() == null) {
            zone.setVerticalReference(postVm.verticalReference() != null
                    ? postVm.verticalReference()
                    : VerticalReferenceType.AGL);
        }
    }

    private void prepareUpdatedZone(AirspaceZone target, AirspaceZonePutVm putVm, AirspaceZoneType previousZoneType) {
        if (putVm.name() != null) {
            target.setName(putVm.name().trim());
        }
        if (putVm.hubId() != null && putVm.hubId().isBlank()) {
            target.setHubId(null);
        }
        boolean zoneTypeChanged = putVm.zoneType() != null && previousZoneType != putVm.zoneType();
        if (putVm.restriction() == null && (target.getRestriction() == null || zoneTypeChanged) && target.getZoneType() != null) {
            target.setRestriction(target.getZoneType().defaultRestriction());
        }
        if (putVm.reason() == null && (target.getReason() == null || zoneTypeChanged) && target.getZoneType() != null) {
            target.setReason(target.getZoneType().defaultReason());
        }
        if (target.getVerticalReference() == null) {
            target.setVerticalReference(VerticalReferenceType.AGL);
        }
    }
}
