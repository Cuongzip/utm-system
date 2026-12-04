package com.utm.intelligence.viewmodel.copilot;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public record CopilotChatPostVm(
        List<ChatMessageVm> messages
) {
}
