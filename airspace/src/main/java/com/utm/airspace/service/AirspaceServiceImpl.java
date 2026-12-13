package com.utm.airspace.service;

import com.utm.airspace.mapper.AirspaceZoneMapper;
import com.utm.airspace.model.AirspaceZone;
import com.utm.airspace.model.enumeration.AirspaceReason;
import com.utm.airspace.model.enumeration.AirspaceRestriction;
import com.utm.airspace.model.enumeration.AirspaceZoneStatus;
import com.utm.airspace.model.enumeration.AirspaceZoneType;
import com.utm.airspace.model.enumeration.VerticalReferenceType;
import com.utm.airspace.repository.AirspaceZoneRepository;
import com.utm.airspace.service.client.HubClientService;
import com.utm.contracts.common.DegradedData;
import com.utm.airspace.viewmodel.check.AirspaceCheckPathResultVm;
import com.utm.airspace.viewmodel.check.AirspaceCheckPathVm;
import com.utm.airspace.viewmodel.check.AirspaceCheckPointVm;
import com.utm.airspace.viewmodel.check.AirspaceCheckResultVm;
import com.utm.airspace.viewmodel.check.AirspaceCheckVm;
import com.utm.airspace.viewmodel.check.AirspacePathConflictVm;
import com.utm.airspace.viewmodel.check.AirspaceViolationVm;
import com.utm.airspace.viewmodel.client.OpenaipFeedClientVm.OpenaipAirspaceItemVm;
import com.utm.airspace.viewmodel.zone.AirspaceZoneListVm;
import com.utm.airspace.viewmodel.zone.AirspaceZonePostVm;
import com.utm.airspace.viewmodel.zone.AirspaceZonePutVm;
import com.utm.airspace.viewmodel.zone.AirspaceZoneVm;
import com.utm.commonlibrary.constants.MessageCode;
import com.utm.commonlibrary.exception.BadRequestException;
import com.utm.commonlibrary.exception.DuplicatedException;
import com.utm.commonlibrary.exception.NotFoundException;
import com.utm.commonlibrary.generator.BusinessCodeGenerator;
import com.utm.commonlibrary.generator.CodePatternRule;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.ToIntFunction;

@Slf4j
@Service
public class AirspaceServiceImpl implements AirspaceService {

    private static final int MAX_CONDITION_EXPRESSION_LENGTH = 10_000;
    private static final double SPATIAL_GRID_CELL_DEG = 0.05;
    private static final int SPATIAL_GRID_MAX_CELLS_PER_ZONE = 64;
    private static final int SPATIAL_GRID_MAX_QUERY_CELLS = 256;
    private static final double GROUND_TERMINAL_EXEMPT_RADIUS_M = 120.0;
    // <= 5s TTL complies with EASA U-Space GM1 Art. 9(2) and ASTM F3548-21 CstrPublishedNotificationLatencySeconds
    private static final long LOCAL_ZONES_CACHE_TTL_NANOS = Duration.ofSeconds(5).toNanos();
    private static final long EXTERNAL_ZONES_CACHE_TTL_NANOS = Duration.ofMinutes(5).toNanos();
    private static final long EXTERNAL_ZONES_FAILURE_BACKOFF_NANOS = Duration.ofSeconds(30).toNanos();

    private final AirspaceZoneRepository airspaceZoneRepository;
    private final AirspaceZoneMapper airspaceZoneMapper;
    private final SpatialCalculationService spatialCalculationService;
    private final HubClientService hubClientService;
    private final OpenaipFeedReader openaipFeedReader;
    private final TransactionTemplate transactionTemplate;
    private final ReentrantLock localZonesLock = new ReentrantLock();
    private volatile LocalZonesSnapshot localZonesCache;
    private final ReentrantLock externalZonesLock = new ReentrantLock();
    private volatile ExternalZonesSnapshot externalZonesCache;

    @Autowired
    public AirspaceServiceImpl(
            AirspaceZoneRepository airspaceZoneRepository,
            AirspaceZoneMapper airspaceZoneMapper,
            SpatialCalculationService spatialCalculationService,
            HubClientService hubClientService,
            @Autowired(required = false) OpenaipFeedReader openaipFeedReader,
            @Autowired(required = false) TransactionTemplate transactionTemplate) {
        this.airspaceZoneRepository = airspaceZoneRepository;
        this.airspaceZoneMapper = airspaceZoneMapper;
        this.spatialCalculationService = spatialCalculationService;
        this.hubClientService = hubClientService;
        this.openaipFeedReader = openaipFeedReader;
        this.transactionTemplate = transactionTemplate;
    }

    @Override
    public AirspaceCheckResultVm checkPoint(AirspaceCheckVm checkVm) {
        LocalZonesSnapshot localSnapshot = getActiveLocalZonesSnapshot();
        List<AirspaceViolationVm> violations = new ArrayList<>();
        boolean safe = true;

        ZonedDateTime checkTime = checkVm.checkTime() != null ? checkVm.checkTime() : ZonedDateTime.now();
        double lat = checkVm.lat();
        double lon = checkVm.lon();
        Double alt = checkVm.alt();
        Boolean lazyInsideActiveHubZone = null;

        List<CachedLocalZone> localCandidates = localSnapshot.allGrid().queryPoint(lat, lon, CachedLocalZone::orderIndex);
        for (CachedLocalZone cz : localCandidates) {
            AirspaceZone zone = cz.zone();
            if (!isZoneEffective(cz, checkTime)) {
                continue;
            }
            if (cz.bbox() != null && !SpatialCalculationService.isPointInBoundingBox(lat, lon, cz.bbox())) {
                continue;
            }
            boolean insidePolygon;
            if (cz.polygon() != null) {
                if (!canPointViolateByAltitude(cz, alt)) {
                    continue;
                }
                insidePolygon = SpatialCalculationService.isPointInPolygon(lat, lon, cz.polygon());
            } else {
                insidePolygon = isPointInPolygonCached(lat, lon, cz.vm().geometry(), cz.bbox());
            }
            if (!insidePolygon) {
                continue;
            }
            boolean needsHubExemption = isHubCorridorFloorCandidate(cz, alt);
            boolean insideActiveHubZone = false;
            if (needsHubExemption) {
                if (lazyInsideActiveHubZone == null) {
                    lazyInsideActiveHubZone = isPointInsidePermissiveHubZone(lat, lon, alt, localSnapshot, checkTime);
                }
                insideActiveHubZone = lazyInsideActiveHubZone;
            }
            Optional<EvaluatedViolation> violationOpt = evaluateZonePoint(
                    cz, alt, insideActiveHubZone, false, false);
            if (violationOpt.isPresent()) {
                EvaluatedViolation v = violationOpt.get();
                safe = false;
                violations.add(new AirspaceViolationVm(
                        zone.getId(),
                        zone.getName(),
                        zone.getZoneType().getValue(),
                        v.floor(),
                        v.ceiling(),
                        "local",
                        v.severity(),
                        v.reason(),
                        v.restriction().getValue(),
                        v.zoneReason().getValue(),
                        v.verticalReference().getValue()));
            }
        }

        ExternalZonesSnapshot externalSnapshot = fetchExternalAirspacesCached();
        double effectiveAlt = alt != null ? alt : 0.0;
        List<CachedExternalZone> extCandidates = externalSnapshot.grid().queryPoint(lat, lon, CachedExternalZone::orderIndex);
        for (CachedExternalZone ce : extCandidates) {
            if (effectiveAlt < ce.floor() || effectiveAlt > ce.ceiling()) {
                continue;
            }
            if (ce.bbox() != null && !SpatialCalculationService.isPointInBoundingBox(lat, lon, ce.bbox())) {
                continue;
            }
            OpenaipAirspaceItemVm ext = ce.item();
            boolean insideExternal = ce.polygon() != null
                    ? SpatialCalculationService.isPointInPolygon(lat, lon, ce.polygon())
                    : isPointInPolygonCached(lat, lon, ext.geometry(), ce.bbox());
            if (insideExternal) {
                String sev = ce.severity();
                if ("critical".equalsIgnoreCase(sev) || "warning".equalsIgnoreCase(sev)) {
                    safe = false;
                }
                violations.add(new AirspaceViolationVm(
                        ext.id(),
                        ext.name(),
                        ext.type() != null ? ext.type().toLowerCase(Locale.ROOT) : "restricted",
                        ce.floor(),
                        ce.ceiling(),
                        "openaip",
                        sev,
                        String.format("Point intersects openAIP %s airspace '%s'", ext.type(), ext.name()),
                        ce.restriction().getValue(),
                        AirspaceReason.AIR_TRAFFIC.getValue(),
                        VerticalReferenceType.AMSL.getValue()));
            }
        }

        return new AirspaceCheckResultVm(safe, violations);
    }

