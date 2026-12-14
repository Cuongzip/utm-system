package com.utm.airspace.application;

import com.utm.airspace.domain.engine.AirspaceScheduleEvaluator;
import com.utm.airspace.domain.engine.Ed269RestrictionPolicy;
import com.utm.airspace.infrastructure.cache.AirspacePolygonCache;
import com.utm.airspace.infrastructure.client.HubClientService;
import com.utm.airspace.infrastructure.mapper.AirspaceZoneMapper;
import com.utm.airspace.infrastructure.persistence.repository.AirspaceZoneRepository;
import com.utm.airspace.infrastructure.redis.OpenaipFeedReader;

final class AirspaceServiceTestAssembler {

    private AirspaceServiceTestAssembler() {
    }

    static AirspaceServiceImpl assemble(
            AirspaceZoneRepository airspaceZoneRepository,
            AirspaceZoneMapper airspaceZoneMapper,
            SpatialCalculationService spatialCalculationService,
            HubClientService hubClientService,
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
                hubClientService, policy, polygonCache, null);
        return new AirspaceServiceImpl(complianceUseCase, crudUseCase);
    }
}
