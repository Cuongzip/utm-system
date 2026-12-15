package com.utm.registry.drone.application;

import com.utm.commonlibrary.exception.BadRequestException;
import com.utm.commonlibrary.exception.DuplicatedException;
import com.utm.commonlibrary.exception.NotFoundException;
import com.utm.registry.drone.api.viewmodel.drone.DroneListVm;
import com.utm.registry.drone.api.viewmodel.drone.DronePostVm;
import com.utm.registry.drone.api.viewmodel.drone.DronePutVm;
import com.utm.registry.drone.api.viewmodel.drone.DroneVm;
import com.utm.registry.drone.api.viewmodel.drone.HubBriefVm;
import com.utm.registry.drone.api.viewmodel.drone.OrganizationBriefVm;
import com.utm.registry.drone.domain.model.DroneStatus;
import com.utm.registry.drone.domain.model.MtowClass;
import com.utm.registry.drone.domain.model.RegistrationAuthority;
import com.utm.registry.drone.domain.policy.DroneIdentifierComplianceValidator;
import com.utm.registry.drone.infrastructure.mapper.DroneMapper;
import com.utm.registry.drone.infrastructure.persistence.entity.Drone;
import com.utm.registry.drone.infrastructure.persistence.repository.DroneDeviceLinkProjectionRepository;
import com.utm.registry.drone.infrastructure.persistence.repository.DroneRepository;
import com.utm.registry.hub.api.HubQueryPort;
import com.utm.registry.hub.api.HubSummary;
import com.utm.registry.org.api.OrganizationQueryPort;
import com.utm.registry.org.api.OrganizationSummary;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@SuppressWarnings("unchecked")
@DisplayName("Unit Tests: DroneServiceImpl")
class DroneServiceImplTest {

    @Mock
    private DroneRepository droneRepository;

    @Mock
    private DroneMapper droneMapper;

    @Mock
    private HubQueryPort hubQueryPort;

    @Mock
    private OrganizationQueryPort organizationQueryPort;

    @Mock
    private DroneDeviceLinkProjectionRepository deviceLinkProjectionRepository;

    @InjectMocks
    private DroneServiceImpl droneService;

    private Drone sampleDrone;
    private DroneVm sampleDroneVm;
    private Drone unassignedDrone;
    private DroneVm unassignedDroneVm;
    private OrganizationSummary sampleOwnerSummary;
    private OrganizationBriefVm sampleOwnerBrief;
    private HubSummary sampleHubSummary;
    private HubBriefVm sampleHubBrief;
    private DronePostVm samplePostVm;
    private DronePutVm samplePutVm;

