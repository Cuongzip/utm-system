package com.utm.telemetrygw.telemetry.application;

import com.utm.contracts.constants.MessageCode;
import com.utm.contracts.exception.BadRequestException;
import com.utm.contracts.exception.NotFoundException;
import com.utm.starter.config.CommonJacksonConfig;
import com.utm.telemetrygw.telemetry.api.viewmodel.OperatorLocationVm;
import com.utm.telemetrygw.telemetry.api.viewmodel.TelemetryIngestVm;
import com.utm.telemetrygw.telemetry.api.viewmodel.TelemetryRecordVm;
import com.utm.telemetrygw.telemetry.application.port.PreEncodedJson;
import com.utm.telemetrygw.telemetry.domain.model.HeightReferenceType;
import com.utm.telemetrygw.telemetry.domain.model.HorizontalAccuracy;
import com.utm.telemetrygw.telemetry.domain.model.OperatorLocation;
import com.utm.telemetrygw.telemetry.domain.model.OperatorLocationAltitudeType;
import com.utm.telemetrygw.telemetry.domain.model.RidOperationalStatus;
import com.utm.telemetrygw.telemetry.domain.model.SpeedAccuracy;
import com.utm.telemetrygw.telemetry.domain.model.VerticalAccuracy;
import com.utm.telemetrygw.telemetry.domain.policy.AstmTelemetryNormalizationPolicy;
import com.utm.telemetrygw.telemetry.infrastructure.cache.RedisTelemetryLatestStore;
import com.utm.telemetrygw.telemetry.infrastructure.mapper.TelemetryMapper;
import com.utm.telemetrygw.telemetry.infrastructure.messaging.TelemetryEventPublisher;
import com.utm.telemetrygw.telemetry.infrastructure.persistence.entity.TelemetryRecord;
import com.utm.telemetrygw.telemetry.infrastructure.persistence.repository.TelemetryRecordRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageRequest;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageHeaders;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.util.MimeTypeUtils;

import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("Unit Tests: TelemetryServiceImpl (Specification-Driven)")
class TelemetryServiceImplTest {

    private static final String RECORD_ID = "record-123-uuid";
    private static final String DRONE_ID = "drone-456-uuid";
    private static final String DRONE_ID_2 = "drone-999-uuid";
    private static final String FLIGHT_ID = "flight-789-uuid";

    @Mock
    private TelemetryRecordRepository telemetryRecordRepository;

    @Mock
    private TelemetryMapper telemetryMapper;

    @Mock
    private SimpMessagingTemplate messagingTemplate;

    @Mock
    private KafkaTemplate<String, Object> kafkaTemplate;

    private TelemetryEventPublisher eventPublisher;
    private TelemetryServiceImpl telemetryService;

    private TelemetryRecord testRecord;
    private TelemetryRecordVm testRecordVm;

    @BeforeEach
    void setUp() {
        eventPublisher = new TelemetryEventPublisher(messagingTemplate, kafkaTemplate, "utm.telemetry.ingest");
        telemetryService = new TelemetryServiceImpl(
                telemetryRecordRepository,
                telemetryMapper,
                new AstmTelemetryNormalizationPolicy(),
                new RedisTelemetryLatestStore(null, null),
                eventPublisher);
        testRecord = TelemetryRecord.builder()
                .id(RECORD_ID)
                .droneId(DRONE_ID)
                .flightId(FLIGHT_ID)
                .latitude(10.7769)
                .longitude(106.7009)
                .altitude(85.5)
                .altitudeAgl(65.0)
                .speed(12.0)
                .verticalSpeed(0.4)
                .heading(145.0)
                .pitch(1.5)
                .roll(-0.8)
                .yaw(145.0)
                .batteryPercentage(82.5)
                .batteryVoltage(22.4)
                .batteryTemperature(33.5)
                .batteryDischargeRate(18.0)
                .signalStrength(-62.0)
                .gpsHdop(0.8)
                .gpsSatellites(15)
                .flightMode("AUTO")
                .systemStatus("ACTIVE")
                .source("MAVLINK")
                .motorRpm(List.of(5200.0, 5210.0, 5195.0, 5205.0))
                .warnings(List.of("HIGH_WIND_GUST"))
                .errors(List.of())
                .recordedAt(ZonedDateTime.now())
                .build();

        testRecordVm = new TelemetryRecordVm(
                RECORD_ID,
                DRONE_ID,
                FLIGHT_ID,
                10.7769,
                106.7009,
                85.5,
                12.0,
                145.0,
                1.5,
                -0.8,
                145.0,
                82.5,
                ZonedDateTime.now(),
                65.0,
                0.4,
                22.4,
                33.5,
                18.0,
                -62.0,
                0.8,
                15,
                "AUTO",
                "ACTIVE",
                "MAVLINK",
                List.of(5200.0, 5210.0, 5195.0, 5205.0),
                List.of("HIGH_WIND_GUST"),
                List.of()
        );
    }

    @AfterEach
    void tearDown() {
        eventPublisher.shutdown();
    }

    @Nested
    @DisplayName("ingestTelemetry")
    class IngestTelemetry {

