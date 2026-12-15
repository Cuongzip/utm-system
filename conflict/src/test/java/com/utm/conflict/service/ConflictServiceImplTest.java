package com.utm.conflict.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utm.commonlibrary.ai.LlmReasoningClient;
import com.utm.commonlibrary.exception.BadRequestException;
import com.utm.commonlibrary.exception.NotFoundException;
import com.utm.conflict.ConflictTestAssembler;
import com.utm.conflict.api.viewmodel.client.AirspaceCheckResponseVm;
import com.utm.conflict.api.viewmodel.client.FlightBriefVm;
import com.utm.conflict.api.viewmodel.client.LocationVm;
import com.utm.conflict.api.viewmodel.client.TelemetryBriefVm;
import com.utm.conflict.api.viewmodel.conflict.ConflictPostVm;
import com.utm.conflict.api.viewmodel.conflict.ConflictResolvePostVm;
import com.utm.conflict.api.viewmodel.conflict.ConflictVm;
import com.utm.conflict.application.ConflictDetectionService;
import com.utm.conflict.application.ConflictServiceImpl;
import com.utm.conflict.domain.model.ConflictSeverity;
import com.utm.conflict.domain.model.ConflictStatus;
import com.utm.conflict.domain.model.ConflictType;
import com.utm.conflict.domain.model.ResolutionStrategy;
import com.utm.conflict.infrastructure.config.ServiceUrlConfig;
import com.utm.conflict.infrastructure.mapper.ConflictMapper;
import com.utm.conflict.infrastructure.persistence.entity.Conflict;
import com.utm.conflict.infrastructure.persistence.repository.ConflictRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentMatchers;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;

import java.time.ZonedDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("Unit Tests: ConflictServiceImpl (Specification-Driven)")
class ConflictServiceImplTest {

    private static final String CONFLICT_ID = "conflict-123-uuid";
    private static final String PRIMARY_FLIGHT_ID = "flight-001-uuid";
    private static final String SECONDARY_FLIGHT_ID = "flight-002-uuid";
    private static final String HUB_ID = "hub-alpha-uuid";

    @Mock
    private ConflictRepository conflictRepository;

    @Mock
    private ConflictMapper conflictMapper;

    @Mock
    private ObjectMapper objectMapper;

    private ConflictServiceImpl conflictService;

    private Conflict testConflict;
    private ConflictVm testConflictVm;

    @BeforeEach
    void setUp() {
        conflictService = ConflictTestAssembler.assembleConflictService(
                conflictRepository, conflictMapper, objectMapper, null, null, null, null);
        testConflict = Conflict.builder()
                .id(CONFLICT_ID)
                .conflictType(ConflictType.LOSS_OF_SEPARATION)
                .severity(ConflictSeverity.CRITICAL)
                .status(ConflictStatus.DETECTED)
                .primaryFlightId(PRIMARY_FLIGHT_ID)
                .secondaryFlightId(SECONDARY_FLIGHT_ID)
                .hubId(HUB_ID)
                .detectedAt(ZonedDateTime.now())
                .detectionMethod("automated_telemetry")
                .locationLat(10.7769)
                .locationLon(106.7009)
                .altitude(120.0)
                .separationDistance(45.0)
                .minSeparationDistance(40.0)
                .verticalSeparation(10.0)
                .maxSeverity(ConflictSeverity.CRITICAL)
                .timeToConflictSec(30)
                .description("Loss of separation between FL-001 and FL-002")
                .build();

        testConflictVm = new ConflictVm(
                CONFLICT_ID,
                ConflictType.LOSS_OF_SEPARATION,
                ConflictSeverity.CRITICAL,
                ConflictStatus.DETECTED,
                PRIMARY_FLIGHT_ID,
                SECONDARY_FLIGHT_ID,
                HUB_ID,
                ZonedDateTime.now(),
                "automated_telemetry",
                new LocationVm(10.7769, 106.7009),
                120.0,
                45.0,
                40.0,
                10.0,
                ConflictSeverity.CRITICAL,
                30,
                "Loss of separation between FL-001 and FL-002",
                null,
                Collections.emptyMap(),
                null,
                null,
                ZonedDateTime.now(),
                "system",
                ZonedDateTime.now(),
                "system");
        org.mockito.Mockito.lenient().doCallRealMethod()
                .when(conflictMapper).markResolved(any(), any(), any(), any(), any());
    }

    @Nested
    @DisplayName("getAllConflicts")
    class GetAllConflicts {

        @Test
        @DisplayName("whenNoFilters_returnsAllOrderedByDetectedAtDesc")
        void whenNoFilters_returnsAllOrderedByDetectedAtDesc() {
            when(conflictRepository.findAllByOrderByDetectedAtDesc()).thenReturn(List.of(testConflict));
            when(conflictMapper.toVmList(List.of(testConflict))).thenReturn(List.of(testConflictVm));

            List<ConflictVm> result = conflictService.getAllConflicts(null, null, null);

            assertThat(result).hasSize(1);
            assertThat(result.getFirst().id()).isEqualTo(CONFLICT_ID);
            verify(conflictRepository).findAllByOrderByDetectedAtDesc();
        }

        @Test
        @DisplayName("whenFilterByStatus_queriesWithSpecification")
        void whenFilterByStatus_queriesWithSpecification() {
            when(conflictRepository.findAll(ArgumentMatchers.<Specification<Conflict>>any(), any(Sort.class)))
                    .thenReturn(List.of(testConflict));
            when(conflictMapper.toVmList(List.of(testConflict))).thenReturn(List.of(testConflictVm));

            List<ConflictVm> result = conflictService.getAllConflicts("detected", null, null);

            assertThat(result).hasSize(1);
            verify(conflictRepository).findAll(ArgumentMatchers.<Specification<Conflict>>any(), any(Sort.class));
        }

        @Test
        @DisplayName("whenFilterBySeverity_queriesWithSpecification")
        void whenFilterBySeverity_queriesWithSpecification() {
            when(conflictRepository.findAll(ArgumentMatchers.<Specification<Conflict>>any(), any(Sort.class)))
                    .thenReturn(List.of(testConflict));
            when(conflictMapper.toVmList(List.of(testConflict))).thenReturn(List.of(testConflictVm));

            List<ConflictVm> result = conflictService.getAllConflicts(null, "critical", null);

            assertThat(result).hasSize(1);
            verify(conflictRepository).findAll(ArgumentMatchers.<Specification<Conflict>>any(), any(Sort.class));
        }

        @Test
        @DisplayName("whenFilterByFlightId_queriesWithSpecification")
        void whenFilterByFlightId_queriesWithSpecification() {
            when(conflictRepository.findAll(ArgumentMatchers.<Specification<Conflict>>any(), any(Sort.class)))
                    .thenReturn(List.of(testConflict));
            when(conflictMapper.toVmList(List.of(testConflict))).thenReturn(List.of(testConflictVm));

            List<ConflictVm> result = conflictService.getAllConflicts(null, null, PRIMARY_FLIGHT_ID);

            assertThat(result).hasSize(1);
            verify(conflictRepository).findAll(ArgumentMatchers.<Specification<Conflict>>any(), any(Sort.class));
        }

        @Test
        @DisplayName("whenAllFiltersApplied_queriesWithCombinedSpecification")
        void whenAllFiltersApplied_queriesWithCombinedSpecification() {
            when(conflictRepository.findAll(ArgumentMatchers.<Specification<Conflict>>any(), any(Sort.class)))
                    .thenReturn(List.of(testConflict));
            when(conflictMapper.toVmList(List.of(testConflict))).thenReturn(List.of(testConflictVm));

            List<ConflictVm> result = conflictService.getAllConflicts("detected", "critical", PRIMARY_FLIGHT_ID);

            assertThat(result).hasSize(1);
            verify(conflictRepository).findAll(ArgumentMatchers.<Specification<Conflict>>any(), any(Sort.class));
        }
    }

    @Nested
    @DisplayName("getActiveConflicts")
    class GetActiveConflicts {

