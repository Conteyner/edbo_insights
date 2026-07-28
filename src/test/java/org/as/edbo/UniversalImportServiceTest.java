package org.as.edbo;

import org.as.edbo.report.ReportNameMode;

import org.as.edbo.importer.ImportCapabilities;

import org.as.edbo.importer.UniversalImportService;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;

public final class UniversalImportServiceTest {
    private UniversalImportServiceTest() {
    }

    public static void main(String[] args) throws Exception {
        Class.forName("org.sqlite.JDBC");
        Path root = Files.createTempDirectory("edbo-import-test-");
        customSqliteRoundTrip(root);
        parquetDryRun(root);
        optionalRealCompatibility(root);
        System.out.println("UniversalImportServiceTest: OK");
    }

    private static void customSqliteRoundTrip(Path root) throws Exception {
        Path source = root.resolve("foreign.sqlite");
        try (Connection connection = DriverManager.getConnection("jdbc:sqlite:" + source);
             Statement statement = connection.createStatement()) {
            statement.execute("""
                    CREATE TABLE catalog(
                        offer_ref TEXT PRIMARY KEY, school TEXT, link TEXT,
                        spec_code TEXT, spec_name TEXT, course TEXT, form TEXT)
                    """);
            statement.execute("""
                    CREATE TABLE requests(
                        request_ref TEXT PRIMARY KEY, offer_ref TEXT, stable_person TEXT,
                        family TEXT, given TEXT, patronymic TEXT, scores TEXT,
                        points REAL, prio INTEGER, budget INTEGER, observed TEXT)
                    """);
            statement.execute("""
                    INSERT INTO catalog VALUES
                    ('o-1','University A','https://example.test/o-1','F2',
                     'Software engineering','Bachelor SE','full-time'),
                    ('o-2','University B','https://example.test/o-2','F2',
                     'Software engineering','Bachelor SE','full-time')
                    """);
            statement.execute("""
                    INSERT INTO requests VALUES
                    ('a-1','o-1','person-source-7','Surname','Ivan','Ivanovych',
                     '{"1":170,"2":180,"3":190}',175.5,1,1,'2026-07-19'),
                    ('a-2','o-2','person-source-7','Surname','Ivan','Ivanovych',
                     '{"1":170,"2":180,"3":190}',174.0,2,0,'2026-07-20')
                    """);
        }
        long sourceBytes = Files.size(source);
        Path manifest = root.resolve("foreign-import.json");
        Files.writeString(manifest, """
                {
                  "schemaVersion": 1,
                  "datasetId": "foreign-test",
                  "format": "sqlite",
                  "source": "foreign.sqlite",
                  "offersTable": "catalog",
                  "applicationsTable": "requests",
                  "mapping": {
                    "offer.offer_id": "offer_ref",
                    "offer.university_name": "school",
                    "offer.url": "link",
                    "offer.speciality_code": "spec_code",
                    "offer.speciality_name": "spec_name",
                    "offer.program_name": "course",
                    "offer.education_form": "form",
                    "application.application_id": "request_ref",
                    "application.offer_id": "offer_ref",
                    "application.person_uid": "stable_person",
                    "application.last_name": "family",
                    "application.first_name": "given",
                    "application.middle_name": "patronymic",
                    "application.subject_scores": "scores",
                    "application.competition_score": "points",
                    "application.priority": "prio",
                    "application.claim_for_budget": "budget",
                    "application.first_seen_date": "observed"
                  }
                }
                """);
        Path target = root.resolve("working.sqlite");
        UniversalImportService.ImportResult dry = UniversalImportService.run(
                manifest, target, true);
        check(dry.dryRun(), "dry-run flag");
        check(dry.sourceOffers() == 2 && dry.sourceApplications() == 2,
                "dry-run counts");
        check(!Files.exists(target), "dry-run must not create target");
        check(dry.capabilities().completeUniversityNetwork(), "identity capability");

        UniversalImportService.ImportResult imported = UniversalImportService.run(
                manifest, target, false);
        check(imported.importedScores() == 6, "scores imported");
        check(Files.size(source) == sourceBytes, "source was changed");
        String uid;
        try (Connection connection = DriverManager.getConnection("jdbc:sqlite:" + target);
             Statement statement = connection.createStatement()) {
            check(scalar(statement, "SELECT COUNT(*) FROM offers") == 2, "offer count");
            check(scalar(statement, "SELECT COUNT(*) FROM applications") == 2,
                    "application count");
            check(scalar(statement, "SELECT COUNT(DISTINCT person_id) FROM applications") == 1,
                    "source person uid must merge applications");
            try (ResultSet row = statement.executeQuery(
                    "SELECT person_uid, display_name FROM persons")) {
                check(row.next(), "person row");
                uid = row.getString(1);
                check(uid.equals("person-source-7"), "source uid retained");
                check(row.getString(2).equals("Surname I. I."), "initial-only display name");
            }
            check(ImportCapabilities.read(connection).dateTrends(), "two-date trends");
        }

        UniversalImportService.run(manifest, target, false);
        try (Connection connection = DriverManager.getConnection("jdbc:sqlite:" + target);
             Statement statement = connection.createStatement();
             ResultSet row = statement.executeQuery("SELECT person_uid FROM persons")) {
            check(row.next() && uid.equals(row.getString(1)), "person_uid stable on reimport");
        }

        Path report = root.resolve("static-report");
        Path fullNameReport = root.resolve("full-name-report");
        Path hiddenNameReport = root.resolve("hidden-name-report");
        try (DatabaseStore database = new DatabaseStore(target)) {
            database.generateHtmlReport(report);
            database.generateHtmlReport(fullNameReport, ReportNameMode.FULL);
            database.generateHtmlReport(hiddenNameReport, ReportNameMode.HIDDEN);
        }
        check(Files.readString(report.resolve("data/people-index-0.js"))
                .contains("Surname I. I."), "initial name mode");
        check(Files.readString(fullNameReport.resolve("data/people-index-0.js"))
                .contains("Surname Ivan Ivanovych"), "full name mode");
        check(Files.readString(hiddenNameReport.resolve("data/people-index-0.js"))
                .contains("Applicant #1"), "hidden name mode");
        check(Files.isRegularFile(report.resolve("manifest.json")), "static manifest");
        check(Files.isRegularFile(report.resolve("report.css")), "external stylesheet");
        check(Files.isRegularFile(report.resolve("report.js")), "external application script");
        check(Files.size(report.resolve("index.js")) < 64 * 1024,
                "index.js must remain a small loader");
        String reportHtml = Files.readString(report.resolve("index.html"));
        int baseScript = reportHtml.indexOf("<script src=\"data/report-base.js\"></script>");
        int peopleScript = reportHtml.indexOf("<script src=\"data/people-index-0.js\"></script>");
        int applicationScript = reportHtml.indexOf("<script src=\"report.js\"></script>");
        check(baseScript >= 0, "report base loaded directly from HTML");
        check(peopleScript > baseScript, "people index loaded after report base");
        check(applicationScript > peopleScript, "application starts after data shards");
        check(Files.readString(report.resolve("report.js"))
                        .contains("const report = window.EDBO_REPORT"),
                "external application script contains report bootstrap");
        check(!reportHtml.contains("<script src=\"index.js\"></script>"),
                "document.write loader must not be used by generated HTML");

        check(Files.isRegularFile(report.resolve("data/analytics-base.js")),
                "analytics shard");
        String reportBase = Files.readString(report.resolve("data/report-base.js"));
        check(reportBase.contains("\"version\":2"), "packed report schema version");
        check(reportBase.contains("EDBO_DECODE_PERSON_INDEX"), "index decoder emitted");
        String detailChunk = Files.readString(report.resolve("chunks/people-0.js"));
        check(detailChunk.contains(".map(window.EDBO_DECODE_PERSON_DETAIL)"),
                "detail chunks decode packed arrays lazily");
        check(!detailChunk.contains("\"institution\":"), "detail keys are not repeated");
        Path peopleShard;
        try (var files = Files.list(report.resolve("data"))) {
            peopleShard = files.filter(path -> path.getFileName().toString()
                            .startsWith("people-index-"))
                    .findFirst().orElseThrow();
        }
        check(Files.readString(peopleShard).contains("person-source-7"),
                "persistent uid in people index shard");
    }