        @Test
        @DisplayName("Should persist extended telemetry fields, broadcast to all topics, and cache")
        void ingestTelemetry_validPayloadWithExtendedFields_persistsAndBroadcasts() {
            TelemetryIngestVm ingestVm = new TelemetryIngestVm(
                    DRONE_ID,
                    FLIGHT_ID,
                    10.7769,
                    106.7009,
                    85.5,
                    12.0,
                    145.0,
                    1.5,
                    -0.8,
                    145.0,
                    82.5,
                    null,
                    65.0,
                    0.4,
                    22.4,
                    33.5,
                    18.0,
                    -62.0,
                    0.8,
                    15,
                    "AUTO",
                    "ACTIVE",
                    "MAVLINK",
                    List.of(5200.0, 5210.0, 5195.0, 5205.0),
                    List.of("HIGH_WIND_GUST"),
                    List.of()
            );

            when(telemetryMapper.toEntity(ingestVm)).thenReturn(testRecord);
            when(telemetryRecordRepository.save(testRecord)).thenReturn(testRecord);
            when(telemetryMapper.toVm(testRecord)).thenReturn(testRecordVm);

            TelemetryRecordVm result = telemetryService.ingestTelemetry(ingestVm);

            assertThat(result).isNotNull();
            assertThat(result.id()).isEqualTo(RECORD_ID);
            assertThat(result.droneId()).isEqualTo(DRONE_ID);
            assertThat(result.flightId()).isEqualTo(FLIGHT_ID);
            assertThat(result.latitude()).isEqualTo(10.7769);
            assertThat(result.altitudeAgl()).isEqualTo(65.0);
            assertThat(result.verticalSpeed()).isEqualTo(0.4);
            assertThat(result.batteryPercentage()).isEqualTo(82.5);
            assertThat(result.batteryVoltage()).isEqualTo(22.4);
            assertThat(result.gpsSatellites()).isEqualTo(15);
            assertThat(result.flightMode()).isEqualTo("AUTO");
            assertThat(result.systemStatus()).isEqualTo("ACTIVE");
            assertThat(result.source()).isEqualTo("MAVLINK");
            assertThat(result.motorRpm()).containsExactly(5200.0, 5210.0, 5195.0, 5205.0);
            assertThat(result.warnings()).containsExactly("HIGH_WIND_GUST");

            verify(telemetryRecordRepository).save(testRecord);
            assertStompPayload("/topic/telemetry/live", testRecordVm);
            assertStompPayload("/topic/telemetry/drone/" + DRONE_ID, testRecordVm);
            assertStompPayload("/topic/telemetry/flight/" + FLIGHT_ID, testRecordVm);
            verify(kafkaTemplate).send(any(), eq(DRONE_ID), any(PreEncodedJson.class));
        }

        @Test
        @DisplayName("Should persist minimal legacy payload without flightId and broadcast only to live and drone topics")
        void ingestTelemetry_payloadWithoutFlightId_broadcastsOnlyToLiveAndDroneTopics() {
            TelemetryIngestVm ingestVm = new TelemetryIngestVm(
                    DRONE_ID,
                    null,
                    10.7769,
                    106.7009,
                    85.5,
                    12.0,
                    145.0,
                    1.5,
                    -0.8,
                    145.0,
                    82.5
            );

            TelemetryRecord recordWithoutFlight = TelemetryRecord.builder()
                    .id(RECORD_ID)
                    .droneId(DRONE_ID)
                    .flightId(null)
                    .latitude(10.7769)
                    .longitude(106.7009)
                    .altitude(85.5)
                    .build();

            TelemetryRecordVm vmWithoutFlight = new TelemetryRecordVm(
                    RECORD_ID,
                    DRONE_ID,
                    null,
                    10.7769,
                    106.7009,
                    85.5,
                    12.0,
                    145.0,
                    1.5,
                    -0.8,
                    145.0,
                    82.5,
                    ZonedDateTime.now()
            );

            when(telemetryMapper.toEntity(ingestVm)).thenReturn(recordWithoutFlight);
            when(telemetryRecordRepository.save(recordWithoutFlight)).thenReturn(recordWithoutFlight);
            when(telemetryMapper.toVm(recordWithoutFlight)).thenReturn(vmWithoutFlight);

            TelemetryRecordVm result = telemetryService.ingestTelemetry(ingestVm);

            assertThat(result).isNotNull();
            assertThat(result.flightId()).isNull();

            assertStompPayload("/topic/telemetry/live", vmWithoutFlight);
            assertStompPayload("/topic/telemetry/drone/" + DRONE_ID, vmWithoutFlight);
            verify(messagingTemplate, never()).send(eq("/topic/telemetry/flight/null"), any(Message.class));
        }

        @Test
        @DisplayName("Should catch WebSocket broadcast failure and return persisted record")
        void ingestTelemetry_webSocketBroadcastFails_returnsResultSuccessfully() {
            TelemetryIngestVm ingestVm = new TelemetryIngestVm(
                    DRONE_ID,
                    FLIGHT_ID,
                    10.7769,
                    106.7009,
                    85.5,
                    12.0,
                    145.0,
                    1.5,
                    -0.8,
                    145.0,
                    82.5
            );

            when(telemetryMapper.toEntity(ingestVm)).thenReturn(testRecord);
            when(telemetryRecordRepository.save(testRecord)).thenReturn(testRecord);
            when(telemetryMapper.toVm(testRecord)).thenReturn(testRecordVm);
            doThrow(new RuntimeException("WebSocket broker down"))
                    .when(messagingTemplate).send(anyString(), any(Message.class));

            TelemetryRecordVm result = telemetryService.ingestTelemetry(ingestVm);

            assertThat(result).isNotNull();
            assertThat(result.id()).isEqualTo(RECORD_ID);
            verify(telemetryRecordRepository).save(testRecord);
            verify(messagingTemplate, timeout(1000)).send(eq("/topic/telemetry/live"), any(Message.class));
        }
    }

    @Nested
    @DisplayName("ingestTelemetryBatch")
    class IngestTelemetryBatchTests {

