package com.utm.safety.emergency.infrastructure.mapper;

import com.utm.safety.emergency.infrastructure.persistence.entity.BlackboxEntry;
import com.utm.safety.emergency.infrastructure.persistence.entity.EmergencyIncident;
import com.utm.safety.emergency.domain.model.EmergencyType;
import com.utm.safety.emergency.domain.model.ResponseAction;
import com.utm.safety.emergency.api.viewmodel.blackbox.BlackboxEntryPostVm;
import com.utm.safety.emergency.api.viewmodel.blackbox.BlackboxEntryVm;
import com.utm.safety.emergency.api.viewmodel.client.TelemetryStreamVm;
import org.mapstruct.Builder;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingConstants;
import org.mapstruct.Named;
import org.mapstruct.ReportingPolicy;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;

@Mapper(
        componentModel = MappingConstants.ComponentModel.SPRING,
        builder = @Builder(disableBuilder = true),
        unmappedTargetPolicy = ReportingPolicy.IGNORE
)
public interface BlackboxEntryMapper {

    @Mapping(target = "isEmergencyRecording", source = "emergencyRecording")
    BlackboxEntryVm toVm(BlackboxEntry entity);

    List<BlackboxEntryVm> toVmList(List<BlackboxEntry> entities);

    @Mapping(target = "id", ignore = true)
    @Mapping(target = "flightId", source = "flightId", qualifiedByName = "blackboxBlankToNull")
    @Mapping(target = "incidentId", source = "incidentId", qualifiedByName = "blackboxBlankToNull")
    @Mapping(target = "emergencyActive", source = "emergencyActive", defaultValue = "false")
    @Mapping(target = "emergencyRecording", source = "isEmergencyRecording", defaultValue = "false")
    @Mapping(target = "createdOn", ignore = true)
    @Mapping(target = "createdBy", ignore = true)
    @Mapping(target = "lastModifiedOn", ignore = true)
    @Mapping(target = "lastModifiedBy", ignore = true)
    BlackboxEntry toEntity(BlackboxEntryPostVm postVm);

    default BlackboxEntry toEmergencyEntity(EmergencyIncident incident, ResponseAction action) {
        return toEmergencyEntity(incident, action, null);
    }

    default BlackboxEntry toEmergencyEntity(
            EmergencyIncident incident,
            ResponseAction action,
            TelemetryStreamVm telemetry
    ) {
        String resolvedFlightId = blankToNull(incident.getFlightId());
        if (resolvedFlightId == null && telemetry != null) {
            resolvedFlightId = blankToNull(telemetry.flightId());
        }

        double lat = telemetry != null && telemetry.latitude() != null
                ? telemetry.latitude()
                : (incident.getLatitude() != null ? incident.getLatitude() : 0.0);
        double lon = telemetry != null && telemetry.longitude() != null
                ? telemetry.longitude()
                : (incident.getLongitude() != null ? incident.getLongitude() : 0.0);
        double alt = telemetry != null && telemetry.altitude() != null
                ? telemetry.altitude()
                : (incident.getAltitude() != null ? incident.getAltitude() : 0.0);
        double speed = telemetry != null && telemetry.speed() != null ? telemetry.speed() : 0.0;
        double heading = telemetry != null && telemetry.heading() != null ? telemetry.heading() : 0.0;
        double battery = telemetry != null && telemetry.batteryPercentage() != null
                ? telemetry.batteryPercentage()
                : extractBattery(incident.getDetectionData());
        double signal = incident.getEmergencyType() == EmergencyType.SIGNAL_LOST
                ? 0.0
                : (incident.getEmergencyType() == EmergencyType.SIGNAL_WEAK ? 35.0 : 100.0);

        BlackboxEntry entry = new BlackboxEntry();
        entry.setDroneId(incident.getDroneId());
        entry.setFlightId(resolvedFlightId);
        entry.setIncidentId(incident.getId());
        entry.setTimestamp(telemetry != null && telemetry.timestamp() != null
                ? telemetry.timestamp()
                : ZonedDateTime.now());
        entry.setLatitude(lat);
        entry.setLongitude(lon);
        entry.setAltitudeMsl(alt);
        entry.setGroundSpeed(speed);
        entry.setHeading(heading);
        entry.setBatteryLevel(battery);
        entry.setSignalStrength(signal);
        entry.setCommandExecuted(action != null ? action.name() : null);
        entry.setEmergencyActive(true);
        entry.setEmergencyType(incident.getEmergencyType());
        entry.setEmergencySeverity(incident.getSeverity());
        entry.setEmergencyRecording(true);
        return entry;
    }

