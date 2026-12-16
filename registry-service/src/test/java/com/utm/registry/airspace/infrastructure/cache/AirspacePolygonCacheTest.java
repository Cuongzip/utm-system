package com.utm.registry.airspace.infrastructure.cache;

import com.utm.contracts.common.DegradedData;
import com.utm.registry.airspace.api.viewmodel.client.OpenaipFeedClientVm.OpenaipAirspaceItemVm;
import com.utm.registry.airspace.api.viewmodel.zone.AirspaceZoneVm;
import com.utm.registry.airspace.api.viewmodel.zone.GeoJsonPolygonVm;
import com.utm.registry.airspace.domain.engine.AirspaceScheduleEvaluator;
import com.utm.registry.airspace.domain.engine.Ed269RestrictionPolicy;
import com.utm.registry.airspace.domain.engine.PolygonSpatialEngine;
import com.utm.registry.airspace.domain.model.AirspaceZoneStatus;
import com.utm.registry.airspace.domain.model.AirspaceZoneType;
import com.utm.registry.airspace.infrastructure.cache.AirspaceZoneSnapshots.ExternalZonesSnapshot;
import com.utm.registry.airspace.infrastructure.cache.AirspaceZoneSnapshots.LocalZonesSnapshot;
import com.utm.registry.airspace.infrastructure.mapper.AirspaceZoneMapper;
import com.utm.registry.airspace.infrastructure.persistence.entity.AirspaceZone;
import com.utm.registry.airspace.infrastructure.persistence.repository.AirspaceZoneRepository;
import com.utm.registry.airspace.infrastructure.redis.OpenaipFeedReader;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("Unit Tests: AirspacePolygonCache Lock-Free SWR")
class AirspacePolygonCacheTest {

    @Mock
    private AirspaceZoneRepository repository;

    @Mock
    private AirspaceZoneMapper mapper;

    @Mock
    private OpenaipFeedReader openaipFeedReader;

    private final PolygonSpatialEngine spatial = new PolygonSpatialEngine();
    private AirspacePolygonCache cache;

    @BeforeEach
    void setUp() {
        Ed269RestrictionPolicy policy = new Ed269RestrictionPolicy(new AirspaceScheduleEvaluator());
        cache = AirspacePolygonCache.withDirectReader(repository, mapper, policy, openaipFeedReader);
    }

    @AfterEach
    void tearDown() {
        cache.shutdownRefreshExecutor();
    }

    @Test
    @DisplayName("Serves stale snapshot lock-free to concurrent readers while a single background refresh runs")
    void getActiveLocalZonesSnapshot_expired_servesStaleAndCoalescesSingleFlightRefresh() throws Exception {
        AirspaceZone v1 = zone("z-1", "Zone V1");
        AirspaceZone v2 = zone("z-2", "Zone V2");
        when(repository.findByStatus(AirspaceZoneStatus.ACTIVE))
                .thenReturn(List.of(v1))
                .thenReturn(List.of(v2));
        when(mapper.toVmList(anyList())).thenAnswer(inv -> {
            List<AirspaceZone> zs = inv.getArgument(0);
            return zs.stream().map(AirspacePolygonCacheTest::toVm).toList();
        });

        AtomicLong clock = new AtomicLong(1_000L);
        AtomicReference<Runnable> pendingTask = new AtomicReference<>();
        AtomicInteger submitted = new AtomicInteger();
        Executor capturingExecutor = task -> {
            submitted.incrementAndGet();
            pendingTask.set(task);
        };

        LocalZonesSnapshot initial = fetchLocal(clock, capturingExecutor);
        assertThat(initial.zones()).extracting(cz -> cz.zone().getId()).containsExactly("z-1");

        clock.addAndGet(AirspacePolygonCache.LOCAL_ZONES_CACHE_TTL_NANOS - 1);
        assertThat(fetchLocal(clock, capturingExecutor)).isSameAs(initial);
        assertThat(submitted.get()).isZero();

        clock.addAndGet(2);
        try (ExecutorService readers = Executors.newFixedThreadPool(8)) {
            CountDownLatch ready = new CountDownLatch(8);
            CountDownLatch go = new CountDownLatch(1);
            CountDownLatch done = new CountDownLatch(8);
            AtomicReference<Throwable> failure = new AtomicReference<>();
            for (int i = 0; i < 8; i++) {
                readers.submit(() -> {
                    ready.countDown();
                    try {
                        go.await(5, TimeUnit.SECONDS);
                        LocalZonesSnapshot snap = fetchLocal(clock, capturingExecutor);
                        assertThat(snap.zones()).extracting(cz -> cz.zone().getId()).containsExactly("z-1");
                    } catch (Throwable t) {
                        failure.compareAndSet(null, t);
                    } finally {
                        done.countDown();
                    }
                });
            }
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            go.countDown();
            assertThat(done.await(5, TimeUnit.SECONDS)).isTrue();
            assertThat(failure.get()).isNull();
        }
        assertThat(submitted.get()).isEqualTo(1);

        pendingTask.get().run();
        LocalZonesSnapshot refreshed = fetchLocal(clock, capturingExecutor);
        assertThat(refreshed.zones()).extracting(cz -> cz.zone().getId()).containsExactly("z-2");
        verify(repository, times(2)).findByStatus(AirspaceZoneStatus.ACTIVE);
    }

