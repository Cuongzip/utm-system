package com.utm.intelligence.viewmodel.foresight;

public record ForesightAutoConfigVm(
        boolean enabled,
        int reactionTimeoutSec,
        int hardTcpaFloorSec
) {
}
