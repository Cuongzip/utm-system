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
import com.utm.airspace.service.client.WeatherAisClientService;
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
import org.springframework.transaction.support.TransactionTemplate;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

@Slf4j
@Service
public class AirspaceServiceImpl implements AirspaceService {

    private static final int MAX_CONDITION_EXPRESSION_LENGTH = 10_000;
    private static final int MAX_WINDOW_SCHEDULE_SAMPLES = 96;

    private final AirspaceZoneRepository airspaceZoneRepository;
    private final AirspaceZoneMapper airspaceZoneMapper;
    private final SpatialCalculationService spatialCalculationService;
    private final HubClientService hubClientService;
    private final WeatherAisClientService weatherAisClientService;
    private final TransactionTemplate transactionTemplate;

    @Autowired
    public AirspaceServiceImpl(
            AirspaceZoneRepository airspaceZoneRepository,
            AirspaceZoneMapper airspaceZoneMapper,
            SpatialCalculationService spatialCalculationService,
            HubClientService hubClientService,
            @Autowired(required = false) WeatherAisClientService weatherAisClientService,
            @Autowired(required = false) TransactionTemplate transactionTemplate) {
        this.airspaceZoneRepository = airspaceZoneRepository;
        this.airspaceZoneMapper = airspaceZoneMapper;
        this.spatialCalculationService = spatialCalculationService;
        this.hubClientService = hubClientService;
        this.weatherAisClientService = weatherAisClientService;
        this.transactionTemplate = transactionTemplate;
    }

