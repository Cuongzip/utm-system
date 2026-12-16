package com.utm.registry.airspace.application;

import com.utm.registry.airspace.infrastructure.mapper.AirspaceZoneMapper;
import com.utm.registry.airspace.infrastructure.persistence.entity.AirspaceZone;
import com.utm.registry.airspace.domain.model.AirspaceZoneAuthority;
import com.utm.registry.airspace.domain.model.GeoJsonPolygon;
import com.utm.registry.airspace.domain.model.AirspaceAuthorityPurpose;
import com.utm.registry.airspace.domain.model.AirspaceReason;
import com.utm.registry.airspace.domain.model.AirspaceRestriction;
import com.utm.registry.airspace.domain.model.AirspaceZoneStatus;
import com.utm.registry.airspace.domain.model.AirspaceZoneType;
import com.utm.registry.airspace.domain.model.VerticalReferenceType;
import com.utm.registry.airspace.infrastructure.persistence.repository.AirspaceZoneRepository;
import com.utm.registry.hub.api.HubQueryPort;
import com.utm.registry.airspace.infrastructure.redis.OpenaipFeedReader;
import com.utm.registry.airspace.api.viewmodel.client.OpenaipFeedClientVm.OpenaipAirspaceItemVm;
import com.utm.contracts.common.DegradedData;
import com.utm.registry.airspace.api.viewmodel.check.AirspaceCheckBatchResultVm;
import com.utm.registry.airspace.api.viewmodel.check.AirspaceCheckBatchVm;
import com.utm.registry.airspace.api.viewmodel.check.AirspaceCheckPathResultVm;
import com.utm.registry.airspace.api.viewmodel.check.AirspaceCheckPathVm;
import com.utm.registry.airspace.api.viewmodel.check.AirspaceCheckPointVm;
import com.utm.registry.airspace.api.viewmodel.check.AirspaceCheckResultVm;
import com.utm.registry.airspace.api.viewmodel.check.AirspaceCheckVm;
import com.utm.registry.airspace.api.viewmodel.zone.AirspaceZoneAuthorityVm;
import com.utm.registry.airspace.api.viewmodel.zone.AirspaceZoneListVm;
import com.utm.registry.airspace.api.viewmodel.zone.AirspaceZonePostVm;
import com.utm.registry.airspace.api.viewmodel.zone.AirspaceZonePutVm;
import com.utm.registry.airspace.api.viewmodel.zone.AirspaceZoneVm;
import com.utm.registry.airspace.api.viewmodel.zone.GeoJsonPolygonVm;
import com.utm.contracts.exception.BadRequestException;
import com.utm.contracts.exception.DuplicatedException;
import com.utm.contracts.exception.NotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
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
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@SuppressWarnings("unchecked")
@ExtendWith(MockitoExtension.class)
@DisplayName("Unit Tests: AirspaceServiceImpl (Based on docs/api/04-airspace.md)")
class AirspaceServiceImplTest {

    @Mock
    private AirspaceZoneRepository airspaceZoneRepository;

    @Mock
    private AirspaceZoneMapper airspaceZoneMapper;

    @Mock
    private SpatialCalculationService spatialCalculationService;

    @Mock
    private HubQueryPort hubQueryPort;

    @Mock
    private OpenaipFeedReader openaipFeedReader;

    private AirspaceServiceImpl airspaceService;

    private AirspaceZone testZone;
    private AirspaceZoneVm testZoneVm;
    private AirspaceZonePostVm testPostVm;
    private AirspaceZonePutVm testPutVm;
    private GeoJsonPolygonVm testPolygon;

    @BeforeEach
    void setUp() {
        airspaceService = AirspaceServiceTestAssembler.assemble(
                airspaceZoneRepository,
                airspaceZoneMapper,
                spatialCalculationService,
                hubQueryPort,
                openaipFeedReader);

        testPolygon = new GeoJsonPolygonVm(
                "Polygon",
                List.of(List.of(
                        List.of(106.69, 10.77),
                        List.of(106.70, 10.77),
                        List.of(106.70, 10.78),
                        List.of(106.69, 10.78),
                        List.of(106.69, 10.77))));

        testZone = AirspaceZone.builder()
                .id("z1b2c3d4-e5f6-7890-abcd-ef1234567890")
                .code("ASZ-X1Y2")
                .hubId("h1b2c3d4-e5f6-7890-abcd-ef1234567890")
                .name("Independence Palace No-Fly Zone")
                .zoneType(AirspaceZoneType.NO_FLY_ZONE)
                .altitudeCeiling(120.0)
                .geometry(new GeoJsonPolygon("Polygon", testPolygon.coordinates()))
                .status(AirspaceZoneStatus.ACTIVE)
                .description("Critical national security protection zone")
                .build();

        testZoneVm = new AirspaceZoneVm(
                "z1b2c3d4-e5f6-7890-abcd-ef1234567890",
                "ASZ-X1Y2",
                "h1b2c3d4-e5f6-7890-abcd-ef1234567890",
                "Independence Palace No-Fly Zone",
                AirspaceZoneType.NO_FLY_ZONE,
                120.0,
                testPolygon,
                AirspaceZoneStatus.ACTIVE,
                "Critical national security protection zone",
                ZonedDateTime.now(),
                "admin",
                ZonedDateTime.now(),
                "admin");

        testPostVm = new AirspaceZonePostVm(
                "Independence Palace No-Fly Zone",
                "ASZ-X1Y2",
                "h1b2c3d4-e5f6-7890-abcd-ef1234567890",
                AirspaceZoneType.NO_FLY_ZONE,
                testPolygon,
                120.0,
                AirspaceZoneStatus.ACTIVE,
                "Critical national security protection zone");

        testPutVm = new AirspaceZonePutVm(
                "Independence Palace No-Fly Zone (Expansion)",
                "h1b2c3d4-e5f6-7890-abcd-ef1234567890",
                AirspaceZoneType.NO_FLY_ZONE,
                150.0,
                testPolygon,
                AirspaceZoneStatus.ACTIVE,
                "Expanded security perimeter for summit");
    }

    @Nested
    @DisplayName("Endpoint: POST /api/v1/airspace/check-batch (Batch Point Check)")
    class CheckPointsBatchTests {

        @Test
        @DisplayName("Returns empty results list without loading zones when batch is empty")
        void checkPointsBatch_emptyList_returnsEmptyResults() {
            AirspaceCheckBatchResultVm result = airspaceService.checkPointsBatch(new AirspaceCheckBatchVm(List.of()));

            assertThat(result.results()).isEmpty();
            verifyNoInteractions(airspaceZoneRepository);
        }

        @Test
        @DisplayName("Evaluates mixed points in exact input order matching checkPoint with a single snapshot load")
        void checkPointsBatch_mixedPoints_preservesOrderAndLoadsSnapshotOnce() {
            when(airspaceZoneRepository.findByStatus(AirspaceZoneStatus.ACTIVE)).thenReturn(List.of(testZone));
            when(airspaceZoneMapper.toVmList(List.of(testZone))).thenReturn(List.of(testZoneVm));
            when(spatialCalculationService.isPointInPolygon(10.775, 106.695, testPolygon)).thenReturn(true);
            when(spatialCalculationService.isPointInPolygon(10.790, 106.720, testPolygon)).thenReturn(false);

            AirspaceCheckVm inside = new AirspaceCheckVm(10.775, 106.695, 50.0);
            AirspaceCheckVm outside = new AirspaceCheckVm(10.790, 106.720, 50.0);
            AirspaceCheckVm aboveCeiling = new AirspaceCheckVm(10.775, 106.695, 200.0);

            AirspaceCheckBatchResultVm batch = airspaceService.checkPointsBatch(
                    new AirspaceCheckBatchVm(List.of(inside, outside, aboveCeiling)));

            assertThat(batch.results()).hasSize(3);
            assertThat(batch.results().get(0)).isEqualTo(airspaceService.checkPoint(inside));
            assertThat(batch.results().get(1)).isEqualTo(airspaceService.checkPoint(outside));
            assertThat(batch.results().get(2)).isEqualTo(airspaceService.checkPoint(aboveCeiling));
            assertThat(batch.results().get(0).safe()).isFalse();
            assertThat(batch.results().get(1).safe()).isTrue();
            assertThat(batch.results().get(2).safe()).isTrue();
            verify(airspaceZoneRepository, times(1)).findByStatus(AirspaceZoneStatus.ACTIVE);
        }
    }

    @Nested
    @DisplayName("Endpoint: POST /api/v1/airspace/check (Point Check)")
    class CheckPointTests {

        @Test
        @DisplayName("Should return safe true when coordinate is outside all active zones")
        void checkPoint_outsideAllZones_returnsSafeTrue() {
            AirspaceCheckVm checkVm = new AirspaceCheckVm(10.7900, 106.7200, 50.0);
            when(airspaceZoneRepository.findByStatus(AirspaceZoneStatus.ACTIVE)).thenReturn(List.of(testZone));
            when(airspaceZoneMapper.toVmList(List.of(testZone))).thenReturn(List.of(testZoneVm));
            when(spatialCalculationService.isPointInPolygon(10.7900, 106.7200, testPolygon)).thenReturn(false);

            AirspaceCheckResultVm result = airspaceService.checkPoint(checkVm);

            assertThat(result).isNotNull();
            assertThat(result.safe()).isTrue();
            assertThat(result.violations()).isEmpty();

            verify(airspaceZoneRepository).findByStatus(AirspaceZoneStatus.ACTIVE);
            verify(spatialCalculationService).isPointInPolygon(10.7900, 106.7200, testPolygon);
        }

        @Test
        @DisplayName("Should return safe false with violation when coordinate falls inside No-Fly Zone")
        void checkPoint_insideNoFlyZone_returnsSafeFalseWithViolation() {
            AirspaceCheckVm checkVm = new AirspaceCheckVm(10.7750, 106.6950, 50.0);
            when(airspaceZoneRepository.findByStatus(AirspaceZoneStatus.ACTIVE)).thenReturn(List.of(testZone));
            when(airspaceZoneMapper.toVmList(List.of(testZone))).thenReturn(List.of(testZoneVm));
            when(spatialCalculationService.isPointInPolygon(10.7750, 106.6950, testPolygon)).thenReturn(true);

            AirspaceCheckResultVm result = airspaceService.checkPoint(checkVm);

            assertThat(result).isNotNull();
            assertThat(result.safe()).isFalse();
            assertThat(result.violations()).hasSize(1);
            assertThat(result.violations().getFirst().zoneId()).isEqualTo("z1b2c3d4-e5f6-7890-abcd-ef1234567890");
            assertThat(result.violations().getFirst().name()).isEqualTo("Independence Palace No-Fly Zone");
            assertThat(result.violations().getFirst().zoneType()).isEqualTo("no_fly_zone");
            assertThat(result.violations().getFirst().reason()).contains("forbidden airspace");
        }

