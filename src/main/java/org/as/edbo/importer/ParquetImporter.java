package org.as.edbo.importer;

import org.as.edbo.DatabaseStore;


import org.as.edbo.identity.SubjectScoreRules;
import org.as.edbo.identity.PersonIdentityStore;
import org.as.edbo.identity.IdentityUtil;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.as.edbo.model.Applicant;
import org.as.edbo.model.OfferSnapshot;
import org.as.edbo.model.SubjectScore;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

public final class ParquetImporter {
    private static final int SQLITE_BATCH_SIZE = 750;

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static final Set<String> OFFER_COLUMNS = Set.of(
            "offer_id",
            "url",
            "university_name",
            "speciality_code",
            "speciality_name",
            "program_name",
            "education_form_id",
            "scraped_at"
    );

    private static final Set<String> APPLICATION_COLUMNS = Set.of(
            "offer_id",
            "req_key",
            "person_request_n",
            "person_request_status_id",
            "last_name",
            "first_name",
            "middle_name",
            "priority",
            "konkurs_value",
            "is_claim_for_budget",
            "scores_json"
    );

    private static final Set<String> APPLICATION_TIMELINE_COLUMNS = Set.of(
            "first_seen_date",
            "first_seen_slot",
            "last_changed_date",
            "last_changed_slot",
            "confirm_date"
    );

    private ParquetImporter() {
    }

    public static ImportResult importFiles(
            DatabaseStore database,
            Path offersFile,
            Path applicationsFile
    ) throws Exception {
        Objects.requireNonNull(database, "database");

        Path normalizedOffers = validateFile(
                offersFile,
                "offers"
        );
        Path normalizedApplications = validateFile(
                applicationsFile,
                "applications"
        );

        Class.forName("org.duckdb.DuckDBDriver");

        try (Connection source =
                     DriverManager.getConnection("jdbc:duckdb:")) {
            Set<String> offerColumns = readColumns(
                    source,
                    normalizedOffers
            );
            validateColumns(
                    offerColumns,
                    OFFER_COLUMNS,
                    "offers"
            );
            Set<String> applicationColumns = readColumns(
                    source,
                    normalizedApplications
            );
            validateColumns(
                    applicationColumns,
                    APPLICATION_COLUMNS,
                    "applications"
            );

            Map<Long, SourceOffer> offers = readOffers(
                    source,
                    normalizedOffers
            );

            ImportCounters counters = new ImportCounters();
            List<ImportOffer> pendingOffers = new ArrayList<>(
                    SQLITE_BATCH_SIZE
            );

            importApplications(
                    source,
                    normalizedApplications,
                    offers,
                    database,
                    counters,
                    pendingOffers,
                    applicationColumns
            );

            for (SourceOffer offer : offers.values()) {
                if (counters.seenApplicationOfferIds.contains(offer.id())) {
                    continue;
                }

                queueOffer(
                        database,
                        offer,
                        List.of(),
                        counters,
                        pendingOffers
                );
            }

            flushOfferBatch(
                    database,
                    pendingOffers,
                    counters
            );

            return new ImportResult(
                    offers.size(),
                    counters.importedOffers,
                    counters.importedApplications,
                    counters.skippedApplications,
                    counters.failedOffers
            );
        }
    }

    private static Path validateFile(
            Path path,
            String tableName
    ) {
        if (path == null) {
            throw new IllegalArgumentException(
                    "path to the Parquet has not been specified "
                            + tableName
            );
        }

        Path normalized = path.toAbsolutePath().normalize();

        if (!Files.isRegularFile(normalized)) {
            throw new IllegalArgumentException(
                    "Parquet "
                            + tableName
                            + " not found: "
                            + normalized
            );
        }

        return normalized;
    }

    private static Set<String> readColumns(
            Connection source,
            Path path
    ) throws SQLException {
        Set<String> actualColumns = new HashSet<>();

        try (
                Statement statement = source.createStatement();
                ResultSet resultSet = statement.executeQuery(
                        "DESCRIBE SELECT * FROM "
                                + parquetTable(path)
                )
        ) {
            while (resultSet.next()) {
                actualColumns.add(
                        resultSet.getString(1)
                                .toLowerCase(Locale.ROOT)
                );
            }
        }

        return Set.copyOf(actualColumns);
    }

    private static void validateColumns(
            Set<String> actualColumns,
            Set<String> requiredColumns,
            String tableName
    ) {

        Set<String> missing = new HashSet<>(requiredColumns);
        missing.removeAll(actualColumns);

        if (!missing.isEmpty()) {
            throw new IllegalArgumentException(
                    "Parquet "
                            + tableName
                            + " no columns: "
                            + String.join(", ", missing)
            );
        }
    }

