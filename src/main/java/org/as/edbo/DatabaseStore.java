package org.as.edbo;

import org.as.edbo.report.ReportNameMode;

import org.as.edbo.report.HtmlReportGenerator;

import org.as.edbo.identity.SubjectScoreRules;
import org.as.edbo.identity.SubjectScoreCleanup;
import org.as.edbo.identity.PersonIdentityStore;
import org.as.edbo.identity.IdentityUtil;


import com.fasterxml.jackson.databind.ObjectMapper;
import org.as.edbo.model.Applicant;
import org.as.edbo.model.OfferSnapshot;
import org.as.edbo.model.SubjectScore;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;

public final class DatabaseStore implements AutoCloseable {
    public record PendingRetry(
            String url,
            int attempt,
            int blockedCount,
            long nextRetryAtMs,
            String reason
    ) {
    }

    private static final DatabaseCommand<?> POISON =
            new DatabaseCommand<>(null, new CompletableFuture<>());

    private final Path databasePath;
    private final BlockingQueue<DatabaseCommand<?>> commands =
            new LinkedBlockingQueue<>();
    private final Thread writerThread;

    private final Map<String, String> cardToUrl =
            new ConcurrentHashMap<>();
    private final Set<String> knownUrls =
            ConcurrentHashMap.newKeySet();
    private final Set<String> processedUrls =
            ConcurrentHashMap.newKeySet();

    private volatile Throwable writerFailure;

    public DatabaseStore(Path databasePath) throws Exception {
        loadSqliteDriver();
        this.databasePath = databasePath.toAbsolutePath();

        Path parent = this.databasePath.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }

        try (Connection connection = openConnection()) {
            initializeSchema(connection);
            loadCaches(connection);
        }

