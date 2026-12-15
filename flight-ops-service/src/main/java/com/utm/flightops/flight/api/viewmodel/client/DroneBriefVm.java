package com.utm.flightops.flight.api.viewmodel.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;

@JsonIgnoreProperties(ignoreUnknown = true)
@Schema(description = "Brief profile of Drone retrieved from Drone service")
public record DroneBriefVm(
        @Schema(description = "Unique UUID identifier of the drone")
        String id,

        @Schema(description = "Aircraft registration number / callsign")
        String registrationNumber,

        @Schema(description = "Current operational status (available, in_flight, etc.)")
        String status,

        @Schema(description = "Rated battery capacity in Watt-hours (Wh)")
        Double batteryCapacityWh,

        @Schema(description = "Maximum payload capacity in kilograms (kg)")
        Double maxPayload,

        @Schema(description = "Hover power consumption in Watts (W)")
        Double hoverPowerW,

        @Schema(description = "Cruise power consumption in Watts (W)")
        Double cruisePowerW,

        @Schema(description = "Nominal cruise speed in m/s")
        Double cruiseSpeedMs,

        @Schema(description = "Current battery health percentage (%)")
        Double batteryHealthPct,

        @Schema(description = "Maximum wind resistance tolerance in m/s")
        Double windToleranceMs,

        @Schema(description = "Maximum flight duration in minutes")
        Double maxFlightTimeMin,

        @Schema(description = "Home hub UUID identifier")
        String homeHubId,

        @Schema(description = "Current parked hub UUID identifier")
        String currentHubId,

        @Schema(description = "Current battery state of charge (%)")
        Double currentBatteryPct,

        @Schema(description = "Maximum range on single charge in meters")
        Double maxRangeM,

        @Schema(description = "Hardware serial number (ANSI/CTA-2063-A)")
        String serialNumber,

        @Schema(description = "Maximum flight speed in m/s")
        Double maxSpeed,

        @Schema(description = "Maximum certified altitude in meters")
        Double maxAltitude,

        @Schema(description = "Estimated or declared MTOW in kilograms")
        Double mtowKg,

        @Schema(description = "ANSI/CTA-2063-A compliant physical serial number")
        String cta2063SerialNumber
) {
    public DroneBriefVm(
            String id,
            String registrationNumber,
            String status,
            Double batteryCapacityWh,
            Double maxPayload,
            Double hoverPowerW,
            Double cruisePowerW,
            Double cruiseSpeedMs,
            Double batteryHealthPct,
            Double windToleranceMs,
            Double maxFlightTimeMin,
            String homeHubId,
            String currentHubId,
            Double currentBatteryPct,
            Double maxRangeM
    ) {
        this(id, registrationNumber, status, batteryCapacityWh, maxPayload, hoverPowerW, cruisePowerW,
                cruiseSpeedMs, batteryHealthPct, windToleranceMs, maxFlightTimeMin, homeHubId, currentHubId,
                currentBatteryPct, maxRangeM, null, null, null, null, null);
    }

    public DroneBriefVm(
            String id,
            String registrationNumber,
            String status,
            Double batteryCapacityWh,
            Double maxPayload,
            Double hoverPowerW,
            Double cruisePowerW,
            Double cruiseSpeedMs,
            Double batteryHealthPct,
            Double windToleranceMs,
            Double maxFlightTimeMin,
            String homeHubId,
            String currentHubId,
            Double currentBatteryPct,
            Double maxRangeM,
            String serialNumber,
            Double maxSpeed,
            Double maxAltitude,
            Double mtowKg
    ) {
        this(id, registrationNumber, status, batteryCapacityWh, maxPayload, hoverPowerW, cruisePowerW,
                cruiseSpeedMs, batteryHealthPct, windToleranceMs, maxFlightTimeMin, homeHubId, currentHubId,
                currentBatteryPct, maxRangeM, serialNumber, maxSpeed, maxAltitude, mtowKg, null);
    }

    public DroneBriefVm(
            String id,
            String registrationNumber,
            String status,
            Double batteryCapacityWh,
            Double maxPayload,
            Double hoverPowerW,
            Double cruisePowerW,
            Double cruiseSpeedMs,
            Double batteryHealthPct,
            Double windToleranceMs,
            Double maxFlightTimeMin
    ) {
        this(id, registrationNumber, status, batteryCapacityWh, maxPayload, hoverPowerW, cruisePowerW,
                cruiseSpeedMs, batteryHealthPct, windToleranceMs, maxFlightTimeMin,
                null, null, null, null, null, null, null, null, null);
    }
}

