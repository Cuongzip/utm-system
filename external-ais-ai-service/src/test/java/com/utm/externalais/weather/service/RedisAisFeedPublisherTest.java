package com.utm.externalais.weather.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utm.starter.config.CommonJacksonConfig;
import com.utm.contracts.ais.AdsbLiveSnapshot;
import com.utm.contracts.ais.AisRedisKeys;
import com.utm.contracts.ais.AisSnapshotEnvelope;
import com.utm.contracts.ais.MetarFeedSnapshot;
import com.utm.contracts.ais.OpenaipZonesSnapshot;
import com.utm.contracts.ais.WeatherGoNoGoSnapshot;
import com.utm.externalais.weather.api.viewmodel.adsb.AdsbFeedVm;
import com.utm.externalais.weather.api.viewmodel.client.HubBriefVm;
import com.utm.externalais.weather.api.viewmodel.openaip.OpenaipFeedVm;
import com.utm.externalais.weather.api.viewmodel.weather.MetarReportVm;
import com.utm.externalais.weather.api.viewmodel.weather.WeatherGoNoGoVm;
import com.utm.externalais.weather.application.AdsbService;
import com.utm.externalais.weather.application.OpenaipService;
import com.utm.externalais.weather.application.WeatherService;
import com.utm.externalais.weather.infrastructure.client.HubClientService;
import com.utm.externalais.weather.infrastructure.redis.RedisAisFeedPublisher;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.RedisStringCommands;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("Unit Tests: RedisAisFeedPublisher")
class RedisAisFeedPublisherTest {

    @Mock
    private OpenaipService openaipService;

    @Mock
    private WeatherService weatherService;

    @Mock
    private AdsbService adsbService;

    @Mock
    private HubClientService hubClientService;

    @Mock
    private ObjectProvider<StringRedisTemplate> redisProvider;

    @Mock
    private ObjectProvider<ObjectMapper> objectMapperProvider;

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private ValueOperations<String, String> valueOperations;

    private final ObjectMapper objectMapper = CommonJacksonConfig.SHARED_MAPPER;

    @Test
    @DisplayName("Should publish OpenAIP, Hub Weather Go/No-Go, and ADS-B snapshots into canonical utm:ais:* keys with TTL")
    void publishAllFeeds_writesCanonicalEnvelopesWithTtl() throws Exception {
        Instant now = Instant.parse("2026-12-13T12:00:00Z");
        Clock fixedClock = Clock.fixed(now, ZoneOffset.UTC);
        when(redisProvider.getIfAvailable()).thenReturn(redisTemplate);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);

        when(openaipService.getAirspaces(null)).thenReturn(new OpenaipFeedVm(
                1, true, "VN", ZonedDateTime.ofInstant(now, ZoneOffset.UTC), "openaip", "openaip",
                List.of(new OpenaipFeedVm.OpenaipAirspaceVm(
                        "oa-1", "VVTS CTR", "VN", "CTR", "D", "warning", 0.0, 500.0, Map.of("type", "Polygon")))));

        when(hubClientService.getAllActiveHubs()).thenReturn(List.of(
                new HubBriefVm("hub-1", "H1", "Hub SGN", null, 10.0, "active")));
        when(weatherService.getGoNoGo("hub-1")).thenReturn(new WeatherGoNoGoVm(
                "hub-1", "Hub SGN", "GO", 4.5, 6.0, 180, 10000.0, "VFR", "VVTS", 2.0, "METAR",
                0, List.of(), null, null, ZonedDateTime.ofInstant(now, ZoneOffset.UTC)));

        when(adsbService.getAircraft()).thenReturn(new AdsbFeedVm(
                1, ZonedDateTime.ofInstant(now, ZoneOffset.UTC), "adsb.lol", "adsb",
                List.of(new AdsbFeedVm.AdsbAircraftVm(
                        "888123", "HVN214", "VN-A1", "A321", 10.77, 106.70, 300.0, 91.4,
                        120.0, 61.7, 0.0, 0.0, 90.0, "2000", false, 1.0))));
        when(weatherService.getMetar(null)).thenReturn(List.of(new MetarReportVm(
                "VVTS", "Tan Son Nhat", 10.8188, 106.6520, "VVTS 131200Z 18009KT 9999 FEW020",
                "VFR", 31.0, 24.0, 180, 9.0, 4.6, 12.0, 6.2, 10000.0, 1011.0, List.of(), ZonedDateTime.ofInstant(now, ZoneOffset.UTC))));