    private static Map<Long, SourceOffer> readOffers(
            Connection source,
            Path offersFile
    ) throws SQLException {
        Map<Long, SourceOffer> offers = new LinkedHashMap<>();

        String query = """
                SELECT
                    offer_id,
                    url,
                    university_name,
                    speciality_code,
                    speciality_name,
                    program_name,
                    education_form_id,
                    scraped_at
                FROM %s
                ORDER BY offer_id
                """.formatted(parquetTable(offersFile));

        try (
                Statement statement = source.createStatement();
                ResultSet resultSet = statement.executeQuery(query)
        ) {
            while (resultSet.next()) {
                long id = requiredLong(resultSet, "offer_id");

                if (id <= 0L) {
                    continue;
                }

                String offerCode = Long.toString(id);
                String institution = string(resultSet, "university_name");
                String speciality = joinNonBlank(
                        string(resultSet, "speciality_code"),
                        string(resultSet, "speciality_name")
                );
                String program = string(resultSet, "program_name");
                String pageTitle = firstNonBlank(
                        program,
                        speciality,
                        "Конкурсна пропозиція " + offerCode
                );

                if (!institution.isBlank()) {
                    pageTitle += " — " + institution;
                }

                String url = string(resultSet, "url");

                offers.put(
                        id,
                        new SourceOffer(
                                id,
                                offerCode,
                                url,
                                pageTitle,
                                institution,
                                program,
                                speciality,
                                program,
                                educationFormName(
                                        nullableInteger(
                                                resultSet,
                                                "education_form_id"
                                        )
                                ),
                                string(resultSet, "scraped_at")
                        )
                );
            }
        }

        if (offers.isEmpty()) {
            throw new IllegalArgumentException(
                    "Parquet offers no correct offer_id"
            );
        }

        return offers;
    }

    private static void importApplications(
            Connection source,
            Path applicationsFile,
            Map<Long, SourceOffer> offers,
            DatabaseStore database,
            ImportCounters counters,
            List<ImportOffer> pendingOffers,
            Set<String> availableColumns
    ) throws SQLException {
        String query = """
                SELECT
                    offer_id,
                    req_key,
                    person_request_n,
                    person_request_status_id,
                    last_name,
                    first_name,
                    middle_name,
                    priority,
                    konkurs_value,
                    is_claim_for_budget,
                    scores_json,
                    %s AS first_seen_date,
                    %s AS first_seen_slot,
                    %s AS last_changed_date,
                    %s AS last_changed_slot,
                    %s AS confirm_date
                FROM %s
                ORDER BY offer_id, req_key
                """.formatted(
                optionalColumn(availableColumns, "first_seen_date"),
                optionalColumn(availableColumns, "first_seen_slot"),
                optionalColumn(availableColumns, "last_changed_date"),
                optionalColumn(availableColumns, "last_changed_slot"),
                optionalColumn(availableColumns, "confirm_date"),
                parquetTable(applicationsFile)
        );

        try (
                Statement statement = source.createStatement();
                ResultSet resultSet = statement.executeQuery(query)
        ) {
            long currentOfferId = Long.MIN_VALUE;
            SourceOffer currentOffer = null;
            List<Applicant> currentApplicants = new ArrayList<>();
            Set<Long> currentRequestIds = new HashSet<>();

            while (resultSet.next()) {
                long offerId = requiredLong(resultSet, "offer_id");

                if (offerId != currentOfferId) {
                    if (currentOffer != null) {
                        counters.seenApplicationOfferIds.add(
                                currentOffer.id()
                        );
                        queueOffer(
                                database,
                                currentOffer,
                                currentApplicants,
                                counters,
                                pendingOffers
                        );
                    }

                    currentOfferId = offerId;
                    currentOffer = offers.get(offerId);
                    currentApplicants = new ArrayList<>();
                    currentRequestIds = new HashSet<>();
                }

                if (currentOffer == null) {
                    counters.skippedApplications++;
                    continue;
                }

                Applicant applicant = applicantFrom(resultSet);

                if (
                        applicant == null ||
                        !currentRequestIds.add(
                                applicant.personRequestId()
                        )
                ) {
                    counters.skippedApplications++;
                    continue;
                }

                currentApplicants.add(applicant);
            }

            if (currentOffer != null) {
                counters.seenApplicationOfferIds.add(
                        currentOffer.id()
                );
                queueOffer(
                        database,
                        currentOffer,
                        currentApplicants,
                        counters,
                        pendingOffers
                );
            }
        }
    }

