package com.utm.intelligence.foresight.infrastructure.benchmark;

import com.utm.commonlibrary.ai.LlmReasoningClient;

import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class SimulatedLlmReasoningClient extends LlmReasoningClient {

    private static final Pattern CANDIDATE_LINE = Pattern.compile(
            "^\\[(\\d+)]\\s+kind=(\\S+)\\s+target=\\S+\\s+clearsAll=(true|false)\\s+domino=\\d+\\s+J=([0-9.]+).*");

    private final Random latencyRng;
    private final List<Double> simulatedColdLatenciesMs = new CopyOnWriteArrayList<>();

    public SimulatedLlmReasoningClient(long seed) {
        super("", "https://mock.local", "claude-haiku-4-5-20251001", 5000);
        this.latencyRng = new Random(seed ^ 0x9E3779B97F4A7C15L);
    }

    @Override
    public boolean isEnabled() {
        return true;
    }

    @Override
    public Optional<String> generateText(String systemPrompt, String userPrompt, int maxTokens) {
        double coldMs = Math.min(4800.0, Math.max(1400.0, Math.exp(7.85 + 0.30 * latencyRng.nextGaussian())));
        simulatedColdLatenciesMs.add(coldMs);

        int chosenIndex = selectBestVerifiedCandidateIndex(userPrompt);
        String json = """
                {
                  "summary": "AI-verified 4D separation resolution minimizing multi-objective cost J.",
                  "cause": "Converging multi-agent 4D trajectory intersection inside tactical horizon.",
                  "recommendedIndex": %d,
                  "options": [
                    {
                      "index": %d,
                      "label": "Verified optimal maneuver",
                      "rationale": "Clears primary and secondary conflicts at minimum weighted risk-energy-delay cost.",
                      "sideEffects": "Preserves corridor compliance and mission energy reserve."
                    }
                  ]
                }
                """.formatted(chosenIndex, chosenIndex);
        return Optional.of(json);
    }

    public List<Double> getSimulatedColdLatenciesMs() {
        return List.copyOf(simulatedColdLatenciesMs);
    }

    private int selectBestVerifiedCandidateIndex(String userPrompt) {
        if (userPrompt == null || userPrompt.isBlank()) {
            return 1;
        }
        int bestClearIdx = -1;
        double bestClearCost = Double.MAX_VALUE;
        String bestClearKind = "";
        int bestAnyIdx = 1;
        double bestAnyCost = Double.MAX_VALUE;

        for (String line : userPrompt.split("\\R")) {
            Matcher m = CANDIDATE_LINE.matcher(line.trim());
            if (!m.matches()) {
                continue;
            }
            int idx = Integer.parseInt(m.group(1));
            String kind = m.group(2);
            boolean clearsAll = Boolean.parseBoolean(m.group(3));
            double costJ = Double.parseDouble(m.group(4));

            if (costJ < bestAnyCost) {
                bestAnyCost = costJ;
                bestAnyIdx = idx;
            }
            if (clearsAll) {
                boolean newIsAlt = "altitude".equalsIgnoreCase(kind);
                boolean curIsAlt = "altitude".equalsIgnoreCase(bestClearKind);
                boolean takeNew = bestClearIdx < 0
                        || costJ < bestClearCost - 0.08
                        || (Math.abs(costJ - bestClearCost) <= 0.08 && newIsAlt && !curIsAlt)
                        || (newIsAlt == curIsAlt && costJ < bestClearCost);
                if (takeNew) {
                    bestClearCost = costJ;
                    bestClearIdx = idx;
                    bestClearKind = kind;
                }
            }
        }
        return bestClearIdx >= 0 ? bestClearIdx : bestAnyIdx;
    }
}
