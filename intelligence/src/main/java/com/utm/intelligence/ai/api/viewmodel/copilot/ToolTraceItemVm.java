package com.utm.intelligence.ai.api.viewmodel.copilot;

import java.util.Map;

public record ToolTraceItemVm(
        String tool,
        Map<String, Object> input,
        Object summary
) {
}