        @Test
        @DisplayName("Should save batch records, update cache, broadcast WebSocket, and publish Kafka events")
        void ingestTelemetryBatch_validBatch_savesAllAndBroadcasts() {
            TelemetryIngestVm item1 = new TelemetryIngestVm(
                    DRONE_ID, FLIGHT_ID, 10.7769, 106.7009, 85.5, 12.0, 145.0, 1.5, -0.8, 145.0, 82.5);
            TelemetryIngestVm item2 = new TelemetryIngestVm(
                    DRONE_ID_2, null, 10.7800, 106.7050, 90.0, 14.0, 90.0, 0.0, 0.0, 90.0, 76.0);

            TelemetryRecord record2 = TelemetryRecord.builder()
                    .id("record-999-uuid")
                    .droneId(DRONE_ID_2)
                    .latitude(10.7800)
                    .longitude(106.7050)
                    .altitude(90.0)
                    .recordedAt(ZonedDateTime.now())
                    .build();

            TelemetryRecordVm vm2 = new TelemetryRecordVm(
                    "record-999-uuid", DRONE_ID_2, null, 10.7800, 106.7050, 90.0,
                    14.0, 90.0, 0.0, 0.0, 90.0, 76.0, ZonedDateTime.now());

            when(telemetryMapper.toEntity(item1)).thenReturn(testRecord);
            when(telemetryMapper.toEntity(item2)).thenReturn(record2);
            when(telemetryRecordRepository.saveAll(List.of(testRecord, record2)))
                    .thenReturn(List.of(testRecord, record2));
            when(telemetryMapper.toVmList(List.of(testRecord, record2)))
                    .thenReturn(List.of(testRecordVm, vm2));

            List<TelemetryRecordVm> results = telemetryService.ingestTelemetryBatch(List.of(item1, item2));

            assertThat(results).hasSize(2);
            assertThat(results.get(0).droneId()).isEqualTo(DRONE_ID);
            assertThat(results.get(1).droneId()).isEqualTo(DRONE_ID_2);
            verify(telemetryRecordRepository).saveAll(List.of(testRecord, record2));
            assertStompPayload("/topic/telemetry/drone/" + DRONE_ID, testRecordVm);
            assertStompPayload("/topic/telemetry/drone/" + DRONE_ID_2, vm2);
            ArgumentCaptor<Object> kafkaCaptor1 = ArgumentCaptor.forClass(Object.class);
            verify(kafkaTemplate).send(any(), eq(DRONE_ID), kafkaCaptor1.capture());
            assertKafkaPayload(kafkaCaptor1.getValue(), testRecordVm);
            ArgumentCaptor<Object> kafkaCaptor2 = ArgumentCaptor.forClass(Object.class);
            verify(kafkaTemplate).send(any(), eq(DRONE_ID_2), kafkaCaptor2.capture());
            assertKafkaPayload(kafkaCaptor2.getValue(), vm2);
        }

        @Test
        @DisplayName("Should return empty list without querying database when batch is empty")
        void ingestTelemetryBatch_emptyBatch_returnsEmptyList() {
            List<TelemetryRecordVm> results = telemetryService.ingestTelemetryBatch(List.of());

            assertThat(results).isEmpty();
            verify(telemetryRecordRepository, never()).saveAll(anyList());
        }
    }

    @Nested
    @DisplayName("getActiveTelemetry")
    class GetActiveTelemetryTests {

        @Test
        @DisplayName("Should return active snapshots directly from cache once active cache is hydrated")
        void getActiveTelemetry_warmCache_returnsCachedSnapshotsWithoutDbQuery() {
            when(telemetryRecordRepository.findLatestPerDroneSince(any(ZonedDateTime.class)))
                    .thenReturn(List.of());

            telemetryService.getActiveTelemetry();

            TelemetryIngestVm ingestVm = new TelemetryIngestVm(
                    DRONE_ID, FLIGHT_ID, 10.7769, 106.7009, 85.5, 12.0, 145.0, 1.5, -0.8, 145.0, 82.5);
            when(telemetryMapper.toEntity(ingestVm)).thenReturn(testRecord);
            when(telemetryRecordRepository.save(testRecord)).thenReturn(testRecord);
            when(telemetryMapper.toVm(testRecord)).thenReturn(testRecordVm);

            telemetryService.ingestTelemetry(ingestVm);

            List<TelemetryRecordVm> active = telemetryService.getActiveTelemetry();

            assertThat(active).hasSize(1);
            assertThat(active.getFirst().droneId()).isEqualTo(DRONE_ID);
            verify(telemetryRecordRepository, org.mockito.Mockito.times(1))
                    .findLatestPerDroneSince(any(ZonedDateTime.class));
        }

        @Test
        @DisplayName("Should still hydrate all active drones from DB when only one drone was cached via getLatestByDroneId")
        void getActiveTelemetry_whenSingleDroneCachedViaGetLatest_stillHydratesAllDronesFromDb() {
            when(telemetryRecordRepository.findTopByDroneIdOrderByRecordedAtDesc(DRONE_ID))
                    .thenReturn(Optional.of(testRecord));
            when(telemetryMapper.toVm(testRecord)).thenReturn(testRecordVm);

            telemetryService.getLatestByDroneId(DRONE_ID);

            TelemetryRecord secondRecord = TelemetryRecord.builder()
                    .id("record-999-uuid")
                    .droneId(DRONE_ID_2)
                    .latitude(10.7800)
                    .longitude(106.7050)
                    .altitude(90.0)
                    .recordedAt(ZonedDateTime.now().minusSeconds(10))
                    .build();
            TelemetryRecordVm secondVm = new TelemetryRecordVm(
                    "record-999-uuid", DRONE_ID_2, null, 10.7800, 106.7050, 90.0,
                    14.0, 90.0, 0.0, 0.0, 90.0, 76.0, ZonedDateTime.now().minusSeconds(10));

            when(telemetryRecordRepository.findLatestPerDroneSince(any(ZonedDateTime.class)))
                    .thenReturn(List.of(testRecord, secondRecord));
            when(telemetryMapper.toVmList(List.of(testRecord, secondRecord)))
                    .thenReturn(List.of(testRecordVm, secondVm));

            List<TelemetryRecordVm> active = telemetryService.getActiveTelemetry();

            assertThat(active).hasSize(2);
            assertThat(active).extracting(TelemetryRecordVm::droneId)
                    .containsExactlyInAnyOrder(DRONE_ID, DRONE_ID_2);
        }

