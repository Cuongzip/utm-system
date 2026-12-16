package com.utm.telemetrygw.telemetry;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectWriter;
import com.utm.starter.config.CommonJacksonConfig;
import com.utm.telemetrygw.telemetry.api.viewmodel.OperatorLocationVm;
import com.utm.telemetrygw.telemetry.api.viewmodel.TelemetryIngestVm;
import com.utm.telemetrygw.telemetry.api.viewmodel.TelemetryRecordVm;
import com.utm.telemetrygw.telemetry.application.TelemetryServiceImpl;
import com.utm.telemetrygw.telemetry.application.port.EncodedTelemetry;
import com.utm.telemetrygw.telemetry.application.port.PreEncodedJson;
import com.utm.telemetrygw.telemetry.domain.model.HeightReferenceType;
import com.utm.telemetrygw.telemetry.domain.model.HorizontalAccuracy;
import com.utm.telemetrygw.telemetry.domain.model.OperatorLocationAltitudeType;
import com.utm.telemetrygw.telemetry.domain.model.RidOperationalStatus;
import com.utm.telemetrygw.telemetry.domain.model.SpeedAccuracy;
import com.utm.telemetrygw.telemetry.domain.model.VerticalAccuracy;
import com.utm.telemetrygw.telemetry.domain.policy.AstmTelemetryNormalizationPolicy;
import com.utm.telemetrygw.telemetry.infrastructure.cache.RedisTelemetryLatestStore;
import com.utm.telemetrygw.telemetry.infrastructure.mapper.TelemetryMapper;
import com.utm.telemetrygw.telemetry.infrastructure.messaging.PreEncodedJsonKafkaSerializer;
import com.utm.telemetrygw.telemetry.infrastructure.messaging.TelemetryEventPublisher;
import com.utm.telemetrygw.telemetry.infrastructure.persistence.entity.TelemetryRecord;
import com.utm.telemetrygw.telemetry.infrastructure.persistence.repository.TelemetryRecordRepository;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.header.internals.RecordHeaders;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mapstruct.factory.Mappers;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.kafka.support.serializer.JacksonJsonDeserializer;
import org.springframework.kafka.support.serializer.JacksonJsonSerializer;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessageHeaders;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompDecoder;
import org.springframework.messaging.simp.stomp.StompEncoder;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.util.MimeTypeUtils;
import tools.jackson.databind.json.JsonMapper;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("Golden Wire-Contract Tests: Single-Pass Telemetry JSON Across Redis, Kafka & STOMP")
class TelemetryWireContractTest {

    private static final ObjectMapper JACKSON2 = CommonJacksonConfig.SHARED_MAPPER;
    private static final JsonMapper JACKSON3 = JsonMapper.builder().build();