        @Test
        @DisplayName("whenCalled_returnsPrioritizedActiveConflicts")
        void whenCalled_returnsPrioritizedActiveConflicts() {
            when(conflictRepository.findActivePrioritized(anyList())).thenReturn(List.of(testConflict));
            when(conflictMapper.toVmList(List.of(testConflict))).thenReturn(List.of(testConflictVm));

            List<ConflictVm> result = conflictService.getActiveConflicts();

            assertThat(result).hasSize(1);
            assertThat(result.getFirst().status()).isEqualTo(ConflictStatus.DETECTED);
            verify(conflictRepository).findActivePrioritized(anyList());
        }
    }

    @Nested
    @DisplayName("getConflictById")
    class GetConflictById {

        @Test
        @DisplayName("whenFound_returnsMappedVm")
        void whenFound_returnsMappedVm() {
            when(conflictRepository.findById(CONFLICT_ID)).thenReturn(Optional.of(testConflict));
            when(conflictMapper.toVm(testConflict)).thenReturn(testConflictVm);

            ConflictVm result = conflictService.getConflictById(CONFLICT_ID);

            assertThat(result).isNotNull();
            assertThat(result.id()).isEqualTo(CONFLICT_ID);
            assertThat(result.primaryFlightId()).isEqualTo(PRIMARY_FLIGHT_ID);
        }

        @Test
        @DisplayName("whenNotFound_throwsNotFoundException")
        void whenNotFound_throwsNotFoundException() {
            when(conflictRepository.findById("unknown-id")).thenReturn(Optional.empty());

            assertThatThrownBy(() -> conflictService.getConflictById("unknown-id"))
                    .isInstanceOf(NotFoundException.class)
                    .hasMessage("Airspace conflict is not found")
                    .extracting(ex -> ((NotFoundException) ex).getParams().get("id"))
                    .isEqualTo("unknown-id");
        }
    }

    @Nested
    @DisplayName("createConflict")
    class CreateConflict {

        @Test
        @DisplayName("whenActiveConflictOfSameTypeExists_updatesExistingAndReturns")
        void whenActiveConflictOfSameTypeExists_updatesExistingAndReturns() {
            ConflictPostVm postVm = new ConflictPostVm(
                    PRIMARY_FLIGHT_ID,
                    SECONDARY_FLIGHT_ID,
                    "loss_of_separation",
                    "critical",
                    "new-hub-uuid",
                    10.7780,
                    106.7020,
                    125.0,
                    35.0,
                    8.0,
                    20,
                    "Updated separation breach");

            testConflict.setHubId(null);
            when(conflictRepository.findActiveBetweenFlights(eq(PRIMARY_FLIGHT_ID), eq(SECONDARY_FLIGHT_ID), anyList()))
                    .thenReturn(List.of(testConflict));
            when(conflictRepository.save(testConflict)).thenReturn(testConflict);
            when(conflictMapper.toVm(testConflict)).thenReturn(testConflictVm);

            ConflictVm result = conflictService.createConflict(postVm, "atc_user");

            assertThat(result).isNotNull();
            assertThat(testConflict.getHubId()).isEqualTo("new-hub-uuid");
            verify(conflictMapper).updateEntityFromPostVm(testConflict, postVm);
            verify(conflictRepository).save(testConflict);
        }

        @Test
        @DisplayName("whenNoActiveConflictExists_createsNewAndReturns")
        void whenNoActiveConflictExists_createsNewAndReturns() {
            ConflictPostVm postVm = new ConflictPostVm(
                    PRIMARY_FLIGHT_ID,
                    SECONDARY_FLIGHT_ID,
                    "loss_of_separation",
                    "critical",
                    HUB_ID,
                    10.7780,
                    106.7020,
                    125.0,
                    35.0,
                    8.0,
                    20,
                    "New separation breach");

            when(conflictRepository.findActiveBetweenFlights(eq(PRIMARY_FLIGHT_ID), eq(SECONDARY_FLIGHT_ID), anyList()))
                    .thenReturn(Collections.emptyList());
            when(conflictMapper.toEntity(postVm, "atc_user")).thenReturn(testConflict);
            when(conflictRepository.save(testConflict)).thenReturn(testConflict);
            when(conflictMapper.toVm(testConflict)).thenReturn(testConflictVm);

            ConflictVm result = conflictService.createConflict(postVm, "atc_user");

            assertThat(result).isNotNull();
            assertThat(result.id()).isEqualTo(CONFLICT_ID);
            verify(conflictRepository).save(testConflict);
        }

        @Test
        @DisplayName("whenInvalidConflictType_defaultsToGeofenceViolation")
        void whenInvalidConflictType_defaultsToGeofenceViolation() {
            ConflictPostVm postVm = new ConflictPostVm(
                    PRIMARY_FLIGHT_ID,
                    null,
                    "invalid_type_string",
                    "high",
                    null,
                    10.7780,
                    106.7020,
                    125.0,
                    35.0,
                    8.0,
                    20,
                    "Geofence breach");

            when(conflictRepository.findByPrimaryFlightIdAndStatusIn(eq(PRIMARY_FLIGHT_ID), anyList()))
                    .thenReturn(Collections.emptyList());
            when(conflictMapper.toEntity(postVm, "system")).thenReturn(testConflict);
            when(conflictRepository.save(testConflict)).thenReturn(testConflict);
            when(conflictMapper.toVm(testConflict)).thenReturn(testConflictVm);

            ConflictVm result = conflictService.createConflict(postVm, null);

            assertThat(result).isNotNull();
            verify(conflictMapper).toEntity(postVm, "system");
        }
    }

    @Nested
    @DisplayName("acknowledgeConflict")
    class AcknowledgeConflict {

        @Test
        @DisplayName("whenStatusDetected_transitionsToAcknowledged")
        void whenStatusDetected_transitionsToAcknowledged() {
            testConflict.setStatus(ConflictStatus.DETECTED);
            when(conflictRepository.findById(CONFLICT_ID)).thenReturn(Optional.of(testConflict));
            when(conflictRepository.save(testConflict)).thenReturn(testConflict);
            when(conflictMapper.toVm(testConflict)).thenReturn(testConflictVm);

            ConflictVm result = conflictService.acknowledgeConflict(CONFLICT_ID, "atc_officer");

            assertThat(result).isNotNull();
            assertThat(testConflict.getStatus()).isEqualTo(ConflictStatus.ACKNOWLEDGED);
            verify(conflictRepository).save(testConflict);
        }

        @Test
        @DisplayName("whenStatusNotified_transitionsToAcknowledged")
        void whenStatusNotified_transitionsToAcknowledged() {
            testConflict.setStatus(ConflictStatus.NOTIFIED);
            when(conflictRepository.findById(CONFLICT_ID)).thenReturn(Optional.of(testConflict));
            when(conflictRepository.save(testConflict)).thenReturn(testConflict);
            when(conflictMapper.toVm(testConflict)).thenReturn(testConflictVm);

            ConflictVm result = conflictService.acknowledgeConflict(CONFLICT_ID, null);

            assertThat(result).isNotNull();
            assertThat(testConflict.getStatus()).isEqualTo(ConflictStatus.ACKNOWLEDGED);
            verify(conflictRepository).save(testConflict);
        }

        @Test
        @DisplayName("whenStatusAlreadyResolving_doesNotOverrideStatus")
        void whenStatusAlreadyResolving_doesNotOverrideStatus() {
            testConflict.setStatus(ConflictStatus.RESOLVING);
            when(conflictRepository.findById(CONFLICT_ID)).thenReturn(Optional.of(testConflict));
            when(conflictRepository.save(testConflict)).thenReturn(testConflict);
            when(conflictMapper.toVm(testConflict)).thenReturn(testConflictVm);

            ConflictVm result = conflictService.acknowledgeConflict(CONFLICT_ID, "atc_officer");

            assertThat(result).isNotNull();
            assertThat(testConflict.getStatus()).isEqualTo(ConflictStatus.RESOLVING);
            verify(conflictRepository).save(testConflict);
        }