    @Override
    public AirspaceCheckResultVm checkPoint(AirspaceCheckVm checkVm) {
        List<AirspaceZone> activeZones = new ArrayList<>(airspaceZoneRepository.findByStatus(AirspaceZoneStatus.ACTIVE));
        activeZones.sort(Comparator.comparingInt((AirspaceZone z) -> z.getPriority() != null ? z.getPriority() : 0).reversed());
        List<AirspaceZoneVm> activeZoneVms = airspaceZoneMapper.toVmList(activeZones);
        List<AirspaceViolationVm> violations = new ArrayList<>();
        boolean safe = true;

        ZonedDateTime checkTime = checkVm.checkTime() != null ? checkVm.checkTime() : ZonedDateTime.now();
        boolean insideActiveHubZone = isPointInsidePermissiveHubZone(
                checkVm.lat(), checkVm.lon(), checkVm.alt(), activeZones, activeZoneVms, checkTime);

        for (int i = 0; i < activeZones.size(); i++) {
            AirspaceZone zone = activeZones.get(i);
            if (!isZoneEffective(zone, checkTime)) {
                continue;
            }
            AirspaceZoneVm zoneVm = activeZoneVms.get(i);
            if (spatialCalculationService.isPointInPolygon(checkVm.lat(), checkVm.lon(), zoneVm.geometry())) {
                Optional<EvaluatedViolation> violationOpt = evaluateZonePoint(
                        zone, checkVm.alt(), insideActiveHubZone, false, false);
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
        }

        for (OpenaipAirspaceItemVm ext : fetchExternalAirspacesSafe()) {
            if (ext.geometry() == null || "OTHER".equalsIgnoreCase(ext.type())) {
                continue;
            }
            double alt = checkVm.alt() != null ? checkVm.alt() : 0.0;
            double floor = ext.lowerLimitM() != null ? ext.lowerLimitM() : 0.0;
            double ceiling = ext.upperLimitM() != null ? ext.upperLimitM() : 9999.0;
            if (alt < floor || alt > ceiling) {
                continue;
            }
            if (spatialCalculationService.isPointInPolygon(checkVm.lat(), checkVm.lon(), ext.geometry())) {
                String sev = ext.severity() != null ? ext.severity() : "warning";
                if ("critical".equalsIgnoreCase(sev) || "warning".equalsIgnoreCase(sev)) {
                    safe = false;
                }
                violations.add(new AirspaceViolationVm(
                        ext.id(),
                        ext.name(),
                        ext.type() != null ? ext.type().toLowerCase() : "restricted",
                        floor,
                        ceiling,
                        "openaip",
                        sev,
                        String.format("Point intersects openAIP %s airspace '%s'", ext.type(), ext.name()),
                        mapExternalRestriction(sev).getValue(),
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

        List<AirspaceZone> activeZones = new ArrayList<>(airspaceZoneRepository.findByStatus(AirspaceZoneStatus.ACTIVE));
        activeZones.sort(Comparator.comparingInt((AirspaceZone z) -> z.getPriority() != null ? z.getPriority() : 0).reversed());
        List<AirspaceZoneVm> activeZoneVms = airspaceZoneMapper.toVmList(activeZones);
        List<OpenaipAirspaceItemVm> externalZones = fetchExternalAirspacesSafe();
        List<AirspacePathConflictVm> violations = new ArrayList<>();
        Set<String> reportedSegmentZonePairs = new HashSet<>();

        List<AirspaceZone> effectiveZones = new ArrayList<>();
        List<AirspaceZoneVm> effectiveZoneVms = new ArrayList<>();
        for (int i = 0; i < activeZones.size(); i++) {
            AirspaceZone z = activeZones.get(i);
            if (isZoneEffectiveInWindow(z, checkPathVm.windowStart(), checkPathVm.windowEnd())) {
                effectiveZones.add(z);
                effectiveZoneVms.add(activeZoneVms.get(i));
            }
        }

        List<SpatialCalculationService.SampledPoint> sampledPoints = spatialCalculationService
                .samplePolyline(checkPathVm.points(), checkPathVm.spacingM());
        List<AirspaceCheckPointVm> terminalPoints = checkPathVm.points();

        for (SpatialCalculationService.SampledPoint pt : sampledPoints) {
            boolean insideActiveHubZone = isPointInsidePermissiveHubZone(
                    pt.lat(), pt.lon(), pt.alt(), effectiveZones, effectiveZoneVms, null);
            boolean nearGroundTerminal = isNearGroundTerminalEndpoint(pt.lat(), pt.lon(), terminalPoints);

            for (int i = 0; i < effectiveZones.size(); i++) {
                AirspaceZone zone = effectiveZones.get(i);
                if (reportedSegmentZonePairs.contains(pt.segmentIndex() + ":" + zone.getId())) {
                    continue;
                }
                AirspaceZoneVm zoneVm = effectiveZoneVms.get(i);
                if (spatialCalculationService.isPointInPolygon(pt.lat(), pt.lon(), zoneVm.geometry())) {
                    Optional<EvaluatedViolation> violationOpt = evaluateZonePoint(
                            zone, pt.alt(), insideActiveHubZone, nearGroundTerminal, true);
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

            for (OpenaipAirspaceItemVm ext : externalZones) {
                if (ext.geometry() == null || "OTHER".equalsIgnoreCase(ext.type())) {
                    continue;
                }
                String pairKey = pt.segmentIndex() + ":openaip:" + ext.id();
                if (reportedSegmentZonePairs.contains(pairKey)) {
                    continue;
                }
                double floor = ext.lowerLimitM() != null ? ext.lowerLimitM() : 0.0;
                double ceiling = ext.upperLimitM() != null ? ext.upperLimitM() : 9999.0;
                if (pt.alt() < floor || pt.alt() > ceiling) {
                    continue;
                }
                if (spatialCalculationService.isPointInPolygon(pt.lat(), pt.lon(), ext.geometry())) {
                    reportedSegmentZonePairs.add(pairKey);
                    String sev = ext.severity() != null ? ext.severity() : "warning";
                    violations.add(new AirspacePathConflictVm(
                            ext.id(),
                            ext.name(),
                            ext.type() != null ? ext.type().toLowerCase() : "restricted",
                            floor,
                            ceiling,
                            "openaip",
                            sev,
                            new AirspaceCheckPointVm(pt.lat(), pt.lon(), pt.alt()),
                            pt.segmentIndex(),
                            Math.round(pt.distanceFromStartM() * 100.0) / 100.0,
                            String.format("Trajectory intersects openAIP %s airspace '%s'", ext.type(), ext.name()),
                            mapExternalRestriction(sev).getValue(),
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

                for (int i = 0; i < effectiveZones.size(); i++) {
                    AirspaceZone zone = effectiveZones.get(i);
                    AirspaceRestriction restriction = resolveEffectiveRestriction(zone);
                    if (restriction == AirspaceRestriction.NO_RESTRICTION) {
                        continue;
                    }
                    if (reportedSegmentZonePairs.contains(seg + ":" + zone.getId())) {
                        continue;
                    }
                    Double effectiveFloor = resolveEffectiveFloor(zone);
                    Double effectiveCeiling = resolveEffectiveCeiling(zone);
                    boolean belowFloor = effectiveFloor != null && effectiveFloor > 0.0
                            && Math.max(p1.alt(), p2.alt()) < effectiveFloor;
                    boolean aboveCeiling = effectiveCeiling != null && effectiveCeiling > 0.0
                            && Math.min(p1.alt(), p2.alt()) > effectiveCeiling;
                    if (belowFloor || aboveCeiling) {
                        continue;
                    }
                    AirspaceZoneVm zoneVm = effectiveZoneVms.get(i);
                    if (spatialCalculationService.doesSegmentIntersectPolygon(
                            p1.lat(), p1.lon(), p2.lat(), p2.lon(), zoneVm.geometry())) {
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
                                resolveEffectiveReason(zone).getValue(),
                                resolveVerticalReference(zone).getValue()));
                    }
                }
                cumulativeDistance += segLen;
            }
        }

        boolean safe = violations.stream()
                .noneMatch(v -> "critical".equalsIgnoreCase(v.severity()) || "warning".equalsIgnoreCase(v.severity()));
        return new AirspaceCheckPathResultVm(safe, violations);
    }

    private Optional<EvaluatedViolation> evaluateZonePoint(
            AirspaceZone zone,
            Double alt,
            boolean insideActiveHubZone,
            boolean nearGroundTerminal,
            boolean pathMode
    ) {
        AirspaceRestriction restriction = resolveEffectiveRestriction(zone);
        AirspaceReason zoneReason = resolveEffectiveReason(zone);
        VerticalReferenceType verticalRef = resolveVerticalReference(zone);
        Double effectiveFloor = resolveEffectiveFloor(zone);
        Double effectiveCeiling = resolveEffectiveCeiling(zone);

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

    private List<OpenaipAirspaceItemVm> fetchExternalAirspacesSafe() {
        if (weatherAisClientService == null) {
            return List.of();
        }
        List<OpenaipAirspaceItemVm> list = weatherAisClientService.getOpenaipAirspaces();
        return list != null ? list : List.of();
    }

    private boolean isPointInsidePermissiveHubZone(
            Double lat,
            Double lon,
            Double alt,
            List<AirspaceZone> activeZones,
            List<AirspaceZoneVm> activeZoneVms,
            ZonedDateTime checkTime) {
        if (lat == null || lon == null) {
            return false;
        }
        double effectiveAlt = alt != null ? alt : 0.0;
        for (int i = 0; i < activeZones.size(); i++) {
            AirspaceZone zone = activeZones.get(i);
            if (zone.getZoneType() != AirspaceZoneType.HUB_ZONE) {
                continue;
            }
            if (checkTime != null && !isZoneEffective(zone, checkTime)) {
                continue;
            }
            Double floor = resolveEffectiveFloor(zone);
            Double ceiling = resolveEffectiveCeiling(zone);
            if (floor != null && effectiveAlt < floor) {
                continue;
            }
            if (ceiling != null && effectiveAlt > ceiling) {
                continue;
            }
            if (spatialCalculationService.isPointInPolygon(lat, lon, activeZoneVms.get(i).geometry())) {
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
                && spatialCalculationService.calculateDistanceMeters(lat, lon, start.lat(), start.lon()) <= 120.0) {
            return true;
        }
        AirspaceCheckPointVm end = rawPoints.getLast();
        return end != null && end.alt() != null && end.alt() <= 2.0
                && spatialCalculationService.calculateDistanceMeters(lat, lon, end.lat(), end.lon()) <= 120.0;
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
        if (zone.getEffectiveStart() != null && now.isBefore(zone.getEffectiveStart())) {
            return false;
        }
        if (zone.getEffectiveEnd() != null && now.isAfter(zone.getEffectiveEnd())) {
            return false;
        }
        return isWithinSchedule(zone.getSchedule(), now);
    }

    boolean isZoneEffectiveInWindow(AirspaceZone zone, ZonedDateTime windowStart, ZonedDateTime windowEnd) {
        if (windowStart == null && windowEnd == null) {
            return isZoneEffective(zone, ZonedDateTime.now());
        }
        if (windowEnd == null) {
            return isZoneEffective(zone, windowStart);
        }
        if (windowStart == null || !windowEnd.isAfter(windowStart)) {
            return isZoneEffective(zone, windowEnd);
        }

        if (zone.getEffectiveStart() != null && !windowEnd.isAfter(zone.getEffectiveStart())) {
            return false;
        }
        if (zone.getEffectiveEnd() != null && !windowStart.isBefore(zone.getEffectiveEnd())) {
            return false;
        }

        Map<String, Object> schedule = zone.getSchedule();
        if (schedule == null || schedule.isEmpty()) {
            return true;
        }

        ZonedDateTime overlapStart = (zone.getEffectiveStart() != null && zone.getEffectiveStart().isAfter(windowStart))
                ? zone.getEffectiveStart()
                : windowStart;
        ZonedDateTime overlapEnd = (zone.getEffectiveEnd() != null && zone.getEffectiveEnd().isBefore(windowEnd))
                ? zone.getEffectiveEnd()
                : windowEnd;
        if (!overlapStart.isBefore(overlapEnd)) {
            return isWithinSchedule(schedule, overlapStart);
        }

        long totalMinutes = Math.max(1L, Duration.between(overlapStart, overlapEnd).toMinutes());
        long stepMinutes = Math.max(15L, (totalMinutes + MAX_WINDOW_SCHEDULE_SAMPLES - 1) / MAX_WINDOW_SCHEDULE_SAMPLES);
        for (ZonedDateTime probe = overlapStart; !probe.isAfter(overlapEnd); probe = probe.plusMinutes(stepMinutes)) {
            if (isWithinSchedule(schedule, probe)) {
                return true;
            }
        }
        return isWithinSchedule(schedule, overlapEnd);
    }

    private static boolean isWithinSchedule(Map<String, Object> schedule, ZonedDateTime now) {
        if (schedule == null || schedule.isEmpty()) {
            return true;
        }
        if (Boolean.FALSE.equals(schedule.get("enabled")) || Boolean.FALSE.equals(schedule.get("active"))) {
            return false;
        }
        ZonedDateTime zonedNow = now;
        Object tzObj = schedule.get("timezone");
        if (tzObj instanceof String tz && !tz.isBlank()) {
            try {
                zonedNow = now.withZoneSameInstant(ZoneId.of(tz.trim()));
            } catch (Exception ex) {
                log.warn("Invalid schedule timezone '{}', falling back to server timezone: {}", tz, ex.getMessage());
            }
        }

        Object daysObj = schedule.get("daysOfWeek");
        if (daysObj == null) {
            daysObj = schedule.get("days");
        }
        if (daysObj instanceof Collection<?> days && !days.isEmpty()) {
            DayOfWeek today = zonedNow.getDayOfWeek();
            boolean dayMatched = false;
            for (Object d : days) {
                if (matchesDay(d, today)) {
                    dayMatched = true;
                    break;
                }
            }
            if (!dayMatched) {
                return false;
            }
        }

        LocalTime startTime = parseLocalTime(schedule.get("startTime"));
        LocalTime endTime = parseLocalTime(schedule.get("endTime"));
        if (startTime != null && endTime != null) {
            LocalTime currentTime = zonedNow.toLocalTime();
            if (!startTime.isAfter(endTime)) {
                return !currentTime.isBefore(startTime) && !currentTime.isAfter(endTime);
            }
            return !currentTime.isBefore(startTime) || !currentTime.isAfter(endTime);
        }
        return true;
    }

    private static boolean matchesDay(Object token, DayOfWeek today) {
        if (token instanceof Number num) {
            int n = num.intValue();
            int isoDay = today.getValue();
            int jsDay = isoDay % 7;
            return n == isoDay || n == jsDay;
        }
        if (token instanceof String raw && !raw.isBlank()) {
            String s = raw.trim().toUpperCase(Locale.ROOT);
            String full = today.name();
            return s.equals(full) || full.startsWith(s);
        }
        return false;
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
