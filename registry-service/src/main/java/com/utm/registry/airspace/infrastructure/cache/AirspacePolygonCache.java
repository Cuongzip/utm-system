package com.utm.registry.airspace.infrastructure.cache;

import com.utm.contracts.common.DegradedData;
import com.utm.registry.airspace.api.viewmodel.client.OpenaipFeedClientVm.OpenaipAirspaceItemVm;
import com.utm.registry.airspace.api.viewmodel.zone.AirspaceZoneVm;
import com.utm.registry.airspace.api.viewmodel.zone.GeoJsonPolygonVm;
import com.utm.registry.airspace.domain.engine.Ed269RestrictionPolicy;
import com.utm.registry.airspace.domain.engine.SpatialGrid;
import com.utm.registry.airspace.domain.model.AirspaceZoneStatus;
import com.utm.registry.airspace.domain.model.AirspaceZoneType;
import com.utm.registry.airspace.domain.model.FlattenedPolygon;
import com.utm.registry.airspace.domain.model.ZonePolicyProfile;
import com.utm.registry.airspace.infrastructure.cache.AirspaceZoneSnapshots.CachedExternalZone;
import com.utm.registry.airspace.infrastructure.cache.AirspaceZoneSnapshots.CachedLocalZone;
import com.utm.registry.airspace.infrastructure.cache.AirspaceZoneSnapshots.ExternalZonesSnapshot;
import com.utm.registry.airspace.infrastructure.cache.AirspaceZoneSnapshots.LocalZonesSnapshot;
import com.utm.registry.airspace.infrastructure.mapper.AirspaceZoneMapper;
import com.utm.registry.airspace.infrastructure.persistence.entity.AirspaceZone;
import com.utm.registry.airspace.infrastructure.persistence.repository.AirspaceZoneRepository;
import com.utm.registry.airspace.infrastructure.redis.OpenaipFeedReader;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Function;
import java.util.function.LongSupplier;

@Slf4j
@Component
public class AirspacePolygonCache {

    static final long LOCAL_ZONES_CACHE_TTL_NANOS = Duration.ofSeconds(60).toNanos();
    private static final long LOCAL_ZONES_FAILURE_BACKOFF_NANOS = Duration.ofSeconds(5).toNanos();
    static final long EXTERNAL_ZONES_CACHE_TTL_NANOS = Duration.ofMinutes(5).toNanos();
    static final long EXTERNAL_ZONES_FAILURE_BACKOFF_NANOS = Duration.ofSeconds(30).toNanos();

    private final AirspaceZoneRepository airspaceZoneRepository;
    private final AirspaceZoneMapper airspaceZoneMapper;
    private final Ed269RestrictionPolicy restrictionPolicy;
    private final OpenaipFeedReader openaipFeedReader;

    private final AtomicReference<VersionedSnapshot<LocalZonesSnapshot>> localSnapshotRef = new AtomicReference<>();
    private final AtomicBoolean localRefreshInFlight = new AtomicBoolean(false);
    private final AtomicLong localGeneration = new AtomicLong(0L);
    private final ReentrantLock localColdLoadLock = new ReentrantLock();

    private final AtomicReference<ExternalZonesSnapshot> externalSnapshotRef = new AtomicReference<>();
    private final AtomicBoolean externalRefreshInFlight = new AtomicBoolean(false);
    private final ReentrantLock externalColdLoadLock = new ReentrantLock();

    private final ExecutorService refreshExecutor = Executors.newVirtualThreadPerTaskExecutor();

    public AirspacePolygonCache(
            AirspaceZoneRepository airspaceZoneRepository,
            AirspaceZoneMapper airspaceZoneMapper,
            Ed269RestrictionPolicy restrictionPolicy,
            ObjectProvider<OpenaipFeedReader> openaipFeedReaderProvider) {
        this.airspaceZoneRepository = airspaceZoneRepository;
        this.airspaceZoneMapper = airspaceZoneMapper;
        this.restrictionPolicy = restrictionPolicy;
        this.openaipFeedReader = openaipFeedReaderProvider != null ? openaipFeedReaderProvider.getIfAvailable() : null;
    }

    public static AirspacePolygonCache withDirectReader(
            AirspaceZoneRepository airspaceZoneRepository,
            AirspaceZoneMapper airspaceZoneMapper,
            Ed269RestrictionPolicy restrictionPolicy,
            OpenaipFeedReader openaipFeedReader) {
        ObjectProvider<OpenaipFeedReader> provider = new ObjectProvider<>() {
            @Override
            public OpenaipFeedReader getObject() {
                return openaipFeedReader;
            }

            @Override
            public OpenaipFeedReader getIfAvailable() {
                return openaipFeedReader;
            }

            @Override
            public OpenaipFeedReader getIfUnique() {
                return openaipFeedReader;
            }
        };
        return new AirspacePolygonCache(airspaceZoneRepository, airspaceZoneMapper, restrictionPolicy, provider);
    }

