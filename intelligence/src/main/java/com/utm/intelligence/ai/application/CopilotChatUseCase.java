package com.utm.intelligence.ai.application;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.utm.commonlibrary.ai.LlmReasoningClient;
import com.utm.commonlibrary.config.CommonJacksonConfig;
import com.utm.commonlibrary.utils.LocaleUtils;
import com.utm.intelligence.ai.api.viewmodel.copilot.ChatMessageVm;
import com.utm.intelligence.ai.api.viewmodel.copilot.CopilotChatPostVm;
import com.utm.intelligence.ai.api.viewmodel.copilot.CopilotChatResponseVm;
import com.utm.intelligence.ai.api.viewmodel.copilot.ProposedActionVm;
import com.utm.intelligence.ai.api.viewmodel.copilot.ToolTraceItemVm;
import com.utm.intelligence.ai.application.CopilotToolRegistry.DispatchOutcome;
import com.utm.intelligence.shared.application.AsyncContextSupport;
import com.utm.intelligence.shared.model.FlightClientVm;
import com.utm.intelligence.shared.model.HubClientVm;
import com.utm.intelligence.shared.port.IntelligenceInteropClientService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@Service
@Slf4j
public class CopilotChatUseCase {

    private static final String SYSTEM_PROMPT = "You are the Operations Copilot for DROPS-UTM Vietnam. "
            + "Answer the operator's questions about live flights, drones, hubs, fleet status, weather, ADS-B traffic, "
            + "NOTAMs, conflicts, and emergencies by calling the provided read tools. "
            + "Never invent identifiers. Reply in the same language the operator used (Vietnamese or English). "
            + "When the operator asks to authorize/abort a flight, resolve a conflict, or confirm an emergency, "
            + "gather evidence first and call the corresponding propose_* tool (which returns a confirm-gated UI proposal without executing).";

    private final IntelligenceInteropClientService interopClient;
    private final LlmReasoningClient llmReasoningClient;
    private final CopilotToolRegistry toolRegistry;
    private final CopilotSummaryFormatter summaryFormatter;

    public CopilotChatUseCase(
            IntelligenceInteropClientService interopClient,
            LlmReasoningClient llmReasoningClient,
            CopilotToolRegistry toolRegistry,
            CopilotSummaryFormatter summaryFormatter) {
        this.interopClient = interopClient;
        this.llmReasoningClient = llmReasoningClient;
        this.toolRegistry = toolRegistry;
        this.summaryFormatter = summaryFormatter;
    }

    public CopilotChatResponseVm chat(CopilotChatPostVm request) {
        List<ChatMessageVm> incoming = request != null && request.messages() != null ? request.messages() : List.of();
        boolean aiEnabled = llmReasoningClient != null && llmReasoningClient.isEnabled();
        boolean vi = LocaleUtils.isVietnamese();
        String modelName = llmReasoningClient != null ? llmReasoningClient.getDefaultModel() : "deterministic-copilot";

        if (incoming.isEmpty()) {
            return new CopilotChatResponseVm(
                    aiEnabled,
                    vi
                            ? "Xin chào! Hãy hỏi tôi về chuyến bay đang hoạt động, trạng thái đội bay, điều kiện thời tiết cất/hạ cánh tại Hub, lưu lượng ADS-B, xung đột không phận hoặc sự cố khẩn cấp."
                            : "Hello! Ask me about active flights, fleet status, hub weather go/no-go, ADS-B traffic, conflicts, or emergencies.",
                    List.of(),
                    List.of(),
                    modelName);
        }

        if (aiEnabled) {
            return runToolUseLoop(incoming, modelName)
                    .orElseGet(() -> runDeterministicToolAssistant(incoming, true, modelName));
        }
        return runDeterministicToolAssistant(incoming, false, modelName);
    }

