package com.utm.simulation.simulation.infrastructure.mapper;

import com.utm.simulation.simulation.api.viewmodel.client.TelemetryPushVm;
import com.utm.simulation.simulation.api.viewmodel.client.WaypointVm;
import com.utm.simulation.simulation.domain.model.SimulationWaypoint;
import com.utm.simulation.simulation.domain.model.TelemetryFrame;

import java.util.List;

public final class SimulationModelConverter {

    private SimulationModelConverter() {
    }

    public static SimulationWaypoint toDomainWaypoint(WaypointVm vm) {
        return new SimulationWaypoint(
                vm.lat(),
                vm.lon(),
                vm.alt() != null ? vm.alt() : 0.0,
                vm.speed(),
                vm.hoverDurationSec(),
                vm.headingAtWaypoint());
    }

    public static List<SimulationWaypoint> toDomainWaypoints(List<WaypointVm> vms) {
        if (vms == null || vms.isEmpty()) {
            return List.of();
        }
        return vms.stream().map(SimulationModelConverter::toDomainWaypoint).toList();
    }

    public static WaypointVm toWaypointVm(SimulationWaypoint wp) {
        return new WaypointVm(
                wp.lat(),
                wp.lon(),
                wp.alt(),
                wp.speed(),
                wp.hoverDurationSec(),
                wp.headingAtWaypoint());
    }

    public static List<WaypointVm> toWaypointVms(List<SimulationWaypoint> waypoints) {
        if (waypoints == null || waypoints.isEmpty()) {
            return List.of();
        }
        return waypoints.stream().map(SimulationModelConverter::toWaypointVm).toList();
    }

    public static TelemetryPushVm toTelemetryPushVm(TelemetryFrame frame) {
        if (frame == null) {
            return null;
        }
        return new TelemetryPushVm(
                frame.droneId(),
                frame.flightId(),
                frame.latitude(),
                frame.longitude(),
                frame.altitude(),
                frame.speed(),
                frame.heading(),
                frame.pitch(),
                frame.roll(),
                frame.yaw(),
                frame.batteryPercentage(),
                frame.recordedAt(),
                frame.verticalSpeed(),
                frame.signalStrength(),
                frame.gpsHdop(),
                frame.gpsSatellites(),
                frame.flightMode(),
                frame.source(),
                frame.altitudeAgl(),
                frame.batteryVoltage(),
                frame.batteryTemperature(),
                frame.batteryDischargeRate(),
                frame.operationalStatus(),
                frame.horizontalAccuracy(),
                frame.verticalAccuracy());
    }
}