    private static Applicant applicantFrom(ResultSet resultSet)
            throws SQLException {
        long requestId = requiredLong(resultSet, "req_key");

        if (requestId <= 0L) {
            return null;
        }

        Long claimForBudget = nullableLong(
                resultSet,
                "is_claim_for_budget"
        );

        return new Applicant(
                requestId,
                nullableInteger(resultSet, "person_request_n"),
                string(resultSet, "last_name"),
                string(resultSet, "first_name"),
                string(resultSet, "middle_name"),
                nullableInteger(resultSet, "priority"),
                nullableDouble(resultSet, "konkurs_value"),
                nullableInteger(
                        resultSet,
                        "person_request_status_id"
                ),
                claimForBudget != null && claimForBudget != 0L,
                string(resultSet, "first_seen_date"),
                string(resultSet, "first_seen_slot"),
                string(resultSet, "last_changed_date"),
                string(resultSet, "last_changed_slot"),
                string(resultSet, "confirm_date"),
                parseScores(string(resultSet, "scores_json"))
        );
    }

    private static String optionalColumn(
            Set<String> availableColumns,
            String column
    ) {
        if (!APPLICATION_TIMELINE_COLUMNS.contains(column)) {
            throw new IllegalArgumentException(
                    "Unknown Additional Parquet Column: " + column
            );
        }

        return availableColumns.contains(column) ? column : "NULL";
    }

    private static List<SubjectScore> parseScores(String scoresJson) {
        if (scoresJson == null || scoresJson.isBlank()) {
            return List.of();
        }

        try {
            JsonNode root = MAPPER.readTree(scoresJson);

            if (!root.isObject()) {
                return List.of();
            }

            List<SubjectScore> scores = new ArrayList<>();
            var fields = root.fields();

            while (fields.hasNext()) {
                Map.Entry<String, JsonNode> entry = fields.next();
                Double score = number(entry.getValue());

                if (score == null) {
                    continue;
                }

                Integer subjectId = integer(entry.getKey());
                if (SubjectScoreRules.isTechnicalSubjectId(subjectId)) continue;
                String subjectName = subjectId == null
                        ? "Предмет " + entry.getKey()
                        : "Предмет #" + subjectId;

                scores.add(
                        new SubjectScore(
                                subjectId,
                                subjectName,
                                score,
                                true
                        )
                );
            }

            return List.copyOf(scores);

        } catch (Exception ignored) {
            return List.of();
        }
    }

    private static void queueOffer(
            DatabaseStore database,
            SourceOffer offer,
            List<Applicant> applicants,
            ImportCounters counters,
            List<ImportOffer> pendingOffers
    ) {
        pendingOffers.add(
                new ImportOffer(
                        offer,
                        List.copyOf(applicants)
                )
        );

        if (pendingOffers.size() >= SQLITE_BATCH_SIZE) {
            flushOfferBatch(
                    database,
                    pendingOffers,
                    counters
            );
        }
    }

    private static void flushOfferBatch(
            DatabaseStore database,
            List<ImportOffer> pendingOffers,
            ImportCounters counters
    ) {
        if (pendingOffers.isEmpty()) {
            return;
        }

        List<ImportOffer> batch = List.copyOf(pendingOffers);
        pendingOffers.clear();

        try {
            List<OfferSnapshot> snapshots = batch.stream()
                    .map(offer -> snapshotFrom(
                            database,
                            offer.offer(),
                            offer.applicants()
                    ))
                    .toList();

            database.saveSnapshotsBatch(snapshots);

            for (ImportOffer offer : batch) {
                recordImported(offer, counters);
            }

        } catch (Exception batchFailure) {
            System.err.println(
                    "Parquet import package was not saved, "
                            + "repeat the sentences one by one: "
                            + batchFailure.getMessage()
            );

            for (ImportOffer offer : batch) {
                saveOffer(
                        database,
                        offer.offer(),
                        offer.applicants(),
                        counters
                );
            }
        }
    }

    private static void saveOffer(
            DatabaseStore database,
            SourceOffer offer,
            List<Applicant> applicants,
            ImportCounters counters
    ) {
        try {
            database.saveSnapshot(
                    snapshotFrom(database, offer, applicants)
            );

            recordImported(
                    new ImportOffer(offer, applicants),
                    counters
            );

        } catch (Exception exception) {
            counters.failedOffers++;
            database.recordFailure(
                    "PARQUET_IMPORT",
                    offer.offerCode(),
                    offer.url(),
                    exception.toString()
            );
        }
    }