    default BlackboxEntry toBackfillEntity(
            EmergencyIncident incident,
            TelemetryStreamVm sample,
            ResponseAction commandAction
    ) {
        String resolvedFlightId = blankToNull(incident.getFlightId());
        if (resolvedFlightId == null && sample != null) {
            resolvedFlightId = blankToNull(sample.flightId());
        }
        String resolvedDroneId = incident.getDroneId() != null && !incident.getDroneId().isBlank()
                ? incident.getDroneId()
                : (sample != null ? sample.droneId() : null);

        ZonedDateTime ts = sample != null && sample.timestamp() != null
                ? sample.timestamp()
                : (incident.getDetectedAt() != null ? incident.getDetectedAt() : ZonedDateTime.now());
        boolean isEmergencyMomentOrAfter = incident.getDetectedAt() == null
                || !ts.isBefore(incident.getDetectedAt().minusSeconds(1));

        double lat = sample != null && sample.latitude() != null
                ? sample.latitude()
                : (incident.getLatitude() != null ? incident.getLatitude() : 0.0);
        double lon = sample != null && sample.longitude() != null
                ? sample.longitude()
                : (incident.getLongitude() != null ? incident.getLongitude() : 0.0);
        double alt = sample != null && sample.altitude() != null
                ? sample.altitude()
                : (incident.getAltitude() != null ? incident.getAltitude() : 0.0);
        double speed = sample != null && sample.speed() != null ? sample.speed() : 0.0;
        double heading = sample != null && sample.heading() != null ? sample.heading() : 0.0;
        double battery = sample != null && sample.batteryPercentage() != null
                ? sample.batteryPercentage()
                : extractBattery(incident.getDetectionData());
        double signal = resolveSignalStrength(incident, sample, isEmergencyMomentOrAfter);

        BlackboxEntry entry = new BlackboxEntry();
        entry.setDroneId(resolvedDroneId);
        entry.setFlightId(resolvedFlightId);
        entry.setIncidentId(incident.getId());
        entry.setTimestamp(ts);
        entry.setLatitude(lat);
        entry.setLongitude(lon);
        entry.setAltitudeMsl(alt);
        entry.setGroundSpeed(speed);
        entry.setHeading(heading);
        entry.setBatteryLevel(battery);
        entry.setSignalStrength(signal);
        entry.setCommandExecuted(commandAction != null ? commandAction.name() : null);
        entry.setEmergencyActive(isEmergencyMomentOrAfter);
        entry.setEmergencyType(isEmergencyMomentOrAfter ? incident.getEmergencyType() : null);
        entry.setEmergencySeverity(isEmergencyMomentOrAfter ? incident.getSeverity() : null);
        entry.setEmergencyRecording(true);
        return entry;
    }

    default BlackboxEntryVm toBackfillVm(EmergencyIncident incident, TelemetryStreamVm sample) {
        BlackboxEntry entity = toBackfillEntity(incident, sample, null);
        long epochMs = entity.getTimestamp() != null ? entity.getTimestamp().toInstant().toEpochMilli() : 0L;
        String syntheticId = "bb-tel-" + (incident.getId() != null ? incident.getId() : "inc") + "-" + epochMs;
        return new BlackboxEntryVm(
                syntheticId,
                entity.getFlightId(),
                entity.getDroneId(),
                entity.getIncidentId(),
                entity.getTimestamp(),
                entity.getLatitude(),
                entity.getLongitude(),
                entity.getAltitudeMsl(),
                entity.getGroundSpeed(),
                entity.getHeading(),
                entity.getBatteryLevel(),
                entity.getSignalStrength(),
                entity.getCommandExecuted(),
                entity.isEmergencyActive(),
                entity.getEmergencyType(),
                entity.getEmergencySeverity(),
                entity.isEmergencyRecording(),
                entity.getTimestamp()
        );
    }

    private static double resolveSignalStrength(
            EmergencyIncident incident,
            TelemetryStreamVm sample,
            boolean isEmergencyMomentOrAfter
    ) {
        if (sample != null && sample.signalStrength() != null) {
            return sample.signalStrength();
        }
        if (isEmergencyMomentOrAfter) {
            if (incident.getEmergencyType() == EmergencyType.SIGNAL_LOST) {
                return 0.0;
            }
            if (incident.getEmergencyType() == EmergencyType.SIGNAL_WEAK) {
                return 35.0;
            }
        }
        return 100.0;
    }

    @Named("blackboxBlankToNull")
    default String blankToNull(String value) {
        return (value == null || value.isBlank()) ? null : value.trim();
    }

    private static double extractBattery(Map<String, Object> detectionData) {
        if (detectionData == null) {
            return 0.0;
        }
        for (String key : List.of("batteryPercentage", "batteryPercent", "batteryLevel", "batteryPct")) {
            Object val = detectionData.get(key);
            if (val instanceof Number n) {
                return n.doubleValue();
            }
            if (val instanceof String s) {
                try {
                    return Double.parseDouble(s.trim());
                } catch (NumberFormatException ignored) {
                }
            }
        }
        return 0.0;
    }
}