    @Override
    public AirspaceCheckPathResultVm checkPath(AirspaceCheckPathVm checkPathVm) {
        if (checkPathVm.windowStart() != null && checkPathVm.windowEnd() != null
                && !checkPathVm.windowStart().isBefore(checkPathVm.windowEnd())) {
            throw new BadRequestException(MessageCode.INVALID_EFFECTIVE_WINDOW);
        }

        List<AirspaceCheckPointVm> rawPoints = checkPathVm.points();
        if (rawPoints == null || rawPoints.isEmpty()) {
            return new AirspaceCheckPathResultVm(true, List.of());
        }

        LocalZonesSnapshot localSnapshot = getActiveLocalZonesSnapshot();
        ExternalZonesSnapshot externalSnapshot = fetchExternalAirspacesCached();
        if (localSnapshot.zones().isEmpty() && externalSnapshot.zones().isEmpty()) {
            return new AirspaceCheckPathResultVm(true, List.of());
        }

        if (localSnapshot.hasUnflattenedGeometry() || externalSnapshot.hasUnflattenedGeometry()) {
            return checkPathFallbackSampled(checkPathVm, localSnapshot, externalSnapshot);
        }

        List<AirspacePathConflictVm> violations = new ArrayList<>();
        byte[] effectiveCache = new byte[localSnapshot.zones().size()];
        ZonedDateTime windowStart = checkPathVm.windowStart();
        ZonedDateTime windowEnd = checkPathVm.windowEnd();

        if (rawPoints.size() == 1) {
            AirspaceCheckPointVm only = rawPoints.getFirst();
            checkAnalyticalSinglePoint(only, localSnapshot, externalSnapshot, effectiveCache, windowStart, windowEnd, violations);
        } else {
            AirspaceCheckPointVm startTerminal = rawPoints.getFirst();
            AirspaceCheckPointVm endTerminal = rawPoints.getLast();
            boolean hasGroundStart = startTerminal != null && startTerminal.alt() != null && startTerminal.alt() <= 2.0;
            boolean hasGroundEnd = endTerminal != null && endTerminal.alt() != null && endTerminal.alt() <= 2.0;
            double cumulativeDistance = 0.0;

            for (int seg = 0; seg < rawPoints.size() - 1; seg++) {
                AirspaceCheckPointVm p1 = rawPoints.get(seg);
                AirspaceCheckPointVm p2 = rawPoints.get(seg + 1);
                if (p1 == null || p2 == null || p1.lat() == null || p1.lon() == null
                        || p2.lat() == null || p2.lon() == null) {
                    continue;
                }
                double lat1 = p1.lat();
                double lon1 = p1.lon();
                double alt1 = p1.alt() != null ? p1.alt() : 0.0;
                double lat2 = p2.lat();
                double lon2 = p2.lon();
                double alt2 = p2.alt() != null ? p2.alt() : 0.0;
                double segLen = spatialCalculationService.calculateDistanceMeters(lat1, lon1, lat2, lon2);

                double segMinLat = Math.min(lat1, lat2);
                double segMaxLat = Math.max(lat1, lat2);
                double segMinLon = Math.min(lon1, lon2);
                double segMaxLon = Math.max(lon1, lon2);
                double[] segBbox = new double[]{segMinLat, segMaxLat, segMinLon, segMaxLon};

                List<CachedLocalZone> localCandidates = localSnapshot.allGrid().queryBbox(
                        segMinLat, segMaxLat, segMinLon, segMaxLon,
                        localSnapshot.zones(), CachedLocalZone::orderIndex);
                for (CachedLocalZone cz : localCandidates) {
                    if (cz.polygon() == null
                            || !SpatialCalculationService.doBoundingBoxesIntersect(segBbox, cz.bbox())) {
                        continue;
                    }
                    if (!isZoneEffectiveInWindowCached(cz, effectiveCache, windowStart, windowEnd)) {
                        continue;
                    }
                    AirspacePathConflictVm conflict = evaluateSegmentAgainstLocalZone(
                            cz, seg, lat1, lon1, alt1, lat2, lon2, alt2, segLen, cumulativeDistance,
                            segMinLat, segMaxLat, segMinLon, segMaxLon, segBbox,
                            localSnapshot, effectiveCache, windowStart, windowEnd,
                            hasGroundStart ? startTerminal : null,
                            hasGroundEnd ? endTerminal : null);
                    if (conflict != null) {
                        violations.add(conflict);
                    }
                }

                List<CachedExternalZone> extCandidates = externalSnapshot.grid().queryBbox(
                        segMinLat, segMaxLat, segMinLon, segMaxLon,
                        externalSnapshot.zones(), CachedExternalZone::orderIndex);
                for (CachedExternalZone ce : extCandidates) {
                    if (ce.polygon() == null
                            || !SpatialCalculationService.doBoundingBoxesIntersect(segBbox, ce.bbox())) {
                        continue;
                    }
                    SpatialCalculationService.Interval altIv = SpatialCalculationService.solveLinearAltitudeInterval(
                            alt1, alt2, ce.floor(), ce.ceiling(), false, false);
                    if (altIv == null) {
                        continue;
                    }
                    List<SpatialCalculationService.Interval> hits = SpatialCalculationService.clipSegmentToPolygon(
                            lat1, lon1, lat2, lon2, altIv.start(), altIv.end(), ce.polygon());
                    if (hits.isEmpty()) {
                        continue;
                    }
                    double tHit = hits.getFirst().start();
                    double hitLat = lat1 + tHit * (lat2 - lat1);
                    double hitLon = lon1 + tHit * (lon2 - lon1);
                    double hitAlt = alt1 + tHit * (alt2 - alt1);
                    OpenaipAirspaceItemVm ext = ce.item();
                    violations.add(new AirspacePathConflictVm(
                            ext.id(),
                            ext.name(),
                            ext.type() != null ? ext.type().toLowerCase(Locale.ROOT) : "restricted",
                            ce.floor(),
                            ce.ceiling(),
                            "openaip",
                            ce.severity(),
                            new AirspaceCheckPointVm(hitLat, hitLon, hitAlt),
                            seg,
                            Math.round((cumulativeDistance + tHit * segLen) * 100.0) / 100.0,
                            String.format("Trajectory intersects openAIP %s airspace '%s'", ext.type(), ext.name()),
                            ce.restriction().getValue(),
                            AirspaceReason.AIR_TRAFFIC.getValue(),
                            VerticalReferenceType.AMSL.getValue()));
                }

                cumulativeDistance += segLen;
            }
        }

        boolean safe = violations.stream()
                .noneMatch(v -> "critical".equalsIgnoreCase(v.severity()) || "warning".equalsIgnoreCase(v.severity()));
        return new AirspaceCheckPathResultVm(safe, violations);
    }

    private void checkAnalyticalSinglePoint(
            AirspaceCheckPointVm pt,
            LocalZonesSnapshot localSnapshot,
            ExternalZonesSnapshot externalSnapshot,
            byte[] effectiveCache,
            ZonedDateTime windowStart,
            ZonedDateTime windowEnd,
            List<AirspacePathConflictVm> violations) {
        if (pt == null || pt.lat() == null || pt.lon() == null) {
            return;
        }
        double lat = pt.lat();
        double lon = pt.lon();
        double alt = pt.alt() != null ? pt.alt() : 0.0;
        Boolean lazyInsideHubZone = null;

        List<CachedLocalZone> localCandidates = localSnapshot.allGrid().queryPoint(lat, lon, CachedLocalZone::orderIndex);
        for (CachedLocalZone cz : localCandidates) {
            if (cz.polygon() == null || !isZoneEffectiveInWindowCached(cz, effectiveCache, windowStart, windowEnd)) {
                continue;
            }
            if (!canPointViolateByAltitude(cz, alt)
                    || !SpatialCalculationService.isPointInPolygon(lat, lon, cz.polygon())) {
                continue;
            }
            boolean insideHub = false;
            if (isHubCorridorFloorCandidate(cz, alt)) {
                if (lazyInsideHubZone == null) {
                    lazyInsideHubZone = isPointInsidePermissiveHubZoneInWindow(
                            lat, lon, alt, localSnapshot, effectiveCache, windowStart, windowEnd);
                }
                insideHub = lazyInsideHubZone;
            }
            Optional<EvaluatedViolation> violationOpt = evaluateZonePoint(cz, alt, insideHub, false, true);
            if (violationOpt.isPresent()) {
                EvaluatedViolation v = violationOpt.get();
                AirspaceZone zone = cz.zone();
                violations.add(new AirspacePathConflictVm(
                        zone.getId(),
                        zone.getName(),
                        zone.getZoneType().getValue(),
                        v.floor(),
                        v.ceiling(),
                        "local",
                        v.severity(),
                        new AirspaceCheckPointVm(lat, lon, alt),
                        0,
                        0.0,
                        v.reason(),
                        v.restriction().getValue(),
                        v.zoneReason().getValue(),
                        v.verticalReference().getValue()));
            }
        }

        List<CachedExternalZone> extCandidates = externalSnapshot.grid().queryPoint(lat, lon, CachedExternalZone::orderIndex);
        for (CachedExternalZone ce : extCandidates) {
            if (ce.polygon() == null || alt < ce.floor() || alt > ce.ceiling()) {
                continue;
            }
            if (SpatialCalculationService.isPointInPolygon(lat, lon, ce.polygon())) {
                OpenaipAirspaceItemVm ext = ce.item();
                violations.add(new AirspacePathConflictVm(
                        ext.id(),
                        ext.name(),
                        ext.type() != null ? ext.type().toLowerCase(Locale.ROOT) : "restricted",
                        ce.floor(),
                        ce.ceiling(),
                        "openaip",
                        ce.severity(),
                        new AirspaceCheckPointVm(lat, lon, alt),
                        0,
                        0.0,
                        String.format("Trajectory intersects openAIP %s airspace '%s'", ext.type(), ext.name()),
                        ce.restriction().getValue(),
                        AirspaceReason.AIR_TRAFFIC.getValue(),
                        VerticalReferenceType.AMSL.getValue()));
            }
        }
    }

