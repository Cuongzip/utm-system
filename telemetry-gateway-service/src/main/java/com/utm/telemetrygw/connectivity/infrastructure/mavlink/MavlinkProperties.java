package com.utm.telemetrygw.connectivity.infrastructure.mavlink;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Data
@ConfigurationProperties(prefix = "utm.mavlink")
public class MavlinkProperties {

    private boolean enabled = true;
    private int udpPort = 14540;
    private int gcsSystemId = 255;
    private int gcsComponentId = 190;
    private int peerTimeoutSeconds = 15;
    private long telemetryMinIntervalMs = 500L;
    private boolean autoUploadMission = true;
}
