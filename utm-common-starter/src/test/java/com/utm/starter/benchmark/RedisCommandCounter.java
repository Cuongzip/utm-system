package com.utm.starter.benchmark;

import io.lettuce.core.AbstractRedisClient;
import io.lettuce.core.event.command.CommandListener;
import io.lettuce.core.event.command.CommandStartedEvent;
import io.lettuce.core.metrics.CommandLatencyRecorder;
import io.lettuce.core.protocol.ProtocolKeyword;
import io.lettuce.core.resource.ClientResources;
import io.lettuce.core.resource.DefaultClientResources;

import java.net.SocketAddress;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;

public final class RedisCommandCounter implements CommandListener {

    private final LongAdder totalCommands = new LongAdder();
    private final ConcurrentHashMap<String, LongAdder> byCommand = new ConcurrentHashMap<>();

    public record Snapshot(long totalCommands, Map<String, Long> countsByCommand) {
        public long countOf(String command) {
            return countsByCommand.getOrDefault(command.toUpperCase(Locale.ROOT), 0L);
        }

        public String formatSummary() {
            return "total=" + totalCommands + " " + countsByCommand;
        }
    }

    @Override
    public void commandStarted(CommandStartedEvent event) {
        if (event != null && event.getCommand() != null && event.getCommand().getType() != null) {
            record(event.getCommand().getType().toString());
        }
    }

    public void attachTo(AbstractRedisClient client) {
        if (client != null) {
            client.addListener(this);
        }
    }

    public ClientResources createRecordingClientResources() {
        CommandLatencyRecorder recorder = new CommandLatencyRecorder() {
            @Override
            public void recordCommandLatency(
                    SocketAddress local,
                    SocketAddress remote,
                    ProtocolKeyword commandType,
                    long firstResponseLatency,
                    long completionLatency) {
                if (commandType != null) {
                    record(commandType.toString());
                }
            }
        };
        return DefaultClientResources.builder()
                .commandLatencyRecorder(recorder)
                .build();
    }

    public void record(String commandType) {
        if (commandType == null || commandType.isBlank()) {
            return;
        }
        String normalized = commandType.trim().toUpperCase(Locale.ROOT);
        totalCommands.increment();
        byCommand.computeIfAbsent(normalized, k -> new LongAdder()).increment();
    }

    public void reset() {
        totalCommands.reset();
        byCommand.clear();
    }

    public long totalCommands() {
        return totalCommands.sum();
    }

    public long countOf(String commandType) {
        if (commandType == null) {
            return 0L;
        }
        LongAdder adder = byCommand.get(commandType.trim().toUpperCase(Locale.ROOT));
        return adder != null ? adder.sum() : 0L;
    }

    public Snapshot snapshot() {
        Map<String, Long> ordered = new TreeMap<>();
        byCommand.forEach((k, v) -> ordered.put(k, v.sum()));
        return new Snapshot(totalCommands.sum(), Map.copyOf(ordered));
    }
}