        writerThread = new Thread(
                this::writerLoop,
                "sqlite-writer"
        );
        writerThread.setDaemon(false);
        writerThread.start();
    }



    public Path databasePath() {
        return databasePath;
    }

    public Map<String, String> discoveredOffers() {
        return Map.copyOf(cardToUrl);
    }

    public Set<String> knownUrls() {
        return Set.copyOf(knownUrls);
    }

    public String urlForCard(String cardKey) {
        return cardToUrl.get(cardKey);
    }

    public boolean isProcessed(String url) {
        return processedUrls.contains(url);
    }

    public List<PendingRetry> loadPendingRetries()
            throws Exception {
        return execute(connection -> {
            try (PreparedStatement cleanup =
                         connection.prepareStatement("""
                                 DELETE FROM pending_retries
                                 WHERE url IN (
                                     SELECT url
                                     FROM offers
                                     WHERE status = 'DONE'
                                 )
                                 """)) {
                cleanup.executeUpdate();
            }

            List<PendingRetry> retries =
                    new ArrayList<>();

            try (
                    PreparedStatement statement =
                            connection.prepareStatement("""
                                    SELECT
                                        url,
                                        attempt,
                                        blocked_count,
                                        next_retry_at_ms,
                                        reason
                                    FROM pending_retries
                                    ORDER BY next_retry_at_ms, url
                                    """);
                    ResultSet resultSet =
                            statement.executeQuery()
            ) {
                while (resultSet.next()) {
                    retries.add(
                            new PendingRetry(
                                    resultSet.getString("url"),
                                    Math.max(
                                            1,
                                            resultSet.getInt(
                                                    "attempt"
                                            )
                                    ),
                                    Math.max(
                                            0,
                                            resultSet.getInt(
                                                    "blocked_count"
                                            )
                                    ),
                                    resultSet.getLong(
                                            "next_retry_at_ms"
                                    ),
                                    safe(
                                            resultSet.getString(
                                                    "reason"
                                            )
                                    )
                            )
                    );
                }
            }

            return List.copyOf(retries);
        });
    }

    public void schedulePendingRetry(
            String offerCode,
            String url,
            int attempt,
            int blockedCount,
            long nextRetryAtMs,
            String reason,
            String message
    ) {
        if (url == null || url.isBlank()) {
            return;
        }

        try {
            execute(connection -> {
                try (PreparedStatement statement =
                             connection.prepareStatement("""
                                     INSERT INTO pending_retries (
                                         url,
                                         offer_code,
                                         attempt,
                                         blocked_count,
                                         next_retry_at_ms,
                                         reason,
                                         updated_at
                                     )
                                     VALUES (?, ?, ?, ?, ?, ?, ?)
                                     ON CONFLICT(url) DO UPDATE SET
                                         offer_code =
                                             excluded.offer_code,
                                         attempt = excluded.attempt,
                                         blocked_count =
                                             excluded.blocked_count,
                                         next_retry_at_ms =
                                             excluded.next_retry_at_ms,
                                         reason = excluded.reason,
                                         updated_at =
                                             excluded.updated_at
                                     """)) {

                    statement.setString(1, url);
                    statement.setString(2, offerCode);
                    statement.setInt(
                            3,
                            Math.max(1, attempt)
                    );
                    statement.setInt(
                            4,
                            Math.max(0, blockedCount)
                    );
                    statement.setLong(
                            5,
                            Math.max(
                                    System.currentTimeMillis(),
                                    nextRetryAtMs
                            )
                    );
                    statement.setString(
                            6,
                            safe(reason)
                    );
                    statement.setString(
                            7,
                            Instant.now().toString()
                    );
                    statement.executeUpdate();
                }

                try (PreparedStatement statement =
                             connection.prepareStatement("""
                                     UPDATE offers
                                     SET
                                         status = CASE
                                             WHEN status = 'DONE'
                                                 THEN status
                                             ELSE 'RETRYING'
                                         END,
                                         attempts = attempts + 1,
                                         last_error = ?
                                     WHERE url = ?
                                     """)) {

                    statement.setString(
                            1,
                            safe(message)
                    );
                    statement.setString(2, url);
                    statement.executeUpdate();
                }

                return null;
            });

        } catch (Exception exception) {
            System.err.println(
                    "Failed to save pending retry "
                            + "in SQLite: "
                            + exception.getMessage()
            );
        }
    }

    public void clearPendingRetry(String url) {
        if (url == null || url.isBlank()) {
            return;
        }

        try {
            execute(connection -> {
                deletePendingRetry(
                        connection,
                        url,
                        null
                );
                return null;
            });

        } catch (Exception exception) {
            System.err.println(
                    "Failed to delete pending retry "
                            + "from SQLite: "
                            + exception.getMessage()
            );
        }
    }

    private static void loadSqliteDriver() {
        try {
            Class.forName("org.sqlite.JDBC");
        } catch (ClassNotFoundException exception) {
            throw new IllegalStateException(
                    "SQLite JDBC driver not found. "
                            + "Check the dependency org.xerial:sqlite-jdbc "
                            + "and restart the Maven project.",
                    exception
            );
        }
    }


    public void rememberOffer(
            String offerCode,
            String url
    ) throws Exception {
        rememberOffer(offerCode, url, "");
    }

    public void rememberOffer(
            String offerCode,
            String url,
            String institution
    ) throws Exception {
        if (
                offerCode == null ||
                offerCode.isBlank() ||
                url == null ||
                url.isBlank()
        ) {
            return;
        }

        rememberOffers(
                Map.of(offerCode, url),
                institution
        );
    }


    public void rememberOffers(
            Map<String, String> offers,
            String institution
    ) throws Exception {
        if (offers == null || offers.isEmpty()) {
            return;
        }

        Map<String, String> validOffers =
                new LinkedHashMap<>();

        for (Map.Entry<String, String> entry
                : offers.entrySet()) {
            String code = safe(entry.getKey()).trim();
            String url = safe(entry.getValue()).trim();

            if (!code.isEmpty() && !url.isEmpty()) {
                validOffers.put(code, url);
            }
        }

        if (validOffers.isEmpty()) {
            return;
        }

        String normalizedInstitution =
                safe(institution).trim();
        String discoveredAt =
                Instant.now().toString();

        execute(connection -> {
            boolean oldAutoCommit =
                    connection.getAutoCommit();
            connection.setAutoCommit(false);

            try (PreparedStatement statement =
                         connection.prepareStatement("""
                                 INSERT INTO offers (
                                     offer_code,
                                     url,
                                     institution,
                                     status,
                                     discovered_at
                                 )
                                 VALUES (
                                     ?,
                                     ?,
                                     NULLIF(?, ''),
                                     'DISCOVERED',
                                     ?
                                 )
                                 ON CONFLICT(offer_code) DO UPDATE SET
                                     url = excluded.url,
                                     institution = COALESCE(
                                         NULLIF(
                                             TRIM(
                                                 excluded.institution
                                             ),
                                             ''
                                         ),
                                         offers.institution
                                     ),
                                     discovered_at = COALESCE(
                                         offers.discovered_at,
                                         excluded.discovered_at
                                     )
                                 """)) {

                for (Map.Entry<String, String> entry
                        : validOffers.entrySet()) {
                    statement.setString(1, entry.getKey());
                    statement.setString(2, entry.getValue());
                    statement.setString(
                            3,
                            normalizedInstitution
                    );
                    statement.setString(4, discoveredAt);
                    statement.addBatch();
                }

                statement.executeBatch();
                connection.commit();

            } catch (Exception exception) {
                connection.rollback();
                throw exception;

            } finally {
                connection.setAutoCommit(oldAutoCommit);
            }

            return null;
        });

        for (Map.Entry<String, String> entry
                : validOffers.entrySet()) {
            String oldUrl = cardToUrl.put(
                    entry.getKey(),
                    entry.getValue()
            );

            if (
                    oldUrl != null &&
                    !oldUrl.equals(entry.getValue())
            ) {
                knownUrls.remove(oldUrl);
                processedUrls.remove(oldUrl);
            }

            knownUrls.add(entry.getValue());
        }
    }

    public void saveSnapshot(
            OfferSnapshot snapshot
    ) throws Exception {
        saveSnapshotsBatch(List.of(snapshot));
    }

    public void saveSnapshotsBatch(
            List<OfferSnapshot> snapshots
    ) throws Exception {
        if (snapshots == null || snapshots.isEmpty()) {
            return;
        }

        List<OfferSnapshot> batch = List.copyOf(snapshots);

        for (OfferSnapshot snapshot : batch) {
            Objects.requireNonNull(snapshot, "snapshot");
        }

        execute(connection -> {
            boolean oldAutoCommit = connection.getAutoCommit();
            connection.setAutoCommit(false);

            try {
                for (OfferSnapshot snapshot : batch) {
                    saveSnapshotInTransaction(connection, snapshot);
                }

                connection.commit();

            } catch (Exception exception) {
                connection.rollback();
                throw exception;

            } finally {
                connection.setAutoCommit(oldAutoCommit);
            }

            return null;
        });

        for (OfferSnapshot snapshot : batch) {
            cardToUrl.put(snapshot.offerCode(), snapshot.url());
            knownUrls.add(snapshot.url());
            processedUrls.add(snapshot.url());
        }
    }

    public void recordAttemptFailure(
            String stage,
            String offerCode,
            String url,
            int attempt,
            String message
    ) {
        String detailedMessage =
                "Try " + attempt + ": " + safe(message);

        try {
            execute(connection -> {
                insertError(
                        connection,
                        stage,
                        offerCode,
                        url,
                        detailedMessage
                );

                if (url != null && !url.isBlank()) {
                    try (PreparedStatement statement =
                                 connection.prepareStatement("""
                                         UPDATE offers
                                         SET
                                             status = CASE
                                                 WHEN status = 'DONE'
                                                     THEN status
                                                 ELSE 'RETRYING'
                                             END,
                                             attempts = attempts + 1,
                                             last_error = ?
                                         WHERE url = ?
                                         """)) {

                        statement.setString(1, detailedMessage);
                        statement.setString(2, url);
                        statement.executeUpdate();
                    }
                }

                return null;
            });

        } catch (Exception exception) {
            System.err.println(
                    "Failed to save failed attempt in SQLite: "
                            + exception.getMessage()
            );
        }
    }

    public void markFinalFailure(
            String stage,
            String offerCode,
            String url,
            String message
    ) {
        try {
            execute(connection -> {
                insertError(
                        connection,
                        stage,
                        offerCode,
                        url,
                        message
                );

                if (url != null && !url.isBlank()) {
                    try (PreparedStatement statement =
                                 connection.prepareStatement("""
                                         UPDATE offers
                                         SET
                                             status = CASE
                                                 WHEN status = 'DONE'
                                                     THEN status
                                                 ELSE 'FAILED'
                                             END,
                                             last_error = ?
                                         WHERE url = ?
                                         """)) {

                        statement.setString(1, safe(message));
                        statement.setString(2, url);
                        statement.executeUpdate();
                    }

                    deletePendingRetry(
                            connection,
                            url,
                            offerCode
                    );
                }

                return null;
            });

        } catch (Exception exception) {
            System.err.println(
                    "Failed to save final error in SQLite: "
                            + exception.getMessage()
            );
        }
    }

    public void recordFailure(
            String stage,
            String offerCode,
            String url,
            String message
    ) {
        try {
            execute(connection -> {
                insertError(
                        connection,
                        stage,
                        offerCode,
                        url,
                        message
                );

                if (url != null && !url.isBlank()) {
                    try (PreparedStatement statement =
                                 connection.prepareStatement("""
                                         UPDATE offers
                                         SET
                                             status = CASE
                                                 WHEN status = 'DONE'
                                                     THEN status
                                                 ELSE 'FAILED'
                                             END,
                                             attempts = attempts + 1,
                                             last_error = ?
                                         WHERE url = ?
                                         """)) {

                        statement.setString(1, safe(message));
                        statement.setString(2, url);
                        statement.executeUpdate();
                    }
                }

                return null;
            });

        } catch (Exception exception) {
            System.err.println(
                    "Failed to save the error in SQLite: "
                            + exception.getMessage()
            );
        }
    }

    private static void insertError(
            Connection connection,
            String stage,
            String offerCode,
            String url,
            String message
    ) throws SQLException {
        try (PreparedStatement statement =
                     connection.prepareStatement("""
                             INSERT INTO errors (
                                 stage,
                                 offer_code,
                                 url,
                                 message,
                                 created_at
                             )
                             VALUES (?, ?, ?, ?, ?)
                             """)) {

            statement.setString(1, safe(stage));
            statement.setString(2, offerCode);
            statement.setString(3, url);
            statement.setString(4, safe(message));
            statement.setString(5, Instant.now().toString());
            statement.executeUpdate();
        }
    }

    public int importLegacyJson(Path legacyDirectory) {
        if (
                legacyDirectory == null ||
                !Files.isDirectory(legacyDirectory)
        ) {
            return 0;
        }

        ObjectMapper mapper = new ObjectMapper();
        int imported = 0;

        try (var stream = Files.list(legacyDirectory)) {
            List<Path> files = stream
                    .filter(path ->
                            path.getFileName()
                                    .toString()
                                    .endsWith(".json")
                    )
                    .sorted()
                    .toList();

            for (Path file : files) {
                try {
                    OfferSnapshot snapshot = mapper.readValue(
                            file.toFile(),
                            OfferSnapshot.class
                    );

                    if (
                            snapshot.url() == null ||
                            snapshot.url().isBlank() ||
                            isProcessed(snapshot.url())
                    ) {
                        continue;
                    }

                    saveSnapshot(snapshot);
                    imported++;

                } catch (Exception exception) {
                    recordFailure(
                            "LEGACY_IMPORT",
                            null,
                            file.toString(),
                            exception.toString()
                    );
                }
            }

        } catch (IOException exception) {
            recordFailure(
                    "LEGACY_IMPORT",
                    null,
                    legacyDirectory.toString(),
                    exception.toString()
            );
        }

        return imported;
    }

    public long completedOfferCount() {
        return processedUrls.size();
    }

    public long applicationCount() throws Exception {
        return execute(connection ->
                queryLong(
                        connection,
                        "SELECT COUNT(*) FROM applications"
                )
        );
    }

    public long subjectScoreCount() throws Exception {
        return execute(connection ->
                queryLong(
                        connection,
                        "SELECT COUNT(*) FROM subject_scores"
                )
        );
    }

    public long estimatedUniqueApplicantCount() throws Exception {
        return execute(connection ->
                queryLong(
                        connection,
                        """
                        SELECT COUNT(*)
                        FROM applicant_identities
                        """
                )
        );
    }

    public long estimatedUniqueNameCount() throws Exception {
        return execute(connection ->
                queryLong(
                        connection,
                        """
                        SELECT COUNT(*)
                        FROM applicant_name_groups
                        """
                )
        );
    }

    public long namesWithMultipleExamSignaturesCount()
            throws Exception {
        return execute(connection ->
                queryLong(
                        connection,
                        """
                        SELECT COUNT(*)
                        FROM applicant_name_groups
                        WHERE identity_count > 1
                        """
                )
        );
    }

    public long applicationsWithoutIdentityCount()
            throws Exception {
        return execute(connection ->
                queryLong(
                        connection,
                        """
                        SELECT COUNT(*)
                        FROM applications
                        WHERE normalized_name = ''
                           OR exam_signature = ''
                        """
                )
        );
    }

    public void refreshPersistentIdentities() throws Exception {
        execute(connection -> {
            PersonIdentityStore.refresh(connection);
            return null;
        });
    }

    public void generateHtmlReport(
            Path reportDirectory
    ) throws Exception {
        generateHtmlReport(reportDirectory, ReportNameMode.INITIALS);
    }

    public void generateHtmlReport(
            Path reportDirectory,
            ReportNameMode nameMode
    ) throws Exception {
        Objects.requireNonNull(
                reportDirectory,
                "reportDirectory"
        );

        Objects.requireNonNull(
                nameMode,
                "nameMode"
        );
        execute(connection -> {
            HtmlReportGenerator.generate(
                    connection,
                    reportDirectory,
                    nameMode
            );
            return null;
        });
    }

    @Override
    public void close() throws Exception {
        commands.put(POISON);
        writerThread.join();

        if (writerFailure != null) {
            throw new IllegalStateException(
                    "The SQLite thread ended with an error",
                    writerFailure
            );
        }
    }

    private void writerLoop() {
        try (Connection connection = openConnection()) {
            while (true) {
                DatabaseCommand<?> command = commands.take();

                if (command == POISON) {
                    return;
                }

                runCommand(connection, command);
            }

        } catch (Throwable throwable) {
            writerFailure = throwable;

            DatabaseCommand<?> command;
            while ((command = commands.poll()) != null) {
                command.completion().completeExceptionally(throwable);
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static <T> void runCommand(
            Connection connection,
            DatabaseCommand<?> rawCommand
    ) {
        DatabaseCommand<T> command =
                (DatabaseCommand<T>) rawCommand;

        try {
            T result = command.operation().run(connection);
            command.completion().complete(result);

        } catch (Throwable throwable) {
            command.completion().completeExceptionally(throwable);
        }
    }

    private <T> T execute(
            DatabaseOperation<T> operation
    ) throws Exception {
        if (writerFailure != null) {
            throw new IllegalStateException(
                    "The SQLite thread is unavailable",
                    writerFailure
            );
        }

        CompletableFuture<T> completion =
                new CompletableFuture<>();

        commands.put(
                new DatabaseCommand<>(
                        operation,
                        completion
                )
        );

        try {
            return completion.get();

        } catch (ExecutionException exception) {
            Throwable cause = exception.getCause();

            if (cause instanceof Exception checked) {
                throw checked;
            }

            throw new IllegalStateException(cause);

        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw exception;
        }
    }

    private Connection openConnection() throws SQLException {
        Connection connection =
                DriverManager.getConnection(
                        "jdbc:sqlite:" + databasePath
                );

        try (Statement statement = connection.createStatement()) {
            statement.execute("PRAGMA foreign_keys = ON");
            statement.execute("PRAGMA busy_timeout = 10000");
            statement.execute("PRAGMA journal_mode = WAL");
            statement.execute("PRAGMA synchronous = NORMAL");
            statement.execute("PRAGMA temp_store = MEMORY");
            statement.execute("PRAGMA cache_size = -65536");
            statement.execute("PRAGMA wal_autocheckpoint = 1000");
        }

        return connection;
    }

    private static void ensureApplicationTimelineColumns(
            Connection connection
    ) throws SQLException {
        Set<String> existing = new HashSet<>();

        try (
                Statement statement = connection.createStatement();
                ResultSet resultSet = statement.executeQuery(
                        "PRAGMA table_info(applications)"
                )
        ) {
            while (resultSet.next()) {
                existing.add(
                        resultSet.getString("name")
                                .toLowerCase(Locale.ROOT)
                );
            }
        }

        try (Statement statement = connection.createStatement()) {
            for (String column : List.of(
                    "first_seen_date",
                    "first_seen_slot",
                    "last_changed_date",
                    "last_changed_slot",
                    "confirm_date"
            )) {
                if (!existing.contains(column)) {
                    statement.execute(
                            "ALTER TABLE applications ADD COLUMN "
                                    + column
                                    + " TEXT"
                    );
                }
            }
        }
    }

    private static void migrateNormalizedIdentityNames(
            Connection connection
    ) throws SQLException {
        List<IdentityNameRow> rows = new ArrayList<>();

        try (
                PreparedStatement statement = connection.prepareStatement("""
                        SELECT
                            person_request_id,
                            last_name,
                            first_name,
                            middle_name,
                            normalized_name
                        FROM applications
                        """);
                ResultSet resultSet = statement.executeQuery()
        ) {
            while (resultSet.next()) {
                String matchingName = IdentityUtil.normalizedIdentityName(
                        resultSet.getString("last_name"),
                        resultSet.getString("first_name"),
                        resultSet.getString("middle_name")
                );
                String existing = safe(resultSet.getString("normalized_name"));

                if (!matchingName.equals(existing)) {
                    rows.add(new IdentityNameRow(
                            resultSet.getLong("person_request_id"),
                            matchingName
                    ));
                }
            }
        }

        if (rows.isEmpty()) {
            return;
        }

        boolean manageTransaction = connection.getAutoCommit();
        if (manageTransaction) {
            connection.setAutoCommit(false);
        }

        try (PreparedStatement statement = connection.prepareStatement("""
                UPDATE applications
                SET normalized_name = ?
                WHERE person_request_id = ?
                """)) {
            int pending = 0;
            for (IdentityNameRow row : rows) {
                statement.setString(1, row.matchingName());
                statement.setLong(2, row.personRequestId());
                statement.addBatch();
                pending++;

                if (pending == 1_000) {
                    statement.executeBatch();
                    statement.clearBatch();
                    pending = 0;
                }
            }

            if (pending > 0) {
                statement.executeBatch();
            }

            if (manageTransaction) {
                connection.commit();
            }
        } catch (SQLException exception) {
            if (manageTransaction) {
                connection.rollback();
            }
            throw exception;
        } finally {
            if (manageTransaction) {
                connection.setAutoCommit(true);
            }
        }
    }

    private record IdentityNameRow(
            long personRequestId,
            String matchingName
    ) {
    }

    public static void initializeSchema(
            Connection connection
    ) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("""
                    CREATE TABLE IF NOT EXISTS offers (
                        offer_code TEXT PRIMARY KEY,
                        url TEXT NOT NULL UNIQUE,
                        page_title TEXT,
                        institution TEXT,
                        offer_name TEXT,
                        speciality TEXT,
                        education_program TEXT,
                        study_form TEXT,
                        status TEXT NOT NULL DEFAULT 'DISCOVERED',
                        applicants_count INTEGER,
                        attempts INTEGER NOT NULL DEFAULT 0,
                        discovered_at TEXT,
                        collected_at TEXT,
                        last_error TEXT
                    )
                    """);

            statement.execute("""
                    CREATE TABLE IF NOT EXISTS applications (
                        person_request_id INTEGER PRIMARY KEY,
                        offer_code TEXT NOT NULL,
                        position INTEGER,
                        last_name TEXT,
                        first_name TEXT,
                        middle_name TEXT,
                        normalized_name TEXT NOT NULL,
                        priority INTEGER,
                        competition_score REAL,
                        status_id INTEGER,
                        claim_for_budget INTEGER NOT NULL,
                        exam_signature TEXT NOT NULL,
                        first_seen_date TEXT,
                        first_seen_slot TEXT,
                        last_changed_date TEXT,
                        last_changed_slot TEXT,
                        confirm_date TEXT,
                        FOREIGN KEY (offer_code)
                            REFERENCES offers(offer_code)
                            ON DELETE CASCADE
                    )
                    """);

            ensureApplicationTimelineColumns(connection);
            PersonIdentityStore.ensureSchema(connection);
            migrateNormalizedIdentityNames(connection);

            statement.execute("""
                    CREATE TABLE IF NOT EXISTS subject_scores (
                        person_request_id INTEGER NOT NULL,
                        subject_id INTEGER,
                        subject_name TEXT NOT NULL,
                        score REAL NOT NULL,
                        result_nmt INTEGER NOT NULL,
                        PRIMARY KEY (
                            person_request_id,
                            subject_name
                        ),
                        FOREIGN KEY (person_request_id)
                            REFERENCES applications(person_request_id)
                            ON DELETE CASCADE
                    )
                    """);

            statement.execute("""
                    CREATE TABLE IF NOT EXISTS errors (
                        id INTEGER PRIMARY KEY AUTOINCREMENT,
                        stage TEXT NOT NULL,
                        offer_code TEXT,
                        url TEXT,
                        message TEXT NOT NULL,
                        created_at TEXT NOT NULL
                    )
                    """);

            statement.execute("""
                    CREATE TABLE IF NOT EXISTS pending_retries (
                        url TEXT PRIMARY KEY,
                        offer_code TEXT,
                        attempt INTEGER NOT NULL DEFAULT 1,
                        blocked_count INTEGER NOT NULL DEFAULT 0,
                        next_retry_at_ms INTEGER NOT NULL,
                        reason TEXT NOT NULL,
                        updated_at TEXT NOT NULL
                    )
                    """);

            statement.execute("""
                    CREATE INDEX IF NOT EXISTS
                        idx_offers_status
                    ON offers(status)
                    """);

            statement.execute("""
                    CREATE INDEX IF NOT EXISTS
                        idx_pending_retries_ready
                    ON pending_retries(next_retry_at_ms)
                    """);

            statement.execute("""
                    CREATE INDEX IF NOT EXISTS
                        idx_applications_offer
                    ON applications(offer_code)
                    """);

            statement.execute("""
                    CREATE INDEX IF NOT EXISTS
                        idx_applications_identity
                    ON applications(
                        normalized_name,
                        exam_signature
                    )
                    """);

            statement.execute("""
                    CREATE INDEX IF NOT EXISTS
                        idx_applications_first_seen_date
                    ON applications(first_seen_date)
                    """);

            statement.execute("""
                    CREATE INDEX IF NOT EXISTS
                        idx_subject_scores_person
                    ON subject_scores(person_request_id)
                    """);

            SubjectScoreCleanup.removeTechnicalScoresAndRefreshSignatures(connection);
            PersonIdentityStore.refresh(connection);

            statement.execute(
                    "DROP VIEW IF EXISTS applicant_identities"
            );

            statement.execute("""
                    CREATE VIEW applicant_identities AS
                    SELECT
                        normalized_name,
                        exam_signature,
                        MIN(
                            TRIM(
                                last_name || ' ' ||
                                first_name || ' ' ||
                                middle_name
                            )
                        ) AS display_name,
                        COUNT(*) AS applications_count,
                        COUNT(
                            DISTINCT offer_code
                        ) AS offers_count
                    FROM applications
                    WHERE normalized_name <> ''
                      AND exam_signature <> ''
                    GROUP BY
                        normalized_name,
                        exam_signature
                    """);

            statement.execute(
                    "DROP VIEW IF EXISTS applicant_name_groups"
            );

            statement.execute("""
                    CREATE VIEW applicant_name_groups AS
                    SELECT
                        normalized_name,
                        MIN(
                            TRIM(
                                last_name || ' ' ||
                                first_name || ' ' ||
                                middle_name
                            )
                        ) AS display_name,
                        COUNT(
                            DISTINCT exam_signature
                        ) AS identity_count,
                        COUNT(*) AS applications_count,
                        COUNT(
                            DISTINCT offer_code
                        ) AS offers_count
                    FROM applications
                    WHERE normalized_name <> ''
                      AND exam_signature <> ''
                    GROUP BY normalized_name
                    """);

            statement.execute(
                    "DROP VIEW IF EXISTS application_details"
            );

            statement.execute("""
                    CREATE VIEW application_details AS
                    SELECT
                        a.person_request_id,
                        a.offer_code,
                        a.position,
                        a.last_name,
                        a.first_name,
                        a.middle_name,
                        a.normalized_name,
                        a.priority,
                        a.competition_score,
                        a.status_id,
                        a.claim_for_budget,
                        a.exam_signature,
                        a.first_seen_date,
                        a.first_seen_slot,
                        a.last_changed_date,
                        a.last_changed_slot,
                        a.confirm_date,
                        o.institution,
                        o.offer_name,
                        o.speciality,
                        o.education_program,
                        o.study_form,
                        o.url
                    FROM applications AS a
                    JOIN offers AS o
                      ON o.offer_code = a.offer_code
                    """);
        }
    }

    private void loadCaches(
            Connection connection
    ) throws SQLException {
        try (
                PreparedStatement statement =
                        connection.prepareStatement("""
                                SELECT
                                    offer_code,
                                    url,
                                    status
                                FROM offers
                                """);
                ResultSet resultSet =
                        statement.executeQuery()
        ) {
            while (resultSet.next()) {
                String offerCode =
                        resultSet.getString("offer_code");
                String url =
                        resultSet.getString("url");
                String status =
                        resultSet.getString("status");

                cardToUrl.put(offerCode, url);
                knownUrls.add(url);

                if ("DONE".equals(status)) {
                    processedUrls.add(url);
                }
            }
        }
    }

    private static void deletePendingRetry(
            Connection connection,
            String url,
            String offerCode
    ) throws SQLException {
        if (
                (url == null || url.isBlank()) &&
                (offerCode == null || offerCode.isBlank())
        ) {
            return;
        }

        try (PreparedStatement statement =
                     connection.prepareStatement("""
                             DELETE FROM pending_retries
                             WHERE
                                 (? IS NOT NULL AND url = ?)
                                 OR
                                 (
                                     ? IS NOT NULL
                                     AND offer_code = ?
                                 )
                             """)) {

            String safeUrl =
                    url == null || url.isBlank()
                            ? null
                            : url;

            String safeOfferCode =
                    offerCode == null || offerCode.isBlank()
                            ? null
                            : offerCode;

            statement.setString(1, safeUrl);
            statement.setString(2, safeUrl);
            statement.setString(3, safeOfferCode);
            statement.setString(4, safeOfferCode);
            statement.executeUpdate();
        }
    }

    private static void upsertOfferMetadata(
            Connection connection,
            OfferSnapshot snapshot
    ) throws SQLException {
        try (PreparedStatement statement =
                     connection.prepareStatement("""
                             INSERT INTO offers (
                                 offer_code,
                                 url,
                                 page_title,
                                 institution,
                                 offer_name,
                                 speciality,
                                 education_program,
                                 study_form,
                                 status,
                                 applicants_count,
                                 discovered_at,
                                 collected_at,
                                 last_error
                             )
                             VALUES (
                                 ?, ?, ?, ?, ?, ?, ?, ?,
                                 'PROCESSING', ?, ?, ?, NULL
                             )
                             ON CONFLICT(offer_code) DO UPDATE SET
                                 url = excluded.url,
                                 page_title = excluded.page_title,
                                 institution = COALESCE(
                                     NULLIF(
                                         TRIM(
                                             excluded.institution
                                         ),
                                         ''
                                     ),
                                     offers.institution
                                 ),
                                 offer_name = excluded.offer_name,
                                 speciality = excluded.speciality,
                                 education_program =
                                     excluded.education_program,
                                 study_form = excluded.study_form,
                                 status = 'PROCESSING',
                                 applicants_count =
                                     excluded.applicants_count,
                                 collected_at =
                                     excluded.collected_at,
                                 last_error = NULL
                             """)) {

            statement.setString(1, snapshot.offerCode());
            statement.setString(2, snapshot.url());
            statement.setString(3, snapshot.pageTitle());
            statement.setString(4, snapshot.institution());
            statement.setString(5, snapshot.offerName());
            statement.setString(6, snapshot.speciality());
            statement.setString(7, snapshot.educationProgram());
            statement.setString(8, snapshot.studyForm());
            statement.setInt(
                    9,
                    snapshot.applicants() == null
                            ? 0
                            : snapshot.applicants().size()
            );
            statement.setString(10, Instant.now().toString());
            statement.setString(11, snapshot.collectedAt());
            statement.executeUpdate();
        }
    }

    private static void saveSnapshotInTransaction(
            Connection connection,
            OfferSnapshot snapshot
    ) throws SQLException {
        upsertOfferMetadata(connection, snapshot);
        deleteOldOfferData(connection, snapshot.offerCode());
        insertApplicants(connection, snapshot);
        deletePendingRetry(
                connection,
                snapshot.url(),
                snapshot.offerCode()
        );

        try (PreparedStatement statement =
                     connection.prepareStatement("""
                             UPDATE offers
                             SET
                                 status = 'DONE',
                                 applicants_count = ?,
                                 collected_at = ?,
                                 last_error = NULL
                             WHERE offer_code = ?
                             """)) {

            statement.setInt(
                    1,
                    snapshot.applicants() == null
                            ? 0
                            : snapshot.applicants().size()
            );
            statement.setString(2, snapshot.collectedAt());
            statement.setString(3, snapshot.offerCode());
            statement.executeUpdate();
        }
    }

    private static void deleteOldOfferData(
            Connection connection,
            String offerCode
    ) throws SQLException {
        try (PreparedStatement statement =
                     connection.prepareStatement("""
                             DELETE FROM subject_scores
                             WHERE person_request_id IN (
                                 SELECT person_request_id
                                 FROM applications
                                 WHERE offer_code = ?
                             )
                             """)) {

            statement.setString(1, offerCode);
            statement.executeUpdate();
        }

        try (PreparedStatement statement =
                     connection.prepareStatement("""
                             DELETE FROM applications
                             WHERE offer_code = ?
                             """)) {

            statement.setString(1, offerCode);
            statement.executeUpdate();
        }
    }

    private static void insertApplicants(
            Connection connection,
            OfferSnapshot snapshot
    ) throws SQLException {
        if (
                snapshot.applicants() == null ||
                snapshot.applicants().isEmpty()
        ) {
            return;
        }

        try (
                PreparedStatement applicationStatement =
                        connection.prepareStatement("""
                                INSERT INTO applications (
                                    person_request_id,
                                    offer_code,
                                    position,
                                    last_name,
                                    first_name,
                                    middle_name,
                                    normalized_name,
                                    priority,
                                    competition_score,
                                    status_id,
                                    claim_for_budget,
                                    exam_signature,
                                    first_seen_date,
                                    first_seen_slot,
                                    last_changed_date,
                                    last_changed_slot,
                                    confirm_date
                                )
                                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                                """);

                PreparedStatement subjectStatement =
                        connection.prepareStatement("""
                                INSERT INTO subject_scores (
                                    person_request_id,
                                    subject_id,
                                    subject_name,
                                    score,
                                    result_nmt
                                )
                                VALUES (?, ?, ?, ?, ?)
                                """)
        ) {
            for (Applicant applicant : snapshot.applicants()) {
                String normalizedName =
                        IdentityUtil.normalizedIdentityName(
                                applicant.lastName(),
                                applicant.firstName(),
                                applicant.middleName()
                        );

                String examSignature =
                        IdentityUtil.examSignature(
                                applicant.subjects()
                        );

                applicationStatement.setLong(
                        1,
                        applicant.personRequestId()
                );
                applicationStatement.setString(
                        2,
                        snapshot.offerCode()
                );
                setNullableInteger(
                        applicationStatement,
                        3,
                        applicant.position()
                );
                applicationStatement.setString(
                        4,
                        safe(applicant.lastName())
                );
                applicationStatement.setString(
                        5,
                        safe(applicant.firstName())
                );
                applicationStatement.setString(
                        6,
                        safe(applicant.middleName())
                );
                applicationStatement.setString(
                        7,
                        normalizedName
                );
                setNullableInteger(
                        applicationStatement,
                        8,
                        applicant.priority()
                );
                setNullableDouble(
                        applicationStatement,
                        9,
                        applicant.competitionScore()
                );
                setNullableInteger(
                        applicationStatement,
                        10,
                        applicant.statusId()
                );
                applicationStatement.setInt(
                        11,
                        applicant.claimForBudget() ? 1 : 0
                );
                applicationStatement.setString(
                        12,
                        examSignature
                );
                applicationStatement.setString(
                        13,
                        blankToNull(applicant.firstSeenDate())
                );
                applicationStatement.setString(
                        14,
                        blankToNull(applicant.firstSeenSlot())
                );
                applicationStatement.setString(
                        15,
                        blankToNull(applicant.lastChangedDate())
                );
                applicationStatement.setString(
                        16,
                        blankToNull(applicant.lastChangedSlot())
                );
                applicationStatement.setString(
                        17,
                        blankToNull(applicant.confirmDate())
                );
                applicationStatement.addBatch();

                if (applicant.subjects() == null) {
                    continue;
                }

                Set<String> insertedSubjects =
                        new HashSet<>();

                for (SubjectScore subject
                        : applicant.subjects()) {
                    if (!SubjectScoreRules.isUsable(subject)) continue;
                    if (
                            subject == null ||
                            subject.score() == null ||
                            subject.name() == null ||
                            subject.name().isBlank()
                    ) {
                        continue;
                    }

                    String subjectName =
                            subject.name().trim();

                    String uniqueSubjectKey =
                            IdentityUtil.normalizeName(
                                    subjectName
                            );

                    if (!insertedSubjects.add(uniqueSubjectKey)) {
                        continue;
                    }

                    subjectStatement.setLong(
                            1,
                            applicant.personRequestId()
                    );
                    setNullableInteger(
                            subjectStatement,
                            2,
                            subject.subjectId()
                    );
                    subjectStatement.setString(
                            3,
                            subjectName
                    );
                    subjectStatement.setDouble(
                            4,
                            subject.score()
                    );
                    subjectStatement.setInt(
                            5,
                            subject.resultNmt() ? 1 : 0
                    );
                    subjectStatement.addBatch();
                }
            }

            applicationStatement.executeBatch();
            subjectStatement.executeBatch();
        }
    }

    private static long queryLong(
            Connection connection,
            String sql
    ) throws SQLException {
        try (
                PreparedStatement statement =
                        connection.prepareStatement(sql);
                ResultSet resultSet =
                        statement.executeQuery()
        ) {
            return resultSet.next()
                    ? resultSet.getLong(1)
                    : 0L;
        }
    }

    private static void setNullableInteger(
            PreparedStatement statement,
            int index,
            Integer value
    ) throws SQLException {
        if (value == null) {
            statement.setNull(index, Types.INTEGER);
        } else {
            statement.setInt(index, value);
        }
    }

    private static void setNullableDouble(
            PreparedStatement statement,
            int index,
            Double value
    ) throws SQLException {
        if (value == null) {
            statement.setNull(index, Types.REAL);
        } else {
            statement.setDouble(index, value);
        }
    }

    private static String blankToNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }

        return value.trim();
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }

    private record DatabaseCommand<T>(
            DatabaseOperation<T> operation,
            CompletableFuture<T> completion
    ) {
    }

    @FunctionalInterface
    private interface DatabaseOperation<T> {
        T run(Connection connection) throws Exception;
    }
}
