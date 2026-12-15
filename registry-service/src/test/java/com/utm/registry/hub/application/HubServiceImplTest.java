package com.utm.registry.hub.application;

import com.utm.commonlibrary.constants.MessageCode;
import com.utm.commonlibrary.exception.BadRequestException;
import com.utm.commonlibrary.exception.DuplicatedException;
import com.utm.commonlibrary.exception.NotFoundException;
import com.utm.commonlibrary.utils.MessagesUtils;
import com.utm.registry.hub.api.HubDeletionGuard;
import com.utm.registry.hub.api.HubOccupancyProvider;
import com.utm.registry.hub.api.viewmodel.HubListVm;
import com.utm.registry.hub.api.viewmodel.HubOperationalStatusVm;
import com.utm.registry.hub.api.viewmodel.HubPostVm;
import com.utm.registry.hub.api.viewmodel.HubPutVm;
import com.utm.registry.hub.api.viewmodel.HubVm;
import com.utm.registry.hub.api.viewmodel.LocationVm;
import com.utm.registry.hub.domain.model.HubStatus;
import com.utm.registry.hub.domain.model.VertiportClass;
import com.utm.registry.hub.domain.policy.HubGeometryComplianceEvaluator;
import com.utm.registry.hub.infrastructure.mapper.HubMapper;
import com.utm.registry.hub.infrastructure.persistence.entity.Hub;
import com.utm.registry.hub.infrastructure.persistence.entity.Location;
import com.utm.registry.hub.infrastructure.persistence.repository.HubActiveFlightProjectionRepository;
import com.utm.registry.hub.infrastructure.persistence.repository.HubRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SuppressWarnings("unchecked")
@ExtendWith(MockitoExtension.class)
@DisplayName("Unit Tests: HubServiceImpl")
class HubServiceImplTest {

    @Mock
    private HubRepository hubRepository;

    @Mock
    private HubMapper hubMapper;

    @Mock
    private HubActiveFlightProjectionRepository activeFlightProjectionRepository;

    @Mock
    private HubOccupancyProvider hubOccupancyProvider;

    @Mock
    private HubDeletionGuard hubDeletionGuard;

    @InjectMocks
    private HubServiceImpl hubService;

    private Hub testHub;
    private HubVm testHubVm;
    private HubPostVm testPostVm;
    private HubPutVm testPutVm;
    private LocationVm testLocationVm;

    @BeforeEach
    void setUp() {
        testLocationVm = new LocationVm(10.7769, 106.7009);

        testHub = Hub.builder()
                .id("h1b2c3d4-e5f6-7890-abcd-ef1234567890")
                .code("HUB-SGN-01")
                .name("Central Vertiport Hub D1")
                .location(Location.builder().latitude(10.7769).longitude(106.7009).build())
                .altitudeMsl(12.5)
                .airspaceRadius(1500.0)
                .maxSimultaneousDrones(10)
                .status(HubStatus.ACTIVE)
                .build();

        testHubVm = new HubVm(
                "h1b2c3d4-e5f6-7890-abcd-ef1234567890",
                "HUB-SGN-01",
                "Central Vertiport Hub D1",
                testLocationVm,
                12.5,
                1500.0,
                HubStatus.ACTIVE,
                ZonedDateTime.now(),
                ZonedDateTime.now());

        testPostVm = new HubPostVm(
                "HUB-SGN-01",
                "Central Vertiport Hub D1",
                testLocationVm,
                12.5,
                1500.0);

        testPutVm = new HubPutVm(
                "Central Vertiport Hub D1 (Expansion)",
                testLocationVm,
                15.0,
                2000.0,
                HubStatus.MAINTENANCE);
    }

    @Nested
    @DisplayName("Endpoint: POST /api/v1/hubs (Register Hub)")
    class CreateHubTests {