    private AirspacePathConflictVm evaluateSegmentAgainstLocalZone(
            CachedLocalZone cz,
            int segIndex,
            double lat1,
            double lon1,
            double alt1,
            double lat2,
            double lon2,
            double alt2,
            double segLen,
            double cumulativeDistance,
            double segMinLat,
            double segMaxLat,
            double segMinLon,
            double segMaxLon,
            double[] segBbox,
            LocalZonesSnapshot localSnapshot,
            byte[] effectiveCache,
            ZonedDateTime windowStart,
            ZonedDateTime windowEnd,
            AirspaceCheckPointVm groundStartTerminal,
            AirspaceCheckPointVm groundEndTerminal) {
        AirspaceZone zone = cz.zone();
        AirspaceRestriction restriction = cz.effectiveRestriction();
        Double effectiveFloor = cz.effectiveFloor();
        Double effectiveCeiling = cz.effectiveCeiling();

        if (restriction != AirspaceRestriction.NO_RESTRICTION) {
            double lo = (effectiveFloor != null && effectiveFloor > 0.0) ? effectiveFloor : Double.NEGATIVE_INFINITY;
            double hi = (effectiveCeiling != null && effectiveCeiling > 0.0) ? effectiveCeiling : Double.POSITIVE_INFINITY;
            SpatialCalculationService.Interval altIv = SpatialCalculationService.solveLinearAltitudeInterval(
                    alt1, alt2, lo, hi, false, false);
            if (altIv == null) {
                return null;
            }
            List<SpatialCalculationService.Interval> hits = SpatialCalculationService.clipSegmentToPolygon(
                    lat1, lon1, lat2, lon2, altIv.start(), altIv.end(), cz.polygon());
            if (hits.isEmpty()) {
                return null;
            }
            double tHit = hits.getFirst().start();
            double hitLat = lat1 + tHit * (lat2 - lat1);
            double hitLon = lon1 + tHit * (lon2 - lon1);
            double hitAlt = alt1 + tHit * (alt2 - alt1);
            String severity = restriction == AirspaceRestriction.PROHIBITED ? "critical" : "warning";
            String msg = switch (restriction) {
                case PROHIBITED -> String.format("Trajectory intersects strictly forbidden airspace '%s'", zone.getName());
                case REQ_AUTHORISATION -> String.format("Trajectory intersects restricted zone '%s'", zone.getName());
                case CONDITIONAL -> String.format(
                        "Trajectory intersects conditional airspace '%s' requiring verified operational criteria",
                        zone.getName());
                case NO_RESTRICTION -> "";
            };
            return new AirspacePathConflictVm(
                    zone.getId(),
                    zone.getName(),
                    zone.getZoneType().getValue(),
                    effectiveFloor,
                    effectiveCeiling,
                    "local",
                    severity,
                    new AirspaceCheckPointVm(hitLat, hitLon, hitAlt),
                    segIndex,
                    Math.round((cumulativeDistance + tHit * segLen) * 100.0) / 100.0,
                    msg,
                    restriction.getValue(),
                    cz.effectiveReason().getValue(),
                    cz.verticalReference().getValue());
        }

        double bestT = Double.POSITIVE_INFINITY;
        String bestMsg = null;

        if (effectiveCeiling != null) {
            SpatialCalculationService.Interval ceilAltIv = SpatialCalculationService.solveLinearAltitudeInterval(
                    alt1, alt2, effectiveCeiling, Double.POSITIVE_INFINITY, true, false);
            if (ceilAltIv != null) {
                List<SpatialCalculationService.Interval> ceilHits = SpatialCalculationService.clipSegmentToPolygon(
                        lat1, lon1, lat2, lon2, ceilAltIv.start(), ceilAltIv.end(), cz.polygon());
                if (!ceilHits.isEmpty()) {
                    double tHit = pickStrictViolationT(ceilHits.getFirst(), alt1, alt2, effectiveCeiling, true);
                    double hitAlt = alt1 + tHit * (alt2 - alt1);
                    bestT = tHit;
                    bestMsg = String.format("Trajectory altitude (%.1fm) exceeds ceiling limit (%.1fm) in zone '%s'",
                            hitAlt, effectiveCeiling, zone.getName());
                }
            }
        }

        if (zone.getZoneType() == AirspaceZoneType.HUB_CORRIDOR
                && effectiveFloor != null && effectiveFloor > 0.0) {
            SpatialCalculationService.Interval floorAltIv = SpatialCalculationService.solveLinearAltitudeInterval(
                    alt1, alt2, Double.NEGATIVE_INFINITY, effectiveFloor, false, true);
            if (floorAltIv != null) {
                List<SpatialCalculationService.Interval> floorHits = SpatialCalculationService.clipSegmentToPolygon(
                        lat1, lon1, lat2, lon2, floorAltIv.start(), floorAltIv.end(), cz.polygon());
                if (!floorHits.isEmpty()) {
                    floorHits = subtractPermissiveHubZonesAndTerminals(
                            floorHits, lat1, lon1, alt1, lat2, lon2, alt2,
                            segMinLat, segMaxLat, segMinLon, segMaxLon, segBbox,
                            localSnapshot, effectiveCache, windowStart, windowEnd,
                            groundStartTerminal, groundEndTerminal);
                }
                if (!floorHits.isEmpty()) {
                    double tHit = pickStrictViolationT(floorHits.getFirst(), alt1, alt2, effectiveFloor, false);
                    if (tHit < bestT) {
                        double hitAlt = alt1 + tHit * (alt2 - alt1);
                        bestT = tHit;
                        bestMsg = String.format("Trajectory altitude (%.1fm) falls below floor limit (%.1fm) in zone '%s'",
                                hitAlt, effectiveFloor, zone.getName());
                    }
                }
            }
        }

        if (bestMsg == null) {
            return null;
        }
        double hitLat = lat1 + bestT * (lat2 - lat1);
        double hitLon = lon1 + bestT * (lon2 - lon1);
        double hitAlt = alt1 + bestT * (alt2 - alt1);
        return new AirspacePathConflictVm(
                zone.getId(),
                zone.getName(),
                zone.getZoneType().getValue(),
                effectiveFloor,
                effectiveCeiling,
                "local",
                "warning",
                new AirspaceCheckPointVm(hitLat, hitLon, hitAlt),
                segIndex,
                Math.round((cumulativeDistance + bestT * segLen) * 100.0) / 100.0,
                bestMsg,
                restriction.getValue(),
                cz.effectiveReason().getValue(),
                cz.verticalReference().getValue());
    }

    private List<SpatialCalculationService.Interval> subtractPermissiveHubZonesAndTerminals(
            List<SpatialCalculationService.Interval> remaining,
            double lat1,
            double lon1,
            double alt1,
            double lat2,
            double lon2,
            double alt2,
            double segMinLat,
            double segMaxLat,
            double segMinLon,
            double segMaxLon,
            double[] segBbox,
            LocalZonesSnapshot localSnapshot,
            byte[] effectiveCache,
            ZonedDateTime windowStart,
            ZonedDateTime windowEnd,
            AirspaceCheckPointVm groundStartTerminal,
            AirspaceCheckPointVm groundEndTerminal) {
        List<SpatialCalculationService.Interval> cur = remaining;
        if (!localSnapshot.hubZones().isEmpty()) {
            List<CachedLocalZone> hubCandidates = localSnapshot.hubZoneGrid().queryBbox(
                    segMinLat, segMaxLat, segMinLon, segMaxLon,
                    localSnapshot.hubZones(), CachedLocalZone::orderIndex);
            for (CachedLocalZone hz : hubCandidates) {
                if (cur.isEmpty()) {
                    return List.of();
                }
                if (hz.polygon() == null
                        || !SpatialCalculationService.doBoundingBoxesIntersect(segBbox, hz.bbox())) {
                    continue;
                }
                if (!isZoneEffectiveInWindowCached(hz, effectiveCache, windowStart, windowEnd)) {
                    continue;
                }
                double hLo = hz.effectiveFloor() != null ? hz.effectiveFloor() : Double.NEGATIVE_INFINITY;
                double hHi = hz.effectiveCeiling() != null ? hz.effectiveCeiling() : Double.POSITIVE_INFINITY;
                SpatialCalculationService.Interval hAltIv = SpatialCalculationService.solveLinearAltitudeInterval(
                        alt1, alt2, hLo, hHi, false, false);
                if (hAltIv == null) {
                    continue;
                }
                List<SpatialCalculationService.Interval> hubHits = SpatialCalculationService.clipSegmentToPolygon(
                        lat1, lon1, lat2, lon2, hAltIv.start(), hAltIv.end(), hz.polygon());
                if (!hubHits.isEmpty()) {
                    cur = SpatialCalculationService.subtractIntervals(cur, hubHits);
                }
            }
        }
        if (!cur.isEmpty() && groundStartTerminal != null
                && groundStartTerminal.lat() != null && groundStartTerminal.lon() != null) {
            SpatialCalculationService.Interval termIv = SpatialCalculationService.solveCircleIntersectionInterval(
                    lat1, lon1, lat2, lon2, groundStartTerminal.lat(), groundStartTerminal.lon(),
                    GROUND_TERMINAL_EXEMPT_RADIUS_M);
            if (termIv != null) {
                cur = SpatialCalculationService.subtractIntervals(cur, List.of(termIv));
            }
        }
        if (!cur.isEmpty() && groundEndTerminal != null
                && groundEndTerminal.lat() != null && groundEndTerminal.lon() != null) {
            SpatialCalculationService.Interval termIv = SpatialCalculationService.solveCircleIntersectionInterval(
                    lat1, lon1, lat2, lon2, groundEndTerminal.lat(), groundEndTerminal.lon(),
                    GROUND_TERMINAL_EXEMPT_RADIUS_M);
            if (termIv != null) {
                cur = SpatialCalculationService.subtractIntervals(cur, List.of(termIv));
            }
        }
        return cur;
    }

    private static double pickStrictViolationT(
            SpatialCalculationService.Interval iv,
            double alt1,
            double alt2,
            double threshold,
            boolean greaterThan) {
        double startAlt = alt1 + iv.start() * (alt2 - alt1);
        if (greaterThan ? startAlt > threshold + 1e-6 : startAlt < threshold - 1e-6) {
            return iv.start();
        }
        double span = iv.end() - iv.start();
        return Math.min(iv.end(), iv.start() + Math.min(0.01, 0.5 * span));
    }