    private static void parquetDryRun(Path root) throws Exception {
        Class.forName("org.duckdb.DuckDBDriver");
        Path offers = root.resolve("offers.parquet");
        Path applications = root.resolve("applications.parquet");
        try (Connection connection = DriverManager.getConnection("jdbc:duckdb:");
             Statement statement = connection.createStatement()) {
            statement.execute("COPY (SELECT 'p1' offer_id, 'University P' university_name, "
                    + "'D3' speciality_code, 'Management' speciality_name, "
                    + "'Management BA' program_name, 'full-time' education_form_id, "
                    + "'https://example.test/p1' url, TIMESTAMP '2026-07-19 10:00:00' scraped_at) "
                    + "TO '" + sqlPath(offers) + "' (FORMAT PARQUET)");
            statement.execute("COPY (SELECT 'r1' req_key, 'p1' offer_id, "
                    + "'10-99' last_name, 'Olena' first_name, 'Petrivna' middle_name, "
                    + "1 priority, 180.0 konkurs_value, 1 is_claim_for_budget, "
                    + "'{\"1\":180,\"2\":175}' scores_json, DATE '2026-07-19' first_seen_date) "
                    + "TO '" + sqlPath(applications) + "' (FORMAT PARQUET)");
        }
        Path manifest = root.resolve("parquet-import.json");
        Files.writeString(manifest, """
                {"schemaVersion":1,"datasetId":"parquet-test","format":"parquet",
                 "offers":"offers.parquet","applications":"applications.parquet"}
                """);
        UniversalImportService.ImportResult result = UniversalImportService.run(
                manifest, root.resolve("parquet-working.sqlite"), true);
        check(result.sourceOffers() == 1 && result.sourceApplications() == 1,
                "Parquet dry-run counts");
        check(result.capabilities().peopleView(), "Parquet identity capability");
    }