    @Test
    @DisplayName("Discards stale in-flight background refresh when invalidateActiveZonesCache fires mid-query")
    void invalidateActiveZonesCache_duringInFlightRefresh_forcesFreshReloadWithoutStaleOverwrite() throws Exception {
        AirspaceZone v1 = zone("z-1", "Zone V1");
        AirspaceZone v2Stale = zone("z-2", "Zone V2 Stale");
        AirspaceZone v3Fresh = zone("z-3", "Zone V3 Fresh");
        CountDownLatch bgEntered = new CountDownLatch(1);
        CountDownLatch releaseBg = new CountDownLatch(1);
        AtomicInteger callCount = new AtomicInteger();
        when(repository.findByStatus(AirspaceZoneStatus.ACTIVE)).thenAnswer(inv -> {
            int n = callCount.incrementAndGet();
            if (n == 1) {
                return List.of(v1);
            }
            if (n == 2) {
                bgEntered.countDown();
                releaseBg.await(5, TimeUnit.SECONDS);
                return List.of(v2Stale);
            }
            return List.of(v3Fresh);
        });
        when(mapper.toVmList(anyList())).thenAnswer(inv -> {
            List<AirspaceZone> zs = inv.getArgument(0);
            return zs.stream().map(AirspacePolygonCacheTest::toVm).toList();
        });

        AtomicLong clock = new AtomicLong(100L);
        try (ExecutorService bgExec = Executors.newSingleThreadExecutor()) {
            assertThat(fetchLocal(clock, bgExec).zones()).extracting(cz -> cz.zone().getId()).containsExactly("z-1");

            clock.addAndGet(AirspacePolygonCache.LOCAL_ZONES_CACHE_TTL_NANOS + 10);
            fetchLocal(clock, bgExec);
            assertThat(bgEntered.await(5, TimeUnit.SECONDS)).isTrue();

            cache.invalidateActiveZonesCache();
            LocalZonesSnapshot immediate = fetchLocal(clock, bgExec);
            assertThat(immediate.zones()).extracting(cz -> cz.zone().getId()).containsExactly("z-3");

            releaseBg.countDown();
            bgExec.shutdown();
            assertThat(bgExec.awaitTermination(5, TimeUnit.SECONDS)).isTrue();

            LocalZonesSnapshot afterBg = fetchLocal(clock, bgExec);
            assertThat(afterBg.zones()).extracting(cz -> cz.zone().getId()).containsExactly("z-3");
        }
    }

