package com.utm.registry.airspace.infrastructure.cache;

import com.utm.registry.airspace.api.viewmodel.client.OpenaipFeedClientVm.OpenaipAirspaceItemVm;
import com.utm.registry.airspace.api.viewmodel.zone.AirspaceZoneVm;
import com.utm.registry.airspace.domain.engine.SpatialGrid;
import com.utm.registry.airspace.domain.model.AirspaceReason;
import com.utm.registry.airspace.domain.model.AirspaceRestriction;
import com.utm.registry.airspace.domain.model.FlattenedPolygon;
import com.utm.registry.airspace.domain.model.ParsedSchedule;
import com.utm.registry.airspace.domain.model.VerticalReferenceType;
import com.utm.registry.airspace.domain.model.ZonePolicyProfile;
import com.utm.registry.airspace.infrastructure.persistence.entity.AirspaceZone;

import java.util.List;

public final class AirspaceZoneSnapshots {

    private AirspaceZoneSnapshots() {
    }

    public record CachedLocalZone(
            int orderIndex,
            AirspaceZone zone,
            AirspaceZoneVm vm,
            FlattenedPolygon polygon,
            double[] bbox,
            ZonePolicyProfile policyProfile,
            boolean isHubZone) {

        public Double effectiveFloor() {
            return policyProfile.effectiveFloor();
        }

        public Double effectiveCeiling() {
            return policyProfile.effectiveCeiling();
        }

        public AirspaceRestriction effectiveRestriction() {
            return policyProfile.effectiveRestriction();
        }

        public AirspaceReason effectiveReason() {
            return policyProfile.effectiveReason();
        }

        public VerticalReferenceType verticalReference() {
            return policyProfile.verticalReference();
        }

        public ParsedSchedule parsedSchedule() {
            return policyProfile.parsedSchedule();
        }
    }

    public record LocalZonesSnapshot(
            List<CachedLocalZone> zones,
            List<CachedLocalZone> hubZones,
            SpatialGrid<CachedLocalZone> allGrid,
            SpatialGrid<CachedLocalZone> hubZoneGrid,
            boolean hasUnflattenedGeometry,
            long expiresAtNanos) {
    }

    public record CachedExternalZone(
            int orderIndex,
            OpenaipAirspaceItemVm item,
            FlattenedPolygon polygon,
            double[] bbox,
            double floor,
            double ceiling,
            String severity,
            AirspaceRestriction restriction) {
    }

    public record ExternalZonesSnapshot(
            List<CachedExternalZone> zones,
            SpatialGrid<CachedExternalZone> grid,
            boolean hasUnflattenedGeometry,
            long expiresAtNanos) {

        public static final ExternalZonesSnapshot EMPTY = new ExternalZonesSnapshot(
                List.of(), SpatialGrid.empty(), false, 0L);
    }
}