        @Test
        @DisplayName("Should fall back to recent database records within 5 minutes and deduplicate per drone when cache is cold")
        void getActiveTelemetry_coldCache_queriesRecentDbRecordsAndDeduplicatesPerDrone() {
            TelemetryRecord olderRecordSameDrone = TelemetryRecord.builder()
                    .id("record-older-uuid")
                    .droneId(DRONE_ID)
                    .latitude(10.7700)
                    .longitude(106.7000)
                    .altitude(80.0)
                    .recordedAt(ZonedDateTime.now().minusMinutes(2))
                    .build();

            when(telemetryRecordRepository.findLatestPerDroneSince(any(ZonedDateTime.class)))
                    .thenReturn(List.of(testRecord, olderRecordSameDrone));
            when(telemetryMapper.toVmList(List.of(testRecord))).thenReturn(List.of(testRecordVm));

            List<TelemetryRecordVm> active = telemetryService.getActiveTelemetry();

            assertThat(active).hasSize(1);
            assertThat(active.getFirst().id()).isEqualTo(RECORD_ID);
            assertThat(active.getFirst().droneId()).isEqualTo(DRONE_ID);
            verify(telemetryMapper).toVmList(List.of(testRecord));
        }

        @Test
        @DisplayName("Should guard cold-cache hydration with a lock so concurrent callers query DB once")
        void getActiveTelemetry_concurrentColdCache_hydratesOnlyOnce() throws Exception {
            CountDownLatch enteredDb = new CountDownLatch(1);
            CountDownLatch releaseDb = new CountDownLatch(1);
            when(telemetryRecordRepository.findLatestPerDroneSince(any(ZonedDateTime.class)))
                    .thenAnswer(inv -> {
                        enteredDb.countDown();
                        releaseDb.await(2, TimeUnit.SECONDS);
                        return List.of(testRecord);
                    });
            when(telemetryMapper.toVmList(List.of(testRecord))).thenReturn(List.of(testRecordVm));

            try (var exec = Executors.newVirtualThreadPerTaskExecutor()) {
                Future<List<TelemetryRecordVm>> f1 = exec.submit(() -> telemetryService.getActiveTelemetry());
                assertThat(enteredDb.await(2, TimeUnit.SECONDS)).isTrue();
                Future<List<TelemetryRecordVm>> f2 = exec.submit(() -> telemetryService.getActiveTelemetry());
                Thread.sleep(50);
                releaseDb.countDown();
                assertThat(f1.get(2, TimeUnit.SECONDS)).hasSize(1);
                assertThat(f2.get(2, TimeUnit.SECONDS)).hasSize(1);
            }
            verify(telemetryRecordRepository, org.mockito.Mockito.times(1))
                    .findLatestPerDroneSince(any(ZonedDateTime.class));
        }
    }

    @Nested
    @DisplayName("getLatestByDroneId")
    class GetLatestByDroneId {

        @Test
        @DisplayName("Should return mapped ViewModel and populate cache when cache misses and database finds record")
        void getLatestByDroneId_cacheMissAndFoundInDatabase_returnsMappedVmAndCaches() {
            when(telemetryRecordRepository.findTopByDroneIdOrderByRecordedAtDesc(DRONE_ID))
                    .thenReturn(Optional.of(testRecord));
            when(telemetryMapper.toVm(testRecord)).thenReturn(testRecordVm);

            TelemetryRecordVm result = telemetryService.getLatestByDroneId(DRONE_ID);
            TelemetryRecordVm cachedResult = telemetryService.getLatestByDroneId(DRONE_ID);

            assertThat(result).isNotNull();
            assertThat(result.droneId()).isEqualTo(DRONE_ID);
            assertThat(cachedResult).isSameAs(result);
            verify(telemetryRecordRepository).findTopByDroneIdOrderByRecordedAtDesc(DRONE_ID);
        }

        @Test
        @DisplayName("Should throw NotFoundException when drone telemetry is missing in both cache and database")
        void getLatestByDroneId_notFoundInCacheOrDatabase_throwsNotFoundException() {
            when(telemetryRecordRepository.findTopByDroneIdOrderByRecordedAtDesc("unknown-drone"))
                    .thenReturn(Optional.empty());

            assertThatThrownBy(() -> telemetryService.getLatestByDroneId("unknown-drone"))
                    .isInstanceOf(NotFoundException.class)
                    .satisfies(ex -> {
                        NotFoundException nfe = (NotFoundException) ex;
                        assertThat(nfe.getErrorCode()).isEqualTo(MessageCode.TELEMETRY_NOT_FOUND);
                        assertThat(nfe.getParams()).containsEntry("droneId", "unknown-drone");
                    });
        }
    }

    @Nested
    @DisplayName("getLatestByFlightId")
    class GetLatestByFlightId {

