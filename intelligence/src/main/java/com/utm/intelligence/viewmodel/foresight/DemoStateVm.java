package com.utm.intelligence.viewmodel.foresight;

import java.util.List;

public record DemoStateVm(boolean active, List<String> flightIds) {
    public DemoStateVm(boolean active) {
        this(active, List.of());
    }
}
