package com.utm.safety.foresight.application;

import com.utm.contracts.common.DegradedData;
import com.utm.safety.foresight.api.viewmodel.client.AirspaceCheckPathClientVm;
import com.utm.safety.foresight.api.viewmodel.client.AirspaceZoneClientVm;
import com.utm.safety.foresight.api.viewmodel.client.RoutePointVm;
import com.utm.safety.foresight.application.port.ForesightInteropPort;
import com.utm.safety.foresight.domain.LateralBypassPlanner.AirspacePathSafetyChecker;
import com.utm.safety.foresight.domain.LocalEd269AirspaceEvaluator;
import com.utm.safety.foresight.domain.LocalEd269AirspaceEvaluator.CompiledSnapshot;
import com.utm.safety.foresight.domain.LocalEd269AirspaceEvaluator.LocalPathCheckResult;
import com.utm.safety.foresight.domain.LocalEd269AirspaceEvaluator.PathPoint3D;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.GeoPoint;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.RestrictedZone;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

@Component
@Slf4j
public class ForesightAirspaceSafetyAdapter implements AirspacePathSafetyChecker {

    public record ResolvedZones(List<RestrictedZone> zones, AirspacePathSafetyChecker checker) {
    }

    private record CompiledCacheEntry(
            List<RestrictedZone> source,
            RestrictedZone[] snapshotRefs,
            CompiledSnapshot compiled) {
        boolean matches(List<RestrictedZone> candidate) {
            if (source != candidate || snapshotRefs.length != candidate.size()) {
                return false;
            }
            for (int i = 0; i < snapshotRefs.length; i++) {
                if (snapshotRefs[i] != candidate.get(i)) {
                    return false;
                }
            }
            return true;
        }
    }

    private record MappedZonesEntry(
            List<AirspaceZoneClientVm> source,
            AirspaceZoneClientVm[] refs,
            List<RestrictedZone> mapped) {
        boolean matches(List<AirspaceZoneClientVm> candidate) {
            if (source != candidate || refs.length != candidate.size()) return false;
            for (int i = 0; i < refs.length; i++) {
                if (refs[i] != candidate.get(i)) return false;
            }
            return true;
        }
    }

    private final ForesightInteropPort interopClient;
    private final Clock clock;
    private final LocalEd269AirspaceEvaluator localEvaluator = new LocalEd269AirspaceEvaluator();
    private final AirspacePathSafetyChecker httpFallbackChecker =
            (lat, lon, alt, wps, resume) -> isPathSafe(lat, lon, alt, wps, resume);
    private volatile MappedZonesEntry mappedCache;
    private volatile CompiledCacheEntry compiledCache;

    public ForesightAirspaceSafetyAdapter(ForesightInteropPort interopClient, Clock clock) {
        this.interopClient = interopClient;
        this.clock = clock != null ? clock : Clock.systemUTC();
    }

    public AirspacePathSafetyChecker httpFallbackOnly() {
        return httpFallbackChecker;
    }

    public ResolvedZones resolveActiveZones(
            ForesightInteropPort interop,
            List<AirspaceZoneClientVm> prefetchedZones) {
        if (prefetchedZones != null) {
            return new ResolvedZones(toDomainZonesCached(prefetchedZones), this);
        }
        return resolveFetchedZones(interop.fetchActiveAirspaceZones(), interop::getActiveAirspaceZones);
    }

    public ResolvedZones resolveFetchedZones(
            DegradedData<List<AirspaceZoneClientVm>> fetched,
            Supplier<List<AirspaceZoneClientVm>> legacyFallback) {
        if (fetched != null && fetched.isLive() && fetched.data() != null) {
            return new ResolvedZones(toDomainZonesCached(fetched.data()), this);
        }
        if (fetched != null && fetched.isAvailable()) {
            return new ResolvedZones(toDomainZonesCached(fetched.data()), httpFallbackChecker);
        }
        if (fetched == null && legacyFallback != null) {
            return new ResolvedZones(toDomainZonesCached(legacyFallback.get()), httpFallbackChecker);
        }
        return new ResolvedZones(List.of(), httpFallbackChecker);
    }