        @Test
        @DisplayName("Should return safe false with violation when coordinate falls inside Restricted Zone")
        void checkPoint_insideRestrictedZone_returnsSafeFalseWithViolation() {
            AirspaceCheckVm checkVm = new AirspaceCheckVm(10.7750, 106.6950, 50.0);
            testZone.setZoneType(AirspaceZoneType.RESTRICTED);
            when(airspaceZoneRepository.findByStatus(AirspaceZoneStatus.ACTIVE)).thenReturn(List.of(testZone));
            when(airspaceZoneMapper.toVmList(List.of(testZone))).thenReturn(List.of(testZoneVm));
            when(spatialCalculationService.isPointInPolygon(10.7750, 106.6950, testPolygon)).thenReturn(true);

            AirspaceCheckResultVm result = airspaceService.checkPoint(checkVm);

            assertThat(result).isNotNull();
            assertThat(result.safe()).isFalse();
            assertThat(result.violations()).hasSize(1);
            assertThat(result.violations().getFirst().zoneId()).isEqualTo("z1b2c3d4-e5f6-7890-abcd-ef1234567890");
            assertThat(result.violations().getFirst().zoneType()).isEqualTo("restricted");
            assertThat(result.violations().getFirst().reason()).contains("restricted airspace");
        }

        @Test
        @DisplayName("Should return safe false when altitude exceeds zone ceiling limit")
        void checkPoint_exceedsAltitudeCeiling_returnsSafeFalseWithCeilingViolation() {
            AirspaceCheckVm checkVm = new AirspaceCheckVm(10.7750, 106.6950, 150.0);
            testZone.setZoneType(AirspaceZoneType.HUB_CORRIDOR);
            when(airspaceZoneRepository.findByStatus(AirspaceZoneStatus.ACTIVE)).thenReturn(List.of(testZone));
            when(airspaceZoneMapper.toVmList(List.of(testZone))).thenReturn(List.of(testZoneVm));
            when(spatialCalculationService.isPointInPolygon(10.7750, 106.6950, testPolygon)).thenReturn(true);

            AirspaceCheckResultVm result = airspaceService.checkPoint(checkVm);

            assertThat(result).isNotNull();
            assertThat(result.safe()).isFalse();
            assertThat(result.violations()).hasSize(1);
            assertThat(result.violations().getFirst().reason()).contains("exceeds ceiling limit");
        }

        @Test
        @DisplayName("Should merge openAIP violations when point intersects external openAIP zone")
        void checkPoint_insideOpenAipRestrictedZone_returnsSafeFalseWithOpenAipSource() {
            AirspaceCheckVm checkVm = new AirspaceCheckVm(10.8200, 106.6500, 80.0);
            OpenaipAirspaceItemVm extZone = new OpenaipAirspaceItemVm(
                    "oaip-vvts-ctr",
                    "VVTS Control Zone",
                    "CTR",
                    "warning",
                    0.0,
                    500.0,
                    testPolygon);

            when(airspaceZoneRepository.findByStatus(AirspaceZoneStatus.ACTIVE)).thenReturn(List.of());
            when(airspaceZoneMapper.toVmList(List.of())).thenReturn(List.of());
            when(openaipFeedReader.getOpenaipAirspaces()).thenReturn(DegradedData.live(List.of(extZone)));
            when(spatialCalculationService.isPointInPolygon(10.8200, 106.6500, testPolygon)).thenReturn(true);

            AirspaceCheckResultVm result = airspaceService.checkPoint(checkVm);

            assertThat(result.safe()).isFalse();
            assertThat(result.violations()).hasSize(1);
            assertThat(result.violations().getFirst().source()).isEqualTo("openaip");
            assertThat(result.violations().getFirst().severity()).isEqualTo("warning");
            assertThat(result.violations().getFirst().name()).isEqualTo("VVTS Control Zone");
        }
    }

    @Nested
    @DisplayName("Endpoint: POST /api/v1/airspace/check-path (Path Trajectory Check)")
    class CheckPathTests {

        @Test
        @DisplayName("Should return safe true when flight trajectory does not intersect any active zones")
        void checkPath_clearTrajectory_returnsSafeTrue() {
            AirspaceCheckPointVm pt1 = new AirspaceCheckPointVm(10.750, 106.650, 50.0);
            AirspaceCheckPointVm pt2 = new AirspaceCheckPointVm(10.760, 106.660, 50.0);
            AirspaceCheckPathVm pathVm = new AirspaceCheckPathVm(List.of(pt1, pt2), 200.0);

            com.utm.registry.airspace.domain.model.SampledPathPoint sample1 = new com.utm.registry.airspace.domain.model.SampledPathPoint(10.750, 106.650,
                    50.0, 0, 0.0);
            when(airspaceZoneRepository.findByStatus(AirspaceZoneStatus.ACTIVE)).thenReturn(List.of(testZone));
            when(spatialCalculationService.samplePolyline(pathVm.points(), 200.0)).thenReturn(List.of(sample1));
            when(airspaceZoneMapper.toVmList(List.of(testZone))).thenReturn(List.of(testZoneVm));
            when(spatialCalculationService.isPointInPolygon(10.750, 106.650, testPolygon)).thenReturn(false);

            AirspaceCheckPathResultVm result = airspaceService.checkPath(pathVm);

            assertThat(result).isNotNull();
            assertThat(result.safe()).isTrue();
            assertThat(result.violations()).isEmpty();
        }

        @Test
        @DisplayName("Should return safe false with conflict details when trajectory intersects No-Fly Zone")
        void checkPath_intersectsNoFlyZone_returnsSafeFalseWithConflicts() {
            AirspaceCheckPointVm pt1 = new AirspaceCheckPointVm(10.770, 106.690, 60.0);
            AirspaceCheckPointVm pt2 = new AirspaceCheckPointVm(10.780, 106.710, 80.0);
            AirspaceCheckPathVm pathVm = new AirspaceCheckPathVm(List.of(pt1, pt2), 200.0);

            com.utm.registry.airspace.domain.model.SampledPathPoint conflictPt = new com.utm.registry.airspace.domain.model.SampledPathPoint(10.775,
                    106.700, 70.0, 0, 350.0);
            when(airspaceZoneRepository.findByStatus(AirspaceZoneStatus.ACTIVE)).thenReturn(List.of(testZone));
            when(spatialCalculationService.samplePolyline(pathVm.points(), 200.0)).thenReturn(List.of(conflictPt));
            when(airspaceZoneMapper.toVmList(List.of(testZone))).thenReturn(List.of(testZoneVm));
            when(spatialCalculationService.isPointInPolygon(10.775, 106.700, testPolygon)).thenReturn(true);

            AirspaceCheckPathResultVm result = airspaceService.checkPath(pathVm);

            assertThat(result).isNotNull();
            assertThat(result.safe()).isFalse();
            assertThat(result.violations()).hasSize(1);
            assertThat(result.violations().getFirst().zoneId()).isEqualTo("z1b2c3d4-e5f6-7890-abcd-ef1234567890");
            assertThat(result.violations().getFirst().name()).isEqualTo("Independence Palace No-Fly Zone");
            assertThat(result.violations().getFirst().zoneType()).isEqualTo("no_fly_zone");
            assertThat(result.violations().getFirst().altitudeCeiling()).isEqualTo(120.0);
            assertThat(result.violations().getFirst().segmentIndex()).isZero();
            assertThat(result.violations().getFirst().distanceFromStartM()).isEqualTo(350.0);
            assertThat(result.violations().getFirst().conflictPoint().lat()).isEqualTo(10.775);
            assertThat(result.violations().getFirst().conflictPoint().lon()).isEqualTo(106.700);
            assertThat(result.violations().getFirst().conflictPoint().alt()).isEqualTo(70.0);
            assertThat(result.violations().getFirst().reason()).contains("strictly forbidden airspace");
        }

        @Test
        @DisplayName("Should handle null altitudeCeiling safely and map zones only once across multiple sampled points")
        void checkPath_nullCeilingAndMultipleSamples_mapsZonesOnceWithoutNpe() {
            testZone.setZoneType(AirspaceZoneType.HUB_CORRIDOR);
            testZone.setAltitudeCeiling(null);
            AirspaceCheckPointVm pt1 = new AirspaceCheckPointVm(10.770, 106.690, 180.0);
            AirspaceCheckPointVm pt2 = new AirspaceCheckPointVm(10.780, 106.710, 180.0);
            AirspaceCheckPathVm pathVm = new AirspaceCheckPathVm(List.of(pt1, pt2), 200.0);

            com.utm.registry.airspace.domain.model.SampledPathPoint s1 = new com.utm.registry.airspace.domain.model.SampledPathPoint(10.772, 106.695,
                    180.0, 0, 100.0);
            com.utm.registry.airspace.domain.model.SampledPathPoint s2 = new com.utm.registry.airspace.domain.model.SampledPathPoint(10.776, 106.700,
                    180.0, 0, 300.0);
            when(airspaceZoneRepository.findByStatus(AirspaceZoneStatus.ACTIVE)).thenReturn(List.of(testZone));
            when(spatialCalculationService.samplePolyline(pathVm.points(), 200.0)).thenReturn(List.of(s1, s2));
            when(airspaceZoneMapper.toVmList(List.of(testZone))).thenReturn(List.of(testZoneVm));
            when(spatialCalculationService.isPointInPolygon(anyDouble(), anyDouble(), eq(testPolygon)))
                    .thenReturn(true);

            AirspaceCheckPathResultVm result = airspaceService.checkPath(pathVm);

            assertThat(result.safe()).isTrue();
            assertThat(result.violations()).isEmpty();
            verify(airspaceZoneMapper, times(1)).toVmList(List.of(testZone));
        }
    }

    @Nested
    @DisplayName("Endpoint: GET /api/v1/airspace/zones (List Zones)")
    class GetAllZonesTests {