        @Test
        @DisplayName("Should successfully register hub and return Created ViewModel when input is valid")
        void createHub_validInput_savesAndReturnsCreatedVm() {
            when(hubRepository.existsByCode("HUB-SGN-01")).thenReturn(false);
            when(hubMapper.toEntity(testPostVm)).thenReturn(testHub);
            when(hubRepository.saveAndFlush(any(Hub.class))).thenReturn(testHub);
            when(hubMapper.toVm(testHub)).thenReturn(testHubVm);

            HubVm result = hubService.createHub(testPostVm);

            assertThat(result).isNotNull();
            assertThat(result.id()).isEqualTo("h1b2c3d4-e5f6-7890-abcd-ef1234567890");
            assertThat(result.code()).isEqualTo("HUB-SGN-01");
            assertThat(result.name()).isEqualTo("Central Vertiport Hub D1");
            assertThat(result.altitudeMsl()).isEqualTo(12.5);
            assertThat(result.airspaceRadius()).isEqualTo(1500.0);
            assertThat(result.status()).isEqualTo(HubStatus.ACTIVE);
            assertThat(result.location().latitude()).isEqualTo(10.7769);
            assertThat(result.location().longitude()).isEqualTo(106.7009);

            verify(hubRepository).existsByCode("HUB-SGN-01");
            verify(hubRepository).saveAndFlush(testHub);
            verify(hubMapper).toVm(testHub);
        }

        @Test
        @DisplayName("Should throw DuplicatedException when hub code already exists")
        void createHub_duplicateCode_throwsDuplicatedException() {
            when(hubRepository.existsByCode("HUB-SGN-01")).thenReturn(true);

            assertThatThrownBy(() -> hubService.createHub(testPostVm))
                    .isInstanceOf(DuplicatedException.class)
                    .hasMessage(MessagesUtils.getCleanMessage(MessageCode.HUB_CODE_ALREADY_EXISTED))
                    .extracting(ex -> ((DuplicatedException) ex).getParams().get("code"))
                    .isEqualTo("HUB-SGN-01");

            verify(hubRepository).existsByCode("HUB-SGN-01");
            verify(hubRepository, never()).saveAndFlush(any());
        }

        @Test
        @DisplayName("Should auto-generate hub code when code is null or blank in input payload")
        void createHub_nullOrBlankCode_autoGeneratesHubCode() {
            HubPostVm postVmWithoutCode = new HubPostVm(
                    null,
                    "Central Vertiport Hub D1",
                    testLocationVm,
                    12.5,
                    1500.0);

            when(hubRepository.existsByCode(anyString())).thenReturn(false);
            when(hubMapper.toEntity(postVmWithoutCode)).thenReturn(testHub);
            when(hubRepository.saveAndFlush(any(Hub.class))).thenReturn(testHub);
            when(hubMapper.toVm(testHub)).thenReturn(testHubVm);

            HubVm result = hubService.createHub(postVmWithoutCode);

            assertThat(result).isNotNull();
            ArgumentCaptor<Hub> hubCaptor = ArgumentCaptor.forClass(Hub.class);
            verify(hubRepository).saveAndFlush(hubCaptor.capture());
            assertThat(hubCaptor.getValue().getCode()).startsWith("HUB-").hasSize(8);
        }

        @Test
        @DisplayName("Should throw BadRequestException when airspaceFloor is greater than or equal to airspaceCeiling")
        void createHub_invalidAirspaceBounds_throwsBadRequestException() {
            HubPostVm invalidBoundsVm = new HubPostVm(
                    "HUB-SGN-02",
                    "Invalid Bounds Hub",
                    testLocationVm,
                    12.5,
                    1500.0,
                    10,
                    150.0,
                    120.0);
            Hub invalidHub = Hub.builder()
                    .code("HUB-SGN-02")
                    .name("Invalid Bounds Hub")
                    .location(Location.builder().latitude(10.7769).longitude(106.7009).build())
                    .altitudeMsl(12.5)
                    .airspaceRadius(1500.0)
                    .airspaceFloor(150.0)
                    .airspaceCeiling(120.0)
                    .build();

            when(hubRepository.existsByCode("HUB-SGN-02")).thenReturn(false);
            when(hubMapper.toEntity(invalidBoundsVm)).thenReturn(invalidHub);

            assertThatThrownBy(() -> hubService.createHub(invalidBoundsVm))
                    .isInstanceOf(BadRequestException.class);

            verify(hubRepository, never()).saveAndFlush(any());
        }
    }

    @Nested
    @DisplayName("Endpoint: GET /api/v1/hubs (List Hubs)")
    class GetHubsTests {