        when(objectMapperProvider.getIfAvailable()).thenReturn(objectMapper);
        RedisAisFeedPublisher publisher = new RedisAisFeedPublisher(
                openaipService, weatherService, adsbService, hubClientService,
                redisProvider, objectMapperProvider, fixedClock);

        publisher.publishOpenaipZones();
        publisher.publishAllHubWeather();
        publisher.publishMetarFeed();
        publisher.publishAdsbLive();

        ArgumentCaptor<String> openaipCaptor = ArgumentCaptor.forClass(String.class);
        verify(valueOperations).set(eq(AisRedisKeys.OPENAIP_ZONES), openaipCaptor.capture(), eq(AisRedisKeys.OPENAIP_TTL));
        AisSnapshotEnvelope<OpenaipZonesSnapshot> decodedOpenaip = objectMapper.readValue(
                openaipCaptor.getValue(), new TypeReference<>() {
                });
        assertThat(decodedOpenaip.data().airspaces()).hasSize(1);
        assertThat(decodedOpenaip.data().airspaces().getFirst().name()).isEqualTo("VVTS CTR");

        ArgumentCaptor<String> weatherCaptor = ArgumentCaptor.forClass(String.class);
        verify(valueOperations).set(eq(AisRedisKeys.weatherHubKey("hub-1")), weatherCaptor.capture(), eq(AisRedisKeys.WEATHER_HUB_TTL));
        AisSnapshotEnvelope<WeatherGoNoGoSnapshot> decodedWeather = objectMapper.readValue(
                weatherCaptor.getValue(), new TypeReference<>() {
                });
        assertThat(decodedWeather.data().verdict()).isEqualTo("GO");
        assertThat(decodedWeather.data().windSpeedMs()).isEqualTo(4.5);

        ArgumentCaptor<String> adsbCaptor = ArgumentCaptor.forClass(String.class);
        verify(valueOperations).set(eq(AisRedisKeys.ADSB_LIVE), adsbCaptor.capture(), eq(AisRedisKeys.ADSB_TTL));
        AisSnapshotEnvelope<AdsbLiveSnapshot> decodedAdsb = objectMapper.readValue(
                adsbCaptor.getValue(), new TypeReference<>() {
                });
        assertThat(decodedAdsb.data().aircraft()).hasSize(1);
        assertThat(decodedAdsb.data().aircraft().getFirst().callsign()).isEqualTo("HVN214");
        assertThat(decodedAdsb.data().aircraft().getFirst().trackDeg()).isEqualTo(90.0);
        assertThat(decodedAdsb.data().aircraft().getFirst().groundSpeedKt()).isEqualTo(120.0);

