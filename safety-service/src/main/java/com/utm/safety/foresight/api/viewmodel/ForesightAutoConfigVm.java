package com.utm.safety.foresight.api.viewmodel;

public record ForesightAutoConfigVm(
        boolean enabled,
        int reactionTimeoutSec,
        int hardTcpaFloorSec
) {
}
