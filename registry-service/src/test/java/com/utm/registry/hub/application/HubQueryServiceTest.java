package com.utm.registry.hub.application;

import com.utm.registry.hub.api.HubSummary;
import com.utm.registry.hub.domain.model.HubStatus;
import com.utm.registry.hub.infrastructure.persistence.entity.Hub;
import com.utm.registry.hub.infrastructure.persistence.repository.HubRepository;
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
@DisplayName("Unit Tests: HubQueryService (In-Process SPI)")
class HubQueryServiceTest {

    @Mock
    private HubRepository hubRepository;

    @InjectMocks
    private HubQueryService queryService;

    @Test
    @DisplayName("findById returns HubSummary mapped from persisted entity")
    void findById_existingHub_returnsSummary() {
        Hub hub = Hub.builder()
                .id("hub-1")
                .code("HUB-SGN-01")
                .name("Central Vertiport")
                .status(HubStatus.ACTIVE)
                .build();
        when(hubRepository.findById("hub-1")).thenReturn(Optional.of(hub));

        Optional<HubSummary> result = queryService.findById(" hub-1 ");

        assertThat(result).isPresent();
        assertThat(result.get().id()).isEqualTo("hub-1");
        assertThat(result.get().code()).isEqualTo("HUB-SGN-01");
        assertThat(result.get().name()).isEqualTo("Central Vertiport");
        assertThat(result.get().status()).isEqualTo("active");
    }

    @Test
    @DisplayName("findById and existsById short-circuit on blank input without hitting DB")
    void blankId_returnsEmptyAndFalseWithoutDbCall() {
        assertThat(queryService.findById("  ")).isEmpty();
        assertThat(queryService.existsById(null)).isFalse();
        verifyNoInteractions(hubRepository);
    }

    @Test
    @DisplayName("existsById delegates trimmed ID to HubRepository")
    void existsById_validId_delegatesToRepository() {
        when(hubRepository.existsById("hub-2")).thenReturn(true);

        assertThat(queryService.existsById(" hub-2 ")).isTrue();
    }
}