        ArgumentCaptor<String> metarCaptor = ArgumentCaptor.forClass(String.class);
        verify(valueOperations).set(eq(AisRedisKeys.WEATHER_METAR), metarCaptor.capture(), eq(AisRedisKeys.WEATHER_METAR_TTL));
        AisSnapshotEnvelope<MetarFeedSnapshot> decodedMetar = objectMapper.readValue(
                metarCaptor.getValue(), new TypeReference<>() {
                });
        assertThat(decodedMetar.data().reports()).hasSize(1);
        assertThat(decodedMetar.data().reports().getFirst().icaoId()).isEqualTo("VVTS");
        assertThat(decodedMetar.data().reports().getFirst().windSpeedMs()).isEqualTo(4.6);
    }

    @Test
    @DisplayName("Should safely no-op when StringRedisTemplate bean is absent")
    void publishAllFeeds_withoutRedisTemplate_doesNotInvokeServices() {
        when(redisProvider.getIfAvailable()).thenReturn(null);
        RedisAisFeedPublisher publisher = new RedisAisFeedPublisher(
                openaipService, weatherService, adsbService, hubClientService,
                redisProvider, objectMapperProvider, Clock.systemUTC());

        publisher.publishOpenaipZones();
        publisher.publishAllHubWeather();
        publisher.publishAdsbLive();

        verifyNoInteractions(openaipService, weatherService, adsbService, hubClientService);
    }

    @Test
    @DisplayName("Should pipeline multiple hub weather writes in a single Redis executePipelined call and skip failing hubs")
    void publishAllHubWeather_multipleHubs_usesSingleRedisPipelineAndSkipsFailingHub() throws Exception {
        Instant now = Instant.parse("2026-12-13T12:00:00Z");
        Clock fixedClock = Clock.fixed(now, ZoneOffset.UTC);
        when(redisProvider.getIfAvailable()).thenReturn(redisTemplate);
        when(objectMapperProvider.getIfAvailable()).thenReturn(objectMapper);

        when(hubClientService.getAllActiveHubs()).thenReturn(List.of(
                new HubBriefVm("hub-1", "H1", "Hub 1", null, 10.0, "active"),
                new HubBriefVm("hub-bad", "HB", "Hub Bad", null, 10.0, "active"),
                new HubBriefVm("hub-2", "H2", "Hub 2", null, 10.0, "active"),
                new HubBriefVm("hub-3", "H3", "Hub 3", null, 10.0, "active")));
        for (String id : List.of("hub-1", "hub-2", "hub-3")) {
            when(weatherService.getGoNoGo(id)).thenReturn(new WeatherGoNoGoVm(
                    id, "Hub " + id, "GO", 3.0, 5.0, 90, 10000.0, "VFR", "VVTS", 1.0, "METAR",
                    0, List.of(), null, null, ZonedDateTime.ofInstant(now, ZoneOffset.UTC)));
        }
        when(weatherService.getGoNoGo("hub-bad")).thenThrow(new RuntimeException("weather upstream down"));

        RedisConnection connection = mock(RedisConnection.class);
        RedisStringCommands stringCommands = mock(RedisStringCommands.class);
        when(connection.stringCommands()).thenReturn(stringCommands);
        when(redisTemplate.executePipelined(any(RedisCallback.class))).thenAnswer(invocation -> {
            RedisCallback<?> cb = invocation.getArgument(0);
            cb.doInRedis(connection);
            return List.of();
        });

        RedisAisFeedPublisher publisher = new RedisAisFeedPublisher(
                openaipService, weatherService, adsbService, hubClientService,
                redisProvider, objectMapperProvider, fixedClock);
        publisher.publishAllHubWeather();

        verify(redisTemplate, times(1)).executePipelined(any(RedisCallback.class));
        verify(redisTemplate, never()).opsForValue();
        ArgumentCaptor<byte[]> keyCaptor = ArgumentCaptor.forClass(byte[].class);
        ArgumentCaptor<byte[]> valCaptor = ArgumentCaptor.forClass(byte[].class);
        verify(stringCommands, times(3)).setEx(keyCaptor.capture(), eq(AisRedisKeys.WEATHER_HUB_TTL.toSeconds()), valCaptor.capture());
        List<String> keys = keyCaptor.getAllValues().stream().map(b -> new String(b, StandardCharsets.UTF_8)).toList();
        assertThat(keys).containsExactly(
                AisRedisKeys.weatherHubKey("hub-1"),
                AisRedisKeys.weatherHubKey("hub-2"),
                AisRedisKeys.weatherHubKey("hub-3"));
        AisSnapshotEnvelope<WeatherGoNoGoSnapshot> decoded = objectMapper.readValue(
                new String(valCaptor.getAllValues().getFirst(), StandardCharsets.UTF_8), new TypeReference<>() {});
        assertThat(decoded.data().hubId()).isEqualTo("hub-1");
        assertThat(decoded.data().verdict()).isEqualTo("GO");
    }
}