    @PreDestroy
    void shutdownRefreshExecutor() {
        refreshExecutor.shutdown();
    }

    public LocalZonesSnapshot getActiveLocalZonesSnapshot(
            Function<GeoJsonPolygonVm, FlattenedPolygon> flattener,
            Function<GeoJsonPolygonVm, double[]> bboxComputer) {
        return getActiveLocalZonesSnapshot(flattener, bboxComputer, System::nanoTime, refreshExecutor);
    }

    LocalZonesSnapshot getActiveLocalZonesSnapshot(
            Function<GeoJsonPolygonVm, FlattenedPolygon> flattener,
            Function<GeoJsonPolygonVm, double[]> bboxComputer,
            LongSupplier nanoClock,
            Executor executor) {
        VersionedSnapshot<LocalZonesSnapshot> current = localSnapshotRef.get();
        if (current != null) {
            if (isExpired(current.snapshot().expiresAtNanos(), nanoClock.getAsLong())) {
                triggerLocalRefresh(current, flattener, bboxComputer, nanoClock, executor);
            }
            return current.snapshot();
        }
        localColdLoadLock.lock();
        try {
            current = localSnapshotRef.get();
            if (current != null) {
                if (isExpired(current.snapshot().expiresAtNanos(), nanoClock.getAsLong())) {
                    triggerLocalRefresh(current, flattener, bboxComputer, nanoClock, executor);
                }
                return current.snapshot();
            }
            long gen = localGeneration.get();
            LocalZonesSnapshot built = loadLocalZonesSnapshot(flattener, bboxComputer, nanoClock);
            publishLocalIfGenerationMatches(null, gen, built);
            return built;
        } finally {
            localColdLoadLock.unlock();
        }
    }

    public ExternalZonesSnapshot getExternalAirspacesSnapshot(
            Function<GeoJsonPolygonVm, FlattenedPolygon> flattener,
            Function<GeoJsonPolygonVm, double[]> bboxComputer) {
        return getExternalAirspacesSnapshot(flattener, bboxComputer, System::nanoTime, refreshExecutor);
    }

    ExternalZonesSnapshot getExternalAirspacesSnapshot(
            Function<GeoJsonPolygonVm, FlattenedPolygon> flattener,
            Function<GeoJsonPolygonVm, double[]> bboxComputer,
            LongSupplier nanoClock,
            Executor executor) {
        if (openaipFeedReader == null) {
            return ExternalZonesSnapshot.EMPTY;
        }
        ExternalZonesSnapshot current = externalSnapshotRef.get();
        if (current != null) {
            if (isExpired(current.expiresAtNanos(), nanoClock.getAsLong())) {
                triggerExternalRefresh(current, flattener, bboxComputer, nanoClock, executor);
            }
            return current;
        }
        externalColdLoadLock.lock();
        try {
            current = externalSnapshotRef.get();
            if (current != null) {
                if (isExpired(current.expiresAtNanos(), nanoClock.getAsLong())) {
                    triggerExternalRefresh(current, flattener, bboxComputer, nanoClock, executor);
                }
                return current;
            }
            ExternalZonesSnapshot built = loadExternalZonesSnapshot(null, flattener, bboxComputer, nanoClock);
            externalSnapshotRef.set(built);
            return built;
        } finally {
            externalColdLoadLock.unlock();
        }
    }

