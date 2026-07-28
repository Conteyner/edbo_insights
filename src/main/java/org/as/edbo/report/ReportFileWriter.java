package org.as.edbo.report;

import org.as.edbo.importer.ImportSchemaV1;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class ReportFileWriter {
    private static final ObjectMapper MAPPER = new ObjectMapper()
            .enable(SerializationFeature.INDENT_OUTPUT);
    private static final ObjectMapper COMPACT_MAPPER = new ObjectMapper();
    private static final int INDEX_SHARD_SIZE = 5_000;
    private static final int FACT_SHARD_SIZE = 25_000;

    private ReportFileWriter() {
    }

    static Path recreateDirectory(Path directory) throws IOException {
        Path safeDirectory =
                ReportDirectoryGuard.requireSafeForRecreation(directory);

        if (Files.exists(safeDirectory)) {
            try (var stream = Files.walk(safeDirectory)) {
                stream.sorted(Comparator.reverseOrder())
                        .forEach(path -> {
                            try {
                                Files.delete(path);
                            } catch (IOException exception) {
                                throw new UncheckedIOException(exception);
                            }
                        });
            } catch (UncheckedIOException exception) {
                throw exception.getCause();
            }
        }

        Files.createDirectories(safeDirectory.resolve("chunks"));
        Files.createDirectories(safeDirectory.resolve("data"));
        return safeDirectory;
    }

    static void writeChunk(
            Path root,
            int chunkNumber,
            List<Map<String, Object>> people,
            ReportPayloadEncoder encoder
    ) throws IOException {
        String json = COMPACT_MAPPER.writeValueAsString(encoder.packPeople(people));
        String script =
                "window.EDBO_CHUNKS = "
                        + "window.EDBO_CHUNKS || {};\n"
                        + "window.EDBO_CHUNKS["
                        + chunkNumber
                        + "] = "
                        + json
                        + ".map(window.EDBO_DECODE_PERSON_DETAIL);\n";

        Files.writeString(
                root.resolve("chunks").resolve("people-" + chunkNumber + ".js"),
                script,
                StandardCharsets.UTF_8
        );
    }

    static List<String> writeIndex(
            Path root,
            Map<String, Object> summary,
            List<Map<String, Object>> peopleIndex,
            Map<String, Object> facets,
            int chunkSize,
            ReportPayloadEncoder encoder
    ) throws IOException {
        Path data = root.resolve("data");
        List<String> scripts = new ArrayList<>();
        Map<String, Object> baseSummary = new LinkedHashMap<>(summary);
        Object analytics = baseSummary.remove("analytics");
        List<List<Object>> packedPeopleIndex = encoder.packPeopleIndex(peopleIndex);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("summary", baseSummary);
        payload.put("people", new ArrayList<>());
        payload.put("facets", facets);
        payload.put("chunkSize", chunkSize);
        payload.put("dataSchema", encoder.schema());
        payload.put("dictionaries", encoder.dictionaries());
        writeScript(data.resolve("report-base.js"),
                "window.EDBO_REPORT=" + COMPACT_MAPPER.writeValueAsString(payload) + ";\n"
                        + encoder.decoderScript());
        scripts.add("data/report-base.js");

        if (analytics instanceof Map<?, ?> analyticsMap) {
            Map<String, Object> analyticsCopy = stringMap(analyticsMap);
            List<?> factRows = detachFactRows(analyticsCopy);
            writeScript(data.resolve("analytics-base.js"),
                    "window.EDBO_REPORT.summary.analytics="
                            + COMPACT_MAPPER.writeValueAsString(analyticsCopy) + ";\n");
            scripts.add("data/analytics-base.js");
            for (int start = 0, shard = 0; start < factRows.size();
                 start += FACT_SHARD_SIZE, shard++) {
                List<?> rows = factRows.subList(
                        start, Math.min(factRows.size(), start + FACT_SHARD_SIZE));
                String name = "analytics-facts-" + shard + ".js";
                writeScript(data.resolve(name),
                        "window.EDBO_REPORT.summary.analytics.filterData.applicationFacts.rows"
                                + ".push.apply(window.EDBO_REPORT.summary.analytics.filterData"
                                + ".applicationFacts.rows,"
                                + COMPACT_MAPPER.writeValueAsString(rows) + ");\n");
                scripts.add("data/" + name);
            }
        }

        for (int start = 0, shard = 0; start < packedPeopleIndex.size();
             start += INDEX_SHARD_SIZE, shard++) {
            List<List<Object>> rows = packedPeopleIndex.subList(
                    start, Math.min(packedPeopleIndex.size(), start + INDEX_SHARD_SIZE));
            String name = "people-index-" + shard + ".js";
            writeScript(data.resolve(name),
                    "window.EDBO_REPORT.people.push.apply(window.EDBO_REPORT.people,"
                            + COMPACT_MAPPER.writeValueAsString(rows)
                            + ".map(window.EDBO_DECODE_PERSON_INDEX));\n");
            scripts.add("data/" + name);
        }

        String tags = scripts.stream()
                .map(path -> "<script src=\"" + path + "\"><\\/script>")
                .reduce("", String::concat);
        writeScript(root.resolve("index.js"),
                "document.write(" + COMPACT_MAPPER.writeValueAsString(tags) + ");\n");
        return List.copyOf(scripts);
    }

    private static List<?> detachFactRows(Map<String, Object> analytics) {
        Object filter = analytics.get("filterData");
        if (!(filter instanceof Map<?, ?> filterMap)) return List.of();
        Map<String, Object> filterCopy = stringMap(filterMap);
        analytics.put("filterData", filterCopy);
        Object facts = filterCopy.get("applicationFacts");
        if (!(facts instanceof Map<?, ?> factsMap)) return List.of();
        Map<String, Object> factsCopy = stringMap(factsMap);
        filterCopy.put("applicationFacts", factsCopy);
        Object rows = factsCopy.put("rows", new ArrayList<>());
        return rows instanceof List<?> list ? list : List.of();
    }

    private static Map<String, Object> stringMap(Map<?, ?> source) {
        Map<String, Object> copy = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : source.entrySet()) {
            copy.put(String.valueOf(entry.getKey()), entry.getValue());
        }
        return copy;
    }

    private static void writeScript(Path path, String script) throws IOException {
        Files.writeString(path, script, StandardCharsets.UTF_8);
    }

    static void writeHtml(Path root, List<String> dataScripts) throws IOException {
        String directScriptTags = dataScripts.stream()
                .map(path -> "<script src=\"" + path + "\"></script>")
                .reduce("", (left, right) -> left + right + "\n");
        String html = readFrontendAsset("index.html").replace(
                "<script src=\"index.js\"></script>", directScriptTags);
        Files.writeString(
                root.resolve("leiden.js"),
                readLeidenScript(),
                StandardCharsets.UTF_8
        );
        Files.writeString(
                root.resolve("report.css"),
                readFrontendAsset("report.css"),
                StandardCharsets.UTF_8
        );
        Files.writeString(
                root.resolve("report.js"),
                readFrontendAsset("report.js"),
                StandardCharsets.UTF_8
        );
        Files.writeString(
                root.resolve("index.html"),
                html,
                StandardCharsets.UTF_8
        );
    }

    private static String readFrontendAsset(String name) throws IOException {
        String classpathName = "/frontend/" + name;
        try (InputStream stream = ReportFileWriter.class
                .getResourceAsStream(classpathName)) {
            if (stream != null) {
                return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            }
        }
        Path source = Path.of("src", "frontend", name);
        if (!Files.isRegularFile(source)) {
            source = Path.of("frontend", name);
        }
        if (!Files.isRegularFile(source)) {
            throw new IOException(
                    "Missing frontend asset " + name
                            + ". Expected src/frontend/" + name
                            + " or classpath resource " + classpathName + "."
            );
        }
        return Files.readString(source, StandardCharsets.UTF_8);
    }

    static void writeManifest(Path root, Map<String, Object> summary)
            throws IOException {
        Map<String, Object> manifest = new LinkedHashMap<>();
        manifest.put("schemaVersion", ImportSchemaV1.VERSION);
        manifest.put("kind", "edbo-static-analytics");
        manifest.put("generatedAt", Instant.now().toString());
        manifest.put("applications", summary.get("applications"));
        manifest.put("people", summary.get("peopleInReport"));
        manifest.put("universities", summary.get("institutions"));
        Object analytics = summary.get("analytics");
        if (analytics instanceof Map<?, ?> analyticsMap) {
            Object filterData = analyticsMap.get("filterData");
            if (filterData instanceof Map<?, ?> filterMap) {
                manifest.put("capabilities", filterMap.get("capabilities"));
            }
        }
        List<Map<String, Object>> assets = new ArrayList<>();
        try (var stream = Files.walk(root)) {
            for (Path file : stream.filter(Files::isRegularFile).sorted().toList()) {
                if (file.getFileName().toString().equals("manifest.json")) continue;
                Map<String, Object> asset = new LinkedHashMap<>();
                asset.put("path", root.relativize(file).toString().replace('\\', '/'));
                asset.put("bytes", Files.size(file));
                asset.put("sha256", sha256(file));
                assets.add(asset);
            }
        }
        manifest.put("assets", assets);
        Files.writeString(root.resolve("manifest.json"),
                MAPPER.writeValueAsString(manifest), StandardCharsets.UTF_8);
        Files.writeString(root.resolve(".nojekyll"), "", StandardCharsets.UTF_8);
    }

    private static String sha256(Path path) throws IOException {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[64 * 1024];
            try (InputStream input = Files.newInputStream(path)) {
                int read;
                while ((read = input.read(buffer)) >= 0) digest.update(buffer, 0, read);
            }
            return java.util.HexFormat.of().formatHex(digest.digest());
        } catch (java.security.NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private static String readLeidenScript() throws IOException {
        try (InputStream stream = ReportFileWriter.class
                .getResourceAsStream("/js/leiden.js")) {
            if (stream != null) {
                return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            }
        }
        Path source = Path.of("src", "js", "leiden.js");
        if (!Files.isRegularFile(source)) {
            source = Path.of("js", "leiden.js");
        }
        if (!Files.isRegularFile(source)) {
            throw new IOException(
                    "Missing local Leiden asset. Expected src/js/leiden.js "
                            + "or a classpath resource named leiden.js."
            );
        }
        return Files.readString(source, StandardCharsets.UTF_8);
    }
}