        @Test
        @DisplayName("Should return paginated AirspaceZoneListVm when query parameters are valid")
        void getAllZones_withFilterAndPagination_returnsListVm() {
            Page<AirspaceZone> mockPage = new PageImpl<>(List.of(testZone));
            when(airspaceZoneRepository.findAll(any(Specification.class), any(Pageable.class))).thenReturn(mockPage);
            when(airspaceZoneMapper.toVmList(List.of(testZone))).thenReturn(List.of(testZoneVm));

            AirspaceZoneListVm result = airspaceService.getAllZones(
                    "h1b2c3d4-e5f6-7890-abcd-ef1234567890",
                    "no_fly_zone",
                    "active",
                    20,
                    0);

            assertThat(result).isNotNull();
            assertThat(result.total()).isEqualTo(1L);
            assertThat(result.items()).hasSize(1);
            assertThat(result.items().getFirst().id()).isEqualTo("z1b2c3d4-e5f6-7890-abcd-ef1234567890");
            assertThat(result.items().getFirst().name()).isEqualTo("Independence Palace No-Fly Zone");
            assertThat(result.items().getFirst().zoneType()).isEqualTo(AirspaceZoneType.NO_FLY_ZONE);
            assertThat(result.items().getFirst().altitudeCeiling()).isEqualTo(120.0);
            assertThat(result.items().getFirst().status()).isEqualTo(AirspaceZoneStatus.ACTIVE);

            verify(airspaceZoneRepository).findAll(any(Specification.class), any(Pageable.class));
            verify(airspaceZoneMapper).toVmList(List.of(testZone));
        }

        @Test
        @DisplayName("Should return empty list when no airspace zones match filter criteria")
        void getAllZones_noMatch_returnsEmptyListVm() {
            Page<AirspaceZone> emptyPage = new PageImpl<>(List.of());
            when(airspaceZoneRepository.findAll(any(Specification.class), any(Pageable.class))).thenReturn(emptyPage);
            when(airspaceZoneMapper.toVmList(List.of())).thenReturn(List.of());

            AirspaceZoneListVm result = airspaceService.getAllZones(null, "warning", "active", 10, 0);

            assertThat(result).isNotNull();
            assertThat(result.total()).isZero();
            assertThat(result.items()).isEmpty();
        }

        @Test
        @DisplayName("Should return unpaged list when limit is less than or equal to zero")
        void getAllZones_limitLessThanOrEqualToZero_returnsAllUnpaged() {
            when(airspaceZoneRepository.findAll(any(Specification.class), any(Sort.class)))
                    .thenReturn(List.of(testZone));
            when(airspaceZoneMapper.toVmList(List.of(testZone))).thenReturn(List.of(testZoneVm));

            AirspaceZoneListVm result = airspaceService.getAllZones(null, null, null, 0, 0);

            assertThat(result).isNotNull();
            assertThat(result.total()).isEqualTo(1L);
            assertThat(result.items()).hasSize(1);
            assertThat(result.items().getFirst().name()).isEqualTo("Independence Palace No-Fly Zone");

            verify(airspaceZoneRepository).findAll(any(Specification.class), any(Sort.class));
        }
    }

    @Nested
    @DisplayName("Endpoint: GET /api/v1/airspace/zones/{id} (Get Zone by ID)")
    class GetZoneByIdTests {

        @Test
        @DisplayName("Should return AirspaceZoneVm when zone ID exists")
        void getZoneById_existingId_returnsZoneVm() {
            when(airspaceZoneRepository.findById("z1b2c3d4-e5f6-7890-abcd-ef1234567890"))
                    .thenReturn(Optional.of(testZone));
            when(airspaceZoneMapper.toVm(testZone)).thenReturn(testZoneVm);

            AirspaceZoneVm result = airspaceService.getZoneById("z1b2c3d4-e5f6-7890-abcd-ef1234567890");

            assertThat(result).isNotNull();
            assertThat(result.id()).isEqualTo("z1b2c3d4-e5f6-7890-abcd-ef1234567890");
            assertThat(result.hubId()).isEqualTo("h1b2c3d4-e5f6-7890-abcd-ef1234567890");
            assertThat(result.name()).isEqualTo("Independence Palace No-Fly Zone");
            assertThat(result.zoneType()).isEqualTo(AirspaceZoneType.NO_FLY_ZONE);
            assertThat(result.altitudeCeiling()).isEqualTo(120.0);
            assertThat(result.status()).isEqualTo(AirspaceZoneStatus.ACTIVE);
            assertThat(result.description()).isEqualTo("Critical national security protection zone");

            verify(airspaceZoneRepository).findById("z1b2c3d4-e5f6-7890-abcd-ef1234567890");
            verify(airspaceZoneMapper).toVm(testZone);
        }

        @Test
        @DisplayName("Should return AirspaceZoneVm when zone business code exists")
        void getZoneById_existingCode_returnsZoneVm() {
            when(airspaceZoneRepository.findById("asz-x1y2")).thenReturn(Optional.empty());
            when(airspaceZoneRepository.findByCode("ASZ-X1Y2")).thenReturn(Optional.of(testZone));
            when(airspaceZoneMapper.toVm(testZone)).thenReturn(testZoneVm);

            AirspaceZoneVm result = airspaceService.getZoneById("asz-x1y2");

            assertThat(result).isNotNull();
            assertThat(result.id()).isEqualTo("z1b2c3d4-e5f6-7890-abcd-ef1234567890");
            assertThat(result.code()).isEqualTo("ASZ-X1Y2");

            verify(airspaceZoneRepository).findById("asz-x1y2");
            verify(airspaceZoneRepository).findByCode("ASZ-X1Y2");
            verify(airspaceZoneMapper).toVm(testZone);
        }

        @Test
        @DisplayName("Should throw NotFoundException (404) when zone ID does not exist")
        void getZoneById_nonExistentId_throwsNotFoundException() {
            when(airspaceZoneRepository.findById("non-existent-id")).thenReturn(Optional.empty());

            assertThatThrownBy(() -> airspaceService.getZoneById("non-existent-id"))
                    .isInstanceOf(NotFoundException.class)
                    .hasMessage("Airspace zone is not found")
                    .extracting(ex -> ((NotFoundException) ex).getParams().get("id"))
                    .isEqualTo("non-existent-id");

            verify(airspaceZoneRepository).findById("non-existent-id");
            verify(airspaceZoneMapper, never()).toVm(any());
        }
    }

    @Nested
    @DisplayName("Endpoint: POST /api/v1/airspace/zones (Create Zone)")
    class CreateZoneTests {

        @Test
        @DisplayName("Should successfully create zone and return 201 Created ViewModel when input is valid")
        void createZone_validInput_savesAndReturnsCreatedVm() {
            when(airspaceZoneRepository.existsByName("Independence Palace No-Fly Zone")).thenReturn(false);
            when(airspaceZoneRepository.existsByCode("ASZ-X1Y2")).thenReturn(false);
            when(hubQueryPort.existsById("h1b2c3d4-e5f6-7890-abcd-ef1234567890")).thenReturn(true);
            doNothing().when(spatialCalculationService).validatePolygon(testPolygon);
            when(airspaceZoneMapper.toEntity(testPostVm)).thenReturn(testZone);
            when(airspaceZoneRepository.saveAndFlush(any(AirspaceZone.class))).thenReturn(testZone);
            when(airspaceZoneMapper.toVm(testZone)).thenReturn(testZoneVm);

            AirspaceZoneVm result = airspaceService.createZone(testPostVm);

            assertThat(result).isNotNull();
            assertThat(result.id()).isEqualTo("z1b2c3d4-e5f6-7890-abcd-ef1234567890");
            assertThat(result.name()).isEqualTo("Independence Palace No-Fly Zone");
            assertThat(result.hubId()).isEqualTo("h1b2c3d4-e5f6-7890-abcd-ef1234567890");
            assertThat(result.zoneType()).isEqualTo(AirspaceZoneType.NO_FLY_ZONE);
            assertThat(result.altitudeCeiling()).isEqualTo(120.0);
            assertThat(result.status()).isEqualTo(AirspaceZoneStatus.ACTIVE);

            verify(airspaceZoneRepository).existsByName("Independence Palace No-Fly Zone");
            verify(airspaceZoneRepository).existsByCode("ASZ-X1Y2");
            verify(hubQueryPort).existsById("h1b2c3d4-e5f6-7890-abcd-ef1234567890");
            verify(spatialCalculationService).validatePolygon(testPolygon);
            verify(airspaceZoneRepository).saveAndFlush(testZone);
        }

        @Test
        @DisplayName("Should auto-generate unique zone code starting with ASZ- when code is omitted")
        void createZone_nullCode_autoGeneratesUniqueCode() {
            AirspaceZonePostVm postVmWithoutCode = new AirspaceZonePostVm(
                    "Independence Palace No-Fly Zone",
                    null,
                    "h1b2c3d4-e5f6-7890-abcd-ef1234567890",
                    AirspaceZoneType.NO_FLY_ZONE,
                    testPolygon,
                    120.0,
                    AirspaceZoneStatus.ACTIVE,
                    "Critical national security protection zone");

            when(airspaceZoneRepository.existsByName("Independence Palace No-Fly Zone")).thenReturn(false);
            when(airspaceZoneRepository.existsByCode(anyString())).thenReturn(false);
            when(hubQueryPort.existsById("h1b2c3d4-e5f6-7890-abcd-ef1234567890")).thenReturn(true);
            doNothing().when(spatialCalculationService).validatePolygon(testPolygon);
            when(airspaceZoneMapper.toEntity(postVmWithoutCode)).thenReturn(testZone);
            when(airspaceZoneRepository.saveAndFlush(any(AirspaceZone.class))).thenReturn(testZone);
            when(airspaceZoneMapper.toVm(testZone)).thenReturn(testZoneVm);

            AirspaceZoneVm result = airspaceService.createZone(postVmWithoutCode);

            assertThat(result).isNotNull();
            verify(airspaceZoneRepository).existsByCode(anyString());
            verify(airspaceZoneRepository).saveAndFlush(testZone);
        }

        @Test
        @DisplayName("Should throw DuplicatedException (409 Conflict) when zone code already exists")
        void createZone_duplicateCode_throwsDuplicatedException() {
            when(airspaceZoneRepository.existsByName("Independence Palace No-Fly Zone")).thenReturn(false);
            when(airspaceZoneRepository.existsByCode("ASZ-X1Y2")).thenReturn(true);

            assertThatThrownBy(() -> airspaceService.createZone(testPostVm))
                    .isInstanceOf(DuplicatedException.class)
                    .hasMessage("Airspace zone code already exists")
                    .extracting(ex -> ((DuplicatedException) ex).getParams().get("code"))
                    .isEqualTo("ASZ-X1Y2");

            verify(airspaceZoneRepository).existsByCode("ASZ-X1Y2");
            verify(airspaceZoneRepository, never()).saveAndFlush(any());
        }