    private AirspaceCheckPathResultVm checkPathFallbackSampled(
            AirspaceCheckPathVm checkPathVm,
            LocalZonesSnapshot localSnapshot,
            ExternalZonesSnapshot externalSnapshot) {
        double[] routeBbox = SpatialCalculationService.computePolylineBoundingBox(checkPathVm.points());
        List<AirspacePathConflictVm> violations = new ArrayList<>();
        Set<String> reportedSegmentZonePairs = new HashSet<>();

        List<CachedLocalZone> effectiveZones = new ArrayList<>();
        for (CachedLocalZone cz : localSnapshot.zones()) {
            if (routeBbox != null && cz.bbox() != null
                    && !SpatialCalculationService.doBoundingBoxesIntersect(routeBbox, cz.bbox())) {
                continue;
            }
            if (isZoneEffectiveInWindow(cz, checkPathVm.windowStart(), checkPathVm.windowEnd())) {
                effectiveZones.add(cz);
            }
        }
        List<CachedExternalZone> externalZones = new ArrayList<>();
        for (CachedExternalZone ce : externalSnapshot.zones()) {
            if (routeBbox != null && ce.bbox() != null
                    && !SpatialCalculationService.doBoundingBoxesIntersect(routeBbox, ce.bbox())) {
                continue;
            }
            externalZones.add(ce);
        }
        if (effectiveZones.isEmpty() && externalZones.isEmpty()) {
            return new AirspaceCheckPathResultVm(true, List.of());
        }

        List<SpatialCalculationService.SampledPoint> sampledPoints = spatialCalculationService
                .samplePolyline(checkPathVm.points(), checkPathVm.spacingM());
        List<AirspaceCheckPointVm> terminalPoints = checkPathVm.points();

        for (SpatialCalculationService.SampledPoint pt : sampledPoints) {
            Boolean lazyInsideHubZone = null;
            Boolean lazyNearTerminal = null;

            for (CachedLocalZone cz : effectiveZones) {
                AirspaceZone zone = cz.zone();
                if (reportedSegmentZonePairs.contains(pt.segmentIndex() + ":" + zone.getId())) {
                    continue;
                }
                if (cz.bbox() != null && !SpatialCalculationService.isPointInBoundingBox(pt.lat(), pt.lon(), cz.bbox())) {
                    continue;
                }
                if (isPointInPolygonCached(pt.lat(), pt.lon(), cz.vm().geometry(), cz.bbox())) {
                    boolean insideHub = false;
                    boolean nearTerminal = false;
                    if (isHubCorridorFloorCandidate(cz, pt.alt())) {
                        if (lazyInsideHubZone == null) {
                            lazyInsideHubZone = isPointInsidePermissiveHubZone(
                                    pt.lat(), pt.lon(), pt.alt(), effectiveZones, null);
                        }
                        insideHub = lazyInsideHubZone;
                        if (!insideHub) {
                            if (lazyNearTerminal == null) {
                                lazyNearTerminal = isNearGroundTerminalEndpoint(pt.lat(), pt.lon(), terminalPoints);
                            }
                            nearTerminal = lazyNearTerminal;
                        }
                    }
                    Optional<EvaluatedViolation> violationOpt = evaluateZonePoint(
                            cz, pt.alt(), insideHub, nearTerminal, true);
                    if (violationOpt.isPresent()) {
                        EvaluatedViolation v = violationOpt.get();
                        reportedSegmentZonePairs.add(pt.segmentIndex() + ":" + zone.getId());
                        violations.add(new AirspacePathConflictVm(
                                zone.getId(),
                                zone.getName(),
                                zone.getZoneType().getValue(),
                                v.floor(),
                                v.ceiling(),
                                "local",
                                v.severity(),
                                new AirspaceCheckPointVm(pt.lat(), pt.lon(), pt.alt()),
                                pt.segmentIndex(),
                                Math.round(pt.distanceFromStartM() * 100.0) / 100.0,
                                v.reason(),
                                v.restriction().getValue(),
                                v.zoneReason().getValue(),
                                v.verticalReference().getValue()));
                    }
                }
            }

            for (CachedExternalZone ce : externalZones) {
                OpenaipAirspaceItemVm ext = ce.item();
                String pairKey = pt.segmentIndex() + ":openaip:" + ext.id();
                if (reportedSegmentZonePairs.contains(pairKey)) {
                    continue;
                }
                if (pt.alt() < ce.floor() || pt.alt() > ce.ceiling()) {
                    continue;
                }
                if (ce.bbox() != null && !SpatialCalculationService.isPointInBoundingBox(pt.lat(), pt.lon(), ce.bbox())) {
                    continue;
                }
                if (isPointInPolygonCached(pt.lat(), pt.lon(), ext.geometry(), ce.bbox())) {
                    reportedSegmentZonePairs.add(pairKey);
                    violations.add(new AirspacePathConflictVm(
                            ext.id(),
                            ext.name(),
                            ext.type() != null ? ext.type().toLowerCase(Locale.ROOT) : "restricted",
                            ce.floor(),
                            ce.ceiling(),
                            "openaip",
                            ce.severity(),
                            new AirspaceCheckPointVm(pt.lat(), pt.lon(), pt.alt()),
                            pt.segmentIndex(),
                            Math.round(pt.distanceFromStartM() * 100.0) / 100.0,
                            String.format("Trajectory intersects openAIP %s airspace '%s'", ext.type(), ext.name()),
                            ce.restriction().getValue(),
                            AirspaceReason.AIR_TRAFFIC.getValue(),
                            VerticalReferenceType.AMSL.getValue()));
                }
            }
        }

        List<AirspaceCheckPointVm> rawPoints = checkPathVm.points();
        if (rawPoints != null && rawPoints.size() >= 2) {
            double cumulativeDistance = 0.0;
            for (int seg = 0; seg < rawPoints.size() - 1; seg++) {
                AirspaceCheckPointVm p1 = rawPoints.get(seg);
                AirspaceCheckPointVm p2 = rawPoints.get(seg + 1);
                double segLen = spatialCalculationService.calculateDistanceMeters(p1.lat(), p1.lon(), p2.lat(), p2.lon());
                double midLat = (p1.lat() + p2.lat()) / 2.0;
                double midLon = (p1.lon() + p2.lon()) / 2.0;
                double midAlt = (p1.alt() + p2.alt()) / 2.0;

                double[] segBbox = new double[]{
                        Math.min(p1.lat(), p2.lat()), Math.max(p1.lat(), p2.lat()),
                        Math.min(p1.lon(), p2.lon()), Math.max(p1.lon(), p2.lon())
                };
                for (CachedLocalZone cz : effectiveZones) {
                    AirspaceZone zone = cz.zone();
                    AirspaceRestriction restriction = cz.effectiveRestriction();
                    if (restriction == AirspaceRestriction.NO_RESTRICTION) {
                        continue;
                    }
                    if (reportedSegmentZonePairs.contains(seg + ":" + zone.getId())) {
                        continue;
                    }
                    if (cz.bbox() != null && !SpatialCalculationService.doBoundingBoxesIntersect(segBbox, cz.bbox())) {
                        continue;
                    }
                    Double effectiveFloor = cz.effectiveFloor();
                    Double effectiveCeiling = cz.effectiveCeiling();
                    boolean belowFloor = effectiveFloor != null && effectiveFloor > 0.0
                            && Math.max(p1.alt(), p2.alt()) < effectiveFloor;
                    boolean aboveCeiling = effectiveCeiling != null && effectiveCeiling > 0.0
                            && Math.min(p1.alt(), p2.alt()) > effectiveCeiling;
                    if (belowFloor || aboveCeiling) {
                        continue;
                    }
                    boolean intersects = cz.bbox() != null
                            ? spatialCalculationService.doesSegmentIntersectPolygon(
                                    p1.lat(), p1.lon(), p2.lat(), p2.lon(), cz.vm().geometry(), cz.bbox())
                            : spatialCalculationService.doesSegmentIntersectPolygon(
                                    p1.lat(), p1.lon(), p2.lat(), p2.lon(), cz.vm().geometry());
                    if (intersects) {
                        reportedSegmentZonePairs.add(seg + ":" + zone.getId());
                        String severity = restriction == AirspaceRestriction.PROHIBITED ? "critical" : "warning";
                        String reason = switch (restriction) {
                            case PROHIBITED -> String.format("Trajectory segment intersects strictly forbidden airspace '%s'",
                                    zone.getName());
                            case CONDITIONAL -> String.format(
                                    "Trajectory segment intersects conditional airspace '%s' requiring verified operational criteria",
                                    zone.getName());
                            case REQ_AUTHORISATION -> String.format("Trajectory segment intersects restricted zone '%s'",
                                    zone.getName());
                            case NO_RESTRICTION -> "";
                        };
                        violations.add(new AirspacePathConflictVm(
                                zone.getId(),
                                zone.getName(),
                                zone.getZoneType().getValue(),
                                effectiveFloor,
                                effectiveCeiling,
                                "local",
                                severity,
                                new AirspaceCheckPointVm(midLat, midLon, midAlt),
                                seg,
                                Math.round((cumulativeDistance + segLen / 2.0) * 100.0) / 100.0,
                                reason,
                                restriction.getValue(),
                                cz.effectiveReason().getValue(),
                                cz.verticalReference().getValue()));
                    }
                }
                cumulativeDistance += segLen;
            }
        }

        boolean safe = violations.stream()
                .noneMatch(v -> "critical".equalsIgnoreCase(v.severity()) || "warning".equalsIgnoreCase(v.severity()));
        return new AirspaceCheckPathResultVm(safe, violations);
    }

    private boolean isPointInPolygonCached(
            double lat,
            double lon,
            com.utm.airspace.viewmodel.zone.GeoJsonPolygonVm geometry,
            double[] bbox) {
        return bbox != null
                ? spatialCalculationService.isPointInPolygon(lat, lon, geometry, bbox)
                : spatialCalculationService.isPointInPolygon(lat, lon, geometry);
    }

    private static boolean canPointViolateByAltitude(CachedLocalZone cz, Double alt) {
        Double effectiveFloor = cz.effectiveFloor();
        Double effectiveCeiling = cz.effectiveCeiling();
        boolean belowFloor = effectiveFloor != null && effectiveFloor > 0.0 && alt != null && alt < effectiveFloor;
        boolean aboveCeiling = effectiveCeiling != null && effectiveCeiling > 0.0 && alt != null && alt > effectiveCeiling;
        if (cz.effectiveRestriction() != AirspaceRestriction.NO_RESTRICTION) {
            return !belowFloor && !aboveCeiling;
        }
        if (alt != null && effectiveCeiling != null && alt > effectiveCeiling) {
            return true;
        }
        return belowFloor && cz.zone().getZoneType() == AirspaceZoneType.HUB_CORRIDOR;
    }

    private static boolean isHubCorridorFloorCandidate(CachedLocalZone cz, Double alt) {
        if (cz.effectiveRestriction() != AirspaceRestriction.NO_RESTRICTION
                || cz.zone().getZoneType() != AirspaceZoneType.HUB_CORRIDOR
                || alt == null) {
            return false;
        }
        if (cz.effectiveCeiling() != null && alt > cz.effectiveCeiling()) {
            return false;
        }
        Double floor = cz.effectiveFloor();
        return floor != null && floor > 0.0 && alt < floor;
    }

    private Optional<EvaluatedViolation> evaluateZonePoint(
            CachedLocalZone cz,
            Double alt,
            boolean insideActiveHubZone,
            boolean nearGroundTerminal,
            boolean pathMode
    ) {
        AirspaceZone zone = cz.zone();
        AirspaceRestriction restriction = cz.effectiveRestriction();
        AirspaceReason zoneReason = cz.effectiveReason();
        VerticalReferenceType verticalRef = cz.verticalReference();
        Double effectiveFloor = cz.effectiveFloor();
        Double effectiveCeiling = cz.effectiveCeiling();

        boolean belowFloor = effectiveFloor != null && effectiveFloor > 0.0
                && alt != null && alt < effectiveFloor;
        boolean aboveCeiling = effectiveCeiling != null && effectiveCeiling > 0.0
                && alt != null && alt > effectiveCeiling;

        if (restriction == AirspaceRestriction.PROHIBITED) {
            if (!belowFloor && !aboveCeiling) {
                String msg = pathMode
                        ? String.format("Trajectory intersects strictly forbidden airspace '%s'", zone.getName())
                        : "Point falls inside strictly forbidden airspace";
                return Optional.of(new EvaluatedViolation(
                        "critical", msg, effectiveFloor, effectiveCeiling, restriction, zoneReason, verticalRef));
            }
            return Optional.empty();
        }

        if (restriction == AirspaceRestriction.REQ_AUTHORISATION) {
            if (!belowFloor && !aboveCeiling) {
                String msg = pathMode
                        ? String.format("Trajectory intersects restricted zone '%s'", zone.getName())
                        : "Point falls inside restricted airspace requiring special ATC clearance";
                return Optional.of(new EvaluatedViolation(
                        "warning", msg, effectiveFloor, effectiveCeiling, restriction, zoneReason, verticalRef));
            }
            return Optional.empty();
        }

        if (restriction == AirspaceRestriction.CONDITIONAL) {
            if (!belowFloor && !aboveCeiling) {
                String msg = pathMode
                        ? String.format("Trajectory intersects conditional airspace '%s' requiring verified operational criteria",
                                zone.getName())
                        : "Point falls inside conditional airspace requiring verified operational criteria";
                return Optional.of(new EvaluatedViolation(
                        "warning", msg, effectiveFloor, effectiveCeiling, restriction, zoneReason, verticalRef));
            }
            return Optional.empty();
        }

        if (alt != null && effectiveCeiling != null && alt > effectiveCeiling) {
            String msg = pathMode
                    ? String.format("Trajectory altitude (%.1fm) exceeds ceiling limit (%.1fm) in zone '%s'",
                            alt, effectiveCeiling, zone.getName())
                    : String.format("Point altitude (%.1fm) exceeds ceiling limit (%.1fm) of zone '%s'",
                            alt, effectiveCeiling, zone.getName());
            return Optional.of(new EvaluatedViolation(
                    "warning", msg, effectiveFloor, effectiveCeiling, restriction, zoneReason, verticalRef));
        }

        if (belowFloor
                && zone.getZoneType() == AirspaceZoneType.HUB_CORRIDOR
                && !insideActiveHubZone
                && !nearGroundTerminal) {
            String msg = pathMode
                    ? String.format("Trajectory altitude (%.1fm) falls below floor limit (%.1fm) in zone '%s'",
                            alt, effectiveFloor, zone.getName())
                    : String.format("Point altitude (%.1fm) falls below floor limit (%.1fm) of zone '%s'",
                            alt, effectiveFloor, zone.getName());
            return Optional.of(new EvaluatedViolation(
                    "warning", msg, effectiveFloor, effectiveCeiling, restriction, zoneReason, verticalRef));
        }

        return Optional.empty();
    }

