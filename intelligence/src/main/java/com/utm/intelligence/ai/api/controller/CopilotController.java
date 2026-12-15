package com.utm.intelligence.ai.api.controller;

import com.utm.intelligence.ai.api.viewmodel.copilot.CopilotChatPostVm;
import com.utm.intelligence.ai.api.viewmodel.copilot.CopilotChatResponseVm;
import com.utm.intelligence.ai.application.CopilotService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/copilot")
@RequiredArgsConstructor
@Tag(name = "Operations Copilot", description = "Natural-language UTM assistant with live read tools and confirm-gated action proposals")
public class CopilotController {

    private final CopilotService copilotService;

    @PostMapping("/chat")
    @PreAuthorize("hasAnyRole('admin', 'atc', 'hub_operator', 'pilot')")
    @Operation(summary = "Operations Copilot NL chat over live UTM services")
    public ResponseEntity<CopilotChatResponseVm> chat(
            @Valid @RequestBody(required = false) CopilotChatPostVm postVm) {
        return ResponseEntity.ok(copilotService.chat(postVm));
    }
}