        @Test
        @DisplayName("Should throw DuplicatedException (409 Conflict) when zone name already exists")
        void createZone_duplicateName_throwsDuplicatedException() {
            when(airspaceZoneRepository.existsByName("Independence Palace No-Fly Zone")).thenReturn(true);

            assertThatThrownBy(() -> airspaceService.createZone(testPostVm))
                    .isInstanceOf(DuplicatedException.class)
                    .hasMessage("Airspace zone name already exists")
                    .extracting(ex -> ((DuplicatedException) ex).getParams().get("name"))
                    .isEqualTo("Independence Palace No-Fly Zone");

            verify(airspaceZoneRepository).existsByName("Independence Palace No-Fly Zone");
            verify(airspaceZoneRepository, never()).saveAndFlush(any());
        }

        @Test
        @DisplayName("Should throw NotFoundException (404) when associated hubId does not exist in hub service")
        void createZone_nonExistentHubId_throwsNotFoundException() {
            when(airspaceZoneRepository.existsByName("Independence Palace No-Fly Zone")).thenReturn(false);
            when(hubQueryPort.existsById("h1b2c3d4-e5f6-7890-abcd-ef1234567890")).thenReturn(false);

            assertThatThrownBy(() -> airspaceService.createZone(testPostVm))
                    .isInstanceOf(NotFoundException.class)
                    .hasMessage("Hub / Vertiport is not found")
                    .extracting(ex -> ((NotFoundException) ex).getParams().get("id"))
                    .isEqualTo("h1b2c3d4-e5f6-7890-abcd-ef1234567890");

            verify(hubQueryPort).existsById("h1b2c3d4-e5f6-7890-abcd-ef1234567890");
            verify(airspaceZoneRepository, never()).saveAndFlush(any());
        }

        @Test
        @DisplayName("Should throw BadRequestException when altitudeFloor is greater than or equal to altitudeCeiling")
        void createZone_invalidAltitudeBounds_throwsBadRequestException() {
            AirspaceZonePostVm invalidBounds = new AirspaceZonePostVm(
                    "Invalid Altitude Zone",
                    "ASZ-ERR1",
                    null,
                    AirspaceZoneType.NO_FLY_ZONE,
                    testPolygon,
                    100.0,
                    120.0,
                    null,
                    null,
                    AirspaceZoneStatus.ACTIVE,
                    null);
            when(airspaceZoneRepository.existsByName("Invalid Altitude Zone")).thenReturn(false);
            when(airspaceZoneRepository.existsByCode("ASZ-ERR1")).thenReturn(false);

            assertThatThrownBy(() -> airspaceService.createZone(invalidBounds))
                    .isInstanceOf(BadRequestException.class);

            verify(airspaceZoneRepository, never()).saveAndFlush(any());
        }

        @Test
        @DisplayName("Should throw BadRequestException when effectiveStart is not before effectiveEnd")
        void createZone_invalidEffectiveWindow_throwsBadRequestException() {
            ZonedDateTime now = ZonedDateTime.now();
            AirspaceZonePostVm invalidWindow = new AirspaceZonePostVm(
                    "Invalid Window Zone",
                    "ASZ-ERR2",
                    null,
                    AirspaceZoneType.RESTRICTED,
                    testPolygon,
                    120.0,
                    0.0,
                    now.plusHours(2),
                    now.plusHours(1),
                    AirspaceZoneStatus.ACTIVE,
                    null);
            when(airspaceZoneRepository.existsByName("Invalid Window Zone")).thenReturn(false);
            when(airspaceZoneRepository.existsByCode("ASZ-ERR2")).thenReturn(false);

            assertThatThrownBy(() -> airspaceService.createZone(invalidWindow))
                    .isInstanceOf(BadRequestException.class);

            verify(airspaceZoneRepository, never()).saveAndFlush(any());
        }
    }

    @Nested
    @DisplayName("Endpoint: PUT /api/v1/airspace/zones/{id} (Update Zone)")
    class UpdateZoneTests {

        @Test
        @DisplayName("Should update allowed mutable fields and return updated AirspaceZoneVm")
        void updateZone_existingIdAndValidInput_updatesAndReturnsVm() {
            AirspaceZone updatedZone = AirspaceZone.builder()
                    .id("z1b2c3d4-e5f6-7890-abcd-ef1234567890")
                    .code("ASZ-X1Y2")
                    .hubId("h1b2c3d4-e5f6-7890-abcd-ef1234567890")
                    .name("Independence Palace No-Fly Zone (Expansion)")
                    .zoneType(AirspaceZoneType.NO_FLY_ZONE)
                    .altitudeCeiling(150.0)
                    .geometry(new GeoJsonPolygon("Polygon", testPolygon.coordinates()))
                    .status(AirspaceZoneStatus.ACTIVE)
                    .description("Expanded security perimeter for summit")
                    .build();

            AirspaceZoneVm updatedVm = new AirspaceZoneVm(
                    "z1b2c3d4-e5f6-7890-abcd-ef1234567890",
                    "ASZ-X1Y2",
                    "h1b2c3d4-e5f6-7890-abcd-ef1234567890",
                    "Independence Palace No-Fly Zone (Expansion)",
                    AirspaceZoneType.NO_FLY_ZONE,
                    150.0,
                    testPolygon,
                    AirspaceZoneStatus.ACTIVE,
                    "Expanded security perimeter for summit",
                    ZonedDateTime.now(),
                    "admin",
                    ZonedDateTime.now(),
                    "admin");

            when(airspaceZoneRepository.findById("z1b2c3d4-e5f6-7890-abcd-ef1234567890"))
                    .thenReturn(Optional.of(testZone));
            when(airspaceZoneRepository.existsByNameAndIdNot("Independence Palace No-Fly Zone (Expansion)",
                    "z1b2c3d4-e5f6-7890-abcd-ef1234567890"))
                    .thenReturn(false);
            when(hubQueryPort.existsById("h1b2c3d4-e5f6-7890-abcd-ef1234567890")).thenReturn(true);
            doNothing().when(spatialCalculationService).validatePolygon(testPolygon);

            doAnswer(invocation -> {
                testZone.setName(testPutVm.name());
                testZone.setAltitudeCeiling(testPutVm.altitudeCeiling());
                return null;
            }).when(airspaceZoneMapper).updateEntityFromPutVm(testPutVm, testZone);

            when(airspaceZoneRepository.saveAndFlush(testZone)).thenReturn(updatedZone);
            when(airspaceZoneMapper.toVm(updatedZone)).thenReturn(updatedVm);

            AirspaceZoneVm result = airspaceService.updateZone("z1b2c3d4-e5f6-7890-abcd-ef1234567890", testPutVm);

            assertThat(result).isNotNull();
            assertThat(result.id()).isEqualTo("z1b2c3d4-e5f6-7890-abcd-ef1234567890");
            assertThat(result.name()).isEqualTo("Independence Palace No-Fly Zone (Expansion)");
            assertThat(result.altitudeCeiling()).isEqualTo(150.0);
            assertThat(result.status()).isEqualTo(AirspaceZoneStatus.ACTIVE);

            verify(airspaceZoneRepository).findById("z1b2c3d4-e5f6-7890-abcd-ef1234567890");
            verify(hubQueryPort).existsById("h1b2c3d4-e5f6-7890-abcd-ef1234567890");
            verify(spatialCalculationService).validatePolygon(testPolygon);
            verify(airspaceZoneRepository).saveAndFlush(testZone);
        }

        @Test
        @DisplayName("Should throw DuplicatedException (409) when updating to an existing zone name")
        void updateZone_duplicateName_throwsDuplicatedException() {
            when(airspaceZoneRepository.findById("z1b2c3d4-e5f6-7890-abcd-ef1234567890"))
                    .thenReturn(Optional.of(testZone));
            when(airspaceZoneRepository.existsByNameAndIdNot("Independence Palace No-Fly Zone (Expansion)",
                    "z1b2c3d4-e5f6-7890-abcd-ef1234567890"))
                    .thenReturn(true);

            assertThatThrownBy(() -> airspaceService.updateZone("z1b2c3d4-e5f6-7890-abcd-ef1234567890", testPutVm))
                    .isInstanceOf(DuplicatedException.class)
                    .hasMessage("Airspace zone name already exists")
                    .extracting(ex -> ((DuplicatedException) ex).getParams().get("name"))
                    .isEqualTo("Independence Palace No-Fly Zone (Expansion)");

            verify(airspaceZoneRepository, never()).saveAndFlush(any());
        }

        @Test
        @DisplayName("Should throw NotFoundException (404) when updating with non-existent hubId")
        void updateZone_nonExistentHubId_throwsNotFoundException() {
            when(airspaceZoneRepository.findById("z1b2c3d4-e5f6-7890-abcd-ef1234567890"))
                    .thenReturn(Optional.of(testZone));
            when(airspaceZoneRepository.existsByNameAndIdNot(any(), eq("z1b2c3d4-e5f6-7890-abcd-ef1234567890")))
                    .thenReturn(false);
            when(hubQueryPort.existsById("h1b2c3d4-e5f6-7890-abcd-ef1234567890")).thenReturn(false);

            assertThatThrownBy(() -> airspaceService.updateZone("z1b2c3d4-e5f6-7890-abcd-ef1234567890", testPutVm))
                    .isInstanceOf(NotFoundException.class)
                    .hasMessage("Hub / Vertiport is not found")
                    .extracting(ex -> ((NotFoundException) ex).getParams().get("id"))
                    .isEqualTo("h1b2c3d4-e5f6-7890-abcd-ef1234567890");

            verify(airspaceZoneRepository, never()).saveAndFlush(any());
        }

        @Test
        @DisplayName("Should throw NotFoundException (404) when updating non-existent zone ID")
        void updateZone_nonExistentId_throwsNotFoundException() {
            when(airspaceZoneRepository.findById("non-existent-id")).thenReturn(Optional.empty());

            assertThatThrownBy(() -> airspaceService.updateZone("non-existent-id", testPutVm))
                    .isInstanceOf(NotFoundException.class)
                    .hasMessage("Airspace zone is not found")
                    .extracting(ex -> ((NotFoundException) ex).getParams().get("id"))
                    .isEqualTo("non-existent-id");

            verify(airspaceZoneRepository).findById("non-existent-id");
            verify(airspaceZoneRepository, never()).saveAndFlush(any());
        }