    @Test
    @DisplayName("PreEncodedJson matches JacksonJsonSerializer field-for-field and never double-encodes into a TextNode")
    void preEncodedJson_kafkaSerializers_produceExactJsonObjectNode() throws Exception {
        TelemetryRecordVm vm = sampleFullVm(ZonedDateTime.of(2026, 12, 16, 15, 0, 1, 123_456_000, ZoneOffset.ofHours(7)));
        RedisTelemetryLatestStore store = new RedisTelemetryLatestStore(null, null);
        EncodedTelemetry encoded = store.encode(vm);
        PreEncodedJson payload = encoded.payload();
        assertThat(payload).isNotNull();

        try (JacksonJsonSerializer<Object> stockSerializer = new JacksonJsonSerializer<>();
             PreEncodedJsonKafkaSerializer passThrough = new PreEncodedJsonKafkaSerializer();
             JacksonJsonDeserializer<TelemetryRecordVm> deserializer = new JacksonJsonDeserializer<>(TelemetryRecordVm.class, false)) {
            stockSerializer.setAddTypeInfo(false);
            passThrough.setAddTypeInfo(false);
            deserializer.addTrustedPackages("*");

            byte[] stockVmBytes = stockSerializer.serialize("utm.telemetry.ingest", new RecordHeaders(), vm);
            byte[] passThroughBytes = passThrough.serialize("utm.telemetry.ingest", new RecordHeaders(), payload);
            byte[] stockRawBytes = stockSerializer.serialize("utm.telemetry.ingest", new RecordHeaders(), payload);

            assertThat(passThroughBytes).isSameAs(payload.utf8Bytes());

            JsonNode expectedNode = JACKSON2.readTree(stockVmBytes);
            JsonNode passThroughNode = JACKSON2.readTree(passThroughBytes);
            JsonNode stockRawNode = JACKSON2.readTree(stockRawBytes);
            assertThat(passThroughNode.isObject()).isTrue();
            assertThat(passThroughNode.isTextual()).isFalse();
            assertThat(stockRawNode.isObject()).isTrue();
            assertThat(stockRawNode.isTextual()).isFalse();
            assertThat(passThroughNode).isEqualTo(expectedNode);
            assertThat(stockRawNode).isEqualTo(expectedNode);
            assertThat(JACKSON3.readTree(passThroughBytes)).isEqualTo(JACKSON3.readTree(stockVmBytes));

            TelemetryRecordVm roundTripped = deserializer.deserialize("utm.telemetry.ingest", passThroughBytes);
            assertThat(roundTripped.id()).isEqualTo(vm.id());
            assertThat(roundTripped.droneId()).isEqualTo(vm.droneId());
            assertThat(roundTripped.flightId()).isEqualTo(vm.flightId());
            assertThat(roundTripped.operationalStatus()).isEqualTo(RidOperationalStatus.AIRBORNE);
            assertThat(roundTripped.horizontalAccuracy()).isEqualTo(HorizontalAccuracy.HA_3M);
            assertThat(roundTripped.operatorLocation()).isEqualTo(vm.operatorLocation());
            assertThat(roundTripped.timestamp().toInstant()).isEqualTo(vm.timestamp().toInstant());

            byte[] otherBytes = passThrough.serialize("utm.drone.command.acks", Map.of("status", "OK"));
            assertThat(JACKSON2.readTree(otherBytes).get("status").asText()).isEqualTo("OK");
        }
    }

    @Test
    @DisplayName("STOMP broadcast reuses single UTF-8 byte[] with application/json header and encodes valid STOMP frames")
    void stompBroadcast_realSimpMessagingTemplateAndStompCodec_emitsJsonObjectFrames() throws Exception {
        TelemetryRecordVm vm = sampleFullVm(ZonedDateTime.of(2026, 12, 16, 8, 0, 0, 500_000_000, ZoneOffset.UTC));
        RedisTelemetryLatestStore store = new RedisTelemetryLatestStore(null, null);
        EncodedTelemetry encoded = store.encode(vm);

        List<Message<?>> captured = new CopyOnWriteArrayList<>();
        CountDownLatch latch = new CountDownLatch(3);
        MessageChannel channel = new MessageChannel() {
            @Override
            public boolean send(Message<?> message, long timeout) {
                captured.add(message);
                latch.countDown();
                return true;
            }
        };
        SimpMessagingTemplate template = new SimpMessagingTemplate(channel);
        TelemetryEventPublisher publisher = new TelemetryEventPublisher(template, null, "utm.telemetry.ingest");
        try {
            publisher.broadcastEncodedAsync(List.of(encoded));
            assertThat(latch.await(2, TimeUnit.SECONDS)).isTrue();
        } finally {
            publisher.shutdown();
        }

        assertThat(captured).hasSize(3);
        List<String> destinations = new ArrayList<>();
        StompEncoder encoder = new StompEncoder();
        StompDecoder decoder = new StompDecoder();
        JsonNode expected = JACKSON2.valueToTree(vm);

        for (Message<?> msg : captured) {
            SimpMessageHeaderAccessor simp = SimpMessageHeaderAccessor.wrap(msg);
            destinations.add(simp.getDestination());
            assertThat(msg.getHeaders().get(MessageHeaders.CONTENT_TYPE)).isEqualTo(MimeTypeUtils.APPLICATION_JSON);
            assertThat(msg.getPayload()).isSameAs(encoded.payload().utf8Bytes());

            StompHeaderAccessor stomp = StompHeaderAccessor.create(StompCommand.MESSAGE);
            stomp.setDestination(simp.getDestination());
            stomp.setSubscriptionId("sub-0");
            stomp.setMessageId("msg-" + destinations.size());
            stomp.setContentType(MimeTypeUtils.APPLICATION_JSON);
            byte[] wire = encoder.encode(MessageBuilder.createMessage((byte[]) msg.getPayload(), stomp.getMessageHeaders()));
            String wireText = new String(wire, StandardCharsets.UTF_8);
            assertThat(wireText).contains("content-type:application/json");

            List<Message<byte[]>> decoded = decoder.decode(ByteBuffer.wrap(wire));
            assertThat(decoded).hasSize(1);
            JsonNode bodyNode = JACKSON2.readTree(decoded.getFirst().getPayload());
            assertThat(bodyNode.isObject()).isTrue();
            assertThat(bodyNode).isEqualTo(expected);
        }
        assertThat(destinations).containsExactly(
                "/topic/telemetry/live",
                "/topic/telemetry/drone/" + vm.droneId(),
                "/topic/telemetry/flight/" + vm.flightId());
    }