    private static OfferSnapshot snapshotFrom(
            DatabaseStore database,
            SourceOffer offer,
            List<Applicant> applicants
    ) {
        String existingUrl = database.urlForCard(
                offer.offerCode()
        );
        String url = firstNonBlank(existingUrl, offer.url());
        String collectedAt = firstNonBlank(
                offer.scrapedAt(),
                Instant.now().toString()
        );

        return new OfferSnapshot(
                url,
                offer.pageTitle(),
                offer.offerCode(),
                offer.institution(),
                offer.offerName(),
                offer.speciality(),
                offer.educationProgram(),
                offer.studyForm(),
                collectedAt,
                List.copyOf(applicants)
        );
    }

    private static void recordImported(
            ImportOffer offer,
            ImportCounters counters
    ) {
        counters.importedOfferIds.add(offer.offer().id());
        counters.importedOffers++;
        counters.importedApplications += offer.applicants().size();

        if (counters.importedOffers % 250 == 0) {
            System.out.printf(
                    "Import Parquet: offers %d, applications %d%n",
                    counters.importedOffers,
                    counters.importedApplications
            );
        }
    }

    private static String parquetTable(Path path) {
        String normalized = path.toAbsolutePath()
                .normalize()
                .toString()
                .replace('\\', '/');

        return "read_parquet('"
                + normalized.replace("'", "''")
                + "')";
    }

    private static long requiredLong(
            ResultSet resultSet,
            String column
    ) throws SQLException {
        Long value = nullableLong(resultSet, column);

        if (value == null) {
            throw new SQLException(
                    "Empty numeric field Parquet: " + column
            );
        }

        return value;
    }

    private static Long nullableLong(
            ResultSet resultSet,
            String column
    ) throws SQLException {
        Object value = resultSet.getObject(column);

        if (value == null) {
            return null;
        }

        if (value instanceof Number number) {
            return number.longValue();
        }

        try {
            return Long.parseLong(value.toString());

        } catch (NumberFormatException exception) {
            return null;
        }
    }

    private static Integer nullableInteger(
            ResultSet resultSet,
            String column
    ) throws SQLException {
        Long value = nullableLong(resultSet, column);

        if (value == null || value < Integer.MIN_VALUE ||
                value > Integer.MAX_VALUE) {
            return null;
        }

        return value.intValue();
    }

    private static Double nullableDouble(
            ResultSet resultSet,
            String column
    ) throws SQLException {
        return number(resultSet.getObject(column));
    }

    private static Double number(Object value) {
        if (value == null) {
            return null;
        }

        if (value instanceof Number number) {
            return number.doubleValue();
        }

        if (value instanceof JsonNode node && node.isNumber()) {
            return node.doubleValue();
        }

        try {
            return Double.parseDouble(value.toString());

        } catch (NumberFormatException exception) {
            return null;
        }
    }

    private static Integer integer(String value) {
        try {
            return Integer.valueOf(value);

        } catch (NumberFormatException exception) {
            return null;
        }
    }

    private static String string(
            ResultSet resultSet,
            String column
    ) throws SQLException {
        Object value = resultSet.getObject(column);

        return value == null ? "" : value.toString().trim();
    }

    private static String educationFormName(Integer formId) {
        if (formId == null) {
            return "";
        }

        return switch (formId) {
            case 1 -> "Денна";
            case 2 -> "Заочна";
            case 3 -> "Вечірня";
            case 4 -> "Дистанційна";
            default -> "Форма навчання #" + formId;
        };
    }

    private static String joinNonBlank(
            String first,
            String second
    ) {
        return (safe(first) + " " + safe(second))
                .replaceAll("\\s+", " ")
                .trim();
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value.trim();
            }
        }

        return "";
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }

    public record ImportResult(
            int sourceOffers,
            int importedOffers,
            long importedApplications,
            long skippedApplications,
            int failedOffers
    ) {
    }

    private record SourceOffer(
            long id,
            String offerCode,
            String url,
            String pageTitle,
            String institution,
            String offerName,
            String speciality,
            String educationProgram,
            String studyForm,
            String scrapedAt
    ) {
    }

    private record ImportOffer(
            SourceOffer offer,
            List<Applicant> applicants
    ) {
    }

    private static final class ImportCounters {
        private final Set<Long> importedOfferIds = new HashSet<>();
        private final Set<Long> seenApplicationOfferIds = new HashSet<>();
        private int importedOffers;
        private long importedApplications;
        private long skippedApplications;
        private int failedOffers;
    }
}