        @Test
        @DisplayName("Should return paginated HubListVm with filtered items and total count")
        void getHubs_withFilterAndPagination_returnsListVm() {
            Page<Hub> mockPage = new PageImpl<>(List.of(testHub));
            when(hubRepository.findAll(any(Specification.class), any(Pageable.class))).thenReturn(mockPage);
            when(hubMapper.toVmList(List.of(testHub))).thenReturn(List.of(testHubVm));

            HubListVm result = hubService.getHubs("SGN", HubStatus.ACTIVE, 20, 0);

            assertThat(result).isNotNull();
            assertThat(result.total()).isEqualTo(1L);
            assertThat(result.items()).hasSize(1);
            assertThat(result.items().getFirst().id()).isEqualTo("h1b2c3d4-e5f6-7890-abcd-ef1234567890");
            assertThat(result.items().getFirst().code()).isEqualTo("HUB-SGN-01");
            assertThat(result.items().getFirst().name()).isEqualTo("Central Vertiport Hub D1");

            verify(hubRepository).findAll(any(Specification.class), any(Pageable.class));
            verify(hubMapper).toVmList(List.of(testHub));
        }

        @Test
        @DisplayName("Should return empty list when no hubs match criteria")
        void getHubs_noMatch_returnsEmptyListVm() {
            Page<Hub> emptyPage = new PageImpl<>(List.of());
            when(hubRepository.findAll(any(Specification.class), any(Pageable.class))).thenReturn(emptyPage);
            when(hubMapper.toVmList(List.of())).thenReturn(List.of());

            HubListVm result = hubService.getHubs("Unknown", null, 10, 0);

            assertThat(result).isNotNull();
            assertThat(result.total()).isZero();
            assertThat(result.items()).isEmpty();
        }

        @Test
        @DisplayName("Should return unpaged result when limit is less than or equal to zero")
        void getHubs_limitLessThanOrEqualToZero_returnsAllUnpaged() {
            when(hubRepository.findAll(any(Specification.class), any(Sort.class))).thenReturn(List.of(testHub));
            when(hubMapper.toVmList(List.of(testHub))).thenReturn(List.of(testHubVm));

            HubListVm result = hubService.getHubs(null, null, 0, 0);

            assertThat(result).isNotNull();
            assertThat(result.total()).isEqualTo(1L);
            assertThat(result.items()).hasSize(1);
            assertThat(result.items().getFirst().code()).isEqualTo("HUB-SGN-01");

            verify(hubRepository).findAll(any(Specification.class), any(Sort.class));
            verify(hubMapper).toVmList(List.of(testHub));
        }
    }

    @Nested
    @DisplayName("Endpoint: GET /api/v1/hubs/{id} & Operational Status")
    class GetHubByIdTests {

        @Test
        @DisplayName("Should return HubVm when hub exists")
        void getHubById_existingId_returnsHubVm() {
            when(hubRepository.findById("h1b2c3d4-e5f6-7890-abcd-ef1234567890"))
                    .thenReturn(Optional.of(testHub));
            when(hubMapper.toVm(testHub)).thenReturn(testHubVm);

            HubVm result = hubService.getHubById("h1b2c3d4-e5f6-7890-abcd-ef1234567890");

            assertThat(result).isNotNull();
            assertThat(result.id()).isEqualTo("h1b2c3d4-e5f6-7890-abcd-ef1234567890");
            assertThat(result.code()).isEqualTo("HUB-SGN-01");
            assertThat(result.name()).isEqualTo("Central Vertiport Hub D1");
            assertThat(result.altitudeMsl()).isEqualTo(12.5);
            assertThat(result.airspaceRadius()).isEqualTo(1500.0);
            assertThat(result.status()).isEqualTo(HubStatus.ACTIVE);

            verify(hubRepository).findById("h1b2c3d4-e5f6-7890-abcd-ef1234567890");
            verify(hubMapper).toVm(testHub);
        }

        @Test
        @DisplayName("Should throw NotFoundException when hub ID does not exist")
        void getHubById_nonExistentId_throwsNotFoundException() {
            when(hubRepository.findById("non-existent-id")).thenReturn(Optional.empty());

            assertThatThrownBy(() -> hubService.getHubById("non-existent-id"))
                    .isInstanceOf(NotFoundException.class)
                    .hasMessage(MessagesUtils.getCleanMessage(MessageCode.HUB_NOT_FOUND))
                    .extracting(ex -> ((NotFoundException) ex).getParams().get("id"))
                    .isEqualTo("non-existent-id");

            verify(hubRepository).findById("non-existent-id");
            verify(hubMapper, never()).toVm(any());
        }

