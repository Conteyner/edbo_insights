package org.as.edbo;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import org.as.edbo.model.OfferSnapshot;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public final class FileStore {
    private final Path offersDirectory;
    private final Path urlMapFile;
    private final Path failedFile;

    private final ObjectMapper mapper;
    private final Map<String, String> cardToUrl =
            new ConcurrentHashMap<>();

    private final Set<String> knownUrls =
            ConcurrentHashMap.newKeySet();

    @Deprecated
    public FileStore(Path root) throws IOException {
        this.offersDirectory = root.resolve("offers");
        this.urlMapFile = root.resolve(
                "offer-url-map.tsv"
        );
        this.failedFile = root.resolve("failed.tsv");

        Files.createDirectories(offersDirectory);

        this.mapper = new ObjectMapper()
                .enable(
                        SerializationFeature.INDENT_OUTPUT
                );

        loadUrlMap();
    }

    @Deprecated
    public Map<String, String> discoveredOffers() {
        return Map.copyOf(cardToUrl);
    }

    @Deprecated
    public Set<String> knownUrls() {
        return Set.copyOf(knownUrls);
    }

    @Deprecated
    public String urlForCard(String cardKey) {
        return cardToUrl.get(cardKey);
    }

    @Deprecated
    public synchronized void rememberOffer(
            String cardKey,
            String url
    ) throws IOException {
        if (
                cardKey == null ||
                cardKey.isBlank() ||
                url == null ||
                url.isBlank()
        ) {
            return;
        }

        String safeKey = sanitizeTsv(cardKey);
        String safeUrl = sanitizeTsv(url);

        String previous =
                cardToUrl.put(safeKey, safeUrl);

        if (previous != null) {
            knownUrls.remove(previous);
        }

        knownUrls.add(safeUrl);

        if (safeUrl.equals(previous)) {
            return;
        }

        try (BufferedWriter writer =
                     Files.newBufferedWriter(
                             urlMapFile,
                             StandardCharsets.UTF_8,
                             StandardOpenOption.CREATE,
                             StandardOpenOption.APPEND
                     )) {

            writer.write(safeKey);
            writer.write('\t');
            writer.write(safeUrl);
            writer.newLine();
        }
    }

    @Deprecated
    public boolean isProcessed(String url) {
        return Files.exists(snapshotPath(url));
    }

    @Deprecated
    public void saveSnapshot(
            OfferSnapshot snapshot
    ) throws IOException {
        Path target = snapshotPath(snapshot.url());

        Path temporary = target.resolveSibling(
                target.getFileName() + ".tmp"
        );

        mapper.writeValue(
                temporary.toFile(),
                snapshot
        );

        try {
            Files.move(
                    temporary,
                    target,
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING
            );
        } catch (
                AtomicMoveNotSupportedException exception
        ) {
            Files.move(
                    temporary,
                    target,
                    StandardCopyOption.REPLACE_EXISTING
            );
        }
    }

    @Deprecated
    public synchronized void appendFailure(
            String url,
            String message
    ) {
        try (BufferedWriter writer =
                     Files.newBufferedWriter(
                             failedFile,
                             StandardCharsets.UTF_8,
                             StandardOpenOption.CREATE,
                             StandardOpenOption.APPEND
                     )) {

            writer.write(sanitizeTsv(url));
            writer.write('\t');
            writer.write(sanitizeTsv(message));
            writer.newLine();

        } catch (IOException exception) {
            System.err.println(
                    "Unable to log the error: "
                            + exception.getMessage()
            );
        }
    }

    @Deprecated
    public long savedOfferCount()
            throws IOException {

        try (var stream =
                     Files.list(offersDirectory)) {

            return stream
                    .filter(path ->
                            path.getFileName()
                                    .toString()
                                    .endsWith(".json")
                    )
                    .count();
        }
    }

    private Path snapshotPath(String url) {
        return offersDirectory.resolve(
                sha256(url) + ".json"
        );
    }

    private void loadUrlMap()
            throws IOException {

        if (!Files.exists(urlMapFile)) {
            return;
        }

        for (String line : Files.readAllLines(
                urlMapFile,
                StandardCharsets.UTF_8
        )) {
            if (line.isBlank()) {
                continue;
            }

            String[] parts = line.split("\\t", 2);

            if (parts.length != 2) {
                continue;
            }

            String previous =
                    cardToUrl.put(parts[0], parts[1]);

            if (previous != null) {
                knownUrls.remove(previous);
            }

            knownUrls.add(parts[1]);
        }
    }

    private static String sanitizeTsv(
            String value
    ) {
        if (value == null) {
            return "";
        }

        return value
                .replace('\t', ' ')
                .replace('\r', ' ')
                .replace('\n', ' ')
                .trim();
    }

    private static String sha256(String value) {
        try {
            MessageDigest digest =
                    MessageDigest.getInstance(
                            "SHA-256"
                    );

            byte[] bytes = digest.digest(
                    value.getBytes(
                            StandardCharsets.UTF_8
                    )
            );

            StringBuilder builder =
                    new StringBuilder();

            for (byte current : bytes) {
                builder.append(
                        String.format(
                                "%02x",
                                current
                        )
                );
            }

            return builder.toString();

        } catch (
                NoSuchAlgorithmException exception
        ) {
            throw new IllegalStateException(
                    "SHA-256 is not available",
                    exception
            );
        }
    }
}