        @Test
        @DisplayName("whenNotFound_throwsNotFoundException")
        void whenNotFound_throwsNotFoundException() {
            when(conflictRepository.findById("unknown-id")).thenReturn(Optional.empty());

            assertThatThrownBy(() -> conflictService.acknowledgeConflict("unknown-id", "atc_officer"))
                    .isInstanceOf(NotFoundException.class)
                    .hasMessage("Airspace conflict is not found")
                    .extracting(ex -> ((NotFoundException) ex).getParams().get("id"))
                    .isEqualTo("unknown-id");

            verify(conflictRepository, never()).save(any(Conflict.class));
        }
    }

    @Nested
    @DisplayName("resolveConflict")
    class ResolveConflict {

        @Test
        @DisplayName("whenFound_transitionsToResolvedSavesActionsAndReturns")
        void whenFound_transitionsToResolvedSavesActionsAndReturns() {
            Map<String, Object> actions = Map.of("targetAltitudeM", 150.0, "command", "CLIMB");
            ConflictResolvePostVm resolveVm = new ConflictResolvePostVm("altitude_change", actions);

            when(conflictRepository.findById(CONFLICT_ID)).thenReturn(Optional.of(testConflict));
            when(conflictRepository.save(testConflict)).thenReturn(testConflict);
            when(conflictMapper.toVm(testConflict)).thenReturn(testConflictVm);

            ConflictVm result = conflictService.resolveConflict(CONFLICT_ID, resolveVm, "atc_supervisor");

            assertThat(result).isNotNull();
            assertThat(testConflict.getStatus()).isEqualTo(ConflictStatus.RESOLVED);
            assertThat(testConflict.getResolutionStrategy()).isEqualTo(ResolutionStrategy.ALTITUDE_CHANGE);
            assertThat(testConflict.getResolutionActions()).containsEntry("targetAltitudeM", 150.0)
                    .containsEntry("command", "CLIMB");
            assertThat(testConflict.getResolvedAt()).isNotNull();
            assertThat(testConflict.getResolvedBy()).isEqualTo("atc_supervisor");
            verify(conflictRepository).save(testConflict);
        }

        @Test
        @DisplayName("whenAlreadyResolved_throwsBadRequestException")
        void whenAlreadyResolved_throwsBadRequestException() {
            testConflict.setStatus(ConflictStatus.RESOLVED);
            ConflictResolvePostVm resolveVm = new ConflictResolvePostVm("reroute", Map.of("key", "value"));

            when(conflictRepository.findById(CONFLICT_ID)).thenReturn(Optional.of(testConflict));

            assertThatThrownBy(() -> conflictService.resolveConflict(CONFLICT_ID, resolveVm, null))
                    .isInstanceOf(BadRequestException.class);
            verify(conflictRepository, never()).save(any(Conflict.class));
        }

        @Test
        @DisplayName("whenNotFound_throwsNotFoundException")
        void whenNotFound_throwsNotFoundException() {
            ConflictResolvePostVm resolveVm = new ConflictResolvePostVm("hover", Map.of());
            when(conflictRepository.findById("unknown-id")).thenReturn(Optional.empty());

            assertThatThrownBy(() -> conflictService.resolveConflict("unknown-id", resolveVm, "atc_officer"))
                    .isInstanceOf(NotFoundException.class)
                    .hasMessage("Airspace conflict is not found")
                    .extracting(ex -> ((NotFoundException) ex).getParams().get("id"))
                    .isEqualTo("unknown-id");

            verify(conflictRepository, never()).save(any(Conflict.class));
        }

        @Test
        @DisplayName("whenUnsupportedStrategy_throwsBadRequestException")
        void whenUnsupportedStrategy_throwsBadRequestException() {
            ConflictResolvePostVm invalidVm = new ConflictResolvePostVm("invalid_strategy_xyz", Map.of());
            when(conflictRepository.findById(CONFLICT_ID)).thenReturn(Optional.of(testConflict));

            assertThatThrownBy(() -> conflictService.resolveConflict(CONFLICT_ID, invalidVm, "atc_supervisor"))
                    .isInstanceOf(BadRequestException.class);
            verify(conflictRepository, never()).save(any(Conflict.class));
        }

        @Test
        @DisplayName("whenTacticalResolution_registersGraceWindowAndResolvesLinkedEmergencyIncidents")
        void whenTacticalResolution_registersGraceWindowAndResolvesLinkedEmergencyIncidents() {
            var mockRest = org.mockito.Mockito.mock(org.springframework.web.client.RestClient.class);
            var getUriSpec = org.mockito.Mockito.mock(org.springframework.web.client.RestClient.RequestHeadersUriSpec.class);
            var getHdrSpec = org.mockito.Mockito.mock(org.springframework.web.client.RestClient.RequestHeadersSpec.class);
            var getResp = org.mockito.Mockito.mock(org.springframework.web.client.RestClient.ResponseSpec.class);
            var postUriSpec = org.mockito.Mockito.mock(org.springframework.web.client.RestClient.RequestBodyUriSpec.class);
            var postSpec = org.mockito.Mockito.mock(org.springframework.web.client.RestClient.RequestBodySpec.class);
            var postResp = org.mockito.Mockito.mock(org.springframework.web.client.RestClient.ResponseSpec.class);
            var mockDetector = org.mockito.Mockito.mock(ConflictDetectionService.class);

            var urlCfg = new ServiceUrlConfig(
                    "http://flight-ops-service:8086",
                    "http://telemetry-gateway-service:8089",
                    "http://registry-service:8083",
                    "http://registry-service:8083",
                    "http://alert:8093",
                    "http://emergency:8096");

            org.mockito.Mockito.doReturn(getUriSpec).when(mockRest).get();
            org.mockito.Mockito.doReturn(getHdrSpec).when(getUriSpec).uri(org.mockito.ArgumentMatchers.anyString());
            org.mockito.Mockito.doReturn(getResp).when(getHdrSpec).retrieve();
            when(getResp.body(FlightBriefVm.class)).thenReturn(
                    new FlightBriefVm(PRIMARY_FLIGHT_ID, "FL-001", "drn-1", HUB_ID));

            org.mockito.Mockito.doReturn(postUriSpec).when(mockRest).post();
            org.mockito.Mockito.doAnswer(inv -> postSpec).when(postUriSpec).uri(org.mockito.ArgumentMatchers.anyString());
            org.mockito.Mockito.doAnswer(inv -> postSpec).when(postSpec).contentType(any());
            org.mockito.Mockito.doAnswer(inv -> postSpec).when(postSpec).body(any(Object.class));
            org.mockito.Mockito.doAnswer(inv -> postResp).when(postSpec).retrieve();
            org.mockito.Mockito.doReturn(org.springframework.http.ResponseEntity.ok().build()).when(postResp).toBodilessEntity();

            ConflictServiceImpl fullService = ConflictTestAssembler.assembleConflictService(
                    conflictRepository, conflictMapper, new ObjectMapper(), mockRest, urlCfg, null, mockDetector);
            try {
                when(conflictRepository.findById(CONFLICT_ID)).thenReturn(Optional.of(testConflict));
                when(conflictRepository.save(testConflict)).thenReturn(testConflict);
                when(conflictMapper.toVm(testConflict)).thenReturn(testConflictVm);

                fullService.resolveConflict(
                        CONFLICT_ID,
                        new ConflictResolvePostVm("altitude_change", Map.of("targetAltitude", 130.0)),
                        "atc_supervisor");

                verify(mockDetector).registerResolutionGraceWindow(
                        eq(PRIMARY_FLIGHT_ID), eq(SECONDARY_FLIGHT_ID), org.mockito.ArgumentMatchers.anyLong());
                verify(postUriSpec).uri(urlCfg.getDroneUrl() + "/api/v1/drones/drn-1/commands");
                verify(postUriSpec).uri(urlCfg.getAlertUrl() + "/api/v1/alerts/resolve-by-conflict/" + CONFLICT_ID);
                verify(postUriSpec).uri(urlCfg.getEmergencyUrl() + "/api/v1/emergency/incidents/resolve-by-conflict/" + CONFLICT_ID);
            } finally {
                fullService.shutdownScheduler();
            }
        }

