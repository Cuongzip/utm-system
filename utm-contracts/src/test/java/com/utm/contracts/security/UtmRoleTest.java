package com.utm.contracts.security;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("Unit Tests: UtmRole")
class UtmRoleTest {

    @Test
    @DisplayName("Should expose strictly four canonical UTM roles")
    void values_canonicalSet_containsExactlyFourRoles() {
        assertThat(UtmRole.values()).containsExactly(
                UtmRole.ADMIN,
                UtmRole.ATC,
                UtmRole.HUB_OPERATOR,
                UtmRole.PILOT
        );
        assertThat(UtmRole.allRoleNames()).containsExactly("admin", "atc", "hub_operator", "pilot");
    }

    @Test
    @DisplayName("Should expose lowercase role names and Spring ROLE_ authority constants")
    void constants_canonicalRoles_matchEnumAccessors() {
        assertThat(UtmRole.ADMIN.roleName()).isEqualTo(UtmRole.ROLE_NAME_ADMIN).isEqualTo("admin");
        assertThat(UtmRole.ATC.roleName()).isEqualTo(UtmRole.ROLE_NAME_ATC).isEqualTo("atc");
        assertThat(UtmRole.HUB_OPERATOR.roleName()).isEqualTo(UtmRole.ROLE_NAME_HUB_OPERATOR).isEqualTo("hub_operator");
        assertThat(UtmRole.PILOT.roleName()).isEqualTo(UtmRole.ROLE_NAME_PILOT).isEqualTo("pilot");

        assertThat(UtmRole.ADMIN.authority()).isEqualTo(UtmRole.ROLE_ADMIN).isEqualTo("ROLE_admin");
        assertThat(UtmRole.ATC.authority()).isEqualTo(UtmRole.ROLE_ATC).isEqualTo("ROLE_atc");
        assertThat(UtmRole.HUB_OPERATOR.authority()).isEqualTo(UtmRole.ROLE_HUB_OPERATOR).isEqualTo("ROLE_hub_operator");
        assertThat(UtmRole.PILOT.authority()).isEqualTo(UtmRole.ROLE_PILOT).isEqualTo("ROLE_pilot");
    }

    @Test
    @DisplayName("Should parse canonical role values with or without ROLE_ prefix regardless of case")
    void fromValue_validInputs_returnsMatchingRole() {
        assertThat(UtmRole.fromValue("admin")).isEqualTo(UtmRole.ADMIN);
        assertThat(UtmRole.fromValue("ROLE_ADMIN")).isEqualTo(UtmRole.ADMIN);
        assertThat(UtmRole.fromValue(" AtC ")).isEqualTo(UtmRole.ATC);
        assertThat(UtmRole.fromValue("role_hub_operator")).isEqualTo(UtmRole.HUB_OPERATOR);
        assertThat(UtmRole.fromValue("PILOT")).isEqualTo(UtmRole.PILOT);
    }

    @Test
    @DisplayName("Should reject unsupported legacy role names and blank inputs")
    void fromValue_unsupportedInputs_throwsIllegalArgumentException() {
        List<String> invalidRoles = List.of("operator", "flight_operator", "viewer", "guest", " ", "");
        for (String invalid : invalidRoles) {
            assertThat(UtmRole.isValid(invalid)).isFalse();
            assertThatThrownBy(() -> UtmRole.fromValue(invalid))
                    .isInstanceOf(IllegalArgumentException.class);
        }
        assertThat(UtmRole.isValid(null)).isFalse();
        assertThatThrownBy(() -> UtmRole.fromValue(null))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