    private static void optionalRealCompatibility(Path root) throws Exception {
        Path current = Path.of("edbo-data", "edbo.db").toAbsolutePath();
        if (Files.isRegularFile(current) && Files.size(current) > 0) {
            Path manifest = root.resolve("current-real.json");
            Files.writeString(manifest, """
                    {"schemaVersion":1,"datasetId":"current-real","format":"sqlite",
                     "source":"%s"}
                    """.formatted(jsonPath(current)));
            UniversalImportService.ImportResult result = UniversalImportService.run(
                    manifest, root.resolve("unused-current.sqlite"), true);
            check(result.sourceOffers() > 0 && result.sourceApplications() > 0,
                    "current SQLite compatibility");
        }
        Path offers = Path.of("egor_db", "edbo_offers__offer.parquet").toAbsolutePath();
        Path applications = Path.of("egor_db", "edbo_applications__application.parquet")
                .toAbsolutePath();
        if (Files.isRegularFile(offers) && Files.isRegularFile(applications)) {
            Path manifest = root.resolve("egor-real.json");
            Files.writeString(manifest, """
                    {"schemaVersion":1,"datasetId":"egor-real","format":"parquet",
                     "offers":"%s","applications":"%s"}
                    """.formatted(jsonPath(offers), jsonPath(applications)));
            UniversalImportService.ImportResult result = UniversalImportService.run(
                    manifest, root.resolve("unused-egor.sqlite"), true);
            check(result.sourceOffers() > 0 && result.sourceApplications() > 0,
                    "Egor Parquet compatibility");
        }
    }

    private static long scalar(Statement statement, String sql) throws Exception {
        try (ResultSet resultSet = statement.executeQuery(sql)) {
            return resultSet.next() ? resultSet.getLong(1) : 0;
        }
    }

    private static String sqlPath(Path path) {
        return path.toAbsolutePath().toString().replace("'", "''").replace('\\', '/');
    }

    private static String jsonPath(Path path) {
        return path.toString().replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