    @BeforeEach
    void setUp() {
        sampleDrone = Drone.builder()
                .id("d1b2c3d4-e5f6-7890-abcd-ef1234567890")
                .registrationNumber("VN-UAV-001")
                .manufacturer("DJI")
                .model("Matrice 350 RTK")
                .ownerId("a1b2c3d4-e5f6-7890-abcd-ef1234567890")
                .homeHubId("h1b2c3d4-e5f6-7890-abcd-ef1234567890")
                .batteryCapacityWh(588.0)
                .maxPayload(2.7)
                .status(DroneStatus.AVAILABLE)
                .build();

        sampleOwnerSummary = new OrganizationSummary(
                "a1b2c3d4-e5f6-7890-abcd-ef1234567890",
                "Drone Express Global Corp",
                "GP-2026-DK01",
                "operator",
                "active");

        sampleOwnerBrief = new OrganizationBriefVm(
                "a1b2c3d4-e5f6-7890-abcd-ef1234567890",
                "Drone Express Global Corp",
                "GP-2026-DK01",
                "operator",
                "active");

        sampleHubSummary = new HubSummary(
                "h1b2c3d4-e5f6-7890-abcd-ef1234567890",
                "HUB-SGN-01",
                "Central Vertiport Hub D1",
                "active");

        sampleHubBrief = new HubBriefVm(
                "h1b2c3d4-e5f6-7890-abcd-ef1234567890",
                "HUB-SGN-01",
                "Central Vertiport Hub D1",
                "active");

        sampleDroneVm = new DroneVm(
                "d1b2c3d4-e5f6-7890-abcd-ef1234567890",
                "VN-UAV-001",
                "DJI",
                "Matrice 350 RTK",
                "a1b2c3d4-e5f6-7890-abcd-ef1234567890",
                "h1b2c3d4-e5f6-7890-abcd-ef1234567890",
                588.0,
                2.7,
                DroneStatus.AVAILABLE,
                sampleOwnerBrief,
                sampleHubBrief,
                null,
                null,
                "system",
                null,
                null);

        unassignedDrone = Drone.builder()
                .id("d2b2c3d4-e5f6-7890-abcd-ef1234567890")
                .registrationNumber("VN-UAV-002")
                .manufacturer("Autel")
                .model("EVO Max 4T")
                .ownerId(null)
                .homeHubId(null)
                .batteryCapacityWh(450.0)
                .maxPayload(1.5)
                .status(DroneStatus.AVAILABLE)
                .build();

        unassignedDroneVm = new DroneVm(
                "d2b2c3d4-e5f6-7890-abcd-ef1234567890",
                "VN-UAV-002",
                "Autel",
                "EVO Max 4T",
                null,
                null,
                450.0,
                1.5,
                DroneStatus.AVAILABLE,
                null,
                null,
                null,
                null,
                "system",
                null,
                null);

        samplePostVm = new DronePostVm(
                "VN-UAV-001",
                "DJI",
                "Matrice 350 RTK",
                "a1b2c3d4-e5f6-7890-abcd-ef1234567890",
                "h1b2c3d4-e5f6-7890-abcd-ef1234567890",
                588.0,
                2.7);

        samplePutVm = new DronePutVm(
                "h2b2c3d4-e5f6-7890-abcd-ef1234567890",
                620.0,
                3.2,
                DroneStatus.MAINTENANCE);
    }

    @Test
    @DisplayName("getDrones returns paged list when filters match")
    void getDrones_pagedWithFilters_returnsMatchingList() {
        Page<Drone> page = new PageImpl<>(List.of(sampleDrone));
        when(droneRepository.findAll(any(Specification.class), any(Pageable.class))).thenReturn(page);
        when(droneMapper.toVmList(List.of(sampleDrone))).thenReturn(List.of(sampleDroneVm));

        DroneListVm result = droneService.getDrones(DroneStatus.AVAILABLE,
                "h1b2c3d4-e5f6-7890-abcd-ef1234567890", "a1b2c3d4-e5f6-7890-abcd-ef1234567890", "DJI",
                10, 0);

        assertThat(result).isNotNull();
        assertThat(result.total()).isEqualTo(1);
        assertThat(result.items()).hasSize(1);
        DroneVm item = result.items().get(0);
        assertThat(item.id()).isEqualTo("d1b2c3d4-e5f6-7890-abcd-ef1234567890");
        assertThat(item.registrationNumber()).isEqualTo("VN-UAV-001");
        assertThat(item.manufacturer()).isEqualTo("DJI");
        assertThat(item.model()).isEqualTo("Matrice 350 RTK");
        assertThat(item.status()).isEqualTo(DroneStatus.AVAILABLE);
    }

    @Test
    @DisplayName("getDrones returns unpaged list when limit is less than or equal to zero")
    void getDrones_limitZeroOrNegative_returnsAllUnpaged() {
        when(droneRepository.findAll(any(Specification.class), any(Sort.class)))
                .thenReturn(List.of(sampleDrone, unassignedDrone));
        when(droneMapper.toVmList(List.of(sampleDrone, unassignedDrone)))
                .thenReturn(List.of(sampleDroneVm, unassignedDroneVm));

        DroneListVm result = droneService.getDrones(null, null, null, null, 0, 0);

        assertThat(result).isNotNull();
        assertThat(result.total()).isEqualTo(2);
        assertThat(result.items()).hasSize(2);
        assertThat(result.items().get(0).registrationNumber()).isEqualTo("VN-UAV-001");
        assertThat(result.items().get(1).registrationNumber()).isEqualTo("VN-UAV-002");
    }