    private Optional<CopilotChatResponseVm> runToolUseLoop(List<ChatMessageVm> incoming, String modelName) {
        boolean vi = LocaleUtils.isVietnamese();
        String systemPrompt = vi
                ? SYSTEM_PROMPT + " Operator UI language is Vietnamese (Tiếng Việt); reply in concise, professional aviation Vietnamese unless the operator explicitly writes in English."
                : SYSTEM_PROMPT;

        List<Map<String, Object>> conversation = new ArrayList<>();
        for (ChatMessageVm m : incoming) {
            String role = "assistant".equalsIgnoreCase(m.role()) ? "assistant" : "user";
            conversation.add(Map.of("role", role, "content", String.valueOf(m.content() != null ? m.content() : "")));
        }

        List<ToolTraceItemVm> toolTrace = new ArrayList<>();
        List<ProposedActionVm> proposedActions = new ArrayList<>();
        List<Map<String, Object>> tools = toolRegistry.buildToolDefinitions();

        for (int iter = 0; iter < 6; iter++) {
            JsonNode root = llmReasoningClient.sendMessagesWithTools(
                    systemPrompt, conversation, tools, 1500).orElse(null);
            if (root == null) {
                return Optional.empty();
            }
            JsonNode content = root.path("content");
            if (!content.isArray()) {
                return Optional.empty();
            }

            List<Map<String, Object>> assistantBlocks = new ArrayList<>();
            List<ToolUseCall> toolCalls = new ArrayList<>();
            StringBuilder textReply = new StringBuilder();

            for (JsonNode block : content) {
                String type = block.path("type").asText();
                if ("text".equals(type)) {
                    String txt = block.path("text").asText("");
                    if (!txt.isBlank()) {
                        if (!textReply.isEmpty()) {
                            textReply.append('\n');
                        }
                        textReply.append(txt);
                    }
                    assistantBlocks.add(Map.of("type", "text", "text", txt));
                } else if ("tool_use".equals(type)) {
                    String toolUseId = block.path("id").asText();
                    String name = block.path("name").asText();
                    Map<String, Object> input = block.has("input") && block.get("input").isObject()
                            ? CommonJacksonConfig.SHARED_MAPPER.convertValue(
                                    block.get("input"), new TypeReference<Map<String, Object>>() {})
                            : Map.of();
                    assistantBlocks.add(Map.of("type", "tool_use", "id", toolUseId, "name", name, "input", input));
                    toolCalls.add(new ToolUseCall(toolUseId, name, input));
                }
            }

            List<DispatchOutcome> outcomes = executeToolCalls(toolCalls);
            List<Map<String, Object>> toolResultBlocks = new ArrayList<>(toolCalls.size());
            for (int i = 0; i < toolCalls.size(); i++) {
                ToolUseCall call = toolCalls.get(i);
                DispatchOutcome outcome = outcomes.get(i);
                toolTrace.add(new ToolTraceItemVm(call.name(), call.input(), outcome.result()));
                if (outcome.proposal() != null) {
                    proposedActions.add(outcome.proposal());
                }
                String serializedResult = serializeToolResult(call.name(), outcome.result());
                toolResultBlocks.add(Map.of(
                        "type", "tool_result", "tool_use_id", call.id(), "content", serializedResult));
            }

            if (toolResultBlocks.isEmpty()) {
                return Optional.of(new CopilotChatResponseVm(
                        true, textReply.toString().trim(), toolTrace, proposedActions, modelName));
            }
            conversation.add(Map.of("role", "assistant", "content", assistantBlocks));
            conversation.add(Map.of("role", "user", "content", toolResultBlocks));
        }
        return Optional.empty();
    }

    private CopilotChatResponseVm runDeterministicToolAssistant(
            List<ChatMessageVm> incoming, boolean aiEnabled, String modelName) {
        String lastPrompt = String.valueOf(incoming.getLast().content());
        String lower = lastPrompt.toLowerCase(Locale.ROOT);

        List<ToolTraceItemVm> trace = new ArrayList<>();
        List<ProposedActionVm> proposals = new ArrayList<>();
        List<String> summaryParts = new ArrayList<>();

        if (lower.contains("fleet") || lower.contains("drone") || lower.contains("đội bay")) {
            addSimpleToolSummary("fleet_overview", Map.of(), summaryFormatter::formatFleetSummary, trace, summaryParts);
        }
        if (lower.contains("weather") || lower.contains("thời tiết") || lower.contains("wind") || lower.contains("go/no-go")) {
            appendWeatherSummary(lower, trace, summaryParts);
        }
        if (lower.contains("conflict") || lower.contains("xung đột")) {
            addSimpleToolSummary("active_conflicts", Map.of(), summaryFormatter::formatConflictsSummary, trace, summaryParts);
        }
        if (lower.contains("emergency") || lower.contains("incident") || lower.contains("khẩn cấp")) {
            addSimpleToolSummary("emergency_incidents", Map.of("activeOnly", true), summaryFormatter::formatEmergenciesSummary, trace, summaryParts);
        }
        if (lower.contains("traffic") || lower.contains("ads-b") || lower.contains("adsb")) {
            addSimpleToolSummary("live_traffic", Map.of(), summaryFormatter::formatTrafficSummary, trace, summaryParts);
        }
        if (lower.contains("notam")) {
            addSimpleToolSummary("get_notams", Map.of(), summaryFormatter::formatNotamSummary, trace, summaryParts);
        }
        appendFlightActionProposals(lower, trace, proposals, summaryParts);
        if (trace.isEmpty()) {
            addSimpleToolSummary("list_flights", Map.of(), summaryFormatter::formatFlightsSummary, trace, summaryParts);
        }
        return new CopilotChatResponseVm(aiEnabled, String.join("\n", summaryParts), trace, proposals, modelName);
    }

    private void addSimpleToolSummary(
            String name, Map<String, Object> in, java.util.function.Function<Object, String> formatter,
            List<ToolTraceItemVm> trace, List<String> summaryParts) {
        DispatchOutcome out = toolRegistry.dispatchTool(name, in);
        trace.add(new ToolTraceItemVm(name, in, out.result()));
        summaryParts.add(formatter.apply(out.result()));
    }

