package com.utm.telemetrygw.telemetry.domain.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class OperatorLocation {

    private Double latitude;
    private Double longitude;
    private Double altitudeM;
    private OperatorLocationAltitudeType altitudeType;
}