        @Test
        @DisplayName("getHubOperationalStatus resolves stationed drone occupancy via in-process HubOccupancyProvider")
        void getHubOperationalStatus_queriesInProcessOccupancyProvider() {
            when(hubRepository.findById("h1b2c3d4-e5f6-7890-abcd-ef1234567890"))
                    .thenReturn(Optional.of(testHub));
            when(hubOccupancyProvider.countStationedDronesAtHub("h1b2c3d4-e5f6-7890-abcd-ef1234567890"))
                    .thenReturn(4);
            when(activeFlightProjectionRepository.countActiveFlightsAtHub("h1b2c3d4-e5f6-7890-abcd-ef1234567890"))
                    .thenReturn(2);

            HubOperationalStatusVm status = hubService.getHubOperationalStatus(
                    "h1b2c3d4-e5f6-7890-abcd-ef1234567890");

            assertThat(status.id()).isEqualTo("h1b2c3d4-e5f6-7890-abcd-ef1234567890");
            assertThat(status.stationedDronesCount()).isEqualTo(4);
            assertThat(status.activeFlightsCount()).isEqualTo(2);
            assertThat(status.availableCapacity()).isEqualTo(6);
            assertThat(status.utilizationPct()).isEqualTo(40.0);
            verify(hubOccupancyProvider).countStationedDronesAtHub("h1b2c3d4-e5f6-7890-abcd-ef1234567890");
        }
    }

    @Nested
    @DisplayName("Endpoint: PUT /api/v1/hubs/{id} (Update Hub)")
    class UpdateHubTests {

        @Test
        @DisplayName("Should update allowed mutable fields and return updated HubVm")
        void updateHub_existingIdAndValidInput_updatesAndReturnsVm() {
            Hub updatedHub = Hub.builder()
                    .id("h1b2c3d4-e5f6-7890-abcd-ef1234567890")
                    .code("HUB-SGN-01")
                    .name("Central Vertiport Hub D1 (Expansion)")
                    .location(Location.builder().latitude(10.7769).longitude(106.7009).build())
                    .altitudeMsl(15.0)
                    .airspaceRadius(2000.0)
                    .status(HubStatus.MAINTENANCE)
                    .build();

            HubVm updatedHubVm = new HubVm(
                    "h1b2c3d4-e5f6-7890-abcd-ef1234567890",
                    "HUB-SGN-01",
                    "Central Vertiport Hub D1 (Expansion)",
                    testLocationVm,
                    15.0,
                    2000.0,
                    HubStatus.MAINTENANCE,
                    ZonedDateTime.now(),
                    ZonedDateTime.now());

            when(hubRepository.findById("h1b2c3d4-e5f6-7890-abcd-ef1234567890"))
                    .thenReturn(Optional.of(testHub));
            doAnswer(invocation -> {
                testHub.setName(testPutVm.name());
                testHub.setAltitudeMsl(testPutVm.altitudeMsl());
                testHub.setAirspaceRadius(testPutVm.airspaceRadius());
                testHub.setStatus(testPutVm.status());
                return null;
            }).when(hubMapper).updateEntityFromPutVm(testHub, testPutVm);

            when(hubRepository.saveAndFlush(testHub)).thenReturn(updatedHub);
            when(hubMapper.toVm(updatedHub)).thenReturn(updatedHubVm);

            HubVm result = hubService.updateHub("h1b2c3d4-e5f6-7890-abcd-ef1234567890", testPutVm);

            assertThat(result).isNotNull();
            assertThat(result.id()).isEqualTo("h1b2c3d4-e5f6-7890-abcd-ef1234567890");
            assertThat(result.name()).isEqualTo("Central Vertiport Hub D1 (Expansion)");
            assertThat(result.altitudeMsl()).isEqualTo(15.0);
            assertThat(result.airspaceRadius()).isEqualTo(2000.0);
            assertThat(result.status()).isEqualTo(HubStatus.MAINTENANCE);

            verify(hubRepository).findById("h1b2c3d4-e5f6-7890-abcd-ef1234567890");
            verify(hubMapper).updateEntityFromPutVm(testHub, testPutVm);
            verify(hubRepository).saveAndFlush(testHub);
        }