    @Test
    @DisplayName("Retains stale local snapshot with backoff when background reload throws")
    void getActiveLocalZonesSnapshot_backgroundFailure_retainsStaleSnapshotAndBacksOff() {
        AirspaceZone v1 = zone("z-1", "Zone V1");
        when(repository.findByStatus(AirspaceZoneStatus.ACTIVE))
                .thenReturn(List.of(v1))
                .thenThrow(new RuntimeException("DB unavailable"));
        when(mapper.toVmList(anyList())).thenReturn(List.of(toVm(v1)));

        AtomicLong clock = new AtomicLong(0L);
        Executor direct = Runnable::run;

        LocalZonesSnapshot initial = fetchLocal(clock, direct);
        clock.addAndGet(AirspacePolygonCache.LOCAL_ZONES_CACHE_TTL_NANOS + 1);
        LocalZonesSnapshot stale = fetchLocal(clock, direct);
        assertThat(stale).isSameAs(initial);

        clock.addAndGet(1_000_000L);
        LocalZonesSnapshot backedOff = fetchLocal(clock, direct);
        assertThat(backedOff.zones()).extracting(cz -> cz.zone().getId()).containsExactly("z-1");
        verify(repository, times(2)).findByStatus(AirspaceZoneStatus.ACTIVE);
    }

    @Test
    @DisplayName("Refreshes external OpenAIP snapshot via lock-free SWR after TTL")
    void getExternalAirspacesSnapshot_expired_servesStaleAndRefreshes() {
        OpenaipAirspaceItemVm item1 = new OpenaipAirspaceItemVm(
                "oa-1", "CTR 1", "CTR", "warning", 0.0, 500.0, samplePolygon());
        OpenaipAirspaceItemVm item2 = new OpenaipAirspaceItemVm(
                "oa-2", "CTR 2", "CTR", "critical", 0.0, 800.0, samplePolygon());
        when(openaipFeedReader.getOpenaipAirspaces())
                .thenReturn(DegradedData.live(List.of(item1), Instant.parse("2026-12-16T00:00:00Z")))
                .thenReturn(DegradedData.live(List.of(item2), Instant.parse("2026-12-16T00:06:00Z")));

        AtomicLong clock = new AtomicLong(0L);
        AtomicReference<Runnable> bgTask = new AtomicReference<>();

        ExternalZonesSnapshot s1 = cache.getExternalAirspacesSnapshot(
                g -> spatial.flattenPolygon(g.coordinates()), g -> spatial.computeBoundingBox(g.coordinates()),
                clock::get, bgTask::set);
        assertThat(s1.zones()).extracting(z -> z.item().id()).containsExactly("oa-1");

        clock.addAndGet(AirspacePolygonCache.EXTERNAL_ZONES_CACHE_TTL_NANOS + 1);
        ExternalZonesSnapshot stale = cache.getExternalAirspacesSnapshot(
                g -> spatial.flattenPolygon(g.coordinates()), g -> spatial.computeBoundingBox(g.coordinates()),
                clock::get, bgTask::set);
        assertThat(stale).isSameAs(s1);

        bgTask.get().run();
        ExternalZonesSnapshot s2 = cache.getExternalAirspacesSnapshot(
                g -> spatial.flattenPolygon(g.coordinates()), g -> spatial.computeBoundingBox(g.coordinates()),
                clock::get, bgTask::set);
        assertThat(s2.zones()).extracting(z -> z.item().id()).containsExactly("oa-2");
    }

    private LocalZonesSnapshot fetchLocal(AtomicLong clock, Executor executor) {
        return cache.getActiveLocalZonesSnapshot(
                g -> spatial.flattenPolygon(g.coordinates()),
                g -> spatial.computeBoundingBox(g.coordinates()),
                clock::get,
                executor);
    }

    private static AirspaceZone zone(String id, String name) {
        AirspaceZone z = new AirspaceZone();
        z.setId(id);
        z.setName(name);
        z.setZoneType(AirspaceZoneType.RESTRICTED);
        z.setStatus(AirspaceZoneStatus.ACTIVE);
        z.setPriority(10);
        z.setAltitudeFloor(0.0);
        z.setAltitudeCeiling(120.0);
        return z;
    }

    private static AirspaceZoneVm toVm(AirspaceZone z) {
        return new AirspaceZoneVm(
                z.getId(), "Z-" + z.getId(), null, z.getName(), z.getZoneType(),
                z.getAltitudeCeiling(), samplePolygon(), z.getStatus(),
                null, null, null, null, null);
    }

    private static GeoJsonPolygonVm samplePolygon() {
        return new GeoJsonPolygonVm("Polygon", List.of(List.of(
                List.of(106.60, 10.70), List.of(106.65, 10.70),
                List.of(106.65, 10.75), List.of(106.60, 10.75), List.of(106.60, 10.70))));
    }
}
