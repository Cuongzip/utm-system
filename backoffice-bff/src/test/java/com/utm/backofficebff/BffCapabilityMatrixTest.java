package com.utm.backofficebff;

import com.utm.backofficebff.service.BffAuthenticatedUserExtractor;
import com.utm.backofficebff.service.BffCapabilityMatrix;
import com.utm.contracts.security.UtmRole;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.user.DefaultOAuth2User;
import org.springframework.security.oauth2.core.user.OAuth2User;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Unit Tests: BFF Capability Matrix & Canonical 4-Role Extraction")
class BffCapabilityMatrixTest {

    private final BffCapabilityMatrix matrix = new BffCapabilityMatrix();
    private final BffAuthenticatedUserExtractor userExtractor = new BffAuthenticatedUserExtractor();

    @Test
    @DisplayName("Admin role receives all authoritative UTM capabilities")
    void evaluate_adminRole_grantsFullCapabilities() {
        Map<String, Boolean> caps = matrix.evaluate(EnumSet.of(UtmRole.ADMIN));

        assertThat(caps).isNotEmpty();
        assertThat(caps.values()).allMatch(Boolean::booleanValue);
    }

    @Test
    @DisplayName("ATC role enforces Airspace Q3-A (create/edit allowed, delete denied) and ATC operations")
    void evaluate_atcRole_matchesBackendPreAuthorizeContract() {
        Map<String, Boolean> caps = matrix.evaluate(EnumSet.of(UtmRole.ATC));

        assertThat(caps.get("canCreateAirspaceZone")).isTrue();
        assertThat(caps.get("canEditAirspaceZone")).isTrue();
        assertThat(caps.get("canDeleteAirspaceZone")).isFalse();
        assertThat(caps.get("canAuthorizeFlight")).isTrue();
        assertThat(caps.get("canResolveConflict")).isTrue();
        assertThat(caps.get("canAcknowledgeAlert")).isTrue();
        assertThat(caps.get("canConfirmEmergency")).isTrue();
        assertThat(caps.get("canManageEmergencyProtocols")).isTrue();
        assertThat(caps.get("canManageRebalancing")).isTrue();
        assertThat(caps.get("canRunBenchmark")).isTrue();
        assertThat(caps.get("canUseForesight")).isTrue();
        assertThat(caps.get("canAccessWeatherAndAi")).isTrue();

        assertThat(caps.get("canManageOrganizations")).isFalse();
        assertThat(caps.get("canCreateHub")).isFalse();
        assertThat(caps.get("canEditHub")).isFalse();
        assertThat(caps.get("canDeleteHub")).isFalse();
        assertThat(caps.get("canCreateDrone")).isFalse();
        assertThat(caps.get("canEditDrone")).isFalse();
        assertThat(caps.get("canDeleteDrone")).isFalse();
        assertThat(caps.get("canManageFleet")).isFalse();
        assertThat(caps.get("canManageApiKeys")).isFalse();
        assertThat(caps.get("canRunSimulation")).isFalse();
    }

    @Test
    @DisplayName("Hub Operator role enforces Airspace read-only and hub/fleet/drone/mission operations")
    void evaluate_hubOperatorRole_matchesBackendPreAuthorizeContract() {
        Map<String, Boolean> caps = matrix.evaluate(EnumSet.of(UtmRole.HUB_OPERATOR));

        assertThat(caps.get("canCreateAirspaceZone")).isFalse();
        assertThat(caps.get("canEditAirspaceZone")).isFalse();
        assertThat(caps.get("canDeleteAirspaceZone")).isFalse();

        assertThat(caps.get("canEditHub")).isTrue();
        assertThat(caps.get("canCreateDrone")).isTrue();
        assertThat(caps.get("canEditDrone")).isTrue();
        assertThat(caps.get("canTransferDroneHub")).isTrue();
        assertThat(caps.get("canCreateFlight")).isTrue();
        assertThat(caps.get("canManageMissions")).isTrue();
        assertThat(caps.get("canManageFleet")).isTrue();
        assertThat(caps.get("canManageRebalancing")).isTrue();
        assertThat(caps.get("canResolveConflict")).isTrue();
        assertThat(caps.get("canAcknowledgeAlert")).isTrue();
        assertThat(caps.get("canRunSimulation")).isTrue();
        assertThat(caps.get("canRunBenchmark")).isTrue();

        assertThat(caps.get("canManageOrganizations")).isFalse();
        assertThat(caps.get("canCreateHub")).isFalse();
        assertThat(caps.get("canDeleteHub")).isFalse();
        assertThat(caps.get("canDeleteDrone")).isFalse();
        assertThat(caps.get("canAuthorizeFlight")).isFalse();
        assertThat(caps.get("canConfirmEmergency")).isFalse();
        assertThat(caps.get("canManageEmergencyProtocols")).isFalse();
        assertThat(caps.get("canManageApiKeys")).isFalse();
    }