        @Test
        @DisplayName("updateZone re-derives restriction and reason when zoneType changes without explicit ED-269 values")
        void updateZone_zoneTypeChangedWithoutExplicitEd269Fields_rederivesDefaultRestrictionAndReason() {
            testZone.setZoneType(AirspaceZoneType.PROHIBITED);
            testZone.setRestriction(AirspaceRestriction.PROHIBITED);
            testZone.setReason(AirspaceReason.SENSITIVE);
            testZone.setVerticalReference(VerticalReferenceType.AGL);

            AirspaceZonePutVm changeTypeVm = new AirspaceZonePutVm(
                    null,
                    null,
                    AirspaceZoneType.HUB_CORRIDOR,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null);

            when(airspaceZoneRepository.findById(testZone.getId())).thenReturn(Optional.of(testZone));
            doAnswer(invocation -> {
                testZone.setZoneType(AirspaceZoneType.HUB_CORRIDOR);
                return null;
            }).when(airspaceZoneMapper).updateEntityFromPutVm(changeTypeVm, testZone);
            when(airspaceZoneRepository.saveAndFlush(testZone)).thenAnswer(invocation -> invocation.getArgument(0));
            when(airspaceZoneMapper.toVm(testZone)).thenReturn(testZoneVm);

            airspaceService.updateZone(testZone.getId(), changeTypeVm);

            assertThat(testZone.getZoneType()).isEqualTo(AirspaceZoneType.HUB_CORRIDOR);
            assertThat(testZone.getRestriction()).isEqualTo(AirspaceRestriction.NO_RESTRICTION);
            assertThat(testZone.getReason()).isEqualTo(AirspaceReason.AIR_TRAFFIC);
        }

        @Test
        @DisplayName("updateZone preserves explicit ED-269 restriction and reason when zoneType changes")
        void updateZone_zoneTypeChangedWithExplicitEd269Fields_preservesExplicitValues() {
            testZone.setZoneType(AirspaceZoneType.PROHIBITED);
            testZone.setRestriction(AirspaceRestriction.PROHIBITED);
            testZone.setReason(AirspaceReason.SENSITIVE);
            testZone.setVerticalReference(VerticalReferenceType.AGL);

            AirspaceZonePutVm explicitPutVm = new AirspaceZonePutVm(
                    null,
                    null,
                    AirspaceZoneType.CONTROLLED,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    AirspaceRestriction.CONDITIONAL,
                    AirspaceReason.POPULATION,
                    null,
                    null,
                    null);

            when(airspaceZoneRepository.findById(testZone.getId())).thenReturn(Optional.of(testZone));
            doAnswer(invocation -> {
                testZone.setZoneType(AirspaceZoneType.CONTROLLED);
                testZone.setRestriction(AirspaceRestriction.CONDITIONAL);
                testZone.setReason(AirspaceReason.POPULATION);
                return null;
            }).when(airspaceZoneMapper).updateEntityFromPutVm(explicitPutVm, testZone);
            when(airspaceZoneRepository.saveAndFlush(testZone)).thenAnswer(invocation -> invocation.getArgument(0));
            when(airspaceZoneMapper.toVm(testZone)).thenReturn(testZoneVm);

            airspaceService.updateZone(testZone.getId(), explicitPutVm);

            assertThat(testZone.getZoneType()).isEqualTo(AirspaceZoneType.CONTROLLED);
            assertThat(testZone.getRestriction()).isEqualTo(AirspaceRestriction.CONDITIONAL);
            assertThat(testZone.getReason()).isEqualTo(AirspaceReason.POPULATION);
        }
    }

    @Nested
    @DisplayName("Endpoint: DELETE /api/v1/airspace/zones/{id} (Deactivate Zone)")
    class DeleteZoneTests {

        @Test
        @DisplayName("Should successfully deactivate zone by setting status to INACTIVE")
        void deleteZone_validId_setsStatusInactiveAndSaves() {
            when(airspaceZoneRepository.findById("z1b2c3d4-e5f6-7890-abcd-ef1234567890"))
                    .thenReturn(Optional.of(testZone));
            when(airspaceZoneRepository.save(any(AirspaceZone.class))).thenReturn(testZone);

            airspaceService.deleteZone("z1b2c3d4-e5f6-7890-abcd-ef1234567890");

            assertThat(testZone.getStatus()).isEqualTo(AirspaceZoneStatus.INACTIVE);

            verify(airspaceZoneRepository).findById("z1b2c3d4-e5f6-7890-abcd-ef1234567890");
            verify(airspaceZoneRepository).save(testZone);
        }

        @Test
        @DisplayName("Should throw NotFoundException (404) when deleting non-existent zone ID")
        void deleteZone_nonExistentId_throwsNotFoundException() {
            when(airspaceZoneRepository.findById("non-existent-id")).thenReturn(Optional.empty());

            assertThatThrownBy(() -> airspaceService.deleteZone("non-existent-id"))
                    .isInstanceOf(NotFoundException.class)
                    .hasMessage("Airspace zone is not found")
                    .extracting(ex -> ((NotFoundException) ex).getParams().get("id"))
                    .isEqualTo("non-existent-id");

            verify(airspaceZoneRepository).findById("non-existent-id");
            verify(airspaceZoneRepository, never()).save(any());
        }
    }

    @Nested
    @DisplayName("Schedule & Rules Enforcement Tests")
    class ScheduleAndRulesTests {

        @Test
        @DisplayName("isZoneEffective enforces schedule daysOfWeek and startTime/endTime windows")
        void isZoneEffective_scheduleWindow_evaluatesCorrectly() {
            testZone.setSchedule(java.util.Map.of(
                    "daysOfWeek", List.of("MONDAY", "WEDNESDAY"),
                    "startTime", "08:00",
                    "endTime", "18:00",
                    "timezone", "Asia/Ho_Chi_Minh"));

            ZonedDateTime monMidday = ZonedDateTime.parse("2026-11-23T05:00:00Z");
            ZonedDateTime monNight = ZonedDateTime.parse("2026-11-23T14:00:00Z");
            ZonedDateTime tueMidday = ZonedDateTime.parse("2026-11-24T05:00:00Z");

            assertThat(airspaceService.isZoneEffective(testZone, monMidday)).isTrue();
            assertThat(airspaceService.isZoneEffective(testZone, monNight)).isFalse();
            assertThat(airspaceService.isZoneEffective(testZone, tueMidday)).isFalse();
        }

        @Test
        @DisplayName("checkPoint enforces stricter rules.maxAltitude on advisory zone")
        void checkPoint_rulesMaxAltitude_flagsAltitudeViolation() {
            testZone.setZoneType(AirspaceZoneType.HUB_CORRIDOR);
            testZone.setAltitudeFloor(0.0);
            testZone.setAltitudeCeiling(120.0);
            testZone.setRules(java.util.Map.of("maxAltitude", 60.0));

            when(airspaceZoneRepository.findByStatus(AirspaceZoneStatus.ACTIVE)).thenReturn(List.of(testZone));
            when(airspaceZoneMapper.toVmList(List.of(testZone))).thenReturn(List.of(testZoneVm));
            when(spatialCalculationService.isPointInPolygon(10.775, 106.700, testPolygon)).thenReturn(true);

            AirspaceCheckResultVm result = airspaceService.checkPoint(new AirspaceCheckVm(10.775, 106.700, 80.0));

            assertThat(result.safe()).isFalse();
            assertThat(result.violations()).hasSize(1);
            assertThat(result.violations().getFirst().reason()).contains("60.0m");
        }

        @Test
        @DisplayName("checkPoint exempts HUB_CORRIDOR floor during Vertiport HUB_ZONE takeoff/landing but flags mid-corridor MOCA floor violation")
        void checkPoint_hubCorridorFloorWithAndWithoutHubZone_enforcesThreeLayerPrecedence() {
            GeoJsonPolygonVm corridorPoly = testPolygon;
            GeoJsonPolygonVm hubPoly = new GeoJsonPolygonVm(
                    "Polygon",
                    List.of(List.of(
                            List.of(106.699, 10.775),
                            List.of(106.703, 10.775),
                            List.of(106.703, 10.779),
                            List.of(106.699, 10.779),
                            List.of(106.699, 10.775))));

            AirspaceZone corridorZone = AirspaceZone.builder()
                    .id("zone-corridor-sgn")
                    .code("ASZ-SGRC")
                    .name("Saigon River Low-Altitude Flight Corridor")
                    .zoneType(AirspaceZoneType.HUB_CORRIDOR)
                    .altitudeFloor(20.0)
                    .altitudeCeiling(150.0)
                    .priority(10)
                    .status(AirspaceZoneStatus.ACTIVE)
                    .build();
            AirspaceZone hubZone = AirspaceZone.builder()
                    .id("zone-hub-d1")
                    .code("ASZ-HUB-D1")
                    .name("Saigon Central Vertiport Terminal Zone")
                    .zoneType(AirspaceZoneType.HUB_ZONE)
                    .altitudeFloor(0.0)
                    .altitudeCeiling(150.0)
                    .priority(20)
                    .status(AirspaceZoneStatus.ACTIVE)
                    .build();

            AirspaceZoneVm hubZoneVm = new AirspaceZoneVm(
                    "zone-hub-d1", "ASZ-HUB-D1", "hub-1", "Saigon Central Vertiport Terminal Zone",
                    AirspaceZoneType.HUB_ZONE, 150.0, hubPoly, AirspaceZoneStatus.ACTIVE, null,
                    ZonedDateTime.now(), "admin", ZonedDateTime.now(), "admin");
            AirspaceZoneVm corridorZoneVm = new AirspaceZoneVm(
                    "zone-corridor-sgn", "ASZ-SGRC", "hub-1", "Saigon River Low-Altitude Flight Corridor",
                    AirspaceZoneType.HUB_CORRIDOR, 150.0, corridorPoly, AirspaceZoneStatus.ACTIVE, null,
                    ZonedDateTime.now(), "admin", ZonedDateTime.now(), "admin");

            when(airspaceZoneRepository.findByStatus(AirspaceZoneStatus.ACTIVE))
                    .thenReturn(List.of(corridorZone, hubZone));
            when(airspaceZoneMapper.toVmList(List.of(hubZone, corridorZone)))
                    .thenReturn(List.of(hubZoneVm, corridorZoneVm));

            when(spatialCalculationService.isPointInPolygon(10.7769, 106.7009, hubPoly)).thenReturn(true);
            when(spatialCalculationService.isPointInPolygon(10.7769, 106.7009, corridorPoly)).thenReturn(true);

            AirspaceCheckResultVm terminalClimbResult = airspaceService.checkPoint(
                    new AirspaceCheckVm(10.7769, 106.7009, 8.0));
            assertThat(terminalClimbResult.safe()).isTrue();
            assertThat(terminalClimbResult.violations()).isEmpty();

            when(spatialCalculationService.isPointInPolygon(10.7805, 106.7185, hubPoly)).thenReturn(false);
            when(spatialCalculationService.isPointInPolygon(10.7805, 106.7185, corridorPoly)).thenReturn(true);

            AirspaceCheckResultVm midCorridorLowResult = airspaceService.checkPoint(
                    new AirspaceCheckVm(10.7805, 106.7185, 8.0));
            assertThat(midCorridorLowResult.safe()).isFalse();
            assertThat(midCorridorLowResult.violations()).hasSize(1);
            assertThat(midCorridorLowResult.violations().getFirst().zoneId()).isEqualTo("zone-corridor-sgn");
            assertThat(midCorridorLowResult.violations().getFirst().reason()).contains("below floor limit (20.0m)");
        }
    }