        @Test
        @DisplayName("Should throw BadRequestException when updating active hub to INACTIVE while active flights exist")
        void updateHub_settingInactiveWithActiveFlights_throwsBadRequestException() {
            HubPutVm deactivatePutVm = new HubPutVm(
                    "Central Vertiport Hub D1",
                    testLocationVm,
                    15.0,
                    2000.0,
                    HubStatus.INACTIVE);
            when(hubRepository.findById("h1b2c3d4-e5f6-7890-abcd-ef1234567890"))
                    .thenReturn(Optional.of(testHub));
            when(activeFlightProjectionRepository.hasActiveFlightsAtHub("h1b2c3d4-e5f6-7890-abcd-ef1234567890"))
                    .thenReturn(true);

            assertThatThrownBy(() -> hubService.updateHub("h1b2c3d4-e5f6-7890-abcd-ef1234567890", deactivatePutVm))
                    .isInstanceOf(BadRequestException.class);

            verify(hubRepository, never()).saveAndFlush(any());
        }

        @Test
        @DisplayName("Should throw BadRequestException when updating active hub to MAINTENANCE while active flights exist")
        void updateHub_settingMaintenanceWithActiveFlights_throwsBadRequestException() {
            HubPutVm maintenancePutVm = new HubPutVm(
                    "Central Vertiport Hub D1",
                    testLocationVm,
                    15.0,
                    2000.0,
                    HubStatus.MAINTENANCE);
            when(hubRepository.findById("h1b2c3d4-e5f6-7890-abcd-ef1234567890"))
                    .thenReturn(Optional.of(testHub));
            when(activeFlightProjectionRepository.hasActiveFlightsAtHub("h1b2c3d4-e5f6-7890-abcd-ef1234567890"))
                    .thenReturn(true);

            assertThatThrownBy(() -> hubService.updateHub("h1b2c3d4-e5f6-7890-abcd-ef1234567890", maintenancePutVm))
                    .isInstanceOf(BadRequestException.class)
                    .hasMessage(MessagesUtils.getCleanMessage(MessageCode.HUB_HAS_ACTIVE_FLIGHTS));

            verify(hubRepository, never()).saveAndFlush(any());
        }

        @Test
        @DisplayName("Should throw BadRequestException when partial update makes floor >= existing ceiling")
        void updateHub_floorExceedsExistingCeiling_throwsBadRequestException() {
            testHub.setAirspaceFloor(0.0);
            testHub.setAirspaceCeiling(120.0);
            HubPutVm invalidPartialPutVm = new HubPutVm(
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    150.0,
                    null);
            when(hubRepository.findById("h1b2c3d4-e5f6-7890-abcd-ef1234567890"))
                    .thenReturn(Optional.of(testHub));

            assertThatThrownBy(() -> hubService.updateHub("h1b2c3d4-e5f6-7890-abcd-ef1234567890", invalidPartialPutVm))
                    .isInstanceOf(BadRequestException.class)
                    .hasMessage(MessagesUtils.getCleanMessage(MessageCode.INVALID_AIRSPACE_BOUNDS));

            verify(hubRepository, never()).saveAndFlush(any());
        }

        @Test
        @DisplayName("Should throw NotFoundException when updating non-existent hub")
        void updateHub_nonExistentId_throwsNotFoundException() {
            when(hubRepository.findById("non-existent-id")).thenReturn(Optional.empty());

            assertThatThrownBy(() -> hubService.updateHub("non-existent-id", testPutVm))
                    .isInstanceOf(NotFoundException.class)
                    .hasMessage(MessagesUtils.getCleanMessage(MessageCode.HUB_NOT_FOUND))
                    .extracting(ex -> ((NotFoundException) ex).getParams().get("id"))
                    .isEqualTo("non-existent-id");

            verify(hubRepository).findById("non-existent-id");
            verify(hubRepository, never()).saveAndFlush(any());
        }
    }

    @Nested
    @DisplayName("Endpoint: DELETE /api/v1/hubs/{id} (Deactivate Hub)")
    class DeactivateHubTests {