    private void appendWeatherSummary(String lower, List<ToolTraceItemVm> trace, List<String> summaryParts) {
        List<HubClientVm> hubs = interopClient.getAllHubs();
        List<HubClientVm> activeHubs = hubs.stream()
                .filter(h -> h.status() == null || !"inactive".equalsIgnoreCase(h.status().trim())).toList();
        List<HubClientVm> pool = activeHubs.isEmpty() ? hubs : activeHubs;
        if (pool.isEmpty()) {
            return;
        }
        HubClientVm target = pool.stream()
                .filter(h -> (h.code() != null && lower.contains(h.code().toLowerCase(Locale.ROOT)))
                        || (h.name() != null && lower.contains(h.name().toLowerCase(Locale.ROOT))))
                .findFirst().orElse(pool.getFirst());
        Map<String, Object> in = Map.of("hub", target.id());
        DispatchOutcome wxOut = toolRegistry.dispatchTool("weather_go_no_go", in, hubs);
        trace.add(new ToolTraceItemVm("weather_go_no_go", in, wxOut.result()));
        summaryParts.add(summaryFormatter.formatWeatherSummary(target.name(), wxOut.result()));
    }

    private void appendFlightActionProposals(
            String lower,
            List<ToolTraceItemVm> trace,
            List<ProposedActionVm> proposals,
            List<String> summaryParts) {
        boolean vi = LocaleUtils.isVietnamese();
        if (lower.contains("authorize") || lower.contains("cấp phép")) {
            proposeFlightAction(lower, "scheduled", "propose_authorize_flight",
                    vi ? "Được điều phái viên yêu cầu qua Copilot sau khi kiểm tra trạng thái trước chuyến bay."
                            : "Requested by operator via Copilot after pre-flight status check.",
                    vi ? "- Đề xuất thao tác: Cấp phép chuyến bay " : "- Proposed action: Authorize flight ",
                    vi ? " (xác nhận bên dưới)." : " (confirm below).",
                    trace, proposals, summaryParts);
        }
        if (lower.contains("abort") || lower.contains("hủy bay")) {
            proposeFlightAction(lower, "active", "propose_abort_flight",
                    vi ? "Điều phái viên yêu cầu hủy chuyến bay khẩn cấp qua Copilot."
                            : "Operator requested immediate flight abort via Copilot.",
                    vi ? "- Đề xuất thao tác: Hủy chuyến bay " : "- Proposed action: Abort flight ",
                    vi ? " (xác nhận bên dưới)." : " (confirm below).",
                    trace, proposals, summaryParts);
        }
    }

    private void proposeFlightAction(
            String lower, String status, String toolName, String rationale,
            String summaryPrefix, String summarySuffix,
            List<ToolTraceItemVm> trace, List<ProposedActionVm> proposals, List<String> summaryParts) {
        FlightClientVm target = summaryFormatter.findMatchingFlightInPrompt(
                lower, interopClient.getFlights(status, null));
        if (target == null) {
            return;
        }
        Map<String, Object> in = Map.of("flightId", target.id(), "rationale", rationale);
        DispatchOutcome prop = toolRegistry.dispatchTool(toolName, in);
        trace.add(new ToolTraceItemVm(toolName, in, prop.result()));
        if (prop.proposal() != null) {
            proposals.add(prop.proposal());
            summaryParts.add(summaryPrefix + target.flightNumber() + summarySuffix);
        }
    }

    private List<DispatchOutcome> executeToolCalls(List<ToolUseCall> toolCalls) {
        if (toolCalls.isEmpty()) {
            return List.of();
        }
        if (toolCalls.size() == 1) {
            ToolUseCall single = toolCalls.getFirst();
            return List.of(toolRegistry.dispatchTool(single.name(), single.input()));
        }
        SecurityContext callerContext = SecurityContextHolder.getContext();
        Locale callerLocale = LocaleUtils.currentLocale();
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            List<CompletableFuture<DispatchOutcome>> futures = toolCalls.stream()
                    .map(call -> CompletableFuture.supplyAsync(
                            AsyncContextSupport.withExecutionContext(callerContext, callerLocale,
                                    () -> toolRegistry.dispatchTool(call.name(), call.input())),
                            executor))
                    .toList();
            List<DispatchOutcome> results = new ArrayList<>(futures.size());
            for (CompletableFuture<DispatchOutcome> f : futures) {
                results.add(AsyncContextSupport.joinUnchecked(f));
            }
        return results;
        }
    }

    private String serializeToolResult(String toolName, Object result) {
        try {
            return CommonJacksonConfig.SHARED_MAPPER.writeValueAsString(result);
        } catch (Exception ex) {
            log.warn("Failed to serialize copilot tool '{}' result: {}", toolName, ex.getMessage());
            return String.valueOf(result);
        }
    }

    private record ToolUseCall(String id, String name, Map<String, Object> input) {
    }
}