        @Test
        @DisplayName("whenAppliedByForesight_registersGraceWindowAndSkipsDuplicateC2Dispatch")
        void whenAppliedByForesight_registersGraceWindowAndSkipsDuplicateC2Dispatch() {
            var mockRest = org.mockito.Mockito.mock(org.springframework.web.client.RestClient.class);
            var postUriSpec = org.mockito.Mockito.mock(org.springframework.web.client.RestClient.RequestBodyUriSpec.class);
            var postSpec = org.mockito.Mockito.mock(org.springframework.web.client.RestClient.RequestBodySpec.class);
            var postResp = org.mockito.Mockito.mock(org.springframework.web.client.RestClient.ResponseSpec.class);
            var mockDetector = org.mockito.Mockito.mock(ConflictDetectionService.class);

            var urlCfg = new ServiceUrlConfig(
                    "http://flight-ops-service:8086",
                    "http://telemetry-gateway-service:8089",
                    "http://registry-service:8083",
                    "http://registry-service:8083",
                    "http://alert:8093",
                    "http://emergency:8096");

            org.mockito.Mockito.doReturn(postUriSpec).when(mockRest).post();
            org.mockito.Mockito.doAnswer(inv -> postSpec).when(postUriSpec).uri(org.mockito.ArgumentMatchers.anyString());
            org.mockito.Mockito.doAnswer(inv -> postSpec).when(postSpec).contentType(any());
            org.mockito.Mockito.doAnswer(inv -> postSpec).when(postSpec).body(any(Object.class));
            org.mockito.Mockito.doAnswer(inv -> postResp).when(postSpec).retrieve();
            org.mockito.Mockito.doReturn(org.springframework.http.ResponseEntity.ok().build()).when(postResp).toBodilessEntity();

            ConflictServiceImpl fullService = ConflictTestAssembler.assembleConflictService(
                    conflictRepository, conflictMapper, new ObjectMapper(), mockRest, urlCfg, null, mockDetector);
            try {
                when(conflictRepository.findById(CONFLICT_ID)).thenReturn(Optional.of(testConflict));
                when(conflictRepository.save(testConflict)).thenReturn(testConflict);
                when(conflictMapper.toVm(testConflict)).thenReturn(testConflictVm);

                fullService.resolveConflict(
                        CONFLICT_ID,
                        new ConflictResolvePostVm(
                                "altitude_change",
                                Map.of("targetAltitude", 140.0, "appliedBy", "foresight_4d")),
                        "foresight-auto");

                verify(mockDetector).registerResolutionGraceWindow(
                        eq(PRIMARY_FLIGHT_ID), eq(SECONDARY_FLIGHT_ID), org.mockito.ArgumentMatchers.anyLong());
                verify(postUriSpec, never()).uri(urlCfg.getDroneUrl() + "/api/v1/drones/drn-1/commands");
                verify(postUriSpec).uri(urlCfg.getAlertUrl() + "/api/v1/alerts/resolve-by-conflict/" + CONFLICT_ID);
                verify(postUriSpec).uri(urlCfg.getEmergencyUrl() + "/api/v1/emergency/incidents/resolve-by-conflict/" + CONFLICT_ID);
            } finally {
                fullService.shutdownScheduler();
            }
        }
    }

    @Nested
    @DisplayName("getResolutionAdvice")
    class GetResolutionAdvice {

        @Test
        @DisplayName("whenAircraftSeparationConflict_returnsRankedAltitudeHoldRerouteOptions")
        void whenAircraftSeparationConflict_returnsThreeRankedOptions() {
            testConflict.setConflictType(ConflictType.HEAD_ON);
            testConflict.setAltitude(60.0);
            when(conflictRepository.findById(CONFLICT_ID)).thenReturn(Optional.of(testConflict));

            LocaleContextHolder.setLocale(Locale.forLanguageTag("vi"));
            try {
                var advice = conflictService.getResolutionAdvice(CONFLICT_ID);

                assertThat(advice).isNotNull();
                assertThat(advice.conflictId()).isEqualTo(CONFLICT_ID);
                assertThat(advice.summaryMessage()).isNotNull();
                assertThat(advice.summaryMessage().code()).isEqualTo("CONFLICT_GEOMETRY_SUMMARY");
                assertThat(advice.summary()).contains("Separation");
                assertThat(advice.options()).hasSize(3);
                assertThat(advice.options().get(0).rank()).isEqualTo(1);
                assertThat(advice.options().get(0).strategy()).isEqualTo("altitude_change");
                assertThat(advice.options().get(0).commandType()).isEqualTo("SET_ALTITUDE");
                assertThat(advice.options().get(0).rationaleMessage().code()).isEqualTo("CONFLICT_OPT_ALTITUDE_CHANGE");
                assertThat(advice.options().get(0).rationale()).contains("Adjust cruise altitude");
                assertThat(advice.options().get(1).strategy()).isEqualTo("hold");
                assertThat(advice.options().get(1).rationaleMessage().code()).isEqualTo("CONFLICT_OPT_TRAFFIC_HOLD");
                assertThat(advice.options().get(2).strategy()).isEqualTo("reroute");
                assertThat(advice.options().get(2).rationaleMessage().code())
                        .isIn("CONFLICT_OPT_TRAFFIC_BYPASS", "CONFLICT_OPT_TRAFFIC_BYPASS_CAUTION");
            } finally {
                LocaleContextHolder.resetLocaleContext();
            }
        }

        @Test
        @DisplayName("whenAirspaceBreachConflict_ranksRerouteFirst")
        void whenAirspaceBreachConflict_ranksRerouteFirst() {
            testConflict.setConflictType(ConflictType.AIRSPACE_BREACH);
            when(conflictRepository.findById(CONFLICT_ID)).thenReturn(Optional.of(testConflict));

            LocaleContextHolder.setLocale(Locale.forLanguageTag("vi"));
            try {
                var advice = conflictService.getResolutionAdvice(CONFLICT_ID);

                assertThat(advice.options()).hasSize(3);
                assertThat(advice.options().getFirst().strategy()).isEqualTo("reroute");
                assertThat(advice.options().getFirst().commandType()).isEqualTo("GOTO");
                assertThat(advice.options().getFirst().rationaleMessage().code())
                        .isEqualTo("CONFLICT_OPT_AIRSPACE_BYPASS");
            } finally {
                LocaleContextHolder.resetLocaleContext();
            }
        }