    private List<RestrictedZone> toDomainZonesCached(List<AirspaceZoneClientVm> source) {
        if (source == null || source.isEmpty()) return List.of();
        MappedZonesEntry cached = mappedCache;
        if (cached != null && cached.matches(source)) return cached.mapped();
        List<RestrictedZone> mapped = ForesightVmMapper.toDomainZones(source);
        mappedCache = new MappedZonesEntry(source, source.toArray(AirspaceZoneClientVm[]::new), mapped);
        return mapped;
    }

    @Override
    public boolean isPathSafe(
            double curLat,
            double curLon,
            double altitudeM,
            List<GeoPoint> bypassWaypoints,
            GeoPoint resumePoint,
            List<RestrictedZone> activeZones) {
        if (bypassWaypoints == null || bypassWaypoints.isEmpty()) {
            return true;
        }
        if (activeZones == null) {
            return isPathSafe(curLat, curLon, altitudeM, bypassWaypoints, resumePoint);
        }
        if (activeZones.isEmpty()) {
            return true;
        }
        CompiledSnapshot snapshot = getCompiledSnapshot(activeZones);
        if (snapshot.hasUnflattenedGeometry()) {
            return isPathSafe(curLat, curLon, altitudeM, bypassWaypoints, resumePoint);
        }
        if (snapshot.zones().isEmpty()) {
            return true;
        }
        int ptCount = 1 + bypassWaypoints.size() + (resumePoint != null ? 1 : 0);
        List<PathPoint3D> checkPts = new ArrayList<>(ptCount);
        checkPts.add(new PathPoint3D(curLat, curLon, altitudeM));
        for (GeoPoint wp : bypassWaypoints) {
            checkPts.add(new PathPoint3D(wp.lat(), wp.lon(), altitudeM));
        }
        if (resumePoint != null) {
            checkPts.add(new PathPoint3D(resumePoint.lat(), resumePoint.lon(), altitudeM));
        }
        LocalPathCheckResult res = localEvaluator.evaluatePath(
                snapshot, checkPts, null, null, ZonedDateTime.now(clock), true);
        return res.safe();
    }

    @Override
    public boolean isPathSafe(
            double curLat,
            double curLon,
            double altitudeM,
            List<GeoPoint> bypassWaypoints,
            GeoPoint resumePoint) {
        if (bypassWaypoints == null || bypassWaypoints.isEmpty()) {
            return true;
        }
        try {
            List<RoutePointVm> checkPts = new ArrayList<>();
            checkPts.add(new RoutePointVm(curLat, curLon, altitudeM));
            for (GeoPoint wp : bypassWaypoints) {
                checkPts.add(new RoutePointVm(wp.lat(), wp.lon(), altitudeM));
            }
            if (resumePoint != null) {
                checkPts.add(new RoutePointVm(resumePoint.lat(), resumePoint.lon(), altitudeM));
            }
            Optional<AirspaceCheckPathClientVm> res = interopClient.checkAirspacePath(checkPts);
            return res.map(AirspaceCheckPathClientVm::safe).orElse(true);
        } catch (Exception ex) {
            log.warn("Airspace check failed for bypass path ({} waypoints): {}",
                    bypassWaypoints.size(), ex.getMessage());
            return true;
        }
    }

    private CompiledSnapshot getCompiledSnapshot(List<RestrictedZone> activeZones) {
        CompiledCacheEntry cached = compiledCache;
        if (cached != null && cached.matches(activeZones)) {
            return cached.compiled();
        }
        CompiledSnapshot compiled = localEvaluator.compile(activeZones);
        RestrictedZone[] refs = activeZones.toArray(RestrictedZone[]::new);
        compiledCache = new CompiledCacheEntry(activeZones, refs, compiled);
        return compiled;
    }
}