        @Test
        @DisplayName("Should successfully deactivate hub by setting status to INACTIVE")
        void deactivateHub_validId_setsStatusInactiveAndSaves() {
            when(hubRepository.findById("h1b2c3d4-e5f6-7890-abcd-ef1234567890"))
                    .thenReturn(Optional.of(testHub));
            when(activeFlightProjectionRepository.hasActiveFlightsAtHub("h1b2c3d4-e5f6-7890-abcd-ef1234567890"))
                    .thenReturn(false);
            when(hubDeletionGuard.hasActiveDronesAtHub("h1b2c3d4-e5f6-7890-abcd-ef1234567890"))
                    .thenReturn(false);
            when(hubRepository.save(any(Hub.class))).thenReturn(testHub);

            hubService.deactivateHub("h1b2c3d4-e5f6-7890-abcd-ef1234567890");

            assertThat(testHub.getStatus()).isEqualTo(HubStatus.INACTIVE);

            verify(hubRepository).findById("h1b2c3d4-e5f6-7890-abcd-ef1234567890");
            verify(activeFlightProjectionRepository).hasActiveFlightsAtHub("h1b2c3d4-e5f6-7890-abcd-ef1234567890");
            verify(hubDeletionGuard).hasActiveDronesAtHub("h1b2c3d4-e5f6-7890-abcd-ef1234567890");
            verify(hubRepository).save(testHub);
        }

        @Test
        @DisplayName("Should throw BadRequestException when HubDeletionGuard reports active in-flight drones at hub")
        void deactivateHub_activeDronesAtHub_throwsBadRequestException() {
            when(hubRepository.findById("h1b2c3d4-e5f6-7890-abcd-ef1234567890"))
                    .thenReturn(Optional.of(testHub));
            when(activeFlightProjectionRepository.hasActiveFlightsAtHub("h1b2c3d4-e5f6-7890-abcd-ef1234567890"))
                    .thenReturn(false);
            when(hubDeletionGuard.hasActiveDronesAtHub("h1b2c3d4-e5f6-7890-abcd-ef1234567890"))
                    .thenReturn(true);

            assertThatThrownBy(() -> hubService.deactivateHub("h1b2c3d4-e5f6-7890-abcd-ef1234567890"))
                    .isInstanceOf(BadRequestException.class)
                    .hasMessage(MessagesUtils.getCleanMessage(MessageCode.HUB_HAS_ACTIVE_FLIGHTS));

            verify(hubRepository, never()).save(any());
        }

        @Test
        @DisplayName("Should throw NotFoundException when deactivating non-existent hub")
        void deactivateHub_nonExistentId_throwsNotFoundException() {
            when(hubRepository.findById("non-existent-id")).thenReturn(Optional.empty());

            assertThatThrownBy(() -> hubService.deactivateHub("non-existent-id"))
                    .isInstanceOf(NotFoundException.class)
                    .hasMessage(MessagesUtils.getCleanMessage(MessageCode.HUB_NOT_FOUND))
                    .extracting(ex -> ((NotFoundException) ex).getParams().get("id"))
                    .isEqualTo("non-existent-id");

            verify(hubRepository).findById("non-existent-id");
            verify(hubRepository, never()).save(any());
        }
    }

    @Nested
    @DisplayName("Vertiport Geometry & Safety Compliance (FAA AC 150/5390-2D / EB 105A)")
    class VertiportGeometryTests {

        @Test
        @DisplayName("Should return null compliance when neither controlling D nor RD is supplied")
        void evaluate_noDimensionSupplied_returnsNullCompliance() {
            Hub hub = Hub.builder()
                    .code("HUB-EMPTY")
                    .name("Minimal Hub")
                    .vertiportClass(VertiportClass.CARGO_UAS)
                    .build();

            var eval = HubGeometryComplianceEvaluator.evaluate(hub.toGeometrySpec());

            assertThat(eval.compliant()).isNull();
            assertThat(eval.violations()).isEmpty();
        }

        @Test
        @DisplayName("Should pass evaluation for compliant eVTOL Vertiport geometry")
        void evaluate_compliantEvtolVertiport_returnsTrueAndNoViolations() {
            Hub hub = Hub.builder()
                    .code("HUB-EVTOL")
                    .name("eVTOL Vertiport")
                    .vertiportClass(VertiportClass.EVTOL_VERTIPORT)
                    .controllingDimensionDM(15.0)
                    .propulsionDimensionRdM(12.0)
                    .tlofDiameterM(13.0)
                    .fatoDiameterM(25.0)
                    .safetyAreaWidthM(8.0)
                    .dcaRadiusM(25.0)
                    .approachBearingDeg(90.0)
                    .departureBearingDeg(270.0)
                    .surfaceSlopePct(1.5)
                    .windConeInstalled(true)
                    .build();

            HubGeometryComplianceEvaluator.validateInputs(hub.toGeometrySpec());
            var eval = HubGeometryComplianceEvaluator.evaluate(hub.toGeometrySpec());

            assertThat(eval.compliant()).isTrue();
            assertThat(eval.violations()).isEmpty();
        }