        @Test
        @DisplayName("whenHeadingAndSecondaryTelemetryAvailable_computesPerpendicularBypassAwayFromTrafficAndAiRefinement")
        void whenHeadingAndSecondaryTelemetryAvailable_computesPerpendicularBypassAndAiRefinement() {
            var restClient = org.springframework.web.client.RestClient.class;
            var mockRest = org.mockito.Mockito.mock(restClient);
            var uriSpec = org.mockito.Mockito.mock(org.springframework.web.client.RestClient.RequestHeadersUriSpec.class);
            var hdrSpec = org.mockito.Mockito.mock(org.springframework.web.client.RestClient.RequestHeadersSpec.class);
            var getResp = org.mockito.Mockito.mock(org.springframework.web.client.RestClient.ResponseSpec.class);
            var postUriSpec = org.mockito.Mockito.mock(org.springframework.web.client.RestClient.RequestBodyUriSpec.class);
            var postSpec = org.mockito.Mockito.mock(org.springframework.web.client.RestClient.RequestBodySpec.class);
            var postResp = org.mockito.Mockito.mock(org.springframework.web.client.RestClient.ResponseSpec.class);

            var urlCfg = new ServiceUrlConfig(
                    "http://flight-ops-service:8086",
                    "http://telemetry-gateway-service:8089",
                    "http://registry-service:8083",
                    "http://registry-service:8083",
                    "http://alert:8093",
                    "http://emergency:8096");

            TelemetryBriefVm primaryTel = new TelemetryBriefVm(
                    PRIMARY_FLIGHT_ID, "drn-1", 10.7769, 106.7009, 60.0, 15.0, 0.0, 0.0);
            TelemetryBriefVm secondaryTel = new TelemetryBriefVm(
                    SECONDARY_FLIGHT_ID, "drn-2", 10.7785, 106.7035, 65.0, 15.0, 270.0, 0.0);
            FlightBriefVm primaryBrief = new FlightBriefVm(PRIMARY_FLIGHT_ID, "FL-001", "drn-1", HUB_ID);
            var pTelHdr = org.mockito.Mockito.mock(org.springframework.web.client.RestClient.RequestHeadersSpec.class);
            var pTelResp = org.mockito.Mockito.mock(org.springframework.web.client.RestClient.ResponseSpec.class);
            var sTelHdr = org.mockito.Mockito.mock(org.springframework.web.client.RestClient.RequestHeadersSpec.class);
            var sTelResp = org.mockito.Mockito.mock(org.springframework.web.client.RestClient.ResponseSpec.class);
            org.mockito.Mockito.doReturn(getResp).when(hdrSpec).retrieve();
            org.mockito.Mockito.doReturn(pTelResp).when(pTelHdr).retrieve();
            org.mockito.Mockito.doReturn(sTelResp).when(sTelHdr).retrieve();
            when(getResp.body(FlightBriefVm.class)).thenReturn(primaryBrief);
            when(pTelResp.body(TelemetryBriefVm.class)).thenReturn(primaryTel);
            when(sTelResp.body(TelemetryBriefVm.class)).thenReturn(secondaryTel);
            org.mockito.Mockito.doReturn(uriSpec).when(mockRest).get();
            org.mockito.Mockito.doAnswer(inv -> {
                String url = inv.getArgument(0);
                if (url.contains("/flight/" + PRIMARY_FLIGHT_ID + "/latest")) return pTelHdr;
                if (url.contains("/flight/" + SECONDARY_FLIGHT_ID + "/latest")) return sTelHdr;
                return hdrSpec;
            }).when(uriSpec).uri(org.mockito.ArgumentMatchers.anyString());

            org.mockito.Mockito.doReturn(postUriSpec).when(mockRest).post();
            org.mockito.Mockito.doAnswer(inv -> postSpec).when(postUriSpec).uri(org.mockito.ArgumentMatchers.anyString());
            org.mockito.Mockito.doAnswer(inv -> postSpec).when(postSpec).contentType(any());
            org.mockito.Mockito.doAnswer(inv -> postSpec).when(postSpec).body(any(Object.class));
            org.mockito.Mockito.doAnswer(inv -> postResp).when(postSpec).retrieve();
            when(postResp.body(AirspaceCheckResponseVm.class))
                    .thenReturn(new AirspaceCheckResponseVm(true, List.of()));

            LlmReasoningClient mockLlm = org.mockito.Mockito.mock(LlmReasoningClient.class);
            when(mockLlm.isEnabled()).thenReturn(true);
            var localMapper = new ObjectMapper();
            org.mockito.Mockito.doAnswer(inv -> {
                Class<?> targetClass = inv.getArgument(2);
                String json = """
                        {
                          "summary": "AI verified convergence summary.",
                          "options": [{"rank": 1, "rationale": "Climb away from conflicting drone altitude."}]
                        }
                        """;
                return Optional.of(localMapper.readValue(json, targetClass));
            }).when(mockLlm).generateStructuredJson(
                    org.mockito.ArgumentMatchers.anyString(),
                    org.mockito.ArgumentMatchers.anyString(),
                    org.mockito.ArgumentMatchers.any(),
                    org.mockito.ArgumentMatchers.anyInt());

            ConflictServiceImpl geometryService = ConflictTestAssembler.assembleConflictService(
                    conflictRepository, conflictMapper, objectMapper, mockRest, urlCfg, mockLlm, null);

            testConflict.setConflictType(ConflictType.CONVERGENCE);
            when(conflictRepository.findById(CONFLICT_ID)).thenReturn(Optional.of(testConflict));

            var advice = geometryService.getResolutionAdvice(CONFLICT_ID);

            assertThat(advice.source()).isEqualTo("ai");
            assertThat(advice.summary()).isEqualTo("AI verified convergence summary.");
            var altOpt = advice.options().getFirst();
            assertThat(altOpt.recommendedActions()).containsKeys("targetAltitude", "targetAltitudeM");
            assertThat(altOpt.rationale()).isEqualTo("Climb away from conflicting drone altitude.");

            var rerouteOpt = advice.options().get(2);
            double chosenLon = ((Number) rerouteOpt.recommendedActions().get("longitude")).doubleValue();
            assertThat(chosenLon).isLessThan(106.7009);
        }
    }

    @Nested
    @DisplayName("resolveConformanceConflictsByFlight")
    class ResolveConformanceConflictsByFlight {

        @Test
        @DisplayName("auto-resolves single-flight conformance and equipment conflicts while preserving multi-flight conflicts")
        void resolveConformanceConflictsByFlight_resolvesOnlySingleFlightConformanceConflicts() {
            Conflict c2Conflict = Conflict.builder()
                    .id("conf-c2-1")
                    .primaryFlightId(PRIMARY_FLIGHT_ID)
                    .secondaryFlightId(null)
                    .conflictType(ConflictType.EQUIPMENT_FAILURE)
                    .severity(ConflictSeverity.HIGH)
                    .status(ConflictStatus.DETECTED)
                    .build();
            Conflict separationConflict = Conflict.builder()
                    .id("conf-sep-1")
                    .primaryFlightId(PRIMARY_FLIGHT_ID)
                    .secondaryFlightId(SECONDARY_FLIGHT_ID)
                    .conflictType(ConflictType.LOSS_OF_SEPARATION)
                    .severity(ConflictSeverity.CRITICAL)
                    .status(ConflictStatus.DETECTED)
                    .build();

            when(conflictRepository.findByPrimaryFlightIdAndStatusIn(eq(PRIMARY_FLIGHT_ID), anyList()))
                    .thenReturn(List.of(c2Conflict, separationConflict));
            when(conflictRepository.saveAll(List.of(c2Conflict))).thenReturn(List.of(c2Conflict));

            int count = conflictService.resolveConformanceConflictsByFlight(
                    PRIMARY_FLIGHT_ID, "Flight returned to corridor");

            assertThat(count).isEqualTo(1);
            assertThat(c2Conflict.getStatus()).isEqualTo(ConflictStatus.RESOLVED);
            assertThat(c2Conflict.getResolutionStrategy()).isEqualTo(ResolutionStrategy.AUTO_CLEARED);
            assertThat(separationConflict.getStatus()).isEqualTo(ConflictStatus.DETECTED);
            verify(conflictRepository).saveAll(List.of(c2Conflict));
        }