    @Nested
    @DisplayName("Overflight Above Forbidden & Restricted Zone Ceilings")
    class OverflightCeilingTests {

        @Test
        @DisplayName("checkPoint returns safe true when flying above No-Fly Zone altitude ceiling")
        void checkPoint_whenAboveNoFlyZoneCeiling_returnsSafeTrue() {
            testZone.setZoneType(AirspaceZoneType.NO_FLY_ZONE);
            testZone.setAltitudeFloor(0.0);
            testZone.setAltitudeCeiling(120.0);

            when(airspaceZoneRepository.findByStatus(AirspaceZoneStatus.ACTIVE)).thenReturn(List.of(testZone));
            when(airspaceZoneMapper.toVmList(List.of(testZone))).thenReturn(List.of(testZoneVm));
            when(spatialCalculationService.isPointInPolygon(10.775, 106.700, testPolygon)).thenReturn(true);

            AirspaceCheckResultVm result = airspaceService.checkPoint(new AirspaceCheckVm(10.775, 106.700, 150.0));

            assertThat(result.safe()).isTrue();
            assertThat(result.violations()).isEmpty();
        }

        @Test
        @DisplayName("checkPath returns safe true when trajectory overflies Restricted Zone altitude ceiling")
        void checkPath_whenTrajectoryOverfliesRestrictedZoneCeiling_returnsSafeTrue() {
            testZone.setZoneType(AirspaceZoneType.RESTRICTED);
            testZone.setAltitudeFloor(0.0);
            testZone.setAltitudeCeiling(120.0);
            AirspaceCheckPathVm pathVm = new AirspaceCheckPathVm(
                    List.of(
                            new AirspaceCheckPointVm(10.770, 106.690, 150.0),
                            new AirspaceCheckPointVm(10.780, 106.710, 150.0)),
                    200.0);
            com.utm.registry.airspace.domain.model.SampledPathPoint overflightPt = new com.utm.registry.airspace.domain.model.SampledPathPoint(
                    10.775, 106.700, 150.0, 0, 350.0);

            when(airspaceZoneRepository.findByStatus(AirspaceZoneStatus.ACTIVE)).thenReturn(List.of(testZone));
            when(spatialCalculationService.samplePolyline(pathVm.points(), 200.0)).thenReturn(List.of(overflightPt));
            when(airspaceZoneMapper.toVmList(List.of(testZone))).thenReturn(List.of(testZoneVm));
            when(spatialCalculationService.isPointInPolygon(10.775, 106.700, testPolygon)).thenReturn(true);

            AirspaceCheckPathResultVm result = airspaceService.checkPath(pathVm);

            assertThat(result.safe()).isTrue();
            assertThat(result.violations()).isEmpty();
            verify(spatialCalculationService, never()).doesSegmentIntersectPolygon(
                    anyDouble(), anyDouble(), anyDouble(), anyDouble(), any());
        }
    }

    @Nested
    @DisplayName("EUROCAE ED-269 Two-Axis Model & 4D Window Tests")
    class Ed269TwoAxisAnd4DTests {

        @Test
        @DisplayName("createZone preserves explicit ED-269 restriction, reason, AMSL reference, authority, and conditionExpression")
        void createZone_withEd269Fields_preservesAuthorityAndDefaults() {
            AirspaceZoneAuthorityVm authVm = new AirspaceZoneAuthorityVm(
                    "Southern Regional Flight Center",
                    "Nature Reserve Management",
                    "permits@utm-reserve.example",
                    "Duty Coordinator",
                    "https://utm-reserve.example/auth",
                    "+84-28-5550-0199",
                    AirspaceAuthorityPurpose.AUTHORIZATION,
                    "P7D");
            AirspaceZonePostVm edPostVm = new AirspaceZonePostVm(
                    "Can Gio Biosphere Conditional Sector",
                    "ASZ-CG-COND",
                    null,
                    AirspaceZoneType.RESTRICTED,
                    testPolygon,
                    120.0,
                    0.0,
                    null,
                    null,
                    70,
                    null,
                    null,
                    AirspaceZoneStatus.ACTIVE,
                    "Conditional entry during migratory nesting period",
                    AirspaceRestriction.CONDITIONAL,
                    AirspaceReason.NATURE,
                    VerticalReferenceType.AMSL,
                    authVm,
                    "UAS.MTOW_KG <= 25 && ALT_AMSL <= 120");

            AirspaceZone mappedEntity = AirspaceZone.builder()
                    .id("zone-cond-1")
                    .code("ASZ-CG-COND")
                    .name("Can Gio Biosphere Conditional Sector")
                    .zoneType(AirspaceZoneType.RESTRICTED)
                    .restriction(AirspaceRestriction.CONDITIONAL)
                    .reason(AirspaceReason.NATURE)
                    .verticalReference(VerticalReferenceType.AMSL)
                    .authority(new AirspaceZoneAuthority(
                            "Southern Regional Flight Center",
                            "Nature Reserve Management",
                            "permits@utm-reserve.example",
                            "Duty Coordinator",
                            "https://utm-reserve.example/auth",
                            "+84-28-5550-0199",
                            AirspaceAuthorityPurpose.AUTHORIZATION,
                            "P7D"))
                    .conditionExpression("UAS.MTOW_KG <= 25 && ALT_AMSL <= 120")
                    .geometry(new GeoJsonPolygon("Polygon", testPolygon.coordinates()))
                    .altitudeFloor(0.0)
                    .altitudeCeiling(120.0)
                    .status(AirspaceZoneStatus.ACTIVE)
                    .build();

            AirspaceZoneVm expectedVm = new AirspaceZoneVm(
                    "zone-cond-1",
                    "ASZ-CG-COND",
                    null,
                    "Can Gio Biosphere Conditional Sector",
                    AirspaceZoneType.RESTRICTED,
                    120.0,
                    0.0,
                    null,
                    null,
                    70,
                    null,
                    null,
                    testPolygon,
                    AirspaceZoneStatus.ACTIVE,
                    "Conditional entry during migratory nesting period",
                    ZonedDateTime.now(),
                    "admin",
                    ZonedDateTime.now(),
                    "admin",
                    AirspaceRestriction.CONDITIONAL,
                    AirspaceReason.NATURE,
                    VerticalReferenceType.AMSL,
                    authVm,
                    "UAS.MTOW_KG <= 25 && ALT_AMSL <= 120");

            when(airspaceZoneRepository.existsByName("Can Gio Biosphere Conditional Sector")).thenReturn(false);
            when(airspaceZoneRepository.existsByCode("ASZ-CG-COND")).thenReturn(false);
            when(airspaceZoneMapper.toEntity(edPostVm)).thenReturn(mappedEntity);
            when(airspaceZoneRepository.saveAndFlush(mappedEntity)).thenReturn(mappedEntity);
            when(airspaceZoneMapper.toVm(mappedEntity)).thenReturn(expectedVm);

            AirspaceZoneVm result = airspaceService.createZone(edPostVm);

            assertThat(result.restriction()).isEqualTo(AirspaceRestriction.CONDITIONAL);
            assertThat(result.reason()).isEqualTo(AirspaceReason.NATURE);
            assertThat(result.verticalReference()).isEqualTo(VerticalReferenceType.AMSL);
            assertThat(result.authority()).isNotNull();
            assertThat(result.authority().purpose()).isEqualTo(AirspaceAuthorityPurpose.AUTHORIZATION);
            assertThat(result.conditionExpression()).isEqualTo("UAS.MTOW_KG <= 25 && ALT_AMSL <= 120");
        }

        @Test
        @DisplayName("createZone derives ED-269 restriction, reason, and default AGL reference when omitted")
        void createZone_omittedEd269Fields_derivesFromZoneTypeAndDefaultsAgl() {
            AirspaceZone mappedWithNulls = AirspaceZone.builder()
                    .id("zone-derived-1")
                    .name("Independence Palace No-Fly Zone")
                    .zoneType(AirspaceZoneType.NO_FLY_ZONE)
                    .altitudeFloor(0.0)
                    .altitudeCeiling(120.0)
                    .geometry(new GeoJsonPolygon("Polygon", testPolygon.coordinates()))
                    .status(AirspaceZoneStatus.ACTIVE)
                    .build();
            mappedWithNulls.setVerticalReference(null);

            when(airspaceZoneRepository.existsByName("Independence Palace No-Fly Zone")).thenReturn(false);
            when(airspaceZoneRepository.existsByCode("ASZ-X1Y2")).thenReturn(false);
            when(hubQueryPort.existsById("h1b2c3d4-e5f6-7890-abcd-ef1234567890")).thenReturn(true);
            when(airspaceZoneMapper.toEntity(testPostVm)).thenReturn(mappedWithNulls);
            when(airspaceZoneRepository.saveAndFlush(mappedWithNulls)).thenReturn(mappedWithNulls);
            when(airspaceZoneMapper.toVm(mappedWithNulls)).thenReturn(testZoneVm);

            AirspaceZoneVm result = airspaceService.createZone(testPostVm);

            assertThat(mappedWithNulls.getRestriction()).isEqualTo(AirspaceRestriction.PROHIBITED);
            assertThat(mappedWithNulls.getReason()).isEqualTo(AirspaceReason.SENSITIVE);
            assertThat(mappedWithNulls.getVerticalReference()).isEqualTo(VerticalReferenceType.AGL);
            assertThat(result.restriction()).isEqualTo(AirspaceRestriction.PROHIBITED);
            assertThat(result.reason()).isEqualTo(AirspaceReason.SENSITIVE);
            assertThat(result.verticalReference()).isEqualTo(VerticalReferenceType.AGL);
        }

