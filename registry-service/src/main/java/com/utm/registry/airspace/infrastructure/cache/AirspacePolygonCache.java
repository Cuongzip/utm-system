package com.utm.registry.airspace.infrastructure.cache;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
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
import com.utm.contracts.common.DegradedData;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Function;

@Slf4j
@Component
public class AirspacePolygonCache {

    private static final String LOCAL_SNAPSHOT_KEY = "active-local";
    private static final String EXTERNAL_SNAPSHOT_KEY = "openaip-external";
    private static final long LOCAL_ZONES_CACHE_TTL_NANOS = Duration.ofSeconds(5).toNanos();
    private static final long EXTERNAL_ZONES_CACHE_TTL_NANOS = Duration.ofMinutes(5).toNanos();
    private static final long EXTERNAL_ZONES_FAILURE_BACKOFF_NANOS = Duration.ofSeconds(30).toNanos();

    private final AirspaceZoneRepository airspaceZoneRepository;
    private final AirspaceZoneMapper airspaceZoneMapper;
    private final Ed269RestrictionPolicy restrictionPolicy;
    private final OpenaipFeedReader openaipFeedReader;
    private final ReentrantLock localZonesLock = new ReentrantLock();
    private final ReentrantLock externalZonesLock = new ReentrantLock();
    private final Cache<String, LocalZonesSnapshot> localSnapshotCache;
    private final Cache<String, ExternalZonesSnapshot> externalSnapshotCache;

    public AirspacePolygonCache(
            AirspaceZoneRepository airspaceZoneRepository,
            AirspaceZoneMapper airspaceZoneMapper,
            Ed269RestrictionPolicy restrictionPolicy,
            ObjectProvider<OpenaipFeedReader> openaipFeedReaderProvider) {
        this.airspaceZoneRepository = airspaceZoneRepository;
        this.airspaceZoneMapper = airspaceZoneMapper;
        this.restrictionPolicy = restrictionPolicy;
        this.openaipFeedReader = openaipFeedReaderProvider != null ? openaipFeedReaderProvider.getIfAvailable() : null;
        this.localSnapshotCache = Caffeine.newBuilder().maximumSize(2).build();
        this.externalSnapshotCache = Caffeine.newBuilder().maximumSize(2).build();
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

    public LocalZonesSnapshot getActiveLocalZonesSnapshot(
            Function<GeoJsonPolygonVm, FlattenedPolygon> flattener,
            Function<GeoJsonPolygonVm, double[]> bboxComputer) {
        long now = System.nanoTime();
        LocalZonesSnapshot snap = localSnapshotCache.getIfPresent(LOCAL_SNAPSHOT_KEY);
        if (snap != null && now < snap.expiresAtNanos()) {
            return snap;
        }
        localZonesLock.lock();
        try {
            now = System.nanoTime();
            snap = localSnapshotCache.getIfPresent(LOCAL_SNAPSHOT_KEY);
            if (snap != null && now < snap.expiresAtNanos()) {
                return snap;
            }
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
            LocalZonesSnapshot built = new LocalZonesSnapshot(
                    immutableAll,
                    immutableHubs,
                    SpatialGrid.build(immutableAll, CachedLocalZone::bbox, CachedLocalZone::orderIndex),
                    SpatialGrid.build(immutableHubs, CachedLocalZone::bbox, CachedLocalZone::orderIndex),
                    hasUnflattened,
                    System.nanoTime() + LOCAL_ZONES_CACHE_TTL_NANOS);
            localSnapshotCache.put(LOCAL_SNAPSHOT_KEY, built);
            return built;
        } finally {
            localZonesLock.unlock();
        }
    }

    public ExternalZonesSnapshot getExternalAirspacesSnapshot(
            Function<GeoJsonPolygonVm, FlattenedPolygon> flattener,
            Function<GeoJsonPolygonVm, double[]> bboxComputer) {
        if (openaipFeedReader == null) {
            return ExternalZonesSnapshot.EMPTY;
        }
        long now = System.nanoTime();
        ExternalZonesSnapshot snap = externalSnapshotCache.getIfPresent(EXTERNAL_SNAPSHOT_KEY);
        if (snap != null && now < snap.expiresAtNanos()) {
            return snap;
        }
        externalZonesLock.lock();
        try {
            now = System.nanoTime();
            snap = externalSnapshotCache.getIfPresent(EXTERNAL_SNAPSHOT_KEY);
            if (snap != null && now < snap.expiresAtNanos()) {
                return snap;
            }
            DegradedData<List<OpenaipAirspaceItemVm>> feed = openaipFeedReader.getOpenaipAirspaces();
            if (feed != null && feed.isDegraded()) {
                log.warn("Degraded OpenAIP feed read in airspace service: status={}, sources={}, asOf={}",
                        feed.status(), feed.degradedSources(), feed.asOf());
            }
            List<OpenaipAirspaceItemVm> list = (feed != null && feed.isAvailable()) ? feed.data() : List.of();
            if (list == null || list.isEmpty()) {
                return backoffExternalSnapshot(snap);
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
            ExternalZonesSnapshot built = new ExternalZonesSnapshot(
                    immutable,
                    SpatialGrid.build(immutable, CachedExternalZone::bbox, CachedExternalZone::orderIndex),
                    hasUnflattened,
                    System.nanoTime() + EXTERNAL_ZONES_CACHE_TTL_NANOS);
            externalSnapshotCache.put(EXTERNAL_SNAPSHOT_KEY, built);
            return built;
        } catch (Exception ex) {
            log.debug("Failed to refresh cached OpenAIP airspaces, backing off 30s: {}", ex.getMessage());
            return backoffExternalSnapshot(snap);
        } finally {
            externalZonesLock.unlock();
        }
    }

    public void invalidateActiveZonesCache() {
        localSnapshotCache.invalidate(LOCAL_SNAPSHOT_KEY);
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    localSnapshotCache.invalidate(LOCAL_SNAPSHOT_KEY);
                }
            });
        }
    }

    private ExternalZonesSnapshot backoffExternalSnapshot(ExternalZonesSnapshot current) {
        ExternalZonesSnapshot base = current != null ? current : ExternalZonesSnapshot.EMPTY;
        ExternalZonesSnapshot backedOff = new ExternalZonesSnapshot(
                base.zones(), base.grid(), base.hasUnflattenedGeometry(),
                System.nanoTime() + EXTERNAL_ZONES_FAILURE_BACKOFF_NANOS);
        externalSnapshotCache.put(EXTERNAL_SNAPSHOT_KEY, backedOff);
        return backedOff;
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
}