        @Test
        @DisplayName("SERA.3210 crossing assigns giveWayFlightId to secondary flight when primary approaches from right and targets C2 command accordingly")
        void getResolutionAdvice_whenSecondaryHasPrimaryOnRight_targetsSecondaryFlightId() {
            var mockRest = org.mockito.Mockito.mock(org.springframework.web.client.RestClient.class);
            var uriSpec = org.mockito.Mockito.mock(org.springframework.web.client.RestClient.RequestHeadersUriSpec.class);
            var hdrSpec = org.mockito.Mockito.mock(org.springframework.web.client.RestClient.RequestHeadersSpec.class);
            var getResp = org.mockito.Mockito.mock(org.springframework.web.client.RestClient.ResponseSpec.class);
            var postUriSpec = org.mockito.Mockito.mock(org.springframework.web.client.RestClient.RequestBodyUriSpec.class);
            var postSpec = org.mockito.Mockito.mock(org.springframework.web.client.RestClient.RequestBodySpec.class);
            var postResp = org.mockito.Mockito.mock(org.springframework.web.client.RestClient.ResponseSpec.class);

            var urlCfg = new ServiceUrlConfig(
                    "http://flight-ops-service:8086",
                    "http://telemetry-gateway-service:8089",
                    "http://registry-service:8083",
                    "http://registry-service:8083",
                    "http://alert:8093",
                    "http://emergency:8096");

            FlightBriefVm primaryRight = new FlightBriefVm(
                    PRIMARY_FLIGHT_ID, "FL-001", "drn-1", HUB_ID);
            FlightBriefVm secondaryYielder = new FlightBriefVm(
                    SECONDARY_FLIGHT_ID, "FL-002", "drn-2", HUB_ID);
            TelemetryBriefVm primaryTel = new TelemetryBriefVm(
                    PRIMARY_FLIGHT_ID, "drn-1", 10.7785, 106.7035, 65.0, 15.0, 270.0, 0.0);
            TelemetryBriefVm secondaryTel = new TelemetryBriefVm(
                    SECONDARY_FLIGHT_ID, "drn-2", 10.7769, 106.7009, 60.0, 15.0, 0.0, 0.0);
            var secFlightHdr = org.mockito.Mockito.mock(org.springframework.web.client.RestClient.RequestHeadersSpec.class);
            var secFlightResp = org.mockito.Mockito.mock(org.springframework.web.client.RestClient.ResponseSpec.class);
            var pTelHdr = org.mockito.Mockito.mock(org.springframework.web.client.RestClient.RequestHeadersSpec.class);
            var pTelResp = org.mockito.Mockito.mock(org.springframework.web.client.RestClient.ResponseSpec.class);
            var sTelHdr = org.mockito.Mockito.mock(org.springframework.web.client.RestClient.RequestHeadersSpec.class);
            var sTelResp = org.mockito.Mockito.mock(org.springframework.web.client.RestClient.ResponseSpec.class);
            org.mockito.Mockito.doReturn(getResp).when(hdrSpec).retrieve();
            org.mockito.Mockito.doReturn(secFlightResp).when(secFlightHdr).retrieve();
            org.mockito.Mockito.doReturn(pTelResp).when(pTelHdr).retrieve();
            org.mockito.Mockito.doReturn(sTelResp).when(sTelHdr).retrieve();
            when(getResp.body(FlightBriefVm.class)).thenReturn(primaryRight);
            when(secFlightResp.body(FlightBriefVm.class)).thenReturn(secondaryYielder);
            when(pTelResp.body(TelemetryBriefVm.class)).thenReturn(primaryTel);
            when(sTelResp.body(TelemetryBriefVm.class)).thenReturn(secondaryTel);
            org.mockito.Mockito.doReturn(uriSpec).when(mockRest).get();
            org.mockito.Mockito.doAnswer(inv -> {
                String url = inv.getArgument(0);
                if (url.endsWith("/flights/" + SECONDARY_FLIGHT_ID)) return secFlightHdr;
                if (url.contains("/flight/" + PRIMARY_FLIGHT_ID + "/latest")) return pTelHdr;
                if (url.contains("/flight/" + SECONDARY_FLIGHT_ID + "/latest")) return sTelHdr;
                return hdrSpec;
            }).when(uriSpec).uri(org.mockito.ArgumentMatchers.anyString());

            org.mockito.Mockito.doReturn(postUriSpec).when(mockRest).post();
            org.mockito.Mockito.doAnswer(inv -> postSpec).when(postUriSpec).uri(org.mockito.ArgumentMatchers.anyString());
            org.mockito.Mockito.doAnswer(inv -> postSpec).when(postSpec).contentType(any());
            org.mockito.Mockito.doAnswer(inv -> postSpec).when(postSpec).body(any(Object.class));
            org.mockito.Mockito.doAnswer(inv -> postResp).when(postSpec).retrieve();
            when(postResp.body(AirspaceCheckResponseVm.class))
                    .thenReturn(new AirspaceCheckResponseVm(true, List.of()));
            org.mockito.Mockito.doReturn(org.springframework.http.ResponseEntity.ok().build()).when(postResp)
                    .toBodilessEntity();

            ConflictServiceImpl seraService = ConflictTestAssembler.assembleConflictService(
                    conflictRepository, conflictMapper, new ObjectMapper(), mockRest, urlCfg, null, null);

            testConflict.setConflictType(ConflictType.CONVERGENCE);
            when(conflictRepository.findById(CONFLICT_ID)).thenReturn(Optional.of(testConflict));
            when(conflictRepository.save(testConflict)).thenReturn(testConflict);
            when(conflictMapper.toVm(testConflict)).thenReturn(testConflictVm);

            var advice = seraService.getResolutionAdvice(CONFLICT_ID);

            assertThat(advice.encounterGeometry()).isEqualTo("converging");
            assertThat(advice.giveWayFlightId()).isEqualTo(SECONDARY_FLIGHT_ID);
            assertThat(advice.rightOfWayRule()).isEqualTo("SERA_3210_CROSSING_RIGHT_YIELDS");
            assertThat(advice.options()).isNotEmpty();
            assertThat(advice.options().getFirst().recommendedActions().get("targetFlightId"))
                    .isEqualTo(SECONDARY_FLIGHT_ID);

            seraService.resolveConflict(
                    CONFLICT_ID,
                    new ConflictResolvePostVm("altitude_change", advice.options().getFirst().recommendedActions()),
                    "atc_operator");

            verify(postUriSpec).uri("http://registry-service:8083/api/v1/drones/drn-2/commands");
        }

        @Test
        @DisplayName("resolveConflict falls back dispatchFlightId to giveWayFlightId when targetFlightId omitted")
        void resolveConflict_withoutTargetFlightId_fallsBackToGiveWayFlightId() {
            var mockRest = org.mockito.Mockito.mock(org.springframework.web.client.RestClient.class);
            var uriSpec = org.mockito.Mockito.mock(org.springframework.web.client.RestClient.RequestHeadersUriSpec.class);
            var hdrSpec = org.mockito.Mockito.mock(org.springframework.web.client.RestClient.RequestHeadersSpec.class);
            var getResp = org.mockito.Mockito.mock(org.springframework.web.client.RestClient.ResponseSpec.class);
            var postUriSpec = org.mockito.Mockito.mock(org.springframework.web.client.RestClient.RequestBodyUriSpec.class);
            var postSpec = org.mockito.Mockito.mock(org.springframework.web.client.RestClient.RequestBodySpec.class);
            var postResp = org.mockito.Mockito.mock(org.springframework.web.client.RestClient.ResponseSpec.class);

            var urlCfg = new ServiceUrlConfig(
                    "http://flight-ops-service:8086",
                    "http://telemetry-gateway-service:8089",
                    "http://registry-service:8083",
                    "http://registry-service:8083",
                    "http://alert:8093",
                    "http://emergency:8096");

            org.mockito.Mockito.doReturn(uriSpec).when(mockRest).get();
            org.mockito.Mockito.doReturn(hdrSpec).when(uriSpec).uri(org.mockito.ArgumentMatchers.anyString());
            org.mockito.Mockito.doReturn(getResp).when(hdrSpec).retrieve();
            when(getResp.body(FlightBriefVm.class)).thenReturn(
                    new FlightBriefVm(SECONDARY_FLIGHT_ID, "FL-002", "drn-2", HUB_ID));

            org.mockito.Mockito.doReturn(postUriSpec).when(mockRest).post();
            org.mockito.Mockito.doAnswer(inv -> postSpec).when(postUriSpec).uri(org.mockito.ArgumentMatchers.anyString());
            org.mockito.Mockito.doAnswer(inv -> postSpec).when(postSpec).contentType(any());
            org.mockito.Mockito.doAnswer(inv -> postSpec).when(postSpec).body(any(Object.class));
            org.mockito.Mockito.doAnswer(inv -> postResp).when(postSpec).retrieve();
            org.mockito.Mockito.doReturn(org.springframework.http.ResponseEntity.ok().build()).when(postResp)
                    .toBodilessEntity();

            ConflictServiceImpl service = ConflictTestAssembler.assembleConflictService(
                    conflictRepository, conflictMapper, new ObjectMapper(), mockRest, urlCfg, null, null);
            testConflict.setGiveWayFlightId(SECONDARY_FLIGHT_ID);
            when(conflictRepository.findById(CONFLICT_ID)).thenReturn(Optional.of(testConflict));
            when(conflictRepository.save(testConflict)).thenReturn(testConflict);
            when(conflictMapper.toVm(testConflict)).thenReturn(testConflictVm);

            service.resolveConflict(
                    CONFLICT_ID,
                    new ConflictResolvePostVm("altitude_change", Map.of("targetAltitude", 95.0)),
                    "atc_operator");

            verify(postUriSpec).uri("http://registry-service:8083/api/v1/drones/drn-2/commands");
        }
    }