    @Test
    @DisplayName("StringSerializer KafkaTemplate receives raw unquoted JSON object string")
    @SuppressWarnings("unchecked")
    void kafkaPublish_stringSerializer_sendsRawJsonString() {
        KafkaTemplate<String, Object> kafkaTemplate = mock(KafkaTemplate.class);
        ProducerFactory<String, Object> producerFactory = mock(ProducerFactory.class);
        when(kafkaTemplate.getProducerFactory()).thenReturn(producerFactory);
        when(producerFactory.getConfigurationProperties())
                .thenReturn(Map.of(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class));

        TelemetryRecordVm vm = sampleFullVm(ZonedDateTime.of(2026, 12, 16, 8, 0, 0, 0, ZoneOffset.UTC));
        EncodedTelemetry encoded = new RedisTelemetryLatestStore(null, null).encode(vm);
        TelemetryEventPublisher publisher = new TelemetryEventPublisher(null, kafkaTemplate, "utm.telemetry.ingest");
        try {
            publisher.publishBatchToKafka(List.of(encoded));
        } finally {
            publisher.shutdown();
        }

        ArgumentCaptor<Object> captor = ArgumentCaptor.forClass(Object.class);
        verify(kafkaTemplate).send(eq("utm.telemetry.ingest"), eq(vm.droneId()), captor.capture());
        assertThat(captor.getValue()).isInstanceOf(String.class);
        assertThat((String) captor.getValue()).startsWith("{").isEqualTo(encoded.payload().json());
    }

