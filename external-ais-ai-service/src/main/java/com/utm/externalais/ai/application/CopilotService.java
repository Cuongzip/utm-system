package com.utm.externalais.ai.application;

import com.utm.externalais.ai.api.viewmodel.copilot.CopilotChatPostVm;
import com.utm.externalais.ai.api.viewmodel.copilot.CopilotChatResponseVm;
import com.utm.externalais.ai.application.CopilotToolRegistry.DispatchOutcome;
import org.springframework.stereotype.Service;

import java.util.Map;

@Service
public class CopilotService {

    private final CopilotChatUseCase copilotChatUseCase;
    private final CopilotToolRegistry toolRegistry;

    public CopilotService(
            CopilotChatUseCase copilotChatUseCase,
            CopilotToolRegistry toolRegistry) {
        this.copilotChatUseCase = copilotChatUseCase;
        this.toolRegistry = toolRegistry;
    }

    public CopilotChatResponseVm chat(CopilotChatPostVm request) {
        return copilotChatUseCase.chat(request);
    }

    public DispatchOutcome dispatchTool(String name, Map<String, Object> input) {
        return toolRegistry.dispatchTool(name, input);
    }
}