    @Nested
    @DisplayName("Tactical Safety & Optimization Tests")
    class TacticalSafetyOptimizationTests {

        @Test
        @DisplayName("chooseSafeVerticalTarget uses partner effectiveAltitudeM when MSL altitude is null")
        void getResolutionAdvice_whenPartnerHasOnlyAltitudeAgl_choosesAwayFromPartnerAgl() {
            var mockRest = org.mockito.Mockito.mock(org.springframework.web.client.RestClient.class);
            var uriSpec = org.mockito.Mockito.mock(org.springframework.web.client.RestClient.RequestHeadersUriSpec.class);
            var hdrSpec = org.mockito.Mockito.mock(org.springframework.web.client.RestClient.RequestHeadersSpec.class);
            var getResp = org.mockito.Mockito.mock(org.springframework.web.client.RestClient.ResponseSpec.class);
            var pTelHdr = org.mockito.Mockito.mock(org.springframework.web.client.RestClient.RequestHeadersSpec.class);
            var pTelResp = org.mockito.Mockito.mock(org.springframework.web.client.RestClient.ResponseSpec.class);
            var sTelHdr = org.mockito.Mockito.mock(org.springframework.web.client.RestClient.RequestHeadersSpec.class);
            var sTelResp = org.mockito.Mockito.mock(org.springframework.web.client.RestClient.ResponseSpec.class);
            var postUriSpec = org.mockito.Mockito.mock(org.springframework.web.client.RestClient.RequestBodyUriSpec.class);
            var postSpec = org.mockito.Mockito.mock(org.springframework.web.client.RestClient.RequestBodySpec.class);
            var postResp = org.mockito.Mockito.mock(org.springframework.web.client.RestClient.ResponseSpec.class);

            var urlCfg = new ServiceUrlConfig(
                    "http://flight-ops-service:8086",
                    "http://telemetry-gateway-service:8089",
                    "http://registry-service:8083",
                    "http://registry-service:8083",
                    "http://alert:8093",
                    "http://emergency:8096");

            TelemetryBriefVm primaryTel = new TelemetryBriefVm(
                    PRIMARY_FLIGHT_ID, "drn-1", 10.7769, 106.7009, 70.0, 15.0, 0.0, 0.0);
            TelemetryBriefVm partnerAglOnly = new TelemetryBriefVm(
                    SECONDARY_FLIGHT_ID, "drn-2", 10.7785, 106.7035, null, 15.0, 270.0, 0.0,
                    "AUTONOMOUS", null, null, 105.0, null, null, "airborne");
            FlightBriefVm primaryBrief = new FlightBriefVm(PRIMARY_FLIGHT_ID, "FL-001", "drn-1", HUB_ID);

            org.mockito.Mockito.doReturn(getResp).when(hdrSpec).retrieve();
            org.mockito.Mockito.doReturn(pTelResp).when(pTelHdr).retrieve();
            org.mockito.Mockito.doReturn(sTelResp).when(sTelHdr).retrieve();
            when(getResp.body(FlightBriefVm.class)).thenReturn(primaryBrief);
            when(pTelResp.body(TelemetryBriefVm.class)).thenReturn(primaryTel);
            when(sTelResp.body(TelemetryBriefVm.class)).thenReturn(partnerAglOnly);
            org.mockito.Mockito.doReturn(uriSpec).when(mockRest).get();
            org.mockito.Mockito.doAnswer(inv -> {
                String url = inv.getArgument(0);
                if (url.contains("/flight/" + PRIMARY_FLIGHT_ID + "/latest")) return pTelHdr;
                if (url.contains("/flight/" + SECONDARY_FLIGHT_ID + "/latest")) return sTelHdr;
                return hdrSpec;
            }).when(uriSpec).uri(org.mockito.ArgumentMatchers.anyString());

            org.mockito.Mockito.doReturn(postUriSpec).when(mockRest).post();
            org.mockito.Mockito.doAnswer(inv -> postSpec).when(postUriSpec).uri(org.mockito.ArgumentMatchers.anyString());
            org.mockito.Mockito.doAnswer(inv -> postSpec).when(postSpec).contentType(any());
            org.mockito.Mockito.doAnswer(inv -> postSpec).when(postSpec).body(any(Object.class));
            org.mockito.Mockito.doAnswer(inv -> postResp).when(postSpec).retrieve();
            when(postResp.body(AirspaceCheckResponseVm.class))
                    .thenReturn(new AirspaceCheckResponseVm(true, List.of()));

            ConflictServiceImpl service = ConflictTestAssembler.assembleConflictService(
                    conflictRepository, conflictMapper, new ObjectMapper(), mockRest, urlCfg, null, null);
            try {
                testConflict.setConflictType(ConflictType.CONVERGENCE);
                when(conflictRepository.findById(CONFLICT_ID)).thenReturn(Optional.of(testConflict));

                var advice = service.getResolutionAdvice(CONFLICT_ID);

                double targetAlt = ((Number) advice.options().getFirst().recommendedActions().get("targetAltitude")).doubleValue();
                assertThat(targetAlt).isEqualTo(30.0);
            } finally {
                service.shutdownScheduler();
            }
        }

        @Test
        @DisplayName("computeOptimalLateralBypass checks path safety via check-path and rejects side crossing restricted zone")
        @SuppressWarnings("unchecked")
        void getResolutionAdvice_whenRightBypassPathUnsafe_choosesSafeLeftBypass() {
            var mockRest = org.mockito.Mockito.mock(org.springframework.web.client.RestClient.class);
            var uriSpec = org.mockito.Mockito.mock(org.springframework.web.client.RestClient.RequestHeadersUriSpec.class);
            var hdrSpec = org.mockito.Mockito.mock(org.springframework.web.client.RestClient.RequestHeadersSpec.class);
            var getResp = org.mockito.Mockito.mock(org.springframework.web.client.RestClient.ResponseSpec.class);
            var pTelHdr = org.mockito.Mockito.mock(org.springframework.web.client.RestClient.RequestHeadersSpec.class);
            var pTelResp = org.mockito.Mockito.mock(org.springframework.web.client.RestClient.ResponseSpec.class);
            var sTelHdr = org.mockito.Mockito.mock(org.springframework.web.client.RestClient.RequestHeadersSpec.class);
            var sTelResp = org.mockito.Mockito.mock(org.springframework.web.client.RestClient.ResponseSpec.class);
            var postUriSpec = org.mockito.Mockito.mock(org.springframework.web.client.RestClient.RequestBodyUriSpec.class);

            var urlCfg = new ServiceUrlConfig(
                    "http://flight-ops-service:8086",
                    "http://telemetry-gateway-service:8089",
                    "http://registry-service:8083",
                    "http://registry-service:8083",
                    "http://alert:8093",
                    "http://emergency:8096");

            TelemetryBriefVm primaryTel = new TelemetryBriefVm(
                    PRIMARY_FLIGHT_ID, "drn-1", 10.7700, 106.7000, 80.0, 15.0, 0.0, 0.0);
            TelemetryBriefVm secondaryTel = new TelemetryBriefVm(
                    SECONDARY_FLIGHT_ID, "drn-2", 10.7740, 106.7000, 80.0, 15.0, 180.0, 0.0);
            FlightBriefVm primaryBrief = new FlightBriefVm(PRIMARY_FLIGHT_ID, "FL-001", "drn-1", HUB_ID);

            org.mockito.Mockito.doReturn(getResp).when(hdrSpec).retrieve();
            org.mockito.Mockito.doReturn(pTelResp).when(pTelHdr).retrieve();
            org.mockito.Mockito.doReturn(sTelResp).when(sTelHdr).retrieve();
            when(getResp.body(FlightBriefVm.class)).thenReturn(primaryBrief);
            when(pTelResp.body(TelemetryBriefVm.class)).thenReturn(primaryTel);
            when(sTelResp.body(TelemetryBriefVm.class)).thenReturn(secondaryTel);
            org.mockito.Mockito.doReturn(uriSpec).when(mockRest).get();
            org.mockito.Mockito.doAnswer(inv -> {
                String url = inv.getArgument(0);
                if (url.contains("/flight/" + PRIMARY_FLIGHT_ID + "/latest")) return pTelHdr;
                if (url.contains("/flight/" + SECONDARY_FLIGHT_ID + "/latest")) return sTelHdr;
                return hdrSpec;
            }).when(uriSpec).uri(org.mockito.ArgumentMatchers.anyString());

            org.mockito.Mockito.doReturn(postUriSpec).when(mockRest).post();
            org.mockito.Mockito.doAnswer(uriInv -> {
                var spec = org.mockito.Mockito.mock(org.springframework.web.client.RestClient.RequestBodySpec.class);
                var resp = org.mockito.Mockito.mock(org.springframework.web.client.RestClient.ResponseSpec.class);
                org.mockito.Mockito.doReturn(spec).when(spec).contentType(any());
                org.mockito.Mockito.doAnswer(bodyInv -> {
                    Map<String, Object> payload = bodyInv.getArgument(0);
                    List<com.utm.conflict.api.viewmodel.client.AirspaceCheckPostVm> pts =
                            (List<com.utm.conflict.api.viewmodel.client.AirspaceCheckPostVm>) payload.get("points");
                    boolean isRightSide = pts.get(1).lon() > 106.7000;
                    when(resp.body(AirspaceCheckResponseVm.class))
                            .thenReturn(new AirspaceCheckResponseVm(!isRightSide, List.of()));
                    return spec;
                }).when(spec).body(any(Object.class));
                org.mockito.Mockito.doReturn(resp).when(spec).retrieve();
                return spec;
            }).when(postUriSpec).uri(eq("http://registry-service:8083/api/v1/airspace/check-path"));

            ConflictServiceImpl service = ConflictTestAssembler.assembleConflictService(
                    conflictRepository, conflictMapper, new ObjectMapper(), mockRest, urlCfg, null, null);
            try {
                testConflict.setConflictType(ConflictType.HEAD_ON);
                when(conflictRepository.findById(CONFLICT_ID)).thenReturn(Optional.of(testConflict));

                var advice = service.getResolutionAdvice(CONFLICT_ID);

                var rerouteOpt = advice.options().get(2);
                double chosenLon = ((Number) rerouteOpt.recommendedActions().get("longitude")).doubleValue();
                assertThat(chosenLon).isLessThan(106.7000);
                verify(postUriSpec, org.mockito.Mockito.times(2))
                        .uri("http://registry-service:8083/api/v1/airspace/check-path");
            } finally {
                service.shutdownScheduler();
            }
        }