        @Test
        @DisplayName("createZone rejects conditionExpression exceeding 10000 characters")
        void createZone_oversizedConditionExpression_throwsBadRequestException() {
            String oversizedExpr = "A".repeat(10_001);
            AirspaceZonePostVm invalidExpr = new AirspaceZonePostVm(
                    "Oversized Condition Zone",
                    "ASZ-COND-BIG",
                    null,
                    AirspaceZoneType.RESTRICTED,
                    testPolygon,
                    120.0,
                    0.0,
                    null,
                    null,
                    50,
                    null,
                    null,
                    AirspaceZoneStatus.ACTIVE,
                    null,
                    AirspaceRestriction.CONDITIONAL,
                    AirspaceReason.OTHER,
                    VerticalReferenceType.AGL,
                    null,
                    oversizedExpr);

            when(airspaceZoneRepository.existsByName("Oversized Condition Zone")).thenReturn(false);
            when(airspaceZoneRepository.existsByCode("ASZ-COND-BIG")).thenReturn(false);

            assertThatThrownBy(() -> airspaceService.createZone(invalidExpr))
                    .isInstanceOf(BadRequestException.class);
            verify(airspaceZoneRepository, never()).saveAndFlush(any());
        }

        @Test
        @DisplayName("checkPoint enforces fail-closed blocking for CONDITIONAL zone and returns ED-269 metadata")
        void checkPoint_conditionalZoneFailClosed_returnsWarningAndSafeFalseWithEd269Fields() {
            testZone.setZoneType(AirspaceZoneType.RESTRICTED);
            testZone.setRestriction(AirspaceRestriction.CONDITIONAL);
            testZone.setReason(AirspaceReason.POPULATION);
            testZone.setVerticalReference(VerticalReferenceType.AMSL);
            testZone.setConditionExpression("UAS.CLASS == 'C2'");

            when(airspaceZoneRepository.findByStatus(AirspaceZoneStatus.ACTIVE)).thenReturn(List.of(testZone));
            when(airspaceZoneMapper.toVmList(List.of(testZone))).thenReturn(List.of(testZoneVm));
            when(spatialCalculationService.isPointInPolygon(10.775, 106.700, testPolygon)).thenReturn(true);

            AirspaceCheckResultVm result = airspaceService.checkPoint(new AirspaceCheckVm(10.775, 106.700, 60.0));

            assertThat(result.safe()).isFalse();
            assertThat(result.violations()).hasSize(1);
            assertThat(result.violations().getFirst().severity()).isEqualTo("warning");
            assertThat(result.violations().getFirst().restriction()).isEqualTo("conditional");
            assertThat(result.violations().getFirst().zoneReason()).isEqualTo("population");
            assertThat(result.violations().getFirst().verticalReference()).isEqualTo("AMSL");
            assertThat(result.violations().getFirst().reason()).contains("conditional airspace");
        }

        @Test
        @DisplayName("checkPath throws BadRequestException when windowStart is not before windowEnd")
        void checkPath_invalidWindowRange_throwsBadRequestException() {
            ZonedDateTime start = ZonedDateTime.parse("2026-12-06T10:00:00Z");
            AirspaceCheckPathVm invalidWindowPath = new AirspaceCheckPathVm(
                    List.of(
                            new AirspaceCheckPointVm(10.770, 106.690, 50.0),
                            new AirspaceCheckPointVm(10.780, 106.710, 50.0)),
                    200.0,
                    start,
                    start.minusMinutes(15));

            assertThatThrownBy(() -> airspaceService.checkPath(invalidWindowPath))
                    .isInstanceOf(BadRequestException.class);
        }

        @Test
        @DisplayName("checkPath evaluates 4D [windowStart, windowEnd] overlap against future TFR window")
        void checkPath_window4DOverlappingFutureTfr_flagsConflictOnlyWhenOverlapping() {
            ZonedDateTime tfrStart = ZonedDateTime.now().plusHours(2);
            ZonedDateTime tfrEnd = tfrStart.plusHours(2);
            testZone.setZoneType(AirspaceZoneType.TEMPORARY_RESTRICTION);
            testZone.setRestriction(AirspaceRestriction.REQ_AUTHORISATION);
            testZone.setReason(AirspaceReason.POPULATION);
            testZone.setEffectiveStart(tfrStart);
            testZone.setEffectiveEnd(tfrEnd);

            List<AirspaceCheckPointVm> pts = List.of(
                    new AirspaceCheckPointVm(10.770, 106.690, 50.0),
                    new AirspaceCheckPointVm(10.780, 106.710, 50.0));
            com.utm.registry.airspace.domain.model.SampledPathPoint sample = new com.utm.registry.airspace.domain.model.SampledPathPoint(
                    10.775, 106.700, 50.0, 0, 200.0);

            when(airspaceZoneRepository.findByStatus(AirspaceZoneStatus.ACTIVE)).thenReturn(List.of(testZone));
            when(airspaceZoneMapper.toVmList(List.of(testZone))).thenReturn(List.of(testZoneVm));
            when(spatialCalculationService.samplePolyline(pts, 200.0)).thenReturn(List.of(sample));
            when(spatialCalculationService.isPointInPolygon(10.775, 106.700, testPolygon)).thenReturn(true);

            AirspaceCheckPathResultVm overlappingResult = airspaceService.checkPath(
                    new AirspaceCheckPathVm(pts, 200.0, tfrStart.plusMinutes(30), tfrEnd.minusMinutes(30)));
            assertThat(overlappingResult.safe()).isFalse();
            assertThat(overlappingResult.violations()).hasSize(1);
            assertThat(overlappingResult.violations().getFirst().restriction()).isEqualTo("req_authorisation");
            assertThat(overlappingResult.violations().getFirst().zoneReason()).isEqualTo("population");

            AirspaceCheckPathResultVm nonOverlappingResult = airspaceService.checkPath(
                    new AirspaceCheckPathVm(pts, 200.0, tfrStart.minusHours(1), tfrStart.minusMinutes(5)));
            assertThat(nonOverlappingResult.safe()).isTrue();
            assertThat(nonOverlappingResult.violations()).isEmpty();
        }

        @Test
        @DisplayName("getAllZones supports filtering by ED-269 restriction and reason")
        void getAllZones_withRestrictionAndReasonFilters_returnsMatchingZones() {
            Page<AirspaceZone> mockPage = new PageImpl<>(List.of(testZone));
            when(airspaceZoneRepository.findAll(any(Specification.class), any(Pageable.class))).thenReturn(mockPage);
            when(airspaceZoneMapper.toVmList(List.of(testZone))).thenReturn(List.of(testZoneVm));

            AirspaceZoneListVm result = airspaceService.getAllZones(
                    null, null, "active", "prohibited", "sensitive", 20, 0);

            assertThat(result.total()).isEqualTo(1L);
            assertThat(result.items()).hasSize(1);
            verify(airspaceZoneRepository).findAll(any(Specification.class), any(Pageable.class));
        }
    }

    @Nested
    @DisplayName("Analytical 3D Segment-Prism Clipping, Spatial Index & O(1) Schedule Window Tests")
    class Analytical3DAndScheduleTests {

        private AirspaceServiceImpl analyticalService;

        @BeforeEach
        void setUpAnalyticalService() {
            analyticalService = AirspaceServiceTestAssembler.assemble(
                    airspaceZoneRepository,
                    airspaceZoneMapper,
                    SpatialCalculationService.createDefault(),
                    hubQueryPort,
                    openaipFeedReader);
        }

        private AirspaceZoneVm toZoneVm(AirspaceZone zone, GeoJsonPolygonVm geometry) {
            return new AirspaceZoneVm(
                    zone.getId(),
                    zone.getCode(),
                    zone.getHubId(),
                    zone.getName(),
                    zone.getZoneType(),
                    zone.getAltitudeCeiling(),
                    geometry,
                    zone.getStatus(),
                    zone.getDescription(),
                    ZonedDateTime.now(),
                    "admin",
                    ZonedDateTime.now(),
                    "admin");
        }

        @Test
        @DisplayName("checkPath eliminates 3D climbing false positives above NFZ ceiling and locates exact entry when penetrating")
        void checkPath_climbingOverNoFlyZone_eliminatesFalsePositiveAndDetectsTrueEntry() {
            GeoJsonPolygonVm nfzPoly = new GeoJsonPolygonVm("Polygon", List.of(List.of(
                    List.of(106.700, 10.770),
                    List.of(106.710, 10.770),
                    List.of(106.710, 10.780),
                    List.of(106.700, 10.780),
                    List.of(106.700, 10.770))));
            AirspaceZone nfz = AirspaceZone.builder()
                    .id("zone-climb-nfz")
                    .code("ASZ-CLMB")
                    .name("Central Restricted Tower")
                    .zoneType(AirspaceZoneType.NO_FLY_ZONE)
                    .altitudeFloor(0.0)
                    .altitudeCeiling(120.0)
                    .geometry(new GeoJsonPolygon("Polygon", nfzPoly.coordinates()))
                    .status(AirspaceZoneStatus.ACTIVE)
                    .build();
            AirspaceZoneVm nfzVm = toZoneVm(nfz, nfzPoly);

            when(airspaceZoneRepository.findByStatus(AirspaceZoneStatus.ACTIVE)).thenReturn(List.of(nfz));
            when(airspaceZoneMapper.toVmList(List.of(nfz))).thenReturn(List.of(nfzVm));

            AirspaceCheckPathVm safeClimbPath = new AirspaceCheckPathVm(
                    List.of(
                            new AirspaceCheckPointVm(10.775, 106.680, 50.0),
                            new AirspaceCheckPointVm(10.775, 106.720, 250.0)),
                    200.0);
            AirspaceCheckPathResultVm safeResult = analyticalService.checkPath(safeClimbPath);
            assertThat(safeResult.safe()).isTrue();
            assertThat(safeResult.violations()).isEmpty();

            AirspaceCheckPathVm penetratingClimbPath = new AirspaceCheckPathVm(
                    List.of(
                            new AirspaceCheckPointVm(10.775, 106.690, 50.0),
                            new AirspaceCheckPointVm(10.775, 106.710, 150.0)),
                    200.0);
            AirspaceCheckPathResultVm conflictResult = analyticalService.checkPath(penetratingClimbPath);
            assertThat(conflictResult.safe()).isFalse();
            assertThat(conflictResult.violations()).hasSize(1);
            assertThat(conflictResult.violations().getFirst().conflictPoint().lon()).isBetween(106.6999, 106.7001);
            assertThat(conflictResult.violations().getFirst().conflictPoint().alt()).isBetween(99.9, 100.1);
        }

