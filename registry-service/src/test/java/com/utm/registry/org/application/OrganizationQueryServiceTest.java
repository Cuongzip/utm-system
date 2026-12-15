package com.utm.registry.org.application;

import com.utm.registry.org.api.OrganizationSummary;
import com.utm.registry.org.domain.model.OrganizationStatus;
import com.utm.registry.org.domain.model.OrganizationType;
import com.utm.registry.org.infrastructure.persistence.entity.Organization;
import com.utm.registry.org.infrastructure.persistence.repository.OrganizationRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("Unit Tests: OrganizationQueryService (In-Process SPI)")
class OrganizationQueryServiceTest {

    @Mock
    private OrganizationRepository organizationRepository;

    @InjectMocks
    private OrganizationQueryService queryService;

    @Test
    @DisplayName("findById returns OrganizationSummary mapped from persisted entity")
    void findById_existingOrg_returnsSummary() {
        Organization org = Organization.builder()
                .id("org-1")
                .name("SkyCargo Ops")
                .registrationNumber("GP-2026-01")
                .type(OrganizationType.OPERATOR)
                .status(OrganizationStatus.ACTIVE)
                .build();
        when(organizationRepository.findById("org-1")).thenReturn(Optional.of(org));

        Optional<OrganizationSummary> result = queryService.findById(" org-1 ");

        assertThat(result).isPresent();
        assertThat(result.get().id()).isEqualTo("org-1");
        assertThat(result.get().name()).isEqualTo("SkyCargo Ops");
        assertThat(result.get().registrationNumber()).isEqualTo("GP-2026-01");
        assertThat(result.get().type()).isEqualTo("operator");
        assertThat(result.get().status()).isEqualTo("active");
    }

    @Test
    @DisplayName("findById and existsById short-circuit on blank input without hitting DB")
    void blankId_returnsEmptyAndFalseWithoutDbCall() {
        assertThat(queryService.findById("   ")).isEmpty();
        assertThat(queryService.existsById(null)).isFalse();
        verifyNoInteractions(organizationRepository);
    }

    @Test
    @DisplayName("existsById delegates trimmed ID to OrganizationRepository")
    void existsById_validId_delegatesToRepository() {
        when(organizationRepository.existsById("org-2")).thenReturn(true);

        assertThat(queryService.existsById(" org-2 ")).isTrue();
    }
}
