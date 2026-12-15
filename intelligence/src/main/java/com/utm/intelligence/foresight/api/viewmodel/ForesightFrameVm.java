package com.utm.intelligence.foresight.api.viewmodel;

import java.util.List;

public record ForesightFrameVm(
        int tOffsetSec,
        List<ForesightFrameObjectVm> objects
) {
}