        @Test
        @DisplayName("Should return mapped ViewModel and populate cache when flight cache misses and database finds record")
        void getLatestByFlightId_cacheMissAndFoundInDatabase_returnsMappedVmAndCaches() {
            when(telemetryRecordRepository.findTopByFlightIdOrderByRecordedAtDesc(FLIGHT_ID))
                    .thenReturn(Optional.of(testRecord));
            when(telemetryMapper.toVm(testRecord)).thenReturn(testRecordVm);

            TelemetryRecordVm result = telemetryService.getLatestByFlightId(FLIGHT_ID);
            TelemetryRecordVm cachedResult = telemetryService.getLatestByFlightId(FLIGHT_ID);

            assertThat(result).isNotNull();
            assertThat(result.flightId()).isEqualTo(FLIGHT_ID);
            assertThat(cachedResult).isSameAs(result);
            verify(telemetryRecordRepository).findTopByFlightIdOrderByRecordedAtDesc(FLIGHT_ID);
        }

        @Test
        @DisplayName("Should throw NotFoundException when flight telemetry is missing in both cache and database")
        void getLatestByFlightId_notFoundInCacheOrDatabase_throwsNotFoundException() {
            when(telemetryRecordRepository.findTopByFlightIdOrderByRecordedAtDesc("unknown-flight"))
                    .thenReturn(Optional.empty());

            assertThatThrownBy(() -> telemetryService.getLatestByFlightId("unknown-flight"))
                    .isInstanceOf(NotFoundException.class)
                    .satisfies(ex -> {
                        NotFoundException nfe = (NotFoundException) ex;
                        assertThat(nfe.getErrorCode()).isEqualTo(MessageCode.TELEMETRY_NOT_FOUND);
                        assertThat(nfe.getParams()).containsEntry("flightId", "unknown-flight");
                    });
        }
    }

    @Nested
    @DisplayName("getFlightTrackHistory")
    class GetFlightTrackHistory {

        @Test
        @DisplayName("Should return bounded flight telemetry records ordered ascending when time range is omitted")
        void getFlightTrackHistory_timeRangeNotSpecified_returnsBoundedRecordsOrderedAsc() {
            when(telemetryRecordRepository.findByFlightIdOrderByRecordedAtAsc(FLIGHT_ID, PageRequest.of(0, 5000)))
                    .thenReturn(List.of(testRecord));
            when(telemetryMapper.toVmList(List.of(testRecord))).thenReturn(List.of(testRecordVm));

            List<TelemetryRecordVm> result = telemetryService.getFlightTrackHistory(FLIGHT_ID, null, null);

            assertThat(result).hasSize(1);
            assertThat(result.getFirst().flightId()).isEqualTo(FLIGHT_ID);
            verify(telemetryRecordRepository).findByFlightIdOrderByRecordedAtAsc(FLIGHT_ID, PageRequest.of(0, 5000));
            verify(telemetryMapper).toVmList(List.of(testRecord));
        }

        @Test
        @DisplayName("Should query flight telemetry between from and to ordered ascending when both bounds are provided")
        void getFlightTrackHistory_bothFromAndToProvided_queriesRecordedAtBetweenOrderedAsc() {
            ZonedDateTime from = ZonedDateTime.now().minusHours(2);
            ZonedDateTime to = ZonedDateTime.now();

            when(telemetryRecordRepository.findByFlightIdAndRecordedAtBetweenOrderByRecordedAtAsc(
                    FLIGHT_ID, from, to, PageRequest.of(0, 5000)))
                    .thenReturn(List.of(testRecord));
            when(telemetryMapper.toVmList(List.of(testRecord))).thenReturn(List.of(testRecordVm));

            List<TelemetryRecordVm> result = telemetryService.getFlightTrackHistory(FLIGHT_ID, from, to);

            assertThat(result).hasSize(1);
            verify(telemetryRecordRepository).findByFlightIdAndRecordedAtBetweenOrderByRecordedAtAsc(
                    FLIGHT_ID, from, to, PageRequest.of(0, 5000));
        }

        @Test
        @DisplayName("Should default end timestamp to current time when only start timestamp is provided")
        void getFlightTrackHistory_onlyFromProvided_defaultsToCurrentTimeAndQueriesBetween() {
            ZonedDateTime from = ZonedDateTime.now().minusHours(1);

            when(telemetryRecordRepository.findByFlightIdAndRecordedAtBetweenOrderByRecordedAtAsc(
                    eq(FLIGHT_ID), eq(from), any(ZonedDateTime.class), eq(PageRequest.of(0, 5000))))
                    .thenReturn(List.of(testRecord));
            when(telemetryMapper.toVmList(List.of(testRecord))).thenReturn(List.of(testRecordVm));

            List<TelemetryRecordVm> result = telemetryService.getFlightTrackHistory(FLIGHT_ID, from, null);

            assertThat(result).hasSize(1);
            verify(telemetryRecordRepository).findByFlightIdAndRecordedAtBetweenOrderByRecordedAtAsc(
                    eq(FLIGHT_ID), eq(from), any(ZonedDateTime.class), eq(PageRequest.of(0, 5000)));
        }

        @Test
        @DisplayName("Should default start timestamp to Unix epoch when only end timestamp is provided")
        void getFlightTrackHistory_onlyToProvided_defaultsFromToUnixEpochAndQueriesBetween() {
            ZonedDateTime to = ZonedDateTime.now();
            ZonedDateTime epoch = ZonedDateTime.of(1970, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC);

            when(telemetryRecordRepository.findByFlightIdAndRecordedAtBetweenOrderByRecordedAtAsc(
                    eq(FLIGHT_ID), eq(epoch), eq(to), eq(PageRequest.of(0, 5000))))
                    .thenReturn(List.of(testRecord));
            when(telemetryMapper.toVmList(List.of(testRecord))).thenReturn(List.of(testRecordVm));

            List<TelemetryRecordVm> result = telemetryService.getFlightTrackHistory(FLIGHT_ID, null, to);

            assertThat(result).hasSize(1);
            verify(telemetryRecordRepository).findByFlightIdAndRecordedAtBetweenOrderByRecordedAtAsc(
                    eq(FLIGHT_ID), eq(epoch), eq(to), eq(PageRequest.of(0, 5000)));
        }
    }

