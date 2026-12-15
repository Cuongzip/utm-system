package com.utm.externalais.ai.api.viewmodel.copilot;

import java.util.List;

public record CopilotChatResponseVm(
        boolean enabled,
        String reply,
        List<ToolTraceItemVm> toolTrace,
        List<ProposedActionVm> proposedActions,
        String model
) {
}
