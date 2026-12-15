package com.utm.registry.airspace.application;

import com.utm.registry.airspace.domain.engine.AirspaceScheduleEvaluator;
import com.utm.registry.airspace.domain.engine.Ed269RestrictionPolicy;
import com.utm.registry.airspace.infrastructure.cache.AirspacePolygonCache;
import com.utm.registry.hub.api.HubQueryPort;
import com.utm.registry.airspace.infrastructure.mapper.AirspaceZoneMapper;
import com.utm.registry.airspace.infrastructure.persistence.repository.AirspaceZoneRepository;
import com.utm.registry.airspace.infrastructure.redis.OpenaipFeedReader;

final class AirspaceServiceTestAssembler {

    private AirspaceServiceTestAssembler() {
    }

    static AirspaceServiceImpl assemble(
            AirspaceZoneRepository airspaceZoneRepository,
            AirspaceZoneMapper airspaceZoneMapper,
            SpatialCalculationService spatialCalculationService,
            HubQueryPort hubQueryPort,
            OpenaipFeedReader openaipFeedReader) {
        Ed269RestrictionPolicy policy = new Ed269RestrictionPolicy(new AirspaceScheduleEvaluator());
        AirspacePolygonCache polygonCache = AirspacePolygonCache.withDirectReader(
                airspaceZoneRepository, airspaceZoneMapper, policy, openaipFeedReader);
        AirspaceAnalyticalPathEvaluator analyticalEvaluator = new AirspaceAnalyticalPathEvaluator(
                spatialCalculationService, policy);
        AirspaceSampledPathEvaluator sampledEvaluator = new AirspaceSampledPathEvaluator(
                spatialCalculationService, policy);
        AirspaceComplianceUseCase complianceUseCase = new AirspaceComplianceUseCase(
                polygonCache, spatialCalculationService, policy, analyticalEvaluator, sampledEvaluator);
        AirspaceZoneCrudUseCase crudUseCase = new AirspaceZoneCrudUseCase(
                airspaceZoneRepository, airspaceZoneMapper, spatialCalculationService,
                hubQueryPort, policy, polygonCache);
        return new AirspaceServiceImpl(complianceUseCase, crudUseCase);
    }
}