    @Nested
    @DisplayName("getDroneTrackHistory")
    class GetDroneTrackHistory {

        @Test
        @DisplayName("Should return bounded drone telemetry records ordered ascending when time range is omitted")
        void getDroneTrackHistory_timeRangeNotSpecified_returnsBoundedRecordsOrderedAsc() {
            when(telemetryRecordRepository.findByDroneIdOrderByRecordedAtAsc(DRONE_ID, PageRequest.of(0, 5000)))
                    .thenReturn(List.of(testRecord));
            when(telemetryMapper.toVmList(List.of(testRecord))).thenReturn(List.of(testRecordVm));

            List<TelemetryRecordVm> result = telemetryService.getDroneTrackHistory(DRONE_ID, null, null);

            assertThat(result).hasSize(1);
            assertThat(result.getFirst().droneId()).isEqualTo(DRONE_ID);
            verify(telemetryRecordRepository).findByDroneIdOrderByRecordedAtAsc(DRONE_ID, PageRequest.of(0, 5000));
            verify(telemetryMapper).toVmList(List.of(testRecord));
        }

        @Test
        @DisplayName("Should query drone telemetry between from and to ordered ascending when both bounds are provided")
        void getDroneTrackHistory_bothFromAndToProvided_queriesRecordedAtBetweenOrderedAsc() {
            ZonedDateTime from = ZonedDateTime.now().minusHours(2);
            ZonedDateTime to = ZonedDateTime.now();

            when(telemetryRecordRepository.findByDroneIdAndRecordedAtBetweenOrderByRecordedAtAsc(
                    DRONE_ID, from, to, PageRequest.of(0, 5000)))
                    .thenReturn(List.of(testRecord));
            when(telemetryMapper.toVmList(List.of(testRecord))).thenReturn(List.of(testRecordVm));

            List<TelemetryRecordVm> result = telemetryService.getDroneTrackHistory(DRONE_ID, from, to);

            assertThat(result).hasSize(1);
            verify(telemetryRecordRepository).findByDroneIdAndRecordedAtBetweenOrderByRecordedAtAsc(
                    DRONE_ID, from, to, PageRequest.of(0, 5000));
        }

        @Test
        @DisplayName("Should default end timestamp to current time when only start timestamp is provided for drone history")
        void getDroneTrackHistory_onlyFromProvided_defaultsToCurrentTimeAndQueriesBetween() {
            ZonedDateTime from = ZonedDateTime.now().minusHours(1);

            when(telemetryRecordRepository.findByDroneIdAndRecordedAtBetweenOrderByRecordedAtAsc(
                    eq(DRONE_ID), eq(from), any(ZonedDateTime.class), eq(PageRequest.of(0, 5000))))
                    .thenReturn(List.of(testRecord));
            when(telemetryMapper.toVmList(List.of(testRecord))).thenReturn(List.of(testRecordVm));

            List<TelemetryRecordVm> result = telemetryService.getDroneTrackHistory(DRONE_ID, from, null);

            assertThat(result).hasSize(1);
            verify(telemetryRecordRepository).findByDroneIdAndRecordedAtBetweenOrderByRecordedAtAsc(
                    eq(DRONE_ID), eq(from), any(ZonedDateTime.class), eq(PageRequest.of(0, 5000)));
        }

        @Test
        @DisplayName("Should default start timestamp to Unix epoch when only end timestamp is provided for drone history")
        void getDroneTrackHistory_onlyToProvided_defaultsFromToUnixEpochAndQueriesBetween() {
            ZonedDateTime to = ZonedDateTime.now();
            ZonedDateTime epoch = ZonedDateTime.of(1970, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC);

            when(telemetryRecordRepository.findByDroneIdAndRecordedAtBetweenOrderByRecordedAtAsc(
                    eq(DRONE_ID), eq(epoch), eq(to), eq(PageRequest.of(0, 5000))))
                    .thenReturn(List.of(testRecord));
            when(telemetryMapper.toVmList(List.of(testRecord))).thenReturn(List.of(testRecordVm));

            List<TelemetryRecordVm> result = telemetryService.getDroneTrackHistory(DRONE_ID, null, to);

            assertThat(result).hasSize(1);
            verify(telemetryRecordRepository).findByDroneIdAndRecordedAtBetweenOrderByRecordedAtAsc(
                    eq(DRONE_ID), eq(epoch), eq(to), eq(PageRequest.of(0, 5000)));
        }
    }

    @Nested
    @DisplayName("ASTM F3411-22a Sentinel Normalization and Enum Mapping")
    class AstmF3411NormalizationAndValidation {

