package com.utm.intelligence.viewmodel.foresight;

import java.util.List;

public record ForesightFrameVm(
        int tOffsetSec,
        List<ForesightFrameObjectVm> objects
) {
}
