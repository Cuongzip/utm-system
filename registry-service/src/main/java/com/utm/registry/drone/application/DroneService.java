package com.utm.registry.drone.application;

import com.utm.registry.drone.api.viewmodel.drone.DroneListVm;
import com.utm.registry.drone.api.viewmodel.drone.DronePostVm;
import com.utm.registry.drone.api.viewmodel.drone.DronePutVm;
import com.utm.registry.drone.api.viewmodel.drone.DroneVm;
import com.utm.registry.drone.domain.model.DroneStatus;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

public interface DroneService {

    DroneListVm getDrones(DroneStatus status, String homeHubId, String currentHubId, String ownerId, String search,
            int limit, int offset);

    default DroneListVm getDrones(DroneStatus status, String homeHubId, String ownerId, String search, int limit,
            int offset) {
        return getDrones(status, homeHubId, null, ownerId, search, limit, offset);
    }

    DroneVm getDroneById(String id);

    default DroneVm getDroneById(String id, boolean enrich) {
        return getDroneById(id);
    }

    default DroneListVm getDronesByIds(List<String> ids) {
        return DroneListVm.of(List.of(), 0);
    }

    static <E, V> List<V> loadOrderedBatch(
            List<String> ids,
            Function<Collection<String>, List<E>> loader,
            Function<E, String> idExtractor,
            Function<List<E>, List<V>> mapper) {
        if (ids == null || ids.isEmpty()) {
            return List.of();
        }
        LinkedHashSet<String> distinct = new LinkedHashSet<>(ids.size());
        for (String raw : ids) {
            if (raw != null && !raw.isBlank()) {
                distinct.add(raw.trim());
            }
        }
        if (distinct.isEmpty()) {
            return List.of();
        }
        List<E> found = loader.apply(distinct);
        Map<String, E> byId = HashMap.newHashMap(found.size());
        for (E entity : found) {
            String entityId = entity != null ? idExtractor.apply(entity) : null;
            if (entityId != null) {
                byId.put(entityId, entity);
            }
        }
        List<E> ordered = new ArrayList<>(byId.size());
        for (String id : distinct) {
            E match = byId.get(id);
            if (match != null) {
                ordered.add(match);
            }
        }
        return mapper.apply(ordered);
    }

    DroneVm createDrone(DronePostVm dronePostVm);

    DroneVm updateDrone(String id, DronePutVm dronePutVm);

    default DroneVm updateDroneStatus(String id, DroneStatus status) {
        return updateDrone(id, new DronePutVm(null, null, null, status));
    }

    default DroneVm updateDroneHub(String id, String homeHubId, String currentHubId) {
        return updateDrone(id, new DronePutVm(
                homeHubId, null, null, null, currentHubId,
                null, null, null, null, null, null, null, null));
    }

    void deleteDrone(String id);
}