        @Test
        @DisplayName("executeAutoResume defers when traffic is still converging and issues RESUME once separated")
        void executeAutoResume_defersWhileConvergingThenResumesWhenClear() {
            var mockRest = org.mockito.Mockito.mock(org.springframework.web.client.RestClient.class);
            var uriSpec = org.mockito.Mockito.mock(org.springframework.web.client.RestClient.RequestHeadersUriSpec.class);
            var flightHdr = org.mockito.Mockito.mock(org.springframework.web.client.RestClient.RequestHeadersSpec.class);
            var flightResp = org.mockito.Mockito.mock(org.springframework.web.client.RestClient.ResponseSpec.class);
            var pTelHdr = org.mockito.Mockito.mock(org.springframework.web.client.RestClient.RequestHeadersSpec.class);
            var pTelResp = org.mockito.Mockito.mock(org.springframework.web.client.RestClient.ResponseSpec.class);
            var sTelHdr = org.mockito.Mockito.mock(org.springframework.web.client.RestClient.RequestHeadersSpec.class);
            var sTelResp = org.mockito.Mockito.mock(org.springframework.web.client.RestClient.ResponseSpec.class);
            var postUriSpec = org.mockito.Mockito.mock(org.springframework.web.client.RestClient.RequestBodyUriSpec.class);
            var postSpec = org.mockito.Mockito.mock(org.springframework.web.client.RestClient.RequestBodySpec.class);
            var postResp = org.mockito.Mockito.mock(org.springframework.web.client.RestClient.ResponseSpec.class);

            var urlCfg = new ServiceUrlConfig(
                    "http://flight-ops-service:8086",
                    "http://telemetry-gateway-service:8089",
                    "http://registry-service:8083",
                    "http://registry-service:8083",
                    "http://alert:8093",
                    "http://emergency:8096");

            FlightBriefVm activeFlight = new FlightBriefVm(
                    PRIMARY_FLIGHT_ID, "FL-001", "drn-1", HUB_ID, "hub-arr", "active", 100.0, null, null, null);
            TelemetryBriefVm selfConverging = new TelemetryBriefVm(
                    PRIMARY_FLIGHT_ID, "drn-1", 10.7700, 106.7000, 140.0, 15.0, 0.0);
            TelemetryBriefVm partnerConverging = new TelemetryBriefVm(
                    SECONDARY_FLIGHT_ID, "drn-2", 10.7725, 106.7000, 100.0, 15.0, 180.0);
            TelemetryBriefVm partnerDiverged = new TelemetryBriefVm(
                    SECONDARY_FLIGHT_ID, "drn-2", 10.7660, 106.7000, 100.0, 15.0, 180.0);

            org.mockito.Mockito.doReturn(flightResp).when(flightHdr).retrieve();
            org.mockito.Mockito.doReturn(pTelResp).when(pTelHdr).retrieve();
            org.mockito.Mockito.doReturn(sTelResp).when(sTelHdr).retrieve();
            when(flightResp.body(FlightBriefVm.class)).thenReturn(activeFlight);
            when(pTelResp.body(TelemetryBriefVm.class)).thenReturn(selfConverging);
            when(sTelResp.body(TelemetryBriefVm.class)).thenReturn(partnerConverging, partnerDiverged);
            org.mockito.Mockito.doReturn(uriSpec).when(mockRest).get();
            org.mockito.Mockito.doAnswer(inv -> {
                String url = inv.getArgument(0);
                if (url.contains("/flight/" + PRIMARY_FLIGHT_ID + "/latest")) return pTelHdr;
                if (url.contains("/flight/" + SECONDARY_FLIGHT_ID + "/latest")) return sTelHdr;
                return flightHdr;
            }).when(uriSpec).uri(org.mockito.ArgumentMatchers.anyString());

            org.mockito.Mockito.doReturn(postUriSpec).when(mockRest).post();
            org.mockito.Mockito.doAnswer(inv -> postSpec).when(postUriSpec).uri(org.mockito.ArgumentMatchers.anyString());
            org.mockito.Mockito.doAnswer(inv -> postSpec).when(postSpec).contentType(any());
            org.mockito.Mockito.doAnswer(inv -> postSpec).when(postSpec).body(any(Object.class));
            org.mockito.Mockito.doAnswer(inv -> postResp).when(postSpec).retrieve();
            org.mockito.Mockito.doReturn(org.springframework.http.ResponseEntity.ok().build()).when(postResp)
                    .toBodilessEntity();

            ConflictServiceImpl service = ConflictTestAssembler.assembleConflictService(
                    conflictRepository, conflictMapper, new ObjectMapper(), mockRest, urlCfg, null, null);
            try {
                service.executeAutoResume(
                        CONFLICT_ID, PRIMARY_FLIGHT_ID, SECONDARY_FLIGHT_ID,
                        "drn-1", ResolutionStrategy.ALTITUDE_CHANGE, "hub-arr", 35, 2);

                verify(postUriSpec, never()).uri("http://registry-service:8083/api/v1/drones/drn-1/commands");

                service.executeAutoResume(
                        CONFLICT_ID, PRIMARY_FLIGHT_ID, SECONDARY_FLIGHT_ID,
                        "drn-1", ResolutionStrategy.ALTITUDE_CHANGE, "hub-arr", 35, 2);

                verify(postUriSpec).uri("http://registry-service:8083/api/v1/drones/drn-1/commands");
            } finally {
                service.shutdownScheduler();
            }
        }
    }
}