    @Test
    @DisplayName("Pilot role enforces Airspace read-only and flight/mission/drone/emergency execution rights")
    void evaluate_pilotRole_matchesBackendPreAuthorizeContract() {
        Map<String, Boolean> caps = matrix.evaluate(EnumSet.of(UtmRole.PILOT));

        assertThat(caps.get("canCreateAirspaceZone")).isFalse();
        assertThat(caps.get("canEditAirspaceZone")).isFalse();
        assertThat(caps.get("canDeleteAirspaceZone")).isFalse();

        assertThat(caps.get("canCreateDrone")).isTrue();
        assertThat(caps.get("canEditDrone")).isTrue();
        assertThat(caps.get("canCreateFlight")).isTrue();
        assertThat(caps.get("canManageMissions")).isTrue();
        assertThat(caps.get("canConfirmEmergency")).isTrue();
        assertThat(caps.get("canRunSimulation")).isTrue();
        assertThat(caps.get("canUseForesight")).isTrue();
        assertThat(caps.get("canAccessWeatherAndAi")).isTrue();

        assertThat(caps.get("canManageOrganizations")).isFalse();
        assertThat(caps.get("canCreateHub")).isFalse();
        assertThat(caps.get("canEditHub")).isFalse();
        assertThat(caps.get("canDeleteHub")).isFalse();
        assertThat(caps.get("canDeleteDrone")).isFalse();
        assertThat(caps.get("canTransferDroneHub")).isFalse();
        assertThat(caps.get("canAuthorizeFlight")).isFalse();
        assertThat(caps.get("canManageFleet")).isFalse();
        assertThat(caps.get("canManageRebalancing")).isFalse();
        assertThat(caps.get("canResolveConflict")).isFalse();
        assertThat(caps.get("canAcknowledgeAlert")).isFalse();
        assertThat(caps.get("canManageEmergencyProtocols")).isFalse();
        assertThat(caps.get("canManageApiKeys")).isFalse();
        assertThat(caps.get("canRunBenchmark")).isFalse();
    }

    @Test
    @DisplayName("Canonical role extractor filters out system and forbidden non-UTM roles")
    void extractCanonicalRoles_filtersNonCanonicalAndSystemRoles() {
        OAuth2User principal = new DefaultOAuth2User(
                List.of(
                        new SimpleGrantedAuthority("ROLE_offline_access"),
                        new SimpleGrantedAuthority("ROLE_uma_authorization"),
                        new SimpleGrantedAuthority("ROLE_default-roles-utm"),
                        new SimpleGrantedAuthority("ROLE_operator"),
                        new SimpleGrantedAuthority("ROLE_viewer"),
                        new SimpleGrantedAuthority("ROLE_pilot"),
                        new SimpleGrantedAuthority("ROLE_atc")),
                Map.of("preferred_username", "mixed_user"),
                "preferred_username");

        Set<UtmRole> extracted = userExtractor.extractCanonicalRoles(principal);

        assertThat(extracted).containsExactly(UtmRole.ATC, UtmRole.PILOT);
        assertThat(userExtractor.toCanonicalRoleNames(extracted)).containsExactly("atc", "pilot");
    }

    @Test
    @DisplayName("Empty role set yields all capabilities false")
    void evaluate_emptyRoles_deniesAllCapabilities() {
        Map<String, Boolean> caps = matrix.evaluate(Set.of());

        assertThat(caps).isNotEmpty();
        assertThat(caps.values()).allMatch(allowed -> !allowed);
    }
}