    @Test
    @DisplayName("getDroneById returns enriched ViewModel when drone has owner and hub")
    void getDroneById_existingIdWithEnrichedData_returnsEnrichedVm() {
        when(droneRepository.findById("d1b2c3d4-e5f6-7890-abcd-ef1234567890"))
                .thenReturn(Optional.of(sampleDrone));
        when(organizationQueryPort.findById("a1b2c3d4-e5f6-7890-abcd-ef1234567890"))
                .thenReturn(Optional.of(sampleOwnerSummary));
        when(hubQueryPort.findById("h1b2c3d4-e5f6-7890-abcd-ef1234567890"))
                .thenReturn(Optional.of(sampleHubSummary));
        when(droneMapper.toVm(sampleDrone, sampleOwnerBrief, sampleHubBrief, null)).thenReturn(sampleDroneVm);

        DroneVm result = droneService.getDroneById("d1b2c3d4-e5f6-7890-abcd-ef1234567890");

        assertThat(result).isNotNull();
        assertThat(result.id()).isEqualTo("d1b2c3d4-e5f6-7890-abcd-ef1234567890");
        assertThat(result.registrationNumber()).isEqualTo("VN-UAV-001");
        assertThat(result.manufacturer()).isEqualTo("DJI");
        assertThat(result.model()).isEqualTo("Matrice 350 RTK");
        assertThat(result.batteryCapacityWh()).isEqualTo(588.0);
        assertThat(result.maxPayload()).isEqualTo(2.7);
        assertThat(result.status()).isEqualTo(DroneStatus.AVAILABLE);
        assertThat(result.owner()).isNotNull();
        assertThat(result.owner().name()).isEqualTo("Drone Express Global Corp");
        assertThat(result.homeHub()).isNotNull();
        assertThat(result.homeHub().code()).isEqualTo("HUB-SGN-01");
    }

    @Test
    @DisplayName("getDroneById returns ViewModel with null owner and hub when foreign keys are empty")
    void getDroneById_existingIdWithoutExternalLinks_returnsVmWithoutEnrichments() {
        when(droneRepository.findById("d2b2c3d4-e5f6-7890-abcd-ef1234567890"))
                .thenReturn(Optional.of(unassignedDrone));
        when(droneMapper.toVm(unassignedDrone, null, null, null)).thenReturn(unassignedDroneVm);

        DroneVm result = droneService.getDroneById("d2b2c3d4-e5f6-7890-abcd-ef1234567890");

        assertThat(result).isNotNull();
        assertThat(result.owner()).isNull();
        assertThat(result.homeHub()).isNull();
        verify(organizationQueryPort, never()).findById(any());
        verify(hubQueryPort, never()).findById(any());
    }

    @Test
    @DisplayName("getDroneById throws NotFoundException when drone ID does not exist")
    void getDroneById_nonExistentId_throwsNotFoundException() {
        when(droneRepository.findById("unknown-id")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> droneService.getDroneById("unknown-id"))
                .isInstanceOf(NotFoundException.class)
                .hasMessage("Drone is not found")
                .extracting(ex -> ((NotFoundException) ex).getParams().get("id"))
                .isEqualTo("unknown-id");
    }

    @Test
    @DisplayName("createDrone creates drone and returns enriched ViewModel when input is valid")
    void createDrone_validInput_createsAndReturnsEnrichedDrone() {
        when(droneRepository.existsByRegistrationNumber("VN-UAV-001")).thenReturn(false);
        when(organizationQueryPort.findById("a1b2c3d4-e5f6-7890-abcd-ef1234567890"))
                .thenReturn(Optional.of(sampleOwnerSummary));
        when(hubQueryPort.findById("h1b2c3d4-e5f6-7890-abcd-ef1234567890"))
                .thenReturn(Optional.of(sampleHubSummary));
        when(droneMapper.toEntity(samplePostVm)).thenReturn(sampleDrone);
        when(droneRepository.saveAndFlush(sampleDrone)).thenReturn(sampleDrone);
        when(droneMapper.toVm(sampleDrone, sampleOwnerBrief, sampleHubBrief, null)).thenReturn(sampleDroneVm);

        DroneVm result = droneService.createDrone(samplePostVm);

        assertThat(result).isNotNull();
        assertThat(result.id()).isEqualTo("d1b2c3d4-e5f6-7890-abcd-ef1234567890");
        assertThat(result.registrationNumber()).isEqualTo("VN-UAV-001");
        assertThat(result.status()).isEqualTo(DroneStatus.AVAILABLE);
        verify(droneRepository).saveAndFlush(sampleDrone);
        verify(droneRepository, never()).findById(anyString());
    }