    @Test
    @DisplayName("ingestTelemetryBatch(100) serializes each packet exactly once across Redis, Kafka, and STOMP")
    @SuppressWarnings("unchecked")
    void ingestTelemetryBatch_100Packets_serializesExactlyOncePerPacket() {
        AtomicInteger encodeCount = new AtomicInteger();
        ObjectMapper countingMapper = new ObjectMapper() {
            @Override
            public ObjectWriter writerFor(Class<?> rootType) {
                ObjectWriter real = CommonJacksonConfig.SHARED_MAPPER.writerFor(rootType);
                ObjectWriter wrapped = spy(real);
                try {
                    doAnswer(inv -> {
                        encodeCount.incrementAndGet();
                        return real.writeValueAsBytes(inv.getArgument(0));
                    }).when(wrapped).writeValueAsBytes(any());
                } catch (Exception ex) {
                    throw new AssertionError(ex);
                }
                return wrapped;
            }
        };

        StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
        ObjectProvider<StringRedisTemplate> redisProvider = mock(ObjectProvider.class);
        when(redisProvider.getIfAvailable()).thenReturn(redisTemplate);
        ObjectProvider<ObjectMapper> mapperProvider = mock(ObjectProvider.class);
        when(mapperProvider.getIfAvailable()).thenReturn(countingMapper);

        TelemetryRecordRepository repo = mock(TelemetryRecordRepository.class);
        when(repo.saveAll(anyList())).thenAnswer(inv -> {
            List<TelemetryRecord> list = inv.getArgument(0);
            for (int i = 0; i < list.size(); i++) {
                list.get(i).setId("rec-" + i);
            }
            return list;
        });

        KafkaTemplate<String, Object> kafkaTemplate = mock(KafkaTemplate.class);
        CountDownLatch stompLatch = new CountDownLatch(300);
        MessageChannel channel = (msg, timeout) -> {
            stompLatch.countDown();
            return true;
        };
        TelemetryEventPublisher publisher = new TelemetryEventPublisher(
                new SimpMessagingTemplate(channel), kafkaTemplate, "utm.telemetry.ingest");
        TelemetryServiceImpl service = new TelemetryServiceImpl(
                repo,
                Mappers.getMapper(TelemetryMapper.class),
                new AstmTelemetryNormalizationPolicy(),
                new RedisTelemetryLatestStore(redisProvider, mapperProvider),
                publisher);

        ZonedDateTime base = ZonedDateTime.of(2026, 12, 16, 8, 0, 0, 0, ZoneOffset.UTC);
        List<TelemetryIngestVm> batch = new ArrayList<>(100);
        for (int i = 0; i < 100; i++) {
            batch.add(new TelemetryIngestVm(
                    "drone-" + i, "flight-" + i, 10.77 + i * 0.0001, 106.70 + i * 0.0001,
                    80.0, 12.0, 90.0, 0.0, 0.0, 90.0, 85.0, base.plusNanos(i * 1_000_000L),
                    60.0, 0.1, 48.0, 32.0, 180.0, 90.0, 0.9, 14, "AUTO", "ACTIVE", "SIMULATOR",
                    null, null, null));
        }

        try {
            assertThat(service.ingestTelemetryBatch(batch)).hasSize(100);
            assertThat(stompLatch.await(3, TimeUnit.SECONDS)).isTrue();
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new AssertionError(ex);
        } finally {
            publisher.shutdown();
        }

        assertThat(encodeCount.get()).isEqualTo(100);
        verify(redisTemplate, times(1)).execute(any(RedisScript.class), anyList(), any(Object[].class));
        verify(kafkaTemplate, times(100)).send(eq("utm.telemetry.ingest"), any(), any(PreEncodedJson.class));
    }

    private static TelemetryRecordVm sampleFullVm(ZonedDateTime timestamp) {
        return new TelemetryRecordVm(
                "550e8400-e29b-41d4-a716-446655440000",
                "550e8400-e29b-41d4-a716-446655440001",
                "660e8400-e29b-41d4-a716-446655440002",
                10.7780123, 106.7020456, 85.2, 14.5, 45.0, 1.5, -0.8, 45.0, 82.5,
                timestamp, 65.0, 0.5, 48.4, 34.2, 240.0, 91.5, 0.9, 14,
                "AUTO", "ACTIVE", "SIMULATOR",
                List.of(4200.0, 4195.0, 4210.0, 4202.0), List.of("HIGH_WIND"), List.of(),
                RidOperationalStatus.AIRBORNE, HorizontalAccuracy.HA_3M, VerticalAccuracy.VA_10M,
                SpeedAccuracy.SA_1MPS, HeightReferenceType.GROUND_LEVEL, 0.1,
                new OperatorLocationVm(10.7769, 106.7009, 12.5, OperatorLocationAltitudeType.TAKEOFF));
    }
}
