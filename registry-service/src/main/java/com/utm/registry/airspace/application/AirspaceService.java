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

public interface AirspaceService {

    AirspaceCheckResultVm checkPoint(AirspaceCheckVm checkVm);

    AirspaceCheckBatchResultVm checkPointsBatch(AirspaceCheckBatchVm batchVm);

    AirspaceCheckPathResultVm checkPath(AirspaceCheckPathVm checkPathVm);

    default AirspaceZoneListVm getAllZones(String hubId, String zoneType, String status, int limit, int offset) {
        return getAllZones(hubId, zoneType, status, null, null, limit, offset);
    }

    AirspaceZoneListVm getAllZones(String hubId, String zoneType, String status, String restriction, String reason,
            int limit, int offset);

    AirspaceZoneVm getZoneById(String id);

    AirspaceZoneVm createZone(AirspaceZonePostVm postVm);

    AirspaceZoneVm updateZone(String id, AirspaceZonePutVm putVm);

    void deleteZone(String id);
}