    @Test
    @DisplayName("createDrone auto-generates registration number when omitted or blank")
    void createDrone_nullOrBlankRegistrationNumber_autoGeneratesRegistrationNumber() {
        DronePostVm postVmWithoutRegNumber = new DronePostVm(
                null,
                "DJI",
                "Matrice 350 RTK",
                "a1b2c3d4-e5f6-7890-abcd-ef1234567890",
                "h1b2c3d4-e5f6-7890-abcd-ef1234567890",
                588.0,
                2.7);

        when(droneRepository.existsByRegistrationNumber(anyString())).thenReturn(false);
        when(organizationQueryPort.findById("a1b2c3d4-e5f6-7890-abcd-ef1234567890"))
                .thenReturn(Optional.of(sampleOwnerSummary));
        when(hubQueryPort.findById("h1b2c3d4-e5f6-7890-abcd-ef1234567890"))
                .thenReturn(Optional.of(sampleHubSummary));

        Drone droneToSave = Drone.builder()
                .id("d1b2c3d4-e5f6-7890-abcd-ef1234567890")
                .manufacturer("DJI")
                .model("Matrice 350 RTK")
                .ownerId("a1b2c3d4-e5f6-7890-abcd-ef1234567890")
                .homeHubId("h1b2c3d4-e5f6-7890-abcd-ef1234567890")
                .batteryCapacityWh(588.0)
                .maxPayload(2.7)
                .status(DroneStatus.AVAILABLE)
                .build();
        when(droneMapper.toEntity(postVmWithoutRegNumber)).thenReturn(droneToSave);
        when(droneRepository.saveAndFlush(any(Drone.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(droneMapper.toVm(eq(droneToSave), eq(sampleOwnerBrief), eq(sampleHubBrief), isNull()))
                .thenAnswer(inv -> new DroneVm(
                        droneToSave.getId(),
                        droneToSave.getRegistrationNumber(),
                        droneToSave.getManufacturer(),
                        droneToSave.getModel(),
                        droneToSave.getOwnerId(),
                        droneToSave.getHomeHubId(),
                        droneToSave.getBatteryCapacityWh(),
                        droneToSave.getMaxPayload(),
                        droneToSave.getStatus(),
                        sampleOwnerBrief,
                        sampleHubBrief,
                        null,
                        null,
                        "system",
                        null,
                        null));

        DroneVm result = droneService.createDrone(postVmWithoutRegNumber);

        assertThat(result).isNotNull();
        assertThat(result.registrationNumber()).startsWith("DRN-");
        assertThat(droneToSave.getRegistrationNumber()).startsWith("DRN-");
        verify(droneRepository).saveAndFlush(droneToSave);
    }

    @Test
    @DisplayName("createDrone throws DuplicatedException when registration number already exists")
    void createDrone_duplicateRegistrationNumber_throwsDuplicatedException() {
        when(droneRepository.existsByRegistrationNumber("VN-UAV-001")).thenReturn(true);

        assertThatThrownBy(() -> droneService.createDrone(samplePostVm))
                .isInstanceOf(DuplicatedException.class)
                .hasMessage("Drone registration number already exists")
                .extracting(ex -> ((DuplicatedException) ex).getParams().get("registrationNumber"))
                .isEqualTo("VN-UAV-001");

        verify(droneRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("createDrone throws NotFoundException when owner organization does not exist")
    void createDrone_nonExistentOwner_throwsNotFoundException() {
        when(droneRepository.existsByRegistrationNumber("VN-UAV-001")).thenReturn(false);
        when(organizationQueryPort.findById("a1b2c3d4-e5f6-7890-abcd-ef1234567890"))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> droneService.createDrone(samplePostVm))
                .isInstanceOf(NotFoundException.class)
                .hasMessage("Organization is not found")
                .extracting(ex -> ((NotFoundException) ex).getParams().get("id"))
                .isEqualTo("a1b2c3d4-e5f6-7890-abcd-ef1234567890");

        verify(droneRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("createDrone throws NotFoundException when home hub does not exist")
    void createDrone_nonExistentHomeHub_throwsNotFoundException() {
        when(droneRepository.existsByRegistrationNumber("VN-UAV-001")).thenReturn(false);
        when(organizationQueryPort.findById("a1b2c3d4-e5f6-7890-abcd-ef1234567890"))
                .thenReturn(Optional.of(sampleOwnerSummary));
        when(hubQueryPort.findById("h1b2c3d4-e5f6-7890-abcd-ef1234567890"))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> droneService.createDrone(samplePostVm))
                .isInstanceOf(NotFoundException.class)
                .hasMessage("Hub / Vertiport is not found")
                .extracting(ex -> ((NotFoundException) ex).getParams().get("id"))
                .isEqualTo("h1b2c3d4-e5f6-7890-abcd-ef1234567890");

        verify(droneRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("updateDrone updates and returns enriched ViewModel when drone is available")
    void updateDrone_validInput_updatesAndReturnsEnrichedDrone() {
        HubSummary newHubSummary = new HubSummary(
                "h2b2c3d4-e5f6-7890-abcd-ef1234567890",
                "HUB-SGN-02",
                "South Vertiport Hub D7",
                "active");
        HubBriefVm newHubBrief = new HubBriefVm(
                "h2b2c3d4-e5f6-7890-abcd-ef1234567890",
                "HUB-SGN-02",
                "South Vertiport Hub D7",
                "active");
        when(droneRepository.findById("d1b2c3d4-e5f6-7890-abcd-ef1234567890"))
                .thenReturn(Optional.of(sampleDrone));
        when(hubQueryPort.findById("h2b2c3d4-e5f6-7890-abcd-ef1234567890"))
                .thenReturn(Optional.of(newHubSummary));
        when(droneRepository.saveAndFlush(sampleDrone)).thenReturn(sampleDrone);
        when(organizationQueryPort.findById("a1b2c3d4-e5f6-7890-abcd-ef1234567890"))
                .thenReturn(Optional.of(sampleOwnerSummary));
        when(droneMapper.toVm(sampleDrone, sampleOwnerBrief, newHubBrief, null)).thenReturn(sampleDroneVm);

        DroneVm result = droneService.updateDrone("d1b2c3d4-e5f6-7890-abcd-ef1234567890", samplePutVm);

        assertThat(result).isNotNull();
        assertThat(result.id()).isEqualTo("d1b2c3d4-e5f6-7890-abcd-ef1234567890");
        verify(droneMapper).updateEntityFromPutVm(sampleDrone, samplePutVm);
        verify(droneRepository).saveAndFlush(sampleDrone);
    }

    @Test
    @DisplayName("updateDrone throws NotFoundException when drone ID does not exist")
    void updateDrone_nonExistentDrone_throwsNotFoundException() {
        when(droneRepository.findById("unknown-id")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> droneService.updateDrone("unknown-id", samplePutVm))
                .isInstanceOf(NotFoundException.class)
                .hasMessage("Drone is not found")
                .extracting(ex -> ((NotFoundException) ex).getParams().get("id"))
                .isEqualTo("unknown-id");
    }

    @Test
    @DisplayName("updateDrone throws BadRequestException when in-flight drone attempts to change home hub")
    void updateDrone_inFlightDroneChangingHomeHub_throwsBadRequestException() {
        sampleDrone.setStatus(DroneStatus.IN_FLIGHT);
        when(droneRepository.findById("d1b2c3d4-e5f6-7890-abcd-ef1234567890"))
                .thenReturn(Optional.of(sampleDrone));

        DronePutVm changingHubVm = new DronePutVm(
                "h2b2c3d4-e5f6-7890-abcd-ef1234567890",
                null,
                null,
                null);

        assertThatThrownBy(
                () -> droneService.updateDrone("d1b2c3d4-e5f6-7890-abcd-ef1234567890", changingHubVm))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("Cannot update flight parameters of a drone currently in flight")
                .extracting(ex -> ((BadRequestException) ex).getParams().get("registrationNumber"))
                .isEqualTo("VN-UAV-001");

        verify(droneRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("updateDrone throws BadRequestException when in-flight drone attempts to change max payload")
    void updateDrone_inFlightDroneChangingMaxPayload_throwsBadRequestException() {
        sampleDrone.setStatus(DroneStatus.IN_FLIGHT);
        when(droneRepository.findById("d1b2c3d4-e5f6-7890-abcd-ef1234567890"))
                .thenReturn(Optional.of(sampleDrone));

        DronePutVm changingPayloadVm = new DronePutVm(
                sampleDrone.getHomeHubId(),
                null,
                5.0,
                null);

        assertThatThrownBy(() -> droneService.updateDrone("d1b2c3d4-e5f6-7890-abcd-ef1234567890",
                changingPayloadVm))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("Cannot update flight parameters of a drone currently in flight")
                .extracting(ex -> ((BadRequestException) ex).getParams().get("registrationNumber"))
                .isEqualTo("VN-UAV-001");

        verify(droneRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("updateDrone throws BadRequestException when in-flight drone attempts to change to maintenance")
    void updateDrone_inFlightDroneChangingToMaintenance_throwsBadRequestException() {
        sampleDrone.setStatus(DroneStatus.IN_FLIGHT);
        when(droneRepository.findById("d1b2c3d4-e5f6-7890-abcd-ef1234567890"))
                .thenReturn(Optional.of(sampleDrone));

        DronePutVm changingStatusVm = new DronePutVm(
                sampleDrone.getHomeHubId(),
                null,
                sampleDrone.getMaxPayload(),
                DroneStatus.MAINTENANCE);

        assertThatThrownBy(() -> droneService.updateDrone("d1b2c3d4-e5f6-7890-abcd-ef1234567890",
                changingStatusVm))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("Cannot update flight parameters of a drone currently in flight")
                .extracting(ex -> ((BadRequestException) ex).getParams().get("registrationNumber"))
                .isEqualTo("VN-UAV-001");

        verify(droneRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("updateDrone throws BadRequestException when in-flight drone attempts to change to offline")
    void updateDrone_inFlightDroneChangingToOffline_throwsBadRequestException() {
        sampleDrone.setStatus(DroneStatus.IN_FLIGHT);
        when(droneRepository.findById("d1b2c3d4-e5f6-7890-abcd-ef1234567890"))
                .thenReturn(Optional.of(sampleDrone));

        DronePutVm changingStatusVm = new DronePutVm(
                sampleDrone.getHomeHubId(),
                null,
                sampleDrone.getMaxPayload(),
                DroneStatus.OFFLINE);

        assertThatThrownBy(() -> droneService.updateDrone("d1b2c3d4-e5f6-7890-abcd-ef1234567890",
                changingStatusVm))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("Cannot update flight parameters of a drone currently in flight")
                .extracting(ex -> ((BadRequestException) ex).getParams().get("registrationNumber"))
                .isEqualTo("VN-UAV-001");

        verify(droneRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("updateDrone throws NotFoundException when new home hub does not exist")
    void updateDrone_nonExistentNewHomeHub_throwsNotFoundException() {
        when(droneRepository.findById("d1b2c3d4-e5f6-7890-abcd-ef1234567890"))
                .thenReturn(Optional.of(sampleDrone));
        when(hubQueryPort.findById("h2b2c3d4-e5f6-7890-abcd-ef1234567890")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> droneService.updateDrone("d1b2c3d4-e5f6-7890-abcd-ef1234567890", samplePutVm))
                .isInstanceOf(NotFoundException.class)
                .hasMessage("Hub / Vertiport is not found")
                .extracting(ex -> ((NotFoundException) ex).getParams().get("id"))
                .isEqualTo("h2b2c3d4-e5f6-7890-abcd-ef1234567890");

        verify(droneRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("deleteDrone sets drone status to RETIRED when drone is available")
    void deleteDrone_existingAvailableDrone_setsStatusToRetired() {
        when(droneRepository.findById("d1b2c3d4-e5f6-7890-abcd-ef1234567890"))
                .thenReturn(Optional.of(sampleDrone));

        droneService.deleteDrone("d1b2c3d4-e5f6-7890-abcd-ef1234567890");

        assertThat(sampleDrone.getStatus()).isEqualTo(DroneStatus.RETIRED);
        verify(droneRepository).save(sampleDrone);
    }

    @Test
    @DisplayName("createDrone throws BadRequestException when owner organization is not active")
    void createDrone_inactiveOwnerOrganization_throwsBadRequestException() {
        OrganizationSummary suspendedOwner = new OrganizationSummary(
                "a1b2c3d4-e5f6-7890-abcd-ef1234567890",
                "Suspended Corp",
                "GP-2026-SUSP",
                "operator",
                "suspended");
        when(droneRepository.existsByRegistrationNumber("VN-UAV-001")).thenReturn(false);
        when(organizationQueryPort.findById("a1b2c3d4-e5f6-7890-abcd-ef1234567890"))
                .thenReturn(Optional.of(suspendedOwner));

        assertThatThrownBy(() -> droneService.createDrone(samplePostVm))
                .isInstanceOf(BadRequestException.class);

        verify(droneRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("createDrone throws BadRequestException when home hub is not active")
    void createDrone_inactiveHomeHub_throwsBadRequestException() {
        HubSummary inactiveHub = new HubSummary(
                "h1b2c3d4-e5f6-7890-abcd-ef1234567890",
                "HUB-SGN-01",
                "Closed Hub",
                "inactive");
        when(droneRepository.existsByRegistrationNumber("VN-UAV-001")).thenReturn(false);
        when(organizationQueryPort.findById("a1b2c3d4-e5f6-7890-abcd-ef1234567890"))
                .thenReturn(Optional.of(sampleOwnerSummary));
        when(hubQueryPort.findById("h1b2c3d4-e5f6-7890-abcd-ef1234567890"))
                .thenReturn(Optional.of(inactiveHub));

        assertThatThrownBy(() -> droneService.createDrone(samplePostVm))
                .isInstanceOf(BadRequestException.class);

        verify(droneRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("deleteDrone throws BadRequestException when drone is currently in flight")
    void deleteDrone_inFlightDrone_throwsBadRequestException() {
        sampleDrone.setStatus(DroneStatus.IN_FLIGHT);
        when(droneRepository.findById("d1b2c3d4-e5f6-7890-abcd-ef1234567890"))
                .thenReturn(Optional.of(sampleDrone));

        assertThatThrownBy(() -> droneService.deleteDrone("d1b2c3d4-e5f6-7890-abcd-ef1234567890"))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("Cannot delete or deactivate a drone currently in flight")
                .extracting(ex -> ((BadRequestException) ex).getParams().get("registrationNumber"))
                .isEqualTo("VN-UAV-001");

        verify(droneRepository, never()).save(any());
    }

    @Test
    @DisplayName("deleteDrone throws NotFoundException when drone ID does not exist")
    void deleteDrone_nonExistentDrone_throwsNotFoundException() {
        when(droneRepository.findById("unknown-id")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> droneService.deleteDrone("unknown-id"))
                .isInstanceOf(NotFoundException.class)
                .hasMessage("Drone is not found")
                .extracting(ex -> ((NotFoundException) ex).getParams().get("id"))
                .isEqualTo("unknown-id");

        verify(droneRepository, never()).save(any());
    }

    @Test
    @DisplayName("Validates ANSI/CTA-2063-A length code, Circular 78 VN IDs, MTOW class, and authority inference")
    void validator_validAndInvalidIdentifiers_enforcesComplianceRules() {
        assertThat(DroneIdentifierComplianceValidator.isCta2063Valid("MFR1C123456789ABC")).isTrue();
        assertThat(DroneIdentifierComplianceValidator.isCta2063Valid("MFR1C12345")).isFalse();
        assertThat(DroneIdentifierComplianceValidator.isCta2063Valid("DJIO512345")).isFalse();

        assertThat(DroneIdentifierComplianceValidator.isVnRegistrationValid("59-C-0001-TN")).isTrue();
        assertThat(DroneIdentifierComplianceValidator.isVnRegistrationValid("80-K-1234-NN")).isTrue();
        assertThat(DroneIdentifierComplianceValidator.isVnRegistrationValid("59-C-0000-TN")).isFalse();
        assertThat(DroneIdentifierComplianceValidator.isVnRegistrationValid("91-C-0001-TN")).isFalse();

        Drone lightCommune = Drone.builder()
                .cta2063SerialNumber(" dj1a512345 ")
                .vnRegistrationId("59-c-0042-tn")
                .mtowKg(1.8)
                .build();
        lightCommune.applyComplianceSpec(
                DroneIdentifierComplianceValidator.validateAndNormalize(lightCommune.toComplianceSpec()));
        assertThat(lightCommune.getCta2063SerialNumber()).isEqualTo("DJ1A512345");
        assertThat(lightCommune.getVnRegistrationId()).isEqualTo("59-C-0042-TN");
        assertThat(lightCommune.getMtowClass()).isEqualTo(MtowClass.LIGHT_250G_2KG);
        assertThat(lightCommune.getRegistrationAuthority()).isEqualTo(RegistrationAuthority.COMMUNE_POLICE);

        Drone a05Heavy = Drone.builder()
                .vnRegistrationId("80-C-0100-TN")
                .mtowKg(28.5)
                .build();
        a05Heavy.applyComplianceSpec(
                DroneIdentifierComplianceValidator.validateAndNormalize(a05Heavy.toComplianceSpec()));
        assertThat(a05Heavy.getMtowClass()).isEqualTo(MtowClass.HEAVY_25KG_150KG);
        assertThat(a05Heavy.getRegistrationAuthority()).isEqualTo(RegistrationAuthority.CUC_A05);

        Drone badCta = Drone.builder().cta2063SerialNumber("DJI19ABC").build();
        assertThatThrownBy(() -> DroneIdentifierComplianceValidator.validateAndNormalize(badCta.toComplianceSpec()))
                .isInstanceOf(BadRequestException.class);

        Drone badVn = Drone.builder().vnRegistrationId("59-C-0000-TN").build();
        assertThatThrownBy(() -> DroneIdentifierComplianceValidator.validateAndNormalize(badVn.toComplianceSpec()))
                .isInstanceOf(BadRequestException.class);

        assertThat(DroneIdentifierComplianceValidator.deriveMtowClass(25.0))
                .isEqualTo(MtowClass.HEAVY_25KG_150KG);
        assertThat(DroneIdentifierComplianceValidator.computeVnRegistrationCompliance(
                "MND-UAV-001", RegistrationAuthority.MND_EXEMPT))
                .isTrue();
    }

    @Test
    @DisplayName("updateDroneStatus updates status directly without downstream enrichment calls")
    void updateDroneStatus_skipsDownstreamEnrichmentCalls() {
        when(droneRepository.findById(sampleDrone.getId())).thenReturn(Optional.of(sampleDrone));
        when(droneRepository.saveAndFlush(sampleDrone)).thenReturn(sampleDrone);
        when(droneMapper.toVm(sampleDrone)).thenReturn(sampleDroneVm);

        DroneVm result = droneService.updateDroneStatus(sampleDrone.getId(), DroneStatus.CHARGING);

        assertThat(result).isNotNull();
        assertThat(sampleDrone.getStatus()).isEqualTo(DroneStatus.CHARGING);
        verify(organizationQueryPort, never()).findById(any());
        verify(hubQueryPort, never()).findById(any());
    }

    @Test
    @DisplayName("updateDroneHub validates changed target hub only and skips organization enrichment")
    void updateDroneHub_validatesChangedHubOnly() {
        HubSummary targetHub = new HubSummary("h2-id", "HUB-02", "Hub 2", "active");
        when(droneRepository.findById(sampleDrone.getId())).thenReturn(Optional.of(sampleDrone));
        when(hubQueryPort.findById("h2-id")).thenReturn(Optional.of(targetHub));
        when(droneRepository.saveAndFlush(sampleDrone)).thenReturn(sampleDrone);
        when(droneMapper.toVm(sampleDrone)).thenReturn(sampleDroneVm);

        DroneVm result = droneService.updateDroneHub(sampleDrone.getId(), "h2-id", "h2-id");

        assertThat(result).isNotNull();
        assertThat(sampleDrone.getHomeHubId()).isEqualTo("h2-id");
        assertThat(sampleDrone.getCurrentHubId()).isEqualTo("h2-id");
        verify(hubQueryPort).findById("h2-id");
        verify(organizationQueryPort, never()).findById(any());
    }
}
