package com.utm.intelligence.ai.api.viewmodel.copilot;

import java.util.Map;

public record ProposedActionVm(
        String kind,
        String label,
        String method,
        String path,
        Map<String, Object> body,
        String rationale
) {
}