    private record EvaluatedViolation(
            String severity,
            String reason,
            Double floor,
            Double ceiling,
            AirspaceRestriction restriction,
            AirspaceReason zoneReason,
            VerticalReferenceType verticalReference
    ) {
    }

    private record ParsedSchedule(
            boolean empty,
            boolean disabled,
            ZoneId zoneId,
            EnumSet<DayOfWeek> daysOfWeek,
            LocalTime startTime,
            LocalTime endTime) {
        private static final ParsedSchedule ALWAYS_ACTIVE = new ParsedSchedule(true, false, null, null, null, null);
        private static final ParsedSchedule DISABLED = new ParsedSchedule(false, true, null, null, null, null);
    }

    private record CachedLocalZone(
            int orderIndex,
            AirspaceZone zone,
            AirspaceZoneVm vm,
            SpatialCalculationService.FlattenedPolygon polygon,
            double[] bbox,
            Double effectiveFloor,
            Double effectiveCeiling,
            AirspaceRestriction effectiveRestriction,
            AirspaceReason effectiveReason,
            VerticalReferenceType verticalReference,
            boolean isHubZone,
            ParsedSchedule parsedSchedule) {
    }

    private record LocalZonesSnapshot(
            List<CachedLocalZone> zones,
            List<CachedLocalZone> hubZones,
            SpatialGrid<CachedLocalZone> allGrid,
            SpatialGrid<CachedLocalZone> hubZoneGrid,
            boolean hasUnflattenedGeometry,
            long expiresAtNanos) {
    }

    private record CachedExternalZone(
            int orderIndex,
            OpenaipAirspaceItemVm item,
            SpatialCalculationService.FlattenedPolygon polygon,
            double[] bbox,
            double floor,
            double ceiling,
            String severity,
            AirspaceRestriction restriction) {
    }

    private record ExternalZonesSnapshot(
            List<CachedExternalZone> zones,
            SpatialGrid<CachedExternalZone> grid,
            boolean hasUnflattenedGeometry,
            long expiresAtNanos) {
        private static final ExternalZonesSnapshot EMPTY = new ExternalZonesSnapshot(
                List.of(), SpatialGrid.empty(), false, 0L);
    }

    private static final class SpatialGrid<T> {
        private static final SpatialGrid<?> EMPTY_INSTANCE = new SpatialGrid<>(Map.of(), List.of(), 0);

        private final Map<Long, List<T>> cells;
        private final List<T> overflow;
        private final int orderCapacity;

        private SpatialGrid(Map<Long, List<T>> cells, List<T> overflow, int orderCapacity) {
            this.cells = cells;
            this.overflow = overflow;
            this.orderCapacity = orderCapacity;
        }

        @SuppressWarnings("unchecked")
        static <T> SpatialGrid<T> empty() {
            return (SpatialGrid<T>) EMPTY_INSTANCE;
        }

        static <T> SpatialGrid<T> build(
                List<T> items,
                java.util.function.Function<T, double[]> bboxFn,
                ToIntFunction<T> orderFn) {
            if (items == null || items.isEmpty()) {
                return empty();
            }
            Map<Long, List<T>> mutableCells = new HashMap<>();
            List<T> overflow = new ArrayList<>();
            int maxOrder = -1;
            for (T item : items) {
                int ord = orderFn.applyAsInt(item);
                if (ord > maxOrder) {
                    maxOrder = ord;
                }
                double[] bbox = bboxFn.apply(item);
                if (bbox == null) {
                    overflow.add(item);
                    continue;
                }
                int minLatCell = toCell(bbox[0]);
                int maxLatCell = toCell(bbox[1]);
                int minLonCell = toCell(bbox[2]);
                int maxLonCell = toCell(bbox[3]);
                long span = (long) (maxLatCell - minLatCell + 1) * (long) (maxLonCell - minLonCell + 1);
                if (span <= 0 || span > SPATIAL_GRID_MAX_CELLS_PER_ZONE) {
                    overflow.add(item);
                    continue;
                }
                for (int r = minLatCell; r <= maxLatCell; r++) {
                    for (int c = minLonCell; c <= maxLonCell; c++) {
                        mutableCells.computeIfAbsent(cellKey(r, c), k -> new ArrayList<>(2)).add(item);
                    }
                }
            }
            return new SpatialGrid<>(mutableCells, overflow.isEmpty() ? List.of() : List.copyOf(overflow), maxOrder + 1);
        }

        List<T> queryPoint(double lat, double lon, ToIntFunction<T> orderFn) {
            List<T> cellItems = cells.get(cellKey(toCell(lat), toCell(lon)));
            if (overflow.isEmpty()) {
                return cellItems != null ? cellItems : List.of();
            }
            if (cellItems == null || cellItems.isEmpty()) {
                return overflow;
            }
            List<T> merged = new ArrayList<>(cellItems.size() + overflow.size());
            int i = 0;
            int j = 0;
            while (i < cellItems.size() && j < overflow.size()) {
                T a = cellItems.get(i);
                T b = overflow.get(j);
                if (orderFn.applyAsInt(a) <= orderFn.applyAsInt(b)) {
                    merged.add(a);
                    i++;
                } else {
                    merged.add(b);
                    j++;
                }
            }
            while (i < cellItems.size()) {
                merged.add(cellItems.get(i++));
            }
            while (j < overflow.size()) {
                merged.add(overflow.get(j++));
            }
            return merged;
        }

        List<T> queryBbox(
                double minLat,
                double maxLat,
                double minLon,
                double maxLon,
                List<T> allItems,
                ToIntFunction<T> orderFn) {
            int minLatCell = toCell(minLat);
            int maxLatCell = toCell(maxLat);
            int minLonCell = toCell(minLon);
            int maxLonCell = toCell(maxLon);
            long cellCount = (long) (maxLatCell - minLatCell + 1) * (long) (maxLonCell - minLonCell + 1);
            if (cellCount <= 0 || cellCount > SPATIAL_GRID_MAX_QUERY_CELLS) {
                return allItems;
            }
            if (cellCount == 1) {
                return queryPoint(minLat, minLon, orderFn);
            }
            boolean[] seen = null;
            List<T> result = null;
            for (int r = minLatCell; r <= maxLatCell; r++) {
                for (int c = minLonCell; c <= maxLonCell; c++) {
                    List<T> cellItems = cells.get(cellKey(r, c));
                    if (cellItems == null) {
                        continue;
                    }
                    if (seen == null) {
                        seen = new boolean[Math.max(orderCapacity, allItems.size())];
                        result = new ArrayList<>(cellItems.size() + overflow.size());
                    }
                    for (T item : cellItems) {
                        int idx = orderFn.applyAsInt(item);
                        if (idx >= 0 && idx < seen.length && !seen[idx]) {
                            seen[idx] = true;
                            result.add(item);
                        }
                    }
                }
            }
            if (overflow.isEmpty()) {
                if (result == null) {
                    return List.of();
                }
                if (result.size() > 1) {
                    result.sort(Comparator.comparingInt(orderFn));
                }
                return result;
            }
            if (result == null) {
                return overflow;
            }
            for (T item : overflow) {
                int idx = orderFn.applyAsInt(item);
                if (idx >= 0 && idx < seen.length && !seen[idx]) {
                    seen[idx] = true;
                    result.add(item);
                }
            }
            if (result.size() > 1) {
                result.sort(Comparator.comparingInt(orderFn));
            }
            return result;
        }

        private static int toCell(double deg) {
            return (int) Math.floor(deg / SPATIAL_GRID_CELL_DEG);
        }

        private static long cellKey(int latCell, int lonCell) {
            return (((long) latCell) << 32) | (lonCell & 0xFFFFFFFFL);
        }
    }