        @Test
        @DisplayName("Should normalize -1000 alt, 255 speed, +-63 vertical speed, 361/360 heading sentinels and default accuracy")
        void ingestTelemetry_astmUnknownSentinels_normalizesToNullAndZeroHeading() {
            TelemetryIngestVm ingestVm = new TelemetryIngestVm(
                    DRONE_ID, null, 10.7769, 106.7009, -1000.0, 255.0, 361.0,
                    0.0, 0.0, 0.0, 80.0, null, -1000.0, 63.0, null, null, null,
                    null, null, null, null, null, "REMOTE_ID", null, null, null,
                    null, null, null, null, null, 0.1,
                    new OperatorLocationVm(10.7769, 106.7009, -1000.0, OperatorLocationAltitudeType.TAKEOFF)
            );
            TelemetryRecord mapped = TelemetryRecord.builder()
                    .id("rec-sentinel")
                    .droneId(DRONE_ID)
                    .latitude(10.7769)
                    .longitude(106.7009)
                    .altitude(-1000.0)
                    .altitudeAgl(-1000.0)
                    .speed(255.0)
                    .verticalSpeed(63.0)
                    .heading(361.0)
                    .timestampAccuracyS(0.1)
                    .operatorLocation(OperatorLocation.builder()
                            .latitude(10.7769)
                            .longitude(106.7009)
                            .altitudeM(-1000.0)
                            .altitudeType(OperatorLocationAltitudeType.TAKEOFF)
                            .build())
                    .recordedAt(ZonedDateTime.now())
                    .build();

            when(telemetryMapper.toEntity(ingestVm)).thenReturn(mapped);
            when(telemetryRecordRepository.save(mapped)).thenReturn(mapped);
            when(telemetryMapper.toVm(mapped)).thenReturn(testRecordVm);

            telemetryService.ingestTelemetry(ingestVm);

            assertThat(mapped.getAltitude()).isNull();
            assertThat(mapped.getAltitudeAgl()).isNull();
            assertThat(mapped.getSpeed()).isNull();
            assertThat(mapped.getVerticalSpeed()).isNull();
            assertThat(mapped.getHeading()).isNull();
            assertThat(mapped.getOperatorLocation().getAltitudeM()).isNull();
            assertThat(mapped.getHorizontalAccuracy()).isEqualTo(HorizontalAccuracy.HA_UNKNOWN);
            assertThat(mapped.getVerticalAccuracy()).isEqualTo(VerticalAccuracy.VA_UNKNOWN);
            assertThat(mapped.getSpeedAccuracy()).isEqualTo(SpeedAccuracy.SA_UNKNOWN);
            assertThat(mapped.getHeightReference()).isEqualTo(HeightReferenceType.GROUND_LEVEL);
            assertThat(mapped.getOperationalStatus()).isEqualTo(RidOperationalStatus.UNDECLARED);

            TelemetryRecord mappedHeading360 = TelemetryRecord.builder()
                    .droneId(DRONE_ID)
                    .latitude(10.7769)
                    .longitude(106.7009)
                    .altitude(50.0)
                    .verticalSpeed(-63.0)
                    .heading(360.0)
                    .recordedAt(ZonedDateTime.now())
                    .build();
            when(telemetryMapper.toEntity(ingestVm)).thenReturn(mappedHeading360);
            when(telemetryRecordRepository.save(mappedHeading360)).thenReturn(mappedHeading360);
            when(telemetryMapper.toVm(mappedHeading360)).thenReturn(testRecordVm);

            telemetryService.ingestTelemetry(ingestVm);

            assertThat(mappedHeading360.getHeading()).isEqualTo(0.0);
            assertThat(mappedHeading360.getVerticalSpeed()).isNull();
        }

        @Test
        @DisplayName("Should reject out-of-range non-sentinel ASTM telemetry values with INVALID_TELEMETRY_VALUE")
        void ingestTelemetry_outOfRangeValues_throwsBadRequestException() {
            TelemetryIngestVm ingestVm = new TelemetryIngestVm(
                    DRONE_ID, FLIGHT_ID, 10.7769, 106.7009, 50.0, 254.5, 90.0,
                    0.0, 0.0, 90.0, 80.0
            );
            TelemetryRecord badSpeed = TelemetryRecord.builder()
                    .droneId(DRONE_ID).flightId(FLIGHT_ID).latitude(10.7769).longitude(106.7009)
                    .altitude(50.0).speed(254.5).recordedAt(ZonedDateTime.now()).build();
            when(telemetryMapper.toEntity(ingestVm)).thenReturn(badSpeed);

            assertThatThrownBy(() -> telemetryService.ingestTelemetry(ingestVm))
                    .isInstanceOf(BadRequestException.class)
                    .satisfies(ex -> {
                        BadRequestException bre = (BadRequestException) ex;
                        assertThat(bre.getErrorCode()).isEqualTo(MessageCode.INVALID_TELEMETRY_VALUE);
                        assertThat(bre.getParams()).containsEntry("field", "speed");
                    });

            TelemetryRecord badVert = TelemetryRecord.builder()
                    .droneId(DRONE_ID).flightId(FLIGHT_ID).latitude(10.7769).longitude(106.7009)
                    .altitude(50.0).verticalSpeed(-62.5).recordedAt(ZonedDateTime.now()).build();
            when(telemetryMapper.toEntity(ingestVm)).thenReturn(badVert);
            assertThatThrownBy(() -> telemetryService.ingestTelemetry(ingestVm))
                    .isInstanceOf(BadRequestException.class);

            TelemetryRecord badHeading = TelemetryRecord.builder()
                    .droneId(DRONE_ID).flightId(FLIGHT_ID).latitude(10.7769).longitude(106.7009)
                    .altitude(50.0).heading(362.0).recordedAt(ZonedDateTime.now()).build();
            when(telemetryMapper.toEntity(ingestVm)).thenReturn(badHeading);
            assertThatThrownBy(() -> telemetryService.ingestTelemetry(ingestVm))
                    .isInstanceOf(BadRequestException.class);

            TelemetryRecord badTsAcc = TelemetryRecord.builder()
                    .droneId(DRONE_ID).flightId(FLIGHT_ID).latitude(10.7769).longitude(106.7009)
                    .altitude(50.0).timestampAccuracyS(-0.1).recordedAt(ZonedDateTime.now()).build();
            when(telemetryMapper.toEntity(ingestVm)).thenReturn(badTsAcc);
            assertThatThrownBy(() -> telemetryService.ingestTelemetry(ingestVm))
                    .isInstanceOf(BadRequestException.class);

            verify(telemetryRecordRepository, never()).save(any());
        }

