package com.utm.registry;

import com.utm.registry.drone.api.controller.DroneController;
import com.utm.registry.drone.api.viewmodel.drone.DroneBatchLookupVm;
import com.utm.registry.drone.api.viewmodel.drone.DroneListVm;
import com.utm.registry.drone.api.viewmodel.drone.DroneVm;
import com.utm.registry.drone.application.DroneServiceImpl;
import com.utm.registry.drone.infrastructure.mapper.DroneMapper;
import com.utm.registry.drone.infrastructure.persistence.entity.Drone;
import com.utm.registry.drone.infrastructure.persistence.repository.DroneDeviceLinkProjectionRepository;
import com.utm.registry.drone.infrastructure.persistence.repository.DroneRepository;
import com.utm.registry.hub.api.HubDeletionGuard;
import com.utm.registry.hub.api.HubOccupancyProvider;
import com.utm.registry.hub.api.HubQueryPort;
import com.utm.registry.hub.api.controller.HubController;
import com.utm.registry.hub.api.viewmodel.HubBatchLookupVm;
import com.utm.registry.hub.api.viewmodel.HubListVm;
import com.utm.registry.hub.api.viewmodel.HubVm;
import com.utm.registry.hub.application.HubServiceImpl;
import com.utm.registry.hub.infrastructure.mapper.HubMapper;
import com.utm.registry.hub.infrastructure.persistence.entity.Hub;
import com.utm.registry.hub.infrastructure.persistence.repository.HubActiveFlightProjectionRepository;
import com.utm.registry.hub.infrastructure.persistence.repository.HubRepository;
import com.utm.registry.org.api.OrganizationQueryPort;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.prepost.PreAuthorize;

import java.lang.reflect.Method;
import java.util.List;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyIterable;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("Unit Tests: Drone & Hub Batch Lookup Contracts & Ordering")
class RegistryBatchLookupTest {

    @Mock private DroneRepository droneRepository;
    @Mock private DroneMapper droneMapper;
    @Mock private HubQueryPort hubQueryPort;
    @Mock private OrganizationQueryPort orgQueryPort;
    @Mock private DroneDeviceLinkProjectionRepository projectionRepo;
    @Mock private HubRepository hubRepository;
    @Mock private HubMapper hubMapper;
    @Mock private HubActiveFlightProjectionRepository activeFlightRepo;
    @Mock private HubOccupancyProvider occupancyProvider;
    @Mock private HubDeletionGuard deletionGuard;

    @Test
    @DisplayName("DroneServiceImpl.getDronesByIds deduplicates, preserves order, skips enrichment and empty input")
    void getDronesByIds_deduplicatesAndPreservesOrder() {
        DroneServiceImpl service = new DroneServiceImpl(
                droneRepository, droneMapper, hubQueryPort, orgQueryPort, projectionRepo);
        assertThat(service.getDronesByIds(List.of()).items()).isEmpty();
        verifyNoInteractions(droneRepository, hubQueryPort, orgQueryPort, projectionRepo);

        Drone d1 = Drone.builder().id("d-1").build();
        Drone d2 = Drone.builder().id("d-2").build();
        DroneVm vm1 = mock(DroneVm.class);
        DroneVm vm2 = mock(DroneVm.class);
        when(droneRepository.findAllById(anyIterable())).thenReturn(List.of(d2, d1));
        when(droneMapper.toVmList(List.of(d1, d2))).thenReturn(List.of(vm1, vm2));

        DroneListVm res = service.getDronesByIds(List.of("d-1", "absent", " d-2 ", "d-1"));
        assertThat(res.items()).containsExactly(vm1, vm2);
        assertThat(res.total()).isEqualTo(2);
        verifyNoInteractions(hubQueryPort, orgQueryPort, projectionRepo);
    }

    @Test
    @DisplayName("HubServiceImpl.getHubsByIds deduplicates, preserves order, omits missing IDs, and skips empty input")
    void getHubsByIds_deduplicatesAndPreservesOrder() {
        HubServiceImpl service = new HubServiceImpl(
                hubRepository, hubMapper, activeFlightRepo, occupancyProvider, deletionGuard);
        assertThat(service.getHubsByIds(null).items()).isEmpty();
        verifyNoInteractions(hubRepository, hubMapper);

        Hub h1 = Hub.builder().id("h-1").build();
        Hub h2 = Hub.builder().id("h-2").build();
        HubVm vm1 = mock(HubVm.class);
        HubVm vm2 = mock(HubVm.class);
        when(hubRepository.findAllById(anyIterable())).thenReturn(List.of(h2, h1));
        when(hubMapper.toVmList(List.of(h1, h2))).thenReturn(List.of(vm1, vm2));

        HubListVm res = service.getHubsByIds(List.of("h-1", "h-2", "h-1", "missing"));
        assertThat(res.items()).containsExactly(vm1, vm2);
        assertThat(res.total()).isEqualTo(2);
    }

    @Test
    @DisplayName("DroneBatchLookupVm and HubBatchLookupVm enforce @Size(max=200) and controller @PreAuthorize parity")
    void batchLookupValidationAndRbacParity() throws Exception {
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            Validator validator = factory.getValidator();
            List<String> over = IntStream.range(0, 201).mapToObj(i -> "id-" + i).toList();
            assertThat(validator.validate(new DroneBatchLookupVm(over))).isNotEmpty();
            assertThat(validator.validate(new DroneBatchLookupVm(List.of("")))).isNotEmpty();
            assertThat(validator.validate(new HubBatchLookupVm(over))).isNotEmpty();
            assertThat(validator.validate(new HubBatchLookupVm(null))).isNotEmpty();
            assertThat(validator.validate(new HubBatchLookupVm(List.of("h-1")))).isEmpty();
        }
        Method droneSingle = DroneController.class.getMethod("getDroneById", String.class, boolean.class);
        Method droneBatch = DroneController.class.getMethod("getDronesByIds", DroneBatchLookupVm.class);
        assertThat(droneBatch.getAnnotation(PreAuthorize.class).value())
                .isEqualTo(droneSingle.getAnnotation(PreAuthorize.class).value());

        Method hubSingle = HubController.class.getMethod("getHubById", String.class);
        Method hubBatch = HubController.class.getMethod("getHubsByIds", HubBatchLookupVm.class);
        assertThat(hubBatch.getAnnotation(PreAuthorize.class).value())
                .isEqualTo(hubSingle.getAnnotation(PreAuthorize.class).value());
    }
}