        @Test
        @DisplayName("checkPath respects interior polygon holes and flags exact boundary exit into solid ring")
        void checkPath_polygonWithInteriorHole_exemptsHoleAndFlagsSolidRing() {
            GeoJsonPolygonVm ringWithHole = new GeoJsonPolygonVm("Polygon", List.of(
                    List.of(
                            List.of(106.690, 10.770),
                            List.of(106.710, 10.770),
                            List.of(106.710, 10.790),
                            List.of(106.690, 10.790),
                            List.of(106.690, 10.770)),
                    List.of(
                            List.of(106.696, 10.776),
                            List.of(106.704, 10.776),
                            List.of(106.704, 10.784),
                            List.of(106.696, 10.784),
                            List.of(106.696, 10.776))));
            AirspaceZone hollowNfz = AirspaceZone.builder()
                    .id("zone-hollow-nfz")
                    .code("ASZ-HOLE")
                    .name("Ring Perimeter Restriction")
                    .zoneType(AirspaceZoneType.NO_FLY_ZONE)
                    .altitudeFloor(0.0)
                    .altitudeCeiling(120.0)
                    .geometry(new GeoJsonPolygon("Polygon", ringWithHole.coordinates()))
                    .status(AirspaceZoneStatus.ACTIVE)
                    .build();
            AirspaceZoneVm hollowVm = toZoneVm(hollowNfz, ringWithHole);

            when(airspaceZoneRepository.findByStatus(AirspaceZoneStatus.ACTIVE)).thenReturn(List.of(hollowNfz));
            when(airspaceZoneMapper.toVmList(List.of(hollowNfz))).thenReturn(List.of(hollowVm));

            AirspaceCheckPathResultVm insideHole = analyticalService.checkPath(new AirspaceCheckPathVm(
                    List.of(
                            new AirspaceCheckPointVm(10.780, 106.698, 60.0),
                            new AirspaceCheckPointVm(10.780, 106.702, 60.0)),
                    200.0));
            assertThat(insideHole.safe()).isTrue();
            assertThat(insideHole.violations()).isEmpty();

            AirspaceCheckPathResultVm exitingHole = analyticalService.checkPath(new AirspaceCheckPathVm(
                    List.of(
                            new AirspaceCheckPointVm(10.780, 106.700, 60.0),
                            new AirspaceCheckPointVm(10.780, 106.708, 60.0)),
                    200.0));
            assertThat(exitingHole.safe()).isFalse();
            assertThat(exitingHole.violations()).hasSize(1);
            assertThat(exitingHole.violations().getFirst().conflictPoint().lon()).isBetween(106.7039, 106.7041);
        }

        @Test
        @DisplayName("checkPath lazily subtracts permissive HUB_ZONE prisms and 120m ground terminals from HUB_CORRIDOR floor violations")
        void checkPath_hubCorridorBelowFloor_subtractsPermissiveHubZoneAndTerminalCircle() {
            GeoJsonPolygonVm corridorPoly = new GeoJsonPolygonVm("Polygon", List.of(List.of(
                    List.of(106.690, 10.770),
                    List.of(106.730, 10.770),
                    List.of(106.730, 10.790),
                    List.of(106.690, 10.790),
                    List.of(106.690, 10.770))));
            GeoJsonPolygonVm hubPoly = new GeoJsonPolygonVm("Polygon", List.of(List.of(
                    List.of(106.695, 10.775),
                    List.of(106.705, 10.775),
                    List.of(106.705, 10.785),
                    List.of(106.695, 10.785),
                    List.of(106.695, 10.775))));

            AirspaceZone corridor = AirspaceZone.builder()
                    .id("zone-corr-1")
                    .code("ASZ-CORR")
                    .name("River Flight Corridor")
                    .zoneType(AirspaceZoneType.HUB_CORRIDOR)
                    .altitudeFloor(20.0)
                    .altitudeCeiling(150.0)
                    .priority(10)
                    .geometry(new GeoJsonPolygon("Polygon", corridorPoly.coordinates()))
                    .status(AirspaceZoneStatus.ACTIVE)
                    .build();
            AirspaceZone hubZone = AirspaceZone.builder()
                    .id("zone-hub-1")
                    .code("ASZ-HUB1")
                    .name("Vertiport Terminal Zone")
                    .zoneType(AirspaceZoneType.HUB_ZONE)
                    .altitudeFloor(0.0)
                    .altitudeCeiling(150.0)
                    .priority(20)
                    .geometry(new GeoJsonPolygon("Polygon", hubPoly.coordinates()))
                    .status(AirspaceZoneStatus.ACTIVE)
                    .build();

            when(airspaceZoneRepository.findByStatus(AirspaceZoneStatus.ACTIVE))
                    .thenReturn(List.of(corridor, hubZone));
            when(airspaceZoneMapper.toVmList(List.of(hubZone, corridor)))
                    .thenReturn(List.of(toZoneVm(hubZone, hubPoly), toZoneVm(corridor, corridorPoly)));

            AirspaceCheckPathResultVm insideHubOnly = analyticalService.checkPath(new AirspaceCheckPathVm(
                    List.of(
                            new AirspaceCheckPointVm(10.780, 106.697, 8.0),
                            new AirspaceCheckPointVm(10.780, 106.703, 8.0)),
                    200.0));
            assertThat(insideHubOnly.safe()).isTrue();

            AirspaceCheckPathResultVm leavesHubLow = analyticalService.checkPath(new AirspaceCheckPathVm(
                    List.of(
                            new AirspaceCheckPointVm(10.780, 106.700, 10.0),
                            new AirspaceCheckPointVm(10.780, 106.720, 10.0)),
                    200.0));
            assertThat(leavesHubLow.safe()).isFalse();
            assertThat(leavesHubLow.violations()).hasSize(1);
            assertThat(leavesHubLow.violations().getFirst().zoneId()).isEqualTo("zone-corr-1");
            assertThat(leavesHubLow.violations().getFirst().conflictPoint().lon()).isBetween(106.7049, 106.7051);

            AirspaceCheckPathResultVm groundTakeoffWithin120m = analyticalService.checkPath(new AirspaceCheckPathVm(
                    List.of(
                            new AirspaceCheckPointVm(10.780, 106.7150, 0.0),
                            new AirspaceCheckPointVm(10.780, 106.7155, 25.0)),
                    200.0));
            assertThat(groundTakeoffWithin120m.safe()).isTrue();
        }

        @Test
        @DisplayName("isZoneEffectiveInWindow evaluates exact O(1) intervals, midnight wrap-around, and >=3-char weekday tokens")
        void isZoneEffectiveInWindow_exactIntervalsMidnightWrapAndWeekdayLength() {
            AirspaceZone ambiguousDayZone = AirspaceZone.builder()
                    .id("zone-sched-ambig")
                    .status(AirspaceZoneStatus.ACTIVE)
                    .schedule(java.util.Map.of(
                            "daysOfWeek", List.of("S"),
                            "startTime", "08:00",
                            "endTime", "18:00",
                            "timezone", "UTC"))
                    .build();
            assertThat(analyticalService.isZoneEffective(
                    ambiguousDayZone, ZonedDateTime.parse("2026-11-28T10:00:00Z"))).isFalse();
            assertThat(analyticalService.isZoneEffective(
                    ambiguousDayZone, ZonedDateTime.parse("2026-11-29T10:00:00Z"))).isFalse();

            AirspaceZone overnightZone = AirspaceZone.builder()
                    .id("zone-sched-night")
                    .status(AirspaceZoneStatus.ACTIVE)
                    .schedule(java.util.Map.of(
                            "daysOfWeek", List.of("FRI"),
                            "startTime", "22:00",
                            "endTime", "06:00",
                            "timezone", "UTC"))
                    .build();
            assertThat(analyticalService.isZoneEffectiveInWindow(
                    overnightZone,
                    ZonedDateTime.parse("2026-11-27T23:00:00Z"),
                    ZonedDateTime.parse("2026-11-27T23:30:00Z"))).isTrue();
            assertThat(analyticalService.isZoneEffectiveInWindow(
                    overnightZone,
                    ZonedDateTime.parse("2026-11-28T02:00:00Z"),
                    ZonedDateTime.parse("2026-11-28T03:00:00Z"))).isTrue();
            assertThat(analyticalService.isZoneEffectiveInWindow(
                    overnightZone,
                    ZonedDateTime.parse("2026-11-27T10:00:00Z"),
                    ZonedDateTime.parse("2026-11-27T15:00:00Z"))).isFalse();
            assertThat(analyticalService.isZoneEffectiveInWindow(
                    overnightZone,
                    ZonedDateTime.parse("2026-11-29T02:00:00Z"),
                    ZonedDateTime.parse("2026-11-29T03:00:00Z"))).isFalse();

            AirspaceZone narrowWindowZone = AirspaceZone.builder()
                    .id("zone-sched-narrow")
                    .status(AirspaceZoneStatus.ACTIVE)
                    .schedule(java.util.Map.of(
                            "daysOfWeek", List.of("MONDAY"),
                            "startTime", "10:01",
                            "endTime", "10:05",
                            "timezone", "UTC"))
                    .build();
            assertThat(analyticalService.isZoneEffectiveInWindow(
                    narrowWindowZone,
                    ZonedDateTime.parse("2026-11-22T00:00:00Z"),
                    ZonedDateTime.parse("2026-11-24T00:00:00Z"))).isTrue();
            assertThat(analyticalService.isZoneEffectiveInWindow(
                    narrowWindowZone,
                    ZonedDateTime.parse("2026-11-23T12:00:00Z"),
                    ZonedDateTime.parse("2026-11-30T11:00:00Z"))).isTrue();
            assertThat(analyticalService.isZoneEffectiveInWindow(
                    narrowWindowZone,
                    ZonedDateTime.parse("2026-11-23T12:00:00Z"),
                    ZonedDateTime.parse("2026-11-30T09:00:00Z"))).isFalse();
        }
    }
}