        @Test
        @DisplayName("Should enforce EMERGENCY operational status precedence over explicit AIRBORNE when systemStatus is CRITICAL")
        void ingestTelemetry_criticalSystemStatus_overridesOperationalStatusToEmergency() {
            TelemetryIngestVm ingestVm = new TelemetryIngestVm(
                    DRONE_ID, FLIGHT_ID, 10.7769, 106.7009, 80.0, 12.0, 75.0,
                    0.0, 0.0, 75.0, 14.0, null, 80.0, 0.0, null, null, null,
                    null, null, null, "AUTO_MISSION", "CRITICAL", "MAVLINK",
                    null, null, null, RidOperationalStatus.AIRBORNE,
                    HorizontalAccuracy.HA_3M, VerticalAccuracy.VA_10M, SpeedAccuracy.SA_1MPS,
                    HeightReferenceType.GROUND_LEVEL, 0.1, null
            );
            TelemetryRecord mapped = TelemetryRecord.builder()
                    .id(RECORD_ID).droneId(DRONE_ID).flightId(FLIGHT_ID)
                    .latitude(10.7769).longitude(106.7009).altitude(80.0).altitudeAgl(80.0)
                    .speed(12.0).flightMode("AUTO_MISSION").systemStatus("CRITICAL")
                    .operationalStatus(RidOperationalStatus.AIRBORNE)
                    .horizontalAccuracy(HorizontalAccuracy.HA_3M)
                    .verticalAccuracy(VerticalAccuracy.VA_10M)
                    .speedAccuracy(SpeedAccuracy.SA_1MPS)
                    .heightReference(HeightReferenceType.GROUND_LEVEL)
                    .recordedAt(ZonedDateTime.now())
                    .build();

            when(telemetryMapper.toEntity(ingestVm)).thenReturn(mapped);
            when(telemetryRecordRepository.save(mapped)).thenReturn(mapped);
            when(telemetryMapper.toVm(mapped)).thenReturn(testRecordVm);

            telemetryService.ingestTelemetry(ingestVm);

            assertThat(mapped.getOperationalStatus()).isEqualTo(RidOperationalStatus.EMERGENCY);
            verify(telemetryRecordRepository).save(mapped);
        }

        @Test
        @DisplayName("Should parse ASTM canonical names and UPPER_SNAKE_CASE for Remote ID enums")
        void remoteIdEnums_fromValue_parsesCanonicalAndUpperSnake() {
            assertThat(RidOperationalStatus.fromValue("RemoteIDSystemFailure"))
                    .isEqualTo(RidOperationalStatus.REMOTE_ID_SYSTEM_FAILURE);
            assertThat(RidOperationalStatus.fromValue("EMERGENCY"))
                    .isEqualTo(RidOperationalStatus.EMERGENCY);
            assertThat(HorizontalAccuracy.fromValue("HA10m")).isEqualTo(HorizontalAccuracy.HA_10M);
            assertThat(HorizontalAccuracy.fromValue("HA_1M")).isEqualTo(HorizontalAccuracy.HA_1M);
            assertThat(VerticalAccuracy.fromValue("VA3m")).isEqualTo(VerticalAccuracy.VA_3M);
            assertThat(SpeedAccuracy.fromValue("SA03mps")).isEqualTo(SpeedAccuracy.SA_03MPS);
            assertThat(HeightReferenceType.fromValue("GroundLevel")).isEqualTo(HeightReferenceType.GROUND_LEVEL);
            assertThat(HeightReferenceType.fromValue("TAKEOFF_LOCATION"))
                    .isEqualTo(HeightReferenceType.TAKEOFF_LOCATION);
            assertThat(HorizontalAccuracy.fromValue("  ")).isNull();
            assertThatThrownBy(() -> HorizontalAccuracy.fromValue("HA999km"))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @SuppressWarnings("unchecked")
    private void assertStompPayload(String destination, TelemetryRecordVm expected) {
        ArgumentCaptor<Message<byte[]>> captor = ArgumentCaptor.forClass(Message.class);
        verify(messagingTemplate, timeout(1000)).send(eq(destination), captor.capture());
        Message<byte[]> message = captor.getValue();
        assertThat(message.getHeaders().get(MessageHeaders.CONTENT_TYPE)).isEqualTo(MimeTypeUtils.APPLICATION_JSON);
        try {
            assertThat(CommonJacksonConfig.SHARED_MAPPER.readTree(message.getPayload()))
                    .isEqualTo(CommonJacksonConfig.SHARED_MAPPER.valueToTree(expected));
        } catch (Exception ex) {
            throw new AssertionError("Failed to decode STOMP JSON payload for " + destination, ex);
        }
    }

    private void assertKafkaPayload(Object payload, TelemetryRecordVm expected) {
        assertThat(payload).isInstanceOf(PreEncodedJson.class);
        try {
            assertThat(CommonJacksonConfig.SHARED_MAPPER.readTree(((PreEncodedJson) payload).utf8Bytes()))
                    .isEqualTo(CommonJacksonConfig.SHARED_MAPPER.valueToTree(expected));
        } catch (Exception ex) {
            throw new AssertionError("Failed to decode Kafka JSON payload", ex);
        }
    }
}
