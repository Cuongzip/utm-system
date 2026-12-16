package com.utm.registry.airspace.application;

import com.utm.registry.airspace.api.viewmodel.check.AirspaceCheckBatchResultVm;
import com.utm.registry.airspace.api.viewmodel.check.AirspaceCheckBatchVm;
import com.utm.registry.airspace.api.viewmodel.check.AirspaceCheckPathResultVm;
import com.utm.registry.airspace.api.viewmodel.check.AirspaceCheckPathVm;
import com.utm.registry.airspace.api.viewmodel.check.AirspaceCheckResultVm;
import com.utm.registry.airspace.api.viewmodel.check.AirspaceCheckVm;
import com.utm.registry.airspace.api.viewmodel.zone.AirspaceZoneListVm;
import com.utm.registry.airspace.api.viewmodel.zone.AirspaceZonePostVm;
import com.utm.registry.airspace.api.viewmodel.zone.AirspaceZonePutVm;
import com.utm.registry.airspace.api.viewmodel.zone.AirspaceZoneVm;
import com.utm.registry.airspace.infrastructure.persistence.entity.AirspaceZone;
import org.springframework.stereotype.Service;

import java.time.ZonedDateTime;

@Service
public class AirspaceServiceImpl implements AirspaceService {

    private final AirspaceComplianceUseCase complianceUseCase;
    private final AirspaceZoneCrudUseCase zoneCrudUseCase;

    public AirspaceServiceImpl(
            AirspaceComplianceUseCase complianceUseCase,
            AirspaceZoneCrudUseCase zoneCrudUseCase) {
        this.complianceUseCase = complianceUseCase;
        this.zoneCrudUseCase = zoneCrudUseCase;
    }

    @Override
    public AirspaceCheckResultVm checkPoint(AirspaceCheckVm checkVm) {
        return complianceUseCase.checkPoint(checkVm);
    }

    @Override
    public AirspaceCheckBatchResultVm checkPointsBatch(AirspaceCheckBatchVm batchVm) {
        return complianceUseCase.checkPointsBatch(batchVm);
    }

    @Override
    public AirspaceCheckPathResultVm checkPath(AirspaceCheckPathVm checkPathVm) {
        return complianceUseCase.checkPath(checkPathVm);
    }

    @Override
    public AirspaceZoneListVm getAllZones(
            String hubId, String zoneType, String status, String restriction, String reason, int limit, int offset) {
        return zoneCrudUseCase.getAllZones(hubId, zoneType, status, restriction, reason, limit, offset);
    }

    @Override
    public AirspaceZoneVm getZoneById(String id) {
        return zoneCrudUseCase.getZoneById(id);
    }

    @Override
    public AirspaceZoneVm createZone(AirspaceZonePostVm postVm) {
        return zoneCrudUseCase.createZone(postVm);
    }

    @Override
    public AirspaceZoneVm updateZone(String id, AirspaceZonePutVm putVm) {
        return zoneCrudUseCase.updateZone(id, putVm);
    }

    @Override
    public void deleteZone(String id) {
        zoneCrudUseCase.deleteZone(id);
    }

    boolean isZoneEffective(AirspaceZone zone, ZonedDateTime now) {
        return complianceUseCase.isZoneEffective(zone, now);
    }

    boolean isZoneEffectiveInWindow(AirspaceZone zone, ZonedDateTime windowStart, ZonedDateTime windowEnd) {
        return complianceUseCase.isZoneEffectiveInWindow(zone, windowStart, windowEnd);
    }
}
