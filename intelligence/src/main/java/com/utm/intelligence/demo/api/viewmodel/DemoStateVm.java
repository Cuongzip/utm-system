package com.utm.intelligence.demo.api.viewmodel;

import java.util.List;

public record DemoStateVm(boolean active, List<String> flightIds) {
    public DemoStateVm(boolean active) {
        this(active, List.of());
    }
}
