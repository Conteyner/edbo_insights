package org.as.edbo.importer;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public record ImportConfiguration(
        int schemaVersion,
        String datasetId,
        Format format,
        Path sqliteSource,
        List<Path> offerFiles,
        List<Path> applicationFiles,
        String offersTable,
        String applicationsTable,
        String snapshotDate,
        Map<String, String> mapping,
        Path manifestPath
) {
    enum Format { SQLITE, PARQUET }

    private static final ObjectMapper MAPPER = new ObjectMapper();

    static ImportConfiguration read(Path manifest) throws IOException {
        Path absolute = manifest.toAbsolutePath().normalize();
        JsonNode root = MAPPER.readTree(absolute.toFile());
        int version = root.path("schemaVersion").asInt(ImportSchemaV1.VERSION);
        if (version != ImportSchemaV1.VERSION) {
            throw new IllegalArgumentException(
                    "Unsupported import schemaVersion " + version
                            + "; expected " + ImportSchemaV1.VERSION
            );
        }
        String datasetId = text(root, "datasetId");
        if (datasetId == null) datasetId = stripExtension(absolute.getFileName().toString());
        String formatValue = text(root, "format");
        if (formatValue == null) throw new IllegalArgumentException("Import manifest requires format");
        Format format;
        try {
            format = Format.valueOf(formatValue.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("format must be sqlite or parquet", exception);
        }
        Path base = absolute.getParent();
        Path sqlite = format == Format.SQLITE
                ? resolve(base, requiredText(root, "source")) : null;
        List<Path> offers = format == Format.PARQUET
                ? paths(base, root.get("offers"), "offers") : List.of();
        List<Path> applications = format == Format.PARQUET
                ? paths(base, root.get("applications"), "applications") : List.of();
        String snapshotDate = text(root, "snapshotDate");
        if (snapshotDate != null) {
            try {
                LocalDate.parse(snapshotDate);
            } catch (DateTimeParseException exception) {
                throw new IllegalArgumentException("snapshotDate must be YYYY-MM-DD", exception);
            }
        }
        Map<String, String> mapping = new LinkedHashMap<>();
        JsonNode mappingNode = root.get("mapping");
        if (mappingNode != null && mappingNode.isObject()) {
            mappingNode.fields().forEachRemaining(entry -> {
                if (entry.getValue().isTextual() && !entry.getValue().asText().isBlank()) {
                    mapping.put(entry.getKey(), entry.getValue().asText().trim());
                }
            });
        }
        return new ImportConfiguration(
                version,
                datasetId.trim(),
                format,
                sqlite,
                offers,
                applications,
                defaultText(root, "offersTable", "offers"),
                defaultText(root, "applicationsTable", "applications"),
                snapshotDate,
                Map.copyOf(mapping),
                absolute
        );
    }

    private static List<Path> paths(Path base, JsonNode node, String key) {
        if (node == null || node.isNull()) {
            throw new IllegalArgumentException("Import manifest requires " + key);
        }
        List<Path> values = new ArrayList<>();
        if (node.isTextual()) {
            values.add(resolve(base, node.asText()));
        } else if (node.isArray()) {
            for (JsonNode item : node) {
                if (!item.isTextual() || item.asText().isBlank()) {
                    throw new IllegalArgumentException(key + " must contain file paths");
                }
                values.add(resolve(base, item.asText()));
            }
        } else {
            throw new IllegalArgumentException(key + " must be a path or array of paths");
        }
        if (values.isEmpty()) throw new IllegalArgumentException(key + " must not be empty");
        return List.copyOf(values);
    }

    private static Path resolve(Path base, String value) {
        Path path = Path.of(value.trim());
        return (path.isAbsolute() ? path : base.resolve(path)).toAbsolutePath().normalize();
    }

    private static String requiredText(JsonNode root, String key) {
        String value = text(root, key);
        if (value == null) throw new IllegalArgumentException("Import manifest requires " + key);
        return value;
    }

    private static String defaultText(JsonNode root, String key, String fallback) {
        String value = text(root, key);
        return value == null ? fallback : value;
    }

    private static String text(JsonNode root, String key) {
        JsonNode node = root.get(key);
        if (node == null || !node.isTextual() || node.asText().isBlank()) return null;
        return node.asText().trim();
    }

    private static String stripExtension(String value) {
        int dot = value.lastIndexOf('.');
        return dot > 0 ? value.substring(0, dot) : value;
    }
}
