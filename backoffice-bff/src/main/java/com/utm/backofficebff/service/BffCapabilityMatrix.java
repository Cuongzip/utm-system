package com.utm.backofficebff.service;

import com.utm.contracts.security.UtmRole;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

@Component
public class BffCapabilityMatrix {

    private static final Map<String, Set<UtmRole>> CAPABILITY_ROLES = buildMatrix();

    private static Map<String, Set<UtmRole>> buildMatrix() {
        Map<String, Set<UtmRole>> matrix = new LinkedHashMap<>();
        matrix.put("canManageOrganizations", EnumSet.of(UtmRole.ADMIN));
        matrix.put("canCreateHub", EnumSet.of(UtmRole.ADMIN));
        matrix.put("canEditHub", EnumSet.of(UtmRole.ADMIN, UtmRole.HUB_OPERATOR));
        matrix.put("canDeleteHub", EnumSet.of(UtmRole.ADMIN));
        matrix.put("canCreateDrone", EnumSet.of(UtmRole.ADMIN, UtmRole.HUB_OPERATOR, UtmRole.PILOT));
        matrix.put("canEditDrone", EnumSet.of(UtmRole.ADMIN, UtmRole.HUB_OPERATOR, UtmRole.PILOT));
        matrix.put("canDeleteDrone", EnumSet.of(UtmRole.ADMIN));
        matrix.put("canTransferDroneHub", EnumSet.of(UtmRole.ADMIN, UtmRole.HUB_OPERATOR));
        matrix.put("canCreateAirspaceZone", EnumSet.of(UtmRole.ADMIN, UtmRole.ATC));
        matrix.put("canEditAirspaceZone", EnumSet.of(UtmRole.ADMIN, UtmRole.ATC));
        matrix.put("canDeleteAirspaceZone", EnumSet.of(UtmRole.ADMIN));
        matrix.put("canCreateFlight", EnumSet.of(UtmRole.ADMIN, UtmRole.HUB_OPERATOR, UtmRole.PILOT));
        matrix.put("canAuthorizeFlight", EnumSet.of(UtmRole.ADMIN, UtmRole.ATC));
        matrix.put("canManageMissions", EnumSet.of(UtmRole.ADMIN, UtmRole.HUB_OPERATOR, UtmRole.PILOT));
        matrix.put("canManageFleet", EnumSet.of(UtmRole.ADMIN, UtmRole.HUB_OPERATOR));
        matrix.put("canManageRebalancing", EnumSet.of(UtmRole.ADMIN, UtmRole.ATC, UtmRole.HUB_OPERATOR));
        matrix.put("canResolveConflict", EnumSet.of(UtmRole.ADMIN, UtmRole.ATC, UtmRole.HUB_OPERATOR));
        matrix.put("canAcknowledgeAlert", EnumSet.of(UtmRole.ADMIN, UtmRole.ATC, UtmRole.HUB_OPERATOR));
        matrix.put("canConfirmEmergency", EnumSet.of(UtmRole.ADMIN, UtmRole.ATC, UtmRole.PILOT));
        matrix.put("canManageEmergencyProtocols", EnumSet.of(UtmRole.ADMIN, UtmRole.ATC));
        matrix.put("canManageApiKeys", EnumSet.of(UtmRole.ADMIN));
        matrix.put("canRunSimulation", EnumSet.of(UtmRole.ADMIN, UtmRole.HUB_OPERATOR, UtmRole.PILOT));
        matrix.put("canRunBenchmark", EnumSet.of(UtmRole.ADMIN, UtmRole.ATC, UtmRole.HUB_OPERATOR));
        matrix.put("canUseForesight", EnumSet.of(UtmRole.ADMIN, UtmRole.ATC, UtmRole.HUB_OPERATOR, UtmRole.PILOT));
        matrix.put("canAccessWeatherAndAi", EnumSet.of(UtmRole.ADMIN, UtmRole.ATC, UtmRole.HUB_OPERATOR, UtmRole.PILOT));
        return Collections.unmodifiableMap(matrix);
    }

    public Map<String, Set<UtmRole>> definitions() {
        return CAPABILITY_ROLES;
    }

    public Map<String, Boolean> evaluate(Set<UtmRole> assignedRoles) {
        Set<UtmRole> safeRoles = assignedRoles != null ? assignedRoles : Set.of();
        Map<String, Boolean> resolved = new LinkedHashMap<>(CAPABILITY_ROLES.size());
        for (Map.Entry<String, Set<UtmRole>> entry : CAPABILITY_ROLES.entrySet()) {
            boolean allowed = !Collections.disjoint(safeRoles, entry.getValue());
            resolved.put(entry.getKey(), allowed);
        }
        return Collections.unmodifiableMap(resolved);
    }
}
