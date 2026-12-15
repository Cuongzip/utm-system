package com.utm.telemetrygw.connectivity.api.viewmodel.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;

@JsonIgnoreProperties(ignoreUnknown = true)
@Schema(description = "Brief summary of Drone details retrieved from Drone microservice")
public record DroneBriefVm(
        @Schema(description = "Drone UUID", example = "3fa85f64-5717-4562-b3fc-2c963f66afa6")
        String id,

        @Schema(description = "Aircraft registration number", example = "SX-UAS-001")
        String registrationNumber,

        @Schema(description = "Drone aircraft model", example = "DJI Matrice 350 RTK")
        String model,

        @Schema(description = "Manufacturer name", example = "DJI")
        String manufacturer,

        @Schema(description = "Operational status", example = "available")
        String status,

        @Schema(description = "Hardware serial number", example = "SN-M350-001")
        String serialNumber
) {
    public DroneBriefVm(String id, String registrationNumber, String model, String manufacturer, String status) {
        this(id, registrationNumber, model, manufacturer, status, null);
    }
}
