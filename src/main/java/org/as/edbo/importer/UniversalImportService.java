package org.as.edbo.importer;

import org.as.edbo.identity.SubjectScoreRules;

import org.as.edbo.identity.PersonIdentityStore;

import org.as.edbo.identity.IdentityUtil;

import org.as.edbo.DatabaseStore;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.as.edbo.model.SubjectScore;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public final class UniversalImportService {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final int BATCH_SIZE = 2_000;

    private UniversalImportService() {
    }

    public record ImportResult(
            boolean dryRun,
            String datasetId,
            long sourceOffers,
            long sourceApplications,
            long importedOffers,
            long importedApplications,
            long importedScores,
            Map<String, String> offerMapping,
            Map<String, String> applicationMapping,
            ImportCapabilities capabilities,
            List<String> warnings,
            Path databasePath,
            Path backupPath
    ) {
    }

    public static ImportResult run(
            Path manifestPath,
            Path targetDatabase,
            boolean dryRun
    ) throws Exception {
        ImportConfiguration configuration = ImportConfiguration.read(manifestPath);
        Path target = targetDatabase.toAbsolutePath().normalize();
        validateInputs(configuration, target);

        try (Source source = Source.open(configuration)) {
            Map<String, String> offerMapping = ImportSchemaV1.resolve(
                    ImportSchemaV1.Role.OFFER,
                    source.columns(source.offerRelation),
                    configuration.mapping()
            );
            Map<String, String> applicationMapping = ImportSchemaV1.resolve(
                    ImportSchemaV1.Role.APPLICATION,
                    source.columns(source.applicationRelation),
                    configuration.mapping()
            );
            long sourceOffers = source.count(source.offerRelation);
            long sourceApplications = source.count(source.applicationRelation);
            boolean externalScores = source.hasExternalScores(applicationMapping);
            ImportCapabilities preliminary = capabilities(
                    offerMapping,
                    applicationMapping,
                    externalScores,
                    configuration.snapshotDate(),
                    false
            );
            List<String> warnings = warnings(
                    applicationMapping,
                    externalScores,
                    configuration.snapshotDate()
            );

            if (dryRun) {
                return new ImportResult(
                        true, configuration.datasetId(), sourceOffers,
                        sourceApplications, 0, 0, 0,
                        offerMapping, applicationMapping, preliminary,
                        warnings, target, null
                );
            }

            Path staging = target.resolveSibling(
                    target.getFileName() + ".importing"
            );
            Files.createDirectories(target.getParent());
            Files.deleteIfExists(staging);

            ImportCounts counts;
            ImportCapabilities finalCapabilities;
            try {
                counts = importIntoStaging(
                        source, configuration, staging,
                        offerMapping, applicationMapping, externalScores
                );
                finalCapabilities = validateStaging(
                        staging, sourceOffers, sourceApplications,
                        offerMapping, applicationMapping, externalScores,
                        configuration.snapshotDate()
                );
            } catch (Exception exception) {
                Files.deleteIfExists(staging);
                throw exception;
            }

            Path backup = replaceDatabase(target, staging);
            return new ImportResult(
                    false, configuration.datasetId(), sourceOffers,
                    sourceApplications, counts.offers, counts.applications,
                    counts.scores, offerMapping, applicationMapping,
                    finalCapabilities, warnings, target, backup
            );
        }
    }

    private static ImportCounts importIntoStaging(
            Source source,
            ImportConfiguration configuration,
            Path staging,
            Map<String, String> offerMapping,
            Map<String, String> applicationMapping,
            boolean externalScores
    ) throws Exception {
        Class.forName("org.sqlite.JDBC");
        Map<String, String> offerCodes = new LinkedHashMap<>();
        Map<String, Long> applicationIds = new HashMap<>();
        Set<Long> usedApplicationIds = new HashSet<>();
        long offers = 0;
        long applications = 0;
        long scores = 0;

        try (Connection target = DriverManager.getConnection(
                "jdbc:sqlite:" + staging.toAbsolutePath())) {
            target.setAutoCommit(false);
            try (Statement statement = target.createStatement()) {
                statement.execute("PRAGMA foreign_keys=ON");
            }
            DatabaseStore.initializeSchema(target);

            try (PreparedStatement insertOffer = target.prepareStatement("""
                    INSERT INTO offers(
                        offer_code, url, page_title, institution, offer_name,
                        speciality, education_program, study_form, status,
                        applicants_count, attempts, discovered_at, collected_at
                    ) VALUES(?, ?, ?, ?, ?, ?, ?, ?, 'DONE', 0, 0, ?, ?)
                    """)) {
                String query = select(source.offerRelation, ImportSchemaV1.Role.OFFER,
                        offerMapping, null);
                try (Statement statement = source.connection.createStatement();
                     ResultSet rows = statement.executeQuery(query)) {
                    while (rows.next()) {
                        String sourceId = required(rows, "offer_id");
                        if (offerCodes.containsKey(sourceId)) {
                            throw new IllegalArgumentException(
                                    "Duplicate offer_id in source: " + sourceId);
                        }
                        String code = sourceId;
                        String institution = required(rows, "university_name");
                        String url = text(rows, "url");
                        if (url == null) url = "import://" + encode(configuration.datasetId())
                                + "/offer/" + encode(sourceId);
                        String specialityCode = text(rows, "speciality_code");
                        String specialityName = text(rows, "speciality_name");
                        String speciality = joinSpeciality(specialityCode, specialityName);
                        String program = text(rows, "program_name");
                        String form = text(rows, "education_form");
                        String observed = firstNonBlank(
                                text(rows, "scraped_at"), configuration.snapshotDate());

                        bind(insertOffer, code, url, program, institution, program,
                                speciality, program, form, observed, observed);
                        insertOffer.addBatch();
                        offerCodes.put(sourceId, code);
                        offers++;
                        if (offers % BATCH_SIZE == 0) insertOffer.executeBatch();
                    }
                    insertOffer.executeBatch();
                }
            }

            String applicationSql = """
                    INSERT INTO applications(
                        person_request_id, offer_code, position, last_name,
                        first_name, middle_name, normalized_name, priority,
                        competition_score, status_id, claim_for_budget,
                        exam_signature, first_seen_date, first_seen_slot,
                        last_changed_date, last_changed_slot, confirm_date,
                        source_application_id, source_person_uid,
                        source_identity_key
                    ) VALUES(?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """;
            String scoreSql = """
                    INSERT OR REPLACE INTO subject_scores(
                        person_request_id, subject_id, subject_name, score, result_nmt
                    ) VALUES(?, ?, ?, ?, ?)
                    """;
            try (PreparedStatement insertApplication = target.prepareStatement(applicationSql);
                 PreparedStatement insertScore = target.prepareStatement(scoreSql)) {
                String query = select(source.applicationRelation,
                        ImportSchemaV1.Role.APPLICATION, applicationMapping, null);
                try (Statement statement = source.connection.createStatement();
                     ResultSet rows = statement.executeQuery(query)) {
                    while (rows.next()) {
                        String sourceApplicationId = required(rows, "application_id");
                        if (applicationIds.containsKey(sourceApplicationId)) {
                            throw new IllegalArgumentException(
                                    "Duplicate application_id in source: " + sourceApplicationId);
                        }
                        String sourceOfferId = required(rows, "offer_id");
                        String offerCode = offerCodes.get(sourceOfferId);
                        if (offerCode == null) {
                            throw new IllegalArgumentException(
                                    "Application " + sourceApplicationId
                                            + " references missing offer " + sourceOfferId);
                        }
                        long applicationId = stableLongId(
                                configuration.datasetId(), sourceApplicationId,
                                usedApplicationIds);
                        applicationIds.put(sourceApplicationId, applicationId);
                        List<SubjectScore> applicationScores = parseScores(
                                text(rows, "subject_scores"));
                        String last = text(rows, "last_name");
                        String first = text(rows, "first_name");
                        String middle = text(rows, "middle_name");
                        String normalized = IdentityUtil.normalizedIdentityName(
                                last, first, middle);
                        String date = validDate(firstNonBlank(
                                text(rows, "first_seen_date"),
                                configuration.snapshotDate()));

                        insertApplication.setLong(1, applicationId);
                        insertApplication.setString(2, offerCode);
                        nullableInteger(insertApplication, 3, object(rows, "position"));
                        insertApplication.setString(4, last);
                        insertApplication.setString(5, first);
                        insertApplication.setString(6, middle);
                        insertApplication.setString(7, normalized);
                        nullableInteger(insertApplication, 8, object(rows, "priority"));
                        nullableDouble(insertApplication, 9, object(rows, "competition_score"));
                        nullableInteger(insertApplication, 10, object(rows, "status_id"));
                        insertApplication.setInt(11, truthy(object(rows, "claim_for_budget")) ? 1 : 0);
                        insertApplication.setString(12, IdentityUtil.examSignature(applicationScores));
                        insertApplication.setString(13, date);
                        insertApplication.setString(14, text(rows, "first_seen_slot"));
                        insertApplication.setString(15, validDate(text(rows, "last_changed_date")));
                        insertApplication.setString(16, text(rows, "last_changed_slot"));
                        insertApplication.setString(17, validDate(text(rows, "confirm_date")));
                        insertApplication.setString(18, sourceApplicationId);
                        insertApplication.setString(19, text(rows, "person_uid"));
                        insertApplication.setString(20, text(rows, "identity_key"));
                        insertApplication.addBatch();

                        for (SubjectScore score : applicationScores) {
                            addScore(insertScore, applicationId, score);
                            scores++;
                        }
                        applications++;
                        if (applications % BATCH_SIZE == 0) {
                            insertApplication.executeBatch();
                            insertScore.executeBatch();
                        }
                    }
                    insertApplication.executeBatch();
                    insertScore.executeBatch();
                }

                if (externalScores) {
                    scores += source.copyExternalScores(
                            applicationMapping, applicationIds, insertScore);
                    insertScore.executeBatch();
                }
            }

            refreshExamSignatures(target);
            PersonIdentityStore.refresh(target);
            writeMetadata(target, configuration, capabilities(
                    offerMapping, applicationMapping, externalScores,
                    configuration.snapshotDate(), distinctDates(target) > 1));
            writeAuditMetadata(target, configuration, offerMapping,
                    applicationMapping, offers, applications, scores);
            target.commit();
        }
        return new ImportCounts(offers, applications, scores);
    }

    private static ImportCapabilities validateStaging(
            Path staging,
            long sourceOffers,
            long sourceApplications,
            Map<String, String> offerMapping,
            Map<String, String> applicationMapping,
            boolean externalScores,
            String snapshotDate
    ) throws Exception {
        try (Connection connection = DriverManager.getConnection(
                "jdbc:sqlite:" + staging.toAbsolutePath())) {
            if (scalar(connection, "SELECT COUNT(*) FROM offers") != sourceOffers) {
                throw new IllegalStateException("Offer count changed during import");
            }
            if (scalar(connection, "SELECT COUNT(*) FROM applications") != sourceApplications) {
                throw new IllegalStateException("Application count changed during import");
            }
            if (scalar(connection, "SELECT COUNT(*) FROM applications WHERE person_id IS NULL") != 0) {
                throw new IllegalStateException("Some applications have no persistent person_id");
            }
            try (Statement statement = connection.createStatement();
                 ResultSet rows = statement.executeQuery("PRAGMA foreign_key_check")) {
                if (rows.next()) throw new IllegalStateException("Foreign-key validation failed");
            }
            boolean trends = distinctDates(connection) > 1;
            ImportCapabilities result = capabilities(
                    offerMapping, applicationMapping, externalScores,
                    snapshotDate, trends);
            writeMetadata(connection, null, result);
            return result;
        }
    }

    private static ImportCapabilities capabilities(
            Map<String, String> offers,
            Map<String, String> applications,
            boolean externalScores,
            String snapshotDate,
            boolean multipleDates
    ) {
        boolean identity = applications.containsKey("person_uid")
                || applications.containsKey("identity_key")
                || (applications.containsKey("first_name")
                && applications.containsKey("middle_name")
                && (applications.containsKey("subject_scores") || externalScores));
        boolean dates = applications.containsKey("first_seen_date")
                || snapshotDate != null;
        boolean speciality = offers.containsKey("speciality_code")
                || offers.containsKey("speciality_name");
        return new ImportCapabilities(
                identity, identity, applications.containsKey("competition_score"),
                applications.containsKey("priority"), dates,
                dates && multipleDates, applications.containsKey("claim_for_budget"),
                speciality, identity && offers.containsKey("program_name")
        );
    }

    private static List<String> warnings(
            Map<String, String> applications,
            boolean externalScores,
            String snapshotDate
    ) {
        List<String> warnings = new ArrayList<>();
        if (!applications.containsKey("first_seen_date") && snapshotDate == null) {
            warnings.add("No dates: snapshot analytics works, date filters and trends are disabled.");
        } else if (!applications.containsKey("first_seen_date")) {
            warnings.add("A single snapshotDate is used: date trends are disabled.");
        }
        if (!applications.containsKey("person_uid")
                && !applications.containsKey("identity_key")) {
            if (applications.containsKey("first_name")
                    && applications.containsKey("middle_name")
                    && (applications.containsKey("subject_scores") || externalScores)) {
                warnings.add("person_uid is derived once from name and exact subject-score signature.");
            } else {
                warnings.add("No reliable identity fields: people and shared-applicant networks are disabled.");
            }
        }
        return List.copyOf(warnings);
    }

    private static String select(
            String relation,
            ImportSchemaV1.Role role,
            Map<String, String> mapping,
            String where
    ) {
        List<String> values = new ArrayList<>();
        for (ImportSchemaV1.Field field : ImportSchemaV1.fields(role)) {
            String source = mapping.get(field.key());
            values.add((source == null ? "NULL" : quote(source))
                    + " AS " + quote(field.key()));
        }
        return "SELECT " + String.join(", ", values)
                + " FROM " + quote(relation)
                + (where == null ? "" : " WHERE " + where);
    }

    private static void writeMetadata(
            Connection connection,
            ImportConfiguration configuration,
            ImportCapabilities capabilities
    ) throws SQLException {
        PersonIdentityStore.ensureSchema(connection);
        Map<String, String> values = new LinkedHashMap<>();
        if (configuration != null) {
            values.put("schema.version", Integer.toString(ImportSchemaV1.VERSION));
            values.put("dataset.id", configuration.datasetId());
            values.put("dataset.format", configuration.format().name().toLowerCase(Locale.ROOT));
            values.put("imported.at", Instant.now().toString());
            values.put("identity.algorithm", PersonIdentityStore.ALGORITHM_VERSION);
        }
        capabilities.asMap().forEach((key, value) ->
                values.put("capability." + key, Boolean.toString(value)));
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO import_metadata(metadata_key, metadata_value)
                VALUES(?, ?)
                ON CONFLICT(metadata_key) DO UPDATE SET metadata_value=excluded.metadata_value
                """)) {
            for (Map.Entry<String, String> entry : values.entrySet()) {
                statement.setString(1, entry.getKey());
                statement.setString(2, entry.getValue());
                statement.addBatch();
            }
            statement.executeBatch();
        }
    }

    private static void writeAuditMetadata(
            Connection connection,
            ImportConfiguration configuration,
            Map<String, String> offerMapping,
            Map<String, String> applicationMapping,
            long offers,
            long applications,
            long scores
    ) throws Exception {
        Map<String, String> values = new LinkedHashMap<>();
        values.put("import.manifest", configuration.manifestPath().toString());
        values.put("import.offer_mapping", MAPPER.writeValueAsString(offerMapping));
        values.put("import.application_mapping",
                MAPPER.writeValueAsString(applicationMapping));
        values.put("import.offers", Long.toString(offers));
        values.put("import.applications", Long.toString(applications));
        values.put("import.subject_scores", Long.toString(scores));
        if (configuration.sqliteSource() != null) {
            values.put("import.source", configuration.sqliteSource().toString());
        } else {
            Map<String, Object> sources = new LinkedHashMap<>();
            sources.put("offers", configuration.offerFiles().stream()
                    .map(Path::toString).toList());
            sources.put("applications", configuration.applicationFiles().stream()
                    .map(Path::toString).toList());
            values.put("import.source", MAPPER.writeValueAsString(sources));
        }
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO import_metadata(metadata_key, metadata_value)
                VALUES(?, ?)
                ON CONFLICT(metadata_key) DO UPDATE SET metadata_value=excluded.metadata_value
                """)) {
            for (Map.Entry<String, String> entry : values.entrySet()) {
                statement.setString(1, entry.getKey());
                statement.setString(2, entry.getValue());
                statement.addBatch();
            }
            statement.executeBatch();
        }
    }

    private static Path replaceDatabase(Path target, Path staging) throws IOException {
        Path backup = null;
        if (Files.exists(target)) {
            Path backupDirectory = target.getParent().resolve("backups");
            Files.createDirectories(backupDirectory);
            backup = backupDirectory.resolve(
                    target.getFileName() + "." + Instant.now().toString()
                            .replace(':', '-') + ".bak");
            move(target, backup, false);
        }
        try {
            move(staging, target, true);
        } catch (IOException exception) {
            if (backup != null && Files.exists(backup) && !Files.exists(target)) {
                move(backup, target, true);
            }
            throw exception;
        }
        return backup;
    }

    private static void move(Path source, Path target, boolean replace) throws IOException {
        try {
            if (replace) Files.move(source, target,
                    StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            else Files.move(source, target, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException exception) {
            if (replace) Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
            else Files.move(source, target);
        }
    }

    private static void validateInputs(ImportConfiguration configuration, Path target)
            throws IOException {
        List<Path> inputs = new ArrayList<>();
        if (configuration.sqliteSource() != null) inputs.add(configuration.sqliteSource());
        inputs.addAll(configuration.offerFiles());
        inputs.addAll(configuration.applicationFiles());
        for (Path input : inputs) {
            if (!Files.isRegularFile(input)) {
                throw new IllegalArgumentException("Input file does not exist: " + input);
            }
            if (input.equals(target)) {
                throw new IllegalArgumentException(
                        "Input database is read-only and cannot also be the working target: " + input);
            }
        }
    }

    private static List<SubjectScore> parseScores(String json) {
        if (json == null || json.isBlank()) return List.of();
        try {
            JsonNode root = MAPPER.readTree(json);
            List<SubjectScore> values = new ArrayList<>();
            if (root.isObject()) {
                root.fields().forEachRemaining(entry -> {
                    Double score = number(entry.getValue());
                    if (score != null) {
                        Integer id = integer(entry.getKey());
                        if (SubjectScoreRules.isTechnicalSubjectId(id)) return;
                        values.add(new SubjectScore(id,
                                id == null ? entry.getKey() : "Subject #" + id,
                                score, true));
                    }
                });
            } else if (root.isArray()) {
                for (JsonNode item : root) {
                    Double score = number(item.path("score"));
                    if (score == null) continue;
                    Integer id = item.hasNonNull("subject_id")
                            ? item.path("subject_id").asInt() : null;
                    String name = item.path("subject_name").asText(
                            id == null ? "Subject" : "Subject #" + id);
                    if (SubjectScoreRules.isTechnicalSubjectId(id)) continue;
                    values.add(new SubjectScore(id, name, score,
                            item.path("result_nmt").asBoolean(true)));
                }
            }
            return List.copyOf(values);
        } catch (Exception ignored) {
            return List.of();
        }
    }

    private static void addScore(
            PreparedStatement statement, long applicationId, SubjectScore score)
            throws SQLException {
        if (!SubjectScoreRules.isUsable(score)) return;
        statement.setLong(1, applicationId);
        if (score.subjectId() == null) statement.setNull(2, java.sql.Types.INTEGER);
        else statement.setInt(2, score.subjectId());
        statement.setString(3, score.name());
        statement.setDouble(4, score.score());
        statement.setInt(5, score.resultNmt() ? 1 : 0);
        statement.addBatch();
    }

    private static void refreshExamSignatures(Connection connection) throws SQLException {
        try (PreparedStatement read = connection.prepareStatement("""
                SELECT person_request_id, subject_id, subject_name, score, result_nmt
                FROM subject_scores
                ORDER BY person_request_id, subject_name
                """);
             PreparedStatement update = connection.prepareStatement(
                     "UPDATE applications SET exam_signature=? WHERE person_request_id=?");
             ResultSet rows = read.executeQuery()) {
            long currentId = Long.MIN_VALUE;
            List<SubjectScore> scores = new ArrayList<>();
            int pending = 0;
            while (rows.next()) {
                long id = rows.getLong(1);
                if (currentId != Long.MIN_VALUE && id != currentId) {
                    update.setString(1, IdentityUtil.examSignature(scores));
                    update.setLong(2, currentId);
                    update.addBatch();
                    if (++pending == BATCH_SIZE) {
                        update.executeBatch();
                        pending = 0;
                    }
                    scores.clear();
                }
                currentId = id;
                Integer subjectId = integer(rows.getObject(2));
                scores.add(new SubjectScore(
                        subjectId, rows.getString(3), rows.getDouble(4),
                        truthy(rows.getObject(5))));
            }
            if (currentId != Long.MIN_VALUE) {
                update.setString(1, IdentityUtil.examSignature(scores));
                update.setLong(2, currentId);
                update.addBatch();
                pending++;
            }
            if (pending > 0) update.executeBatch();
        }
    }

    private static long stableLongId(String dataset, String source, Set<Long> used)
            throws Exception {
        try {
            long parsed = Long.parseLong(source);
            if (parsed > 0 && used.add(parsed)) return parsed;
        } catch (NumberFormatException ignored) {
        }
        int salt = 0;
        while (true) {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest((dataset + "\u001f" + source + "\u001f" + salt)
                    .getBytes(StandardCharsets.UTF_8));
            long value = 0;
            for (int i = 0; i < 8; i++) value = (value << 8) | (bytes[i] & 0xffL);
            value &= Long.MAX_VALUE;
            if (value != 0 && used.add(value)) return value;
            salt++;
        }
    }

    private static long distinctDates(Connection connection) throws SQLException {
        return scalar(connection, """
                SELECT COUNT(DISTINCT first_seen_date) FROM applications
                WHERE first_seen_date GLOB '????-??-??'
                """);
    }

    private static long scalar(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(sql)) {
            return resultSet.next() ? resultSet.getLong(1) : 0;
        }
    }

    private static String joinSpeciality(String code, String name) {
        if (code == null) return name;
        if (name == null || name.equals(code)) return code;
        return code + " " + name;
    }

    private static void bind(PreparedStatement statement, Object... values)
            throws SQLException {
        for (int i = 0; i < values.length; i++) statement.setObject(i + 1, values[i]);
    }

    private static String required(ResultSet rows, String column) throws SQLException {
        String value = text(rows, column);
        if (value == null) throw new IllegalArgumentException(
                "Required value " + column + " is blank");
        return value;
    }

    private static Object object(ResultSet rows, String column) throws SQLException {
        return rows.getObject(column);
    }

    private static String text(ResultSet rows, String column) throws SQLException {
        Object value = rows.getObject(column);
        if (value == null) return null;
        String text = value.toString().trim();
        return text.isEmpty() ? null : text;
    }

    private static void nullableInteger(PreparedStatement statement, int index, Object value)
            throws SQLException {
        Integer parsed = integer(value);
        if (parsed == null) statement.setNull(index, java.sql.Types.INTEGER);
        else statement.setInt(index, parsed);
    }

    private static void nullableDouble(PreparedStatement statement, int index, Object value)
            throws SQLException {
        Double parsed = number(value);
        if (parsed == null || !Double.isFinite(parsed))
            statement.setNull(index, java.sql.Types.REAL);
        else statement.setDouble(index, parsed);
    }

    private static Integer integer(Object value) {
        if (value == null || value instanceof JsonNode node && node.isMissingNode()) return null;
        if (value instanceof Number number) return number.intValue();
        try { return Integer.valueOf(value.toString().trim()); }
        catch (NumberFormatException exception) { return null; }
    }

    private static Double number(Object value) {
        if (value == null || value instanceof JsonNode node && !node.isNumber()) return null;
        if (value instanceof Number number) return number.doubleValue();
        if (value instanceof JsonNode node) return node.doubleValue();
        try { return Double.valueOf(value.toString().trim().replace(',', '.')); }
        catch (NumberFormatException exception) { return null; }
    }

    private static boolean truthy(Object value) {
        if (value == null) return false;
        if (value instanceof Number number) return number.intValue() != 0;
        String text = value.toString().trim().toLowerCase(Locale.ROOT);
        return text.equals("1") || text.equals("true") || text.equals("yes")
                || text.equals("budget") || text.equals("так");
    }

    private static String validDate(String value) {
        if (value == null) return null;
        String candidate = value.length() >= 10 ? value.substring(0, 10) : value;
        try { return LocalDate.parse(candidate).toString(); }
        catch (Exception ignored) { return null; }
    }

    private static String firstNonBlank(String first, String second) {
        if (first != null && !first.isBlank()) return first;
        return second == null || second.isBlank() ? null : second;
    }

    private static String quote(String identifier) {
        return "\"" + identifier.replace("\"", "\"\"") + "\"";
    }

    private static String encode(String value) {
        return java.net.URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private record ImportCounts(long offers, long applications, long scores) {
    }

    private static final class Source implements AutoCloseable {
        private final Connection connection;
        private final ImportConfiguration.Format format;
        private final String offerRelation;
        private final String applicationRelation;
        private final Set<String> tables;

        private Source(Connection connection, ImportConfiguration.Format format,
                       String offerRelation, String applicationRelation,
                       Set<String> tables) {
            this.connection = connection;
            this.format = format;
            this.offerRelation = offerRelation;
            this.applicationRelation = applicationRelation;
            this.tables = tables;
        }

        static Source open(ImportConfiguration configuration) throws Exception {
            if (configuration.format() == ImportConfiguration.Format.SQLITE) {
                Class.forName("org.sqlite.JDBC");
                String url = "jdbc:sqlite:file:" + configuration.sqliteSource()
                        .toAbsolutePath().toString().replace('\\', '/') + "?mode=ro";
                Connection connection = DriverManager.getConnection(url);
                try (Statement statement = connection.createStatement()) {
                    statement.execute("PRAGMA query_only=ON");
                }
                Set<String> tables = new LinkedHashSet<>();
                try (ResultSet rows = connection.getMetaData().getTables(
                        null, null, "%", new String[]{"TABLE"})) {
                    while (rows.next()) tables.add(rows.getString("TABLE_NAME"));
                }
                return new Source(connection, configuration.format(),
                        configuration.offersTable(), configuration.applicationsTable(),
                        Set.copyOf(tables));
            }

            Class.forName("org.duckdb.DuckDBDriver");
            Connection connection = DriverManager.getConnection("jdbc:duckdb:");
            try (Statement statement = connection.createStatement()) {
                statement.execute("CREATE TEMP VIEW import_offers AS SELECT * FROM "
                        + parquetRead(configuration.offerFiles()));
                statement.execute("CREATE TEMP VIEW import_applications AS SELECT * FROM "
                        + parquetRead(configuration.applicationFiles()));
            }
            return new Source(connection, configuration.format(),
                    "import_offers", "import_applications", Set.of());
        }

        Set<String> columns(String relation) throws SQLException {
            Set<String> columns = new LinkedHashSet<>();
            try (Statement statement = connection.createStatement();
                 ResultSet rows = statement.executeQuery(
                         "SELECT * FROM " + quote(relation) + " WHERE 1=0")) {
                ResultSetMetaData metadata = rows.getMetaData();
                for (int i = 1; i <= metadata.getColumnCount(); i++)
                    columns.add(metadata.getColumnLabel(i));
            }
            return Set.copyOf(columns);
        }

        long count(String relation) throws SQLException {
            try (Statement statement = connection.createStatement();
                 ResultSet rows = statement.executeQuery(
                         "SELECT COUNT(*) FROM " + quote(relation))) {
                return rows.next() ? rows.getLong(1) : 0;
            }
        }

        boolean hasExternalScores(Map<String, String> applications) throws SQLException {
            if (format != ImportConfiguration.Format.SQLITE
                    || applications.containsKey("subject_scores")) return false;
            if (!tables.stream().anyMatch(name -> name.equalsIgnoreCase("subject_scores")))
                return false;
            Set<String> columns = columns("subject_scores");
            Set<String> lower = new HashSet<>();
            columns.forEach(value -> lower.add(value.toLowerCase(Locale.ROOT)));
            return lower.contains("person_request_id")
                    && lower.contains("subject_name") && lower.contains("score");
        }

        long copyExternalScores(
                Map<String, String> applicationMapping,
                Map<String, Long> applicationIds,
                PreparedStatement insertScore
        ) throws SQLException {
            String applicationIdColumn = applicationMapping.get("application_id");
            long count = 0;
            try (Statement statement = connection.createStatement();
                 ResultSet rows = statement.executeQuery("""
                         SELECT person_request_id, subject_id, subject_name,
                                score, result_nmt
                         FROM subject_scores
                         """)) {
                while (rows.next()) {
                    String sourceId = rows.getObject(1).toString();
                    Long targetId = applicationIds.get(sourceId);
                    if (targetId == null) continue;
                    Integer subjectId = integer(rows.getObject(2));
                    Double score = number(rows.getObject(4));
                    if (score == null) continue;
                    addScore(insertScore, targetId, new SubjectScore(
                            subjectId, rows.getString(3), score,
                            truthy(rows.getObject(5))));
                    count++;
                }
            }
            return count;
        }

        @Override
        public void close() throws SQLException {
            connection.close();
        }

        private static String parquetRead(List<Path> files) {
            List<String> paths = files.stream()
                    .map(path -> "'" + path.toAbsolutePath().toString()
                            .replace("'", "''").replace('\\', '/') + "'")
                    .toList();
            String argument = paths.size() == 1 ? paths.get(0)
                    : "[" + String.join(",", paths) + "]";
            return "read_parquet(" + argument + ", union_by_name=true)";
        }
    }
}