    public void invalidateActiveZonesCache() {
        clearLocalSnapshotNow();
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    clearLocalSnapshotNow();
                }
            });
        }
    }

    private void clearLocalSnapshotNow() {
        localGeneration.incrementAndGet();
        localSnapshotRef.set(null);
    }

    private void triggerLocalRefresh(
            VersionedSnapshot<LocalZonesSnapshot> observed,
            Function<GeoJsonPolygonVm, FlattenedPolygon> flattener,
            Function<GeoJsonPolygonVm, double[]> bboxComputer,
            LongSupplier nanoClock,
            Executor executor) {
        if (!localRefreshInFlight.compareAndSet(false, true)) {
            return;
        }
        try {
            executor.execute(() -> {
                try {
                    if (localSnapshotRef.get() != observed || localGeneration.get() != observed.generation()) {
                        return;
                    }
                    LocalZonesSnapshot built = loadLocalZonesSnapshot(flattener, bboxComputer, nanoClock);
                    publishLocalIfGenerationMatches(observed, observed.generation(), built);
                } catch (Exception ex) {
                    log.warn("Failed to refresh cached active airspace zones, retaining stale snapshot: {}",
                            ex.getMessage());
                    LocalZonesSnapshot stale = observed.snapshot();
                    LocalZonesSnapshot backedOff = new LocalZonesSnapshot(
                            stale.zones(), stale.hubZones(), stale.allGrid(), stale.hubZoneGrid(),
                            stale.hasUnflattenedGeometry(), nanoClock.getAsLong() + LOCAL_ZONES_FAILURE_BACKOFF_NANOS);
                    publishLocalIfGenerationMatches(observed, observed.generation(), backedOff);
                } finally {
                    localRefreshInFlight.set(false);
                }
            });
        } catch (RuntimeException ex) {
            localRefreshInFlight.set(false);
            log.debug("Skipped background airspace zone cache refresh: {}", ex.getMessage());
        }
    }

    private void publishLocalIfGenerationMatches(
            VersionedSnapshot<LocalZonesSnapshot> expected, long generation, LocalZonesSnapshot built) {
        if (localGeneration.get() != generation) {
            return;
        }
        VersionedSnapshot<LocalZonesSnapshot> next = new VersionedSnapshot<>(generation, built);
        if (localSnapshotRef.compareAndSet(expected, next) && localGeneration.get() != generation) {
            localSnapshotRef.compareAndSet(next, null);
        }
    }

    private void triggerExternalRefresh(
            ExternalZonesSnapshot observed,
            Function<GeoJsonPolygonVm, FlattenedPolygon> flattener,
            Function<GeoJsonPolygonVm, double[]> bboxComputer,
            LongSupplier nanoClock,
            Executor executor) {
        if (!externalRefreshInFlight.compareAndSet(false, true)) {
            return;
        }
        try {
            executor.execute(() -> {
                try {
                    if (externalSnapshotRef.get() != observed) {
                        return;
                    }
                    ExternalZonesSnapshot built = loadExternalZonesSnapshot(observed, flattener, bboxComputer, nanoClock);
                    externalSnapshotRef.compareAndSet(observed, built);
                } finally {
                    externalRefreshInFlight.set(false);
                }
            });
        } catch (RuntimeException ex) {
            externalRefreshInFlight.set(false);
            log.debug("Skipped background OpenAIP cache refresh: {}", ex.getMessage());
        }
    }

    private LocalZonesSnapshot loadLocalZonesSnapshot(
            Function<GeoJsonPolygonVm, FlattenedPolygon> flattener,
            Function<GeoJsonPolygonVm, double[]> bboxComputer,
            LongSupplier nanoClock) {
        List<AirspaceZone> activeZones = new ArrayList<>(
                airspaceZoneRepository.findByStatus(AirspaceZoneStatus.ACTIVE));
        activeZones.sort(Comparator.comparingInt((AirspaceZone z) -> z.getPriority() != null ? z.getPriority() : 0)
                .reversed());
        List<AirspaceZoneVm> activeZoneVms = airspaceZoneMapper.toVmList(activeZones);
        List<CachedLocalZone> entries = new ArrayList<>(activeZones.size());
        List<CachedLocalZone> hubEntries = new ArrayList<>();
        boolean hasUnflattened = false;
        for (int i = 0; i < activeZones.size(); i++) {
            AirspaceZone zone = activeZones.get(i);
            AirspaceZoneVm vm = activeZoneVms.get(i);
            GeoJsonPolygonVm geom = vm != null ? vm.geometry() : null;
            FlattenedPolygon polygon = geom != null ? flattener.apply(geom) : null;
            double[] bbox = polygon != null ? polygon.bbox() : (geom != null ? bboxComputer.apply(geom) : null);
            if (polygon == null && hasRawPolygonCoordinates(geom)) {
                hasUnflattened = true;
            }
            ZonePolicyProfile profile = buildPolicyProfile(zone);
            boolean isHubZone = zone.getZoneType() == AirspaceZoneType.HUB_ZONE;
            CachedLocalZone entry = new CachedLocalZone(i, zone, vm, polygon, bbox, profile, isHubZone);
            entries.add(entry);
            if (isHubZone) {
                hubEntries.add(entry);
            }
        }
        List<CachedLocalZone> immutableAll = List.copyOf(entries);
        List<CachedLocalZone> immutableHubs = hubEntries.isEmpty() ? List.of() : List.copyOf(hubEntries);
        return new LocalZonesSnapshot(
                immutableAll,
                immutableHubs,
                SpatialGrid.build(immutableAll, CachedLocalZone::bbox, CachedLocalZone::orderIndex),
                SpatialGrid.build(immutableHubs, CachedLocalZone::bbox, CachedLocalZone::orderIndex),
                hasUnflattened,
                nanoClock.getAsLong() + LOCAL_ZONES_CACHE_TTL_NANOS);
    }

    private ExternalZonesSnapshot loadExternalZonesSnapshot(
            ExternalZonesSnapshot current,
            Function<GeoJsonPolygonVm, FlattenedPolygon> flattener,
            Function<GeoJsonPolygonVm, double[]> bboxComputer,
            LongSupplier nanoClock) {
        try {
            DegradedData<List<OpenaipAirspaceItemVm>> feed = openaipFeedReader.getOpenaipAirspaces();
            if (feed != null && feed.isDegraded()) {
                log.warn("Degraded OpenAIP feed read in airspace service: status={}, sources={}, asOf={}",
                        feed.status(), feed.degradedSources(), feed.asOf());
            }
            List<OpenaipAirspaceItemVm> list = (feed != null && feed.isAvailable()) ? feed.data() : List.of();
            if (list == null || list.isEmpty()) {
                return backoffExternalSnapshot(current, nanoClock.getAsLong());
            }
            List<CachedExternalZone> entries = new ArrayList<>(list.size());
            boolean hasUnflattened = false;
            int idx = 0;
            for (OpenaipAirspaceItemVm ext : list) {
                if (ext == null || ext.geometry() == null || "OTHER".equalsIgnoreCase(ext.type())) {
                    continue;
                }
                FlattenedPolygon polygon = flattener.apply(ext.geometry());
                double[] bbox = polygon != null ? polygon.bbox() : bboxComputer.apply(ext.geometry());
                if (polygon == null && hasRawPolygonCoordinates(ext.geometry())) {
                    hasUnflattened = true;
                }
                double floor = ext.lowerLimitM() != null ? ext.lowerLimitM() : 0.0;
                double ceiling = ext.upperLimitM() != null ? ext.upperLimitM() : 9999.0;
                String sev = ext.severity() != null ? ext.severity() : "warning";
                entries.add(new CachedExternalZone(
                        idx++, ext, polygon, bbox, floor, ceiling, sev, restrictionPolicy.mapExternalRestriction(sev)));
            }
            List<CachedExternalZone> immutable = List.copyOf(entries);
            return new ExternalZonesSnapshot(
                    immutable,
                    SpatialGrid.build(immutable, CachedExternalZone::bbox, CachedExternalZone::orderIndex),
                    hasUnflattened,
                    nanoClock.getAsLong() + EXTERNAL_ZONES_CACHE_TTL_NANOS);
        } catch (Exception ex) {
            log.debug("Failed to refresh cached OpenAIP airspaces, backing off 30s: {}", ex.getMessage());
            return backoffExternalSnapshot(current, nanoClock.getAsLong());
        }
    }

    private static ExternalZonesSnapshot backoffExternalSnapshot(ExternalZonesSnapshot current, long nowNanos) {
        ExternalZonesSnapshot base = current != null ? current : ExternalZonesSnapshot.EMPTY;
        return new ExternalZonesSnapshot(
                base.zones(), base.grid(), base.hasUnflattenedGeometry(),
                nowNanos + EXTERNAL_ZONES_FAILURE_BACKOFF_NANOS);
    }

    private static boolean isExpired(long expiresAtNanos, long nowNanos) {
        return expiresAtNanos - nowNanos <= 0L;
    }

    private ZonePolicyProfile buildPolicyProfile(AirspaceZone zone) {
        return new ZonePolicyProfile(
                zone.getId(),
                zone.getName(),
                zone.getZoneType(),
                restrictionPolicy.resolveEffectiveFloor(zone.getAltitudeFloor(), zone.getRules()),
                restrictionPolicy.resolveEffectiveCeiling(zone.getAltitudeCeiling(), zone.getRules()),
                restrictionPolicy.resolveEffectiveRestriction(zone.getRestriction(), zone.getZoneType(), zone.getRules()),
                restrictionPolicy.resolveEffectiveReason(zone.getReason(), zone.getZoneType()),
                restrictionPolicy.resolveVerticalReference(zone.getVerticalReference()),
                zone.getEffectiveStart(),
                zone.getEffectiveEnd(),
                restrictionPolicy.parseSchedule(zone.getSchedule()));
    }

    private static boolean hasRawPolygonCoordinates(GeoJsonPolygonVm geometry) {
        return geometry != null
                && geometry.coordinates() != null
                && !geometry.coordinates().isEmpty()
                && geometry.coordinates().getFirst() != null
                && geometry.coordinates().getFirst().size() >= 3;
    }

    private record VersionedSnapshot<T>(long generation, T snapshot) {
    }
}