        @Test
        @DisplayName("Should flag violations for narrow TLOF/FATO/SA, tight DCA, steep slope, and missing wind cone")
        void evaluate_nonCompliantTransportVertiport_returnsDetailedViolations() {
            Hub hub = Hub.builder()
                    .code("HUB-BAD")
                    .name("Non-Compliant Transport Vertiport")
                    .vertiportClass(VertiportClass.TRANSPORT)
                    .controllingDimensionDM(20.0)
                    .tlofDiameterM(14.0)
                    .fatoDiameterM(26.0)
                    .safetyAreaWidthM(6.0)
                    .dcaRadiusM(18.0)
                    .surfaceSlopePct(2.8)
                    .windConeInstalled(false)
                    .build();

            var eval = HubGeometryComplianceEvaluator.evaluate(hub.toGeometrySpec());

            assertThat(eval.compliant()).isFalse();
            assertThat(eval.violations()).hasSizeGreaterThanOrEqualTo(6);
            assertThat(eval.violations()).anyMatch(v -> v.contains("TLOF"));
            assertThat(eval.violations()).anyMatch(v -> v.contains("FATO"));
            assertThat(eval.violations()).anyMatch(v -> v.contains("Safety area"));
            assertThat(eval.violations()).anyMatch(v -> v.contains("Downwash caution"));
            assertThat(eval.violations()).anyMatch(v -> v.contains("slope"));
            assertThat(eval.violations()).anyMatch(v -> v.contains("Wind cone"));
        }

        @Test
        @DisplayName("Should reject out-of-range approach bearing with BadRequestException on createHub")
        void createHub_invalidBearing_throwsBadRequestException() {
            HubPostVm badPostVm = new HubPostVm(
                    "HUB-BEARING",
                    "Bad Bearing Hub",
                    null,
                    testLocationVm,
                    12.0,
                    1200.0,
                    10,
                    0.0,
                    150.0,
                    "Asia/Ho_Chi_Minh",
                    null,
                    null,
                    VertiportClass.CARGO_UAS,
                    10.0,
                    8.0,
                    10.0,
                    18.0,
                    4.0,
                    15.0,
                    360.0,
                    180.0,
                    1.0,
                    null,
                    false,
                    true);
            Hub mapped = Hub.builder()
                    .code("HUB-BEARING")
                    .name("Bad Bearing Hub")
                    .location(Location.builder().latitude(10.77).longitude(106.70).build())
                    .altitudeMsl(12.0)
                    .airspaceRadius(1200.0)
                    .airspaceFloor(0.0)
                    .airspaceCeiling(150.0)
                    .vertiportClass(VertiportClass.CARGO_UAS)
                    .controllingDimensionDM(10.0)
                    .approachBearingDeg(360.0)
                    .build();

            when(hubRepository.existsByCode("HUB-BEARING")).thenReturn(false);
            when(hubMapper.toEntity(badPostVm)).thenReturn(mapped);

            assertThatThrownBy(() -> hubService.createHub(badPostVm))
                    .isInstanceOf(BadRequestException.class);
            verify(hubRepository, never()).saveAndFlush(any());
        }

        @Test
        @DisplayName("Should flag EMI hazard and insufficient angular bearing separation (< 90 deg) in evaluator")
        void evaluate_emiHazardAndNarrowBearingSeparation_addsViolations() {
            Hub hub = Hub.builder()
                    .code("HUB-EMI-BRG")
                    .name("Hazard Bearing Hub")
                    .vertiportClass(VertiportClass.EVTOL_VERTIPORT)
                    .controllingDimensionDM(15.0)
                    .propulsionDimensionRdM(12.0)
                    .tlofDiameterM(13.0)
                    .fatoDiameterM(25.0)
                    .safetyAreaWidthM(8.0)
                    .dcaRadiusM(25.0)
                    .approachBearingDeg(90.0)
                    .departureBearingDeg(120.0)
                    .surfaceSlopePct(1.0)
                    .emiHazardPresent(true)
                    .windConeInstalled(true)
                    .build();

            var eval = HubGeometryComplianceEvaluator.evaluate(hub.toGeometrySpec());

            assertThat(eval.compliant()).isFalse();
            assertThat(eval.violations()).anyMatch(v -> v.contains("EMI hazard"));
            assertThat(eval.violations()).anyMatch(v -> v.contains("bearings separation"));
        }
    }
}