    private LocalZonesSnapshot getActiveLocalZonesSnapshot() {
        long now = System.nanoTime();
        LocalZonesSnapshot snap = localZonesCache;
        if (snap != null && now < snap.expiresAtNanos()) {
            return snap;
        }
        localZonesLock.lock();
        try {
            now = System.nanoTime();
            snap = localZonesCache;
            if (snap != null && now < snap.expiresAtNanos()) {
                return snap;
            }
            List<AirspaceZone> activeZones = new ArrayList<>(airspaceZoneRepository.findByStatus(AirspaceZoneStatus.ACTIVE));
            activeZones.sort(Comparator.comparingInt((AirspaceZone z) -> z.getPriority() != null ? z.getPriority() : 0).reversed());
            List<AirspaceZoneVm> activeZoneVms = airspaceZoneMapper.toVmList(activeZones);
            List<CachedLocalZone> entries = new ArrayList<>(activeZones.size());
            List<CachedLocalZone> hubEntries = new ArrayList<>();
            boolean hasUnflattened = false;
            for (int i = 0; i < activeZones.size(); i++) {
                AirspaceZone zone = activeZones.get(i);
                AirspaceZoneVm vm = activeZoneVms.get(i);
                SpatialCalculationService.FlattenedPolygon polygon = vm != null
                        ? spatialCalculationService.flattenPolygon(vm.geometry())
                        : null;
                double[] bbox = polygon != null
                        ? polygon.bbox()
                        : (vm != null ? spatialCalculationService.computeBoundingBox(vm.geometry()) : null);
                if (polygon == null && hasRawPolygonCoordinates(vm != null ? vm.geometry() : null)) {
                    hasUnflattened = true;
                }
                boolean isHubZone = zone.getZoneType() == AirspaceZoneType.HUB_ZONE;
                CachedLocalZone entry = new CachedLocalZone(
                        i,
                        zone,
                        vm,
                        polygon,
                        bbox,
                        resolveEffectiveFloor(zone),
                        resolveEffectiveCeiling(zone),
                        resolveEffectiveRestriction(zone),
                        resolveEffectiveReason(zone),
                        resolveVerticalReference(zone),
                        isHubZone,
                        parseSchedule(zone.getSchedule()));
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
            localZonesCache = built;
            return built;
        } finally {
            localZonesLock.unlock();
        }
    }

    private static boolean hasRawPolygonCoordinates(com.utm.airspace.viewmodel.zone.GeoJsonPolygonVm geometry) {
        return geometry != null
                && geometry.coordinates() != null
                && !geometry.coordinates().isEmpty()
                && geometry.coordinates().getFirst() != null
                && geometry.coordinates().getFirst().size() >= 3;
    }

    private void invalidateActiveZonesCache() {
        localZonesCache = null;
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    localZonesCache = null;
                }
            });
        }
    }

    private ExternalZonesSnapshot fetchExternalAirspacesCached() {
        if (openaipFeedReader == null) {
            return ExternalZonesSnapshot.EMPTY;
        }
        long now = System.nanoTime();
        ExternalZonesSnapshot snap = externalZonesCache;
        if (snap != null && now < snap.expiresAtNanos()) {
            return snap;
        }
        externalZonesLock.lock();
        try {
            now = System.nanoTime();
            snap = externalZonesCache;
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
                ExternalZonesSnapshot base = snap != null ? snap : ExternalZonesSnapshot.EMPTY;
                ExternalZonesSnapshot backedOff = new ExternalZonesSnapshot(
                        base.zones(), base.grid(), base.hasUnflattenedGeometry(),
                        System.nanoTime() + EXTERNAL_ZONES_FAILURE_BACKOFF_NANOS);
                externalZonesCache = backedOff;
                return backedOff;
            }
            List<CachedExternalZone> entries = new ArrayList<>(list.size());
            boolean hasUnflattened = false;
            int idx = 0;
            for (OpenaipAirspaceItemVm ext : list) {
                if (ext == null || ext.geometry() == null || "OTHER".equalsIgnoreCase(ext.type())) {
                    continue;
                }
                SpatialCalculationService.FlattenedPolygon polygon = spatialCalculationService.flattenPolygon(ext.geometry());
                double[] bbox = polygon != null
                        ? polygon.bbox()
                        : spatialCalculationService.computeBoundingBox(ext.geometry());
                if (polygon == null && hasRawPolygonCoordinates(ext.geometry())) {
                    hasUnflattened = true;
                }
                double floor = ext.lowerLimitM() != null ? ext.lowerLimitM() : 0.0;
                double ceiling = ext.upperLimitM() != null ? ext.upperLimitM() : 9999.0;
                String sev = ext.severity() != null ? ext.severity() : "warning";
                entries.add(new CachedExternalZone(
                        idx++, ext, polygon, bbox, floor, ceiling, sev, mapExternalRestriction(sev)));
            }
            List<CachedExternalZone> immutable = List.copyOf(entries);
            ExternalZonesSnapshot built = new ExternalZonesSnapshot(
                    immutable,
                    SpatialGrid.build(immutable, CachedExternalZone::bbox, CachedExternalZone::orderIndex),
                    hasUnflattened,
                    System.nanoTime() + EXTERNAL_ZONES_CACHE_TTL_NANOS);
            externalZonesCache = built;
            return built;
        } catch (Exception ex) {
            log.debug("Failed to refresh cached OpenAIP airspaces, backing off 30s: {}", ex.getMessage());
            ExternalZonesSnapshot base = snap != null ? snap : ExternalZonesSnapshot.EMPTY;
            ExternalZonesSnapshot backedOff = new ExternalZonesSnapshot(
                    base.zones(), base.grid(), base.hasUnflattenedGeometry(),
                    System.nanoTime() + EXTERNAL_ZONES_FAILURE_BACKOFF_NANOS);
            externalZonesCache = backedOff;
            return backedOff;
        } finally {
            externalZonesLock.unlock();
        }
    }

    private boolean isPointInsidePermissiveHubZone(
            Double lat,
            Double lon,
            Double alt,
            LocalZonesSnapshot snapshot,
            ZonedDateTime checkTime) {
        if (lat == null || lon == null || snapshot.hubZones().isEmpty()) {
            return false;
        }
        double effectiveAlt = alt != null ? alt : 0.0;
        List<CachedLocalZone> hubCandidates = snapshot.hubZoneGrid().queryPoint(lat, lon, CachedLocalZone::orderIndex);
        for (CachedLocalZone cz : hubCandidates) {
            if (checkTime != null && !isZoneEffective(cz, checkTime)) {
                continue;
            }
            Double floor = cz.effectiveFloor();
            Double ceiling = cz.effectiveCeiling();
            if (floor != null && effectiveAlt < floor) {
                continue;
            }
            if (ceiling != null && effectiveAlt > ceiling) {
                continue;
            }
            if (cz.bbox() != null && !SpatialCalculationService.isPointInBoundingBox(lat, lon, cz.bbox())) {
                continue;
            }
            boolean inside = cz.polygon() != null
                    ? SpatialCalculationService.isPointInPolygon(lat, lon, cz.polygon())
                    : isPointInPolygonCached(lat, lon, cz.vm().geometry(), cz.bbox());
            if (inside) {
                return true;
            }
        }
        return false;
    }

    private boolean isPointInsidePermissiveHubZoneInWindow(
            double lat,
            double lon,
            double alt,
            LocalZonesSnapshot snapshot,
            byte[] effectiveCache,
            ZonedDateTime windowStart,
            ZonedDateTime windowEnd) {
        if (snapshot.hubZones().isEmpty()) {
            return false;
        }
        List<CachedLocalZone> hubCandidates = snapshot.hubZoneGrid().queryPoint(lat, lon, CachedLocalZone::orderIndex);
        for (CachedLocalZone cz : hubCandidates) {
            if (cz.polygon() == null || !isZoneEffectiveInWindowCached(cz, effectiveCache, windowStart, windowEnd)) {
                continue;
            }
            Double floor = cz.effectiveFloor();
            Double ceiling = cz.effectiveCeiling();
            if ((floor != null && alt < floor) || (ceiling != null && alt > ceiling)) {
                continue;
            }
            if (SpatialCalculationService.isPointInPolygon(lat, lon, cz.polygon())) {
                return true;
            }
        }
        return false;
    }

    private boolean isPointInsidePermissiveHubZone(
            Double lat,
            Double lon,
            Double alt,
            List<CachedLocalZone> activeZones,
            ZonedDateTime checkTime) {
        if (lat == null || lon == null) {
            return false;
        }
        double effectiveAlt = alt != null ? alt : 0.0;
        for (CachedLocalZone cz : activeZones) {
            if (!cz.isHubZone()) {
                continue;
            }
            if (checkTime != null && !isZoneEffective(cz, checkTime)) {
                continue;
            }
            Double floor = cz.effectiveFloor();
            Double ceiling = cz.effectiveCeiling();
            if (floor != null && effectiveAlt < floor) {
                continue;
            }
            if (ceiling != null && effectiveAlt > ceiling) {
                continue;
            }
            if (cz.bbox() != null && !SpatialCalculationService.isPointInBoundingBox(lat, lon, cz.bbox())) {
                continue;
            }
            boolean inside = cz.polygon() != null
                    ? SpatialCalculationService.isPointInPolygon(lat, lon, cz.polygon())
                    : isPointInPolygonCached(lat, lon, cz.vm().geometry(), cz.bbox());
            if (inside) {
                return true;
            }
        }
        return false;
    }

    private boolean isNearGroundTerminalEndpoint(
            double lat,
            double lon,
            List<AirspaceCheckPointVm> rawPoints) {
        if (rawPoints == null || rawPoints.size() < 2) {
            return false;
        }
        AirspaceCheckPointVm start = rawPoints.getFirst();
        if (start != null && start.alt() != null && start.alt() <= 2.0
                && spatialCalculationService.calculateDistanceMeters(lat, lon, start.lat(), start.lon()) <= GROUND_TERMINAL_EXEMPT_RADIUS_M) {
            return true;
        }
        AirspaceCheckPointVm end = rawPoints.getLast();
        return end != null && end.alt() != null && end.alt() <= 2.0
                && spatialCalculationService.calculateDistanceMeters(lat, lon, end.lat(), end.lon()) <= GROUND_TERMINAL_EXEMPT_RADIUS_M;
    }

    private static AirspaceRestriction resolveEffectiveRestriction(AirspaceZone zone) {
        if (isRuleFlagTrue(zone.getRules(), "prohibited") || isRuleFlagTrue(zone.getRules(), "noFly")) {
            return AirspaceRestriction.PROHIBITED;
        }
        AirspaceRestriction explicit = zone.getRestriction();
        if (explicit == null && zone.getZoneType() != null) {
            explicit = zone.getZoneType().defaultRestriction();
        }
        if (explicit == null) {
            explicit = AirspaceRestriction.NO_RESTRICTION;
        }
        if ((isRuleFlagTrue(zone.getRules(), "authorizationRequired")
                || isRuleFlagTrue(zone.getRules(), "requiresAuthorization"))
                && explicit == AirspaceRestriction.NO_RESTRICTION) {
            return AirspaceRestriction.REQ_AUTHORISATION;
        }
        return explicit;
    }

    private static AirspaceReason resolveEffectiveReason(AirspaceZone zone) {
        if (zone.getReason() != null) {
            return zone.getReason();
        }
        return zone.getZoneType() != null ? zone.getZoneType().defaultReason() : AirspaceReason.OTHER;
    }

    private static VerticalReferenceType resolveVerticalReference(AirspaceZone zone) {
        return zone.getVerticalReference() != null ? zone.getVerticalReference() : VerticalReferenceType.AGL;
    }

    private static AirspaceRestriction mapExternalRestriction(String severity) {
        return "critical".equalsIgnoreCase(severity)
                ? AirspaceRestriction.PROHIBITED
                : AirspaceRestriction.REQ_AUTHORISATION;
    }

    boolean isZoneEffective(AirspaceZone zone, ZonedDateTime now) {
        return isZoneEffective(zone, parseSchedule(zone.getSchedule()), now);
    }

    private static boolean isZoneEffective(CachedLocalZone cz, ZonedDateTime now) {
        return isZoneEffective(cz.zone(), cz.parsedSchedule(), now);
    }

    private static boolean isZoneEffective(AirspaceZone zone, ParsedSchedule parsedSchedule, ZonedDateTime now) {
        if (zone.getEffectiveStart() != null && now.isBefore(zone.getEffectiveStart())) {
            return false;
        }
        if (zone.getEffectiveEnd() != null && now.isAfter(zone.getEffectiveEnd())) {
            return false;
        }
        return isWithinParsedSchedule(parsedSchedule, now);
    }

    boolean isZoneEffectiveInWindow(AirspaceZone zone, ZonedDateTime windowStart, ZonedDateTime windowEnd) {
        return isZoneEffectiveInWindow(zone, parseSchedule(zone.getSchedule()), windowStart, windowEnd);
    }

    private static boolean isZoneEffectiveInWindow(CachedLocalZone cz, ZonedDateTime windowStart, ZonedDateTime windowEnd) {
        return isZoneEffectiveInWindow(cz.zone(), cz.parsedSchedule(), windowStart, windowEnd);
    }

    private static boolean isZoneEffectiveInWindowCached(
            CachedLocalZone cz,
            byte[] effectiveCache,
            ZonedDateTime windowStart,
            ZonedDateTime windowEnd) {
        int idx = cz.orderIndex();
        byte cached = effectiveCache[idx];
        if (cached != 0) {
            return cached == 2;
        }
        boolean effective = isZoneEffectiveInWindow(cz, windowStart, windowEnd);
        effectiveCache[idx] = (byte) (effective ? 2 : 1);
        return effective;
    }

    private static boolean isZoneEffectiveInWindow(
            AirspaceZone zone,
            ParsedSchedule ps,
            ZonedDateTime windowStart,
            ZonedDateTime windowEnd) {
        if (windowStart == null && windowEnd == null) {
            return isZoneEffective(zone, ps, ZonedDateTime.now());
        }
        if (windowEnd == null) {
            return isZoneEffective(zone, ps, windowStart);
        }
        if (windowStart == null || !windowEnd.isAfter(windowStart)) {
            return isZoneEffective(zone, ps, windowEnd);
        }

        if (zone.getEffectiveStart() != null && !windowEnd.isAfter(zone.getEffectiveStart())) {
            return false;
        }
        if (zone.getEffectiveEnd() != null && !windowStart.isBefore(zone.getEffectiveEnd())) {
            return false;
        }
        if (ps == null || ps.empty()) {
            return true;
        }
        if (ps.disabled()) {
            return false;
        }

        ZonedDateTime overlapStart = (zone.getEffectiveStart() != null && zone.getEffectiveStart().isAfter(windowStart))
                ? zone.getEffectiveStart()
                : windowStart;
        ZonedDateTime overlapEnd = (zone.getEffectiveEnd() != null && zone.getEffectiveEnd().isBefore(windowEnd))
                ? zone.getEffectiveEnd()
                : windowEnd;
        if (!overlapStart.isBefore(overlapEnd)) {
            return isWithinParsedSchedule(ps, overlapStart);
        }

        return isScheduleEffectiveInWindow(ps, overlapStart, overlapEnd);
    }

    private static boolean isScheduleEffectiveInWindow(
            ParsedSchedule ps,
            ZonedDateTime overlapStart,
            ZonedDateTime overlapEnd) {
        if (ps.daysOfWeek() != null && ps.daysOfWeek().isEmpty()) {
            return false;
        }
        ZonedDateTime start = ps.zoneId() != null ? overlapStart.withZoneSameInstant(ps.zoneId()) : overlapStart;
        ZonedDateTime end = ps.zoneId() != null ? overlapEnd.withZoneSameInstant(ps.zoneId()) : overlapEnd;

        LocalDate firstDate = start.toLocalDate();
        LocalDate lastDate = end.toLocalDate();
        long spanDays = ChronoUnit.DAYS.between(firstDate, lastDate) + 1;
        if (spanDays <= 0) {
            return isWithinParsedSchedule(ps, start);
        }

        if (ps.startTime() == null || ps.endTime() == null) {
            if (ps.daysOfWeek() == null || spanDays >= 7) {
                return true;
            }
            for (int d = 0; d < spanDays; d++) {
                if (ps.daysOfWeek().contains(firstDate.plusDays(d).getDayOfWeek())) {
                    return true;
                }
            }
            return false;
        }

        // At most 8 iterations: covers all calendar days when spanDays <= 8, and covers 7 full interior days when spanDays >= 9
        int daysToCheck = (int) Math.min(8L, spanDays);
        boolean wrapsMidnight = ps.startTime().isAfter(ps.endTime());
        for (int d = 0; d < daysToCheck; d++) {
            LocalDate date = firstDate.plusDays(d);
            DayOfWeek dow = date.getDayOfWeek();
            LocalTime dayStart = d == 0 ? start.toLocalTime() : LocalTime.MIN;
            LocalTime dayEnd = date.equals(lastDate) ? end.toLocalTime() : LocalTime.MAX;
            if (!wrapsMidnight) {
                if (ps.daysOfWeek() != null && !ps.daysOfWeek().contains(dow)) {
                    continue;
                }
                if (!dayEnd.isBefore(ps.startTime()) && !dayStart.isAfter(ps.endTime())) {
                    return true;
                }
            } else {
                // Overnight window [startTime, 24:00) starts on scheduled day and spills into [00:00, endTime] next day
                boolean todayScheduled = ps.daysOfWeek() == null || ps.daysOfWeek().contains(dow);
                boolean prevDayScheduled = ps.daysOfWeek() == null || ps.daysOfWeek().contains(dow.minus(1));
                if ((todayScheduled && !dayEnd.isBefore(ps.startTime()))
                        || (prevDayScheduled && !dayStart.isAfter(ps.endTime()))) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean isWithinParsedSchedule(ParsedSchedule ps, ZonedDateTime now) {
        if (ps == null || ps.empty()) {
            return true;
        }
        if (ps.disabled()) {
            return false;
        }
        ZonedDateTime zonedNow = ps.zoneId() != null ? now.withZoneSameInstant(ps.zoneId()) : now;
        DayOfWeek dow = zonedNow.getDayOfWeek();
        if (ps.startTime() != null && ps.endTime() != null) {
            LocalTime currentTime = zonedNow.toLocalTime();
            if (!ps.startTime().isAfter(ps.endTime())) {
                if (ps.daysOfWeek() != null && !ps.daysOfWeek().contains(dow)) {
                    return false;
                }
                return !currentTime.isBefore(ps.startTime()) && !currentTime.isAfter(ps.endTime());
            }
            if (!currentTime.isBefore(ps.startTime())) {
                return ps.daysOfWeek() == null || ps.daysOfWeek().contains(dow);
            }
            if (!currentTime.isAfter(ps.endTime())) {
                return ps.daysOfWeek() == null || ps.daysOfWeek().contains(dow.minus(1));
            }
            return false;
        }
        return ps.daysOfWeek() == null || ps.daysOfWeek().contains(dow);
    }

    private static ParsedSchedule parseSchedule(Map<String, Object> schedule) {
        if (schedule == null || schedule.isEmpty()) {
            return ParsedSchedule.ALWAYS_ACTIVE;
        }
        if (Boolean.FALSE.equals(schedule.get("enabled")) || Boolean.FALSE.equals(schedule.get("active"))) {
            return ParsedSchedule.DISABLED;
        }
        ZoneId zoneId = null;
        Object tzObj = schedule.get("timezone");
        if (tzObj instanceof String tz && !tz.isBlank()) {
            try {
                zoneId = ZoneId.of(tz.trim());
            } catch (Exception ex) {
                log.warn("Invalid schedule timezone '{}', falling back to server timezone: {}", tz, ex.getMessage());
            }
        }
        EnumSet<DayOfWeek> daysOfWeek = null;
        Object daysObj = schedule.get("daysOfWeek");
        if (daysObj == null) {
            daysObj = schedule.get("days");
        }
        if (daysObj instanceof Collection<?> days && !days.isEmpty()) {
            daysOfWeek = EnumSet.noneOf(DayOfWeek.class);
            for (Object token : days) {
                addMatchedDays(token, daysOfWeek);
            }
        }
        LocalTime startTime = parseLocalTime(schedule.get("startTime"));
        LocalTime endTime = parseLocalTime(schedule.get("endTime"));
        return new ParsedSchedule(false, false, zoneId, daysOfWeek, startTime, endTime);
    }

    private static void addMatchedDays(Object token, EnumSet<DayOfWeek> target) {
        if (token instanceof Number num) {
            int n = num.intValue();
            if (n == 0 || n == 7) {
                target.add(DayOfWeek.SUNDAY);
            } else if (n >= 1 && n <= 6) {
                target.add(DayOfWeek.of(n));
            }
            return;
        }
        if (token instanceof String raw && !raw.isBlank()) {
            String s = raw.trim().toUpperCase(Locale.ROOT);
            if (s.length() < 3) {
                return;
            }
            for (DayOfWeek dow : DayOfWeek.values()) {
                if (dow.name().startsWith(s)) {
                    target.add(dow);
                }
            }
        }
    }

    private static LocalTime parseLocalTime(Object raw) {
        if (raw instanceof String s && !s.isBlank()) {
            try {
                return LocalTime.parse(s.trim());
            } catch (Exception ex) {
                log.warn("Invalid schedule time '{}', ignoring schedule time bound: {}", s, ex.getMessage());
            }
        }
        return null;
    }

    private static Double resolveEffectiveCeiling(AirspaceZone zone) {
        Double base = zone.getAltitudeCeiling();
        Double ruleMax = extractNumericRule(zone.getRules(), "maxAltitude", "maxAltitudeM");
        if (ruleMax == null) {
            return base;
        }
        return base == null ? ruleMax : Math.min(base, ruleMax);
    }

    private static Double resolveEffectiveFloor(AirspaceZone zone) {
        Double base = zone.getAltitudeFloor();
        Double ruleMin = extractNumericRule(zone.getRules(), "minAltitude", "minAltitudeM");
        if (ruleMin == null) {
            return base;
        }
        return base == null ? ruleMin : Math.max(base, ruleMin);
    }

    private static Double extractNumericRule(Map<String, Object> rules, String... keys) {
        if (rules == null || rules.isEmpty()) {
            return null;
        }
        for (String key : keys) {
            Object val = rules.get(key);
            if (val instanceof Number n) {
                return n.doubleValue();
            }
            if (val instanceof String s && !s.isBlank()) {
                try {
                    return Double.parseDouble(s.trim());
                } catch (NumberFormatException ignored) {
                }
            }
        }
        return null;
    }

    private static boolean isRuleFlagTrue(Map<String, Object> rules, String key) {
        if (rules == null || rules.isEmpty()) {
            return false;
        }
        Object val = rules.get(key);
        if (val instanceof Boolean b) {
            return b;
        }
        return val instanceof String s && "true".equalsIgnoreCase(s.trim());
    }

    @Override
    @Transactional(readOnly = true)
    public AirspaceZoneListVm getAllZones(
            String hubId,
            String zoneType,
            String status,
            String restriction,
            String reason,
            int limit,
            int offset
    ) {
        var spec = AirspaceZoneRepository.filterBy(hubId, zoneType, status, restriction, reason);

        if (limit <= 0) {
            List<AirspaceZone> all = airspaceZoneRepository.findAll(spec, Sort.by(Sort.Direction.DESC, "createdOn"));
            List<AirspaceZoneVm> items = airspaceZoneMapper.toVmList(all);
            return AirspaceZoneListVm.of(items, items.size());
        }

        int pageSize = limit;
        int pageNumber = Math.max(0, offset) / pageSize;
        Pageable pageable = PageRequest.of(pageNumber, pageSize, Sort.by(Sort.Direction.DESC, "createdOn"));

        Page<AirspaceZone> page = airspaceZoneRepository.findAll(spec, pageable);
        List<AirspaceZoneVm> items = airspaceZoneMapper.toVmList(page.getContent());

        return AirspaceZoneListVm.of(items, page.getTotalElements());
    }

    @Override
    @Transactional(readOnly = true)
    public AirspaceZoneVm getZoneById(String id) {
        AirspaceZone zone = airspaceZoneRepository.findById(id)
                .or(() -> airspaceZoneRepository.findByCode(id.trim().toUpperCase()))
                .orElseThrow(() -> new NotFoundException(MessageCode.AIRSPACE_ZONE_NOT_FOUND, "id", id));
        return airspaceZoneMapper.toVm(zone);
    }

    @Override
    public AirspaceZoneVm createZone(AirspaceZonePostVm postVm) {
        String trimmedName = postVm.name().trim();
        if (airspaceZoneRepository.existsByName(trimmedName)) {
            throw new DuplicatedException(MessageCode.AIRSPACE_ZONE_NAME_ALREADY_EXISTED, "name", trimmedName);
        }

        String code;
        if (postVm.code() != null && !postVm.code().isBlank()) {
            code = postVm.code().trim().toUpperCase();
            if (airspaceZoneRepository.existsByCode(code)) {
                throw new DuplicatedException(MessageCode.AIRSPACE_ZONE_CODE_ALREADY_EXISTED, "code", code);
            }
        } else {
            code = BusinessCodeGenerator.generateUnique(CodePatternRule.AIRSPACE_ZONE,
                    airspaceZoneRepository::existsByCode);
        }

        if (postVm.hubId() != null && !postVm.hubId().isBlank()) {
            if (!hubClientService.existsById(postVm.hubId().trim())) {
                throw new NotFoundException(MessageCode.HUB_NOT_FOUND, "id", postVm.hubId().trim());
            }
        }

        validateAltitudeBounds(postVm.altitudeFloor(), postVm.altitudeCeiling());
        validateEffectiveWindow(postVm.effectiveStart(), postVm.effectiveEnd());
        validateConditionExpression(postVm.conditionExpression());
        spatialCalculationService.validatePolygon(postVm.geometry());

        AirspaceZone saved;
        if (transactionTemplate != null) {
            saved = transactionTemplate.execute(status -> {
                AirspaceZone zone = airspaceZoneMapper.toEntity(postVm);
                prepareCreatedZone(zone, postVm, trimmedName, code);
                return airspaceZoneRepository.saveAndFlush(zone);
            });
        } else {
            AirspaceZone zone = airspaceZoneMapper.toEntity(postVm);
            prepareCreatedZone(zone, postVm, trimmedName, code);
            saved = airspaceZoneRepository.saveAndFlush(zone);
        }
        invalidateActiveZonesCache();
        log.info("Created new AirspaceZone with ID: {}, code: {} and name: {}", saved.getId(), saved.getCode(),
                saved.getName());
        return airspaceZoneMapper.toVm(saved);
    }

    @Override
    public AirspaceZoneVm updateZone(String id, AirspaceZonePutVm putVm) {
        AirspaceZone zone = airspaceZoneRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(MessageCode.AIRSPACE_ZONE_NOT_FOUND, "id", id));

        if (putVm.name() != null) {
            String trimmedName = putVm.name().trim();
            if (airspaceZoneRepository.existsByNameAndIdNot(trimmedName, id)) {
                throw new DuplicatedException(MessageCode.AIRSPACE_ZONE_NAME_ALREADY_EXISTED, "name", trimmedName);
            }
        }

        if (putVm.hubId() != null && !putVm.hubId().isBlank()) {
            if (!hubClientService.existsById(putVm.hubId().trim())) {
                throw new NotFoundException(MessageCode.HUB_NOT_FOUND, "id", putVm.hubId().trim());
            }
        }

        Double effectiveFloor = putVm.altitudeFloor() != null ? putVm.altitudeFloor() : zone.getAltitudeFloor();
        Double effectiveCeiling = putVm.altitudeCeiling() != null ? putVm.altitudeCeiling() : zone.getAltitudeCeiling();
        validateAltitudeBounds(effectiveFloor, effectiveCeiling);

        ZonedDateTime effectiveStart = putVm.effectiveStart() != null ? putVm.effectiveStart() : zone.getEffectiveStart();
        ZonedDateTime effectiveEnd = putVm.effectiveEnd() != null ? putVm.effectiveEnd() : zone.getEffectiveEnd();
        validateEffectiveWindow(effectiveStart, effectiveEnd);
        validateConditionExpression(putVm.conditionExpression());

        if (putVm.geometry() != null) {
            spatialCalculationService.validatePolygon(putVm.geometry());
        }

        AirspaceZone updated;
        if (transactionTemplate != null) {
            updated = transactionTemplate.execute(status -> {
                AirspaceZone managed = airspaceZoneRepository.findById(id)
                        .orElseThrow(() -> new NotFoundException(MessageCode.AIRSPACE_ZONE_NOT_FOUND, "id", id));
                AirspaceZoneType previousZoneType = managed.getZoneType();
                airspaceZoneMapper.updateEntityFromPutVm(putVm, managed);
                prepareUpdatedZone(managed, putVm, previousZoneType);
                return airspaceZoneRepository.saveAndFlush(managed);
            });
        } else {
            AirspaceZoneType previousZoneType = zone.getZoneType();
            airspaceZoneMapper.updateEntityFromPutVm(putVm, zone);
            prepareUpdatedZone(zone, putVm, previousZoneType);
            updated = airspaceZoneRepository.saveAndFlush(zone);
        }
        invalidateActiveZonesCache();
        log.info("Updated AirspaceZone with ID: {}", updated.getId());
        return airspaceZoneMapper.toVm(updated);
    }

    @Override
    @Transactional
    public void deleteZone(String id) {
        AirspaceZone zone = airspaceZoneRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(MessageCode.AIRSPACE_ZONE_NOT_FOUND, "id", id));
        zone.setStatus(AirspaceZoneStatus.INACTIVE);
        airspaceZoneRepository.save(zone);
        invalidateActiveZonesCache();
        log.info("Soft deleted (deactivated) AirspaceZone with ID: {}", id);
    }

    private void prepareCreatedZone(AirspaceZone zone, AirspaceZonePostVm postVm, String trimmedName, String code) {
        zone.setName(trimmedName);
        zone.setCode(code);
        if (zone.getHubId() != null && zone.getHubId().isBlank()) {
            zone.setHubId(null);
        }
        if (zone.getRestriction() == null) {
            zone.setRestriction(postVm.restriction() != null
                    ? postVm.restriction()
                    : resolveEffectiveRestriction(zone));
        }
        if (zone.getReason() == null) {
            zone.setReason(postVm.reason() != null
                    ? postVm.reason()
                    : resolveEffectiveReason(zone));
        }
        if (zone.getVerticalReference() == null) {
            zone.setVerticalReference(postVm.verticalReference() != null
                    ? postVm.verticalReference()
                    : VerticalReferenceType.AGL);
        }
    }

    private void prepareUpdatedZone(AirspaceZone target, AirspaceZonePutVm putVm, AirspaceZoneType previousZoneType) {
        if (putVm.name() != null) {
            target.setName(putVm.name().trim());
        }
        if (putVm.hubId() != null && putVm.hubId().isBlank()) {
            target.setHubId(null);
        }
        boolean zoneTypeChanged = putVm.zoneType() != null && previousZoneType != putVm.zoneType();
        if (putVm.restriction() == null && (target.getRestriction() == null || zoneTypeChanged) && target.getZoneType() != null) {
            target.setRestriction(target.getZoneType().defaultRestriction());
        }
        if (putVm.reason() == null && (target.getReason() == null || zoneTypeChanged) && target.getZoneType() != null) {
            target.setReason(target.getZoneType().defaultReason());
        }
        if (target.getVerticalReference() == null) {
            target.setVerticalReference(VerticalReferenceType.AGL);
        }
    }

    private void validateAltitudeBounds(Double floor, Double ceiling) {
        double effectiveFloor = floor != null ? floor : 0.0;
        double effectiveCeiling = ceiling != null ? ceiling : 120.0;
        if (effectiveFloor >= effectiveCeiling) {
            throw new BadRequestException(MessageCode.INVALID_AIRSPACE_BOUNDS);
        }
    }

    private void validateEffectiveWindow(ZonedDateTime start, ZonedDateTime end) {
        if (start != null && end != null && !start.isBefore(end)) {
            throw new BadRequestException(MessageCode.INVALID_EFFECTIVE_WINDOW);
        }
    }

    private void validateConditionExpression(String conditionExpression) {
        if (conditionExpression != null && conditionExpression.length() > MAX_CONDITION_EXPRESSION_LENGTH) {
            throw new BadRequestException("Condition expression must not exceed 10000 characters");
        }
    }
}
