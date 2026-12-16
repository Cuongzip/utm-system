package com.utm.starter.openapi;

import com.fasterxml.jackson.core.util.DefaultIndenter;
import com.fasterxml.jackson.core.util.DefaultPrettyPrinter;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

public final class OpenApiSpecExporter {

    public static final int MAX_SPEC_BYTES = 1_048_576;

    private static final ObjectMapper MAPPER = new ObjectMapper()
            .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS);

    private static final DefaultPrettyPrinter LF_PRETTY_PRINTER = createPrettyPrinter();

    private OpenApiSpecExporter() {
    }

    public static Path resolveRepoRoot() {
        Path current = Path.of("").toAbsolutePath().normalize();
        for (int depth = 0; depth < 6 && current != null; depth++) {
            if (Files.isRegularFile(current.resolve("pom.xml"))
                    && Files.isDirectory(current.resolve("backoffice"))
                    && Files.isDirectory(current.resolve("scripts"))) {
                return current;
            }
            current = current.getParent();
        }
        throw new IllegalStateException(
                "Could not locate repository root containing pom.xml, backoffice/, and scripts/ from "
                        + Path.of("").toAbsolutePath().normalize());
    }

    public static Path exportToContracts(String rawOpenApiJson, String fileName) throws IOException {
        Path outputPath = resolveRepoRoot().resolve("contracts").resolve("openapi").resolve(fileName);
        String normalized = normalizeSpecJson(rawOpenApiJson);
        byte[] bytes = normalized.getBytes(StandardCharsets.UTF_8);
        if (bytes.length >= MAX_SPEC_BYTES) {
            throw new IllegalStateException(
                    "Exported OpenAPI spec " + fileName + " exceeds 1 MiB limit: " + bytes.length + " bytes");
        }
        Files.createDirectories(outputPath.getParent());
        Files.write(outputPath, bytes);
        return outputPath;
    }

    public static String normalizeSpecJson(String rawOpenApiJson) throws IOException {
        JsonNode parsed = MAPPER.readTree(rawOpenApiJson);
        if (!(parsed instanceof ObjectNode root)) {
            throw new IllegalArgumentException("OpenAPI JSON root must be an object");
        }

        // Normalize servers to deterministic relative root to prevent ephemeral test port drift.
        ArrayNode servers = MAPPER.createArrayNode();
        ObjectNode defaultServer = MAPPER.createObjectNode();
        defaultServer.put("url", "/");
        servers.add(defaultServer);
        root.set("servers", servers);

        JsonNode sorted = sortDeterministically(root, null);
        String formatted = MAPPER.writer(LF_PRETTY_PRINTER).writeValueAsString(sorted);
        String lfOnly = formatted.replace("\r\n", "\n").replace("\r", "\n");
        return lfOnly.endsWith("\n") ? lfOnly : lfOnly + "\n";
    }

    private static JsonNode sortDeterministically(JsonNode node, String fieldName) {
        if (node instanceof ObjectNode objectNode) {
            TreeMap<String, JsonNode> sortedEntries = new TreeMap<>();
            for (Map.Entry<String, JsonNode> entry : objectNode.properties()) {
                sortedEntries.put(entry.getKey(), sortDeterministically(entry.getValue(), entry.getKey()));
            }
            ObjectNode result = MAPPER.createObjectNode();
            for (Map.Entry<String, JsonNode> entry : sortedEntries.entrySet()) {
                result.set(entry.getKey(), entry.getValue());
            }
            return result;
        }
        if (node instanceof ArrayNode arrayNode) {
            List<JsonNode> elements = new ArrayList<>(arrayNode.size());
            for (JsonNode element : arrayNode) {
                elements.add(sortDeterministically(element, null));
            }
            if ("tags".equals(fieldName)) {
                elements.sort(Comparator.comparing(OpenApiSpecExporter::extractTagSortKey));
            } else if ("required".equals(fieldName) && elements.stream().allMatch(JsonNode::isTextual)) {
                elements.sort(Comparator.comparing(JsonNode::asText));
            }
            ArrayNode result = MAPPER.createArrayNode();
            elements.forEach(result::add);
            return result;
        }
        return node;
    }

    private static String extractTagSortKey(JsonNode element) {
        if (element.isTextual()) {
            return element.asText();
        }
        if (element.has("name")) {
            return element.get("name").asText("");
        }
        return element.toString();
    }

    private static DefaultPrettyPrinter createPrettyPrinter() {
        DefaultIndenter indenter = new DefaultIndenter("  ", "\n");
        DefaultPrettyPrinter printer = new DefaultPrettyPrinter();
        printer.indentObjectsWith(indenter);
        printer.indentArraysWith(indenter);
        return printer;
    }
}
