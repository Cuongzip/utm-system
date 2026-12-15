package com.utm.intelligence.foresight.api.viewmodel;

public record ForesightAutoConfigVm(
        boolean enabled,
        int reactionTimeoutSec,
        int hardTcpaFloorSec
) {
}
