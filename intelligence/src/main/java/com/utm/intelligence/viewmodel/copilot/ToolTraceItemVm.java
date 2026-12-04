package com.utm.intelligence.viewmodel.copilot;

import java.util.Map;

public record ToolTraceItemVm(
        String tool,
        Map<String, Object> input,
        Object summary
) {
}
