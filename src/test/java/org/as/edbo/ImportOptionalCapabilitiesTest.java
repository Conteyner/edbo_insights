package org.as.edbo;

import org.as.edbo.report.AnalyticsReportDataReader;

import org.as.edbo.importer.ImportCapabilities;

import org.as.edbo.importer.UniversalImportService;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.List;
import java.util.Map;

public final class ImportOptionalCapabilitiesTest {
    private ImportOptionalCapabilitiesTest() {
    }

    public static void main(String[] args) throws Exception {
        Class.forName("org.sqlite.JDBC");
        Path root = Files.createTempDirectory("edbo-optional-import-");
        Path source = root.resolve("minimal.sqlite");
        try (Connection connection = DriverManager.getConnection("jdbc:sqlite:" + source);
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE offers(offer_id TEXT, institution TEXT)");
            statement.execute("CREATE TABLE applications(application_id TEXT, offer_id TEXT, person_uid TEXT)");
            statement.execute("INSERT INTO offers VALUES('offer-1','Minimal University')");
            statement.execute("INSERT INTO applications VALUES('app-1','offer-1','uid-1')");
        }
        Path manifest = root.resolve("manifest.json");
        Files.writeString(manifest, """
                {"schemaVersion":1,"datasetId":"minimal","format":"sqlite",
                 "source":"minimal.sqlite"}
                """);
        Path target = root.resolve("working.sqlite");
        UniversalImportService.run(manifest, target, false);

        try (Connection connection = DriverManager.getConnection("jdbc:sqlite:" + target)) {
            ImportCapabilities capabilities = ImportCapabilities.read(connection);
            check(capabilities.peopleView(), "provided person_uid enables people");
            check(capabilities.completeUniversityNetwork(), "provided person_uid enables network");
            check(!capabilities.dateFilter() && !capabilities.dateTrends(), "missing dates");
            check(!capabilities.competitionScoreFilter(), "missing score");
            check(!capabilities.priorityFilter(), "missing priority");
            Map<String, Object> analytics = AnalyticsReportDataReader.read(connection);
            @SuppressWarnings("unchecked")
            Map<String, Object> filter = (Map<String, Object>) analytics.get("filterData");
            check(List.of("undated").equals(filter.get("dates")), "undated cohort");
            @SuppressWarnings("unchecked")
            Map<String, Object> facts = (Map<String, Object>) filter.get("applicationFacts");
            check(((List<?>) facts.get("rows")).size() == 1, "undated fact retained");
        }

        long before = applicationCount(target);
        try (Connection connection = DriverManager.getConnection("jdbc:sqlite:" + source);
             Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO applications VALUES('app-bad','missing-offer','uid-2')");
        }
        boolean failed = false;
        try {
            UniversalImportService.run(manifest, target, false);
        } catch (IllegalArgumentException expected) {
            failed = true;
        }
        check(failed, "orphan source application rejected");
        check(applicationCount(target) == before, "failed import leaves target unchanged");
        check(!Files.exists(target.resolveSibling(target.getFileName() + ".importing")),
                "failed staging removed");
        System.out.println("ImportOptionalCapabilitiesTest: OK");
    }

    private static long applicationCount(Path database) throws Exception {
        try (Connection connection = DriverManager.getConnection("jdbc:sqlite:" + database);
             Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery("SELECT COUNT(*) FROM applications")) {
            return resultSet.next() ? resultSet.getLong(1) : 0;
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
