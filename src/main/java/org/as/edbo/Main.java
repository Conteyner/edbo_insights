package org.as.edbo;

import org.as.edbo.importer.UniversalImportService;

import org.as.edbo.importer.ParquetImporter;

import java.awt.Desktop;
import java.io.IOException;
import java.nio.file.Path;

public final class Main {
    private Main() {
    }

    public static void main(String[] args) throws Exception {
        long startTime = System.nanoTime();

        if (ApplicationConfig.IMPORT_MANIFEST != null) {
            UniversalImportService.ImportResult result = UniversalImportService.run(
                    ApplicationConfig.IMPORT_MANIFEST,
                    ApplicationConfig.DATABASE_PATH,
                    ApplicationConfig.IMPORT_DRY_RUN
            );
            printImportResult(result);
            if (result.dryRun()) return;
        }

        try (DatabaseStore database = new DatabaseStore(ApplicationConfig.DATABASE_PATH)) {
            System.out.println("SQLite database: " + database.databasePath());
            importLocalData(database);
            database.refreshPersistentIdentities();
            printStatistics(database);

            if (ApplicationConfig.GENERATE_REPORT) {
                database.generateHtmlReport(
                        ApplicationConfig.REPORT_DIRECTORY,
                        ApplicationConfig.REPORT_NAME_MODE
                );
                Path reportFile = ApplicationConfig.REPORT_DIRECTORY
                        .resolve("index.html")
                        .toAbsolutePath();
                System.out.println("HTML report: " + reportFile);

                if (ApplicationConfig.OPEN_REPORT) {
                    openReport(reportFile);
                }

                if (ApplicationConfig.GITHUB_EXPORT_DIRECTORY != null
                        && !ApplicationConfig.GITHUB_EXPORT_DIRECTORY.toAbsolutePath()
                        .normalize().equals(ApplicationConfig.REPORT_DIRECTORY
                                .toAbsolutePath().normalize())) {
                    database.generateHtmlReport(
                            ApplicationConfig.GITHUB_EXPORT_DIRECTORY,
                            ApplicationConfig.REPORT_NAME_MODE
                    );
                    System.out.println("GitHub static export: "
                            + ApplicationConfig.GITHUB_EXPORT_DIRECTORY
                            .toAbsolutePath().normalize());
                }
            }
        }

        long elapsedSeconds = (System.nanoTime() - startTime) / 1_000_000_000;
        System.out.printf(
                "Completed in %d h %d min %d s%n",
                elapsedSeconds / 3600,
                elapsedSeconds % 3600 / 60,
                elapsedSeconds % 60
        );
    }

    private static void printImportResult(UniversalImportService.ImportResult result) {
        System.out.println(result.dryRun() ? "Import dry-run passed." : "Import completed.");
        System.out.println("  Dataset: " + result.datasetId());
        System.out.println("  Source offers/applications: "
                + result.sourceOffers() + " / " + result.sourceApplications());
        System.out.println("  Offer mapping: " + result.offerMapping());
        System.out.println("  Application mapping: " + result.applicationMapping());
        System.out.println("  Capabilities: " + result.capabilities().asMap());
        for (String warning : result.warnings()) {
            System.out.println("  Warning: " + warning);
        }
        if (!result.dryRun()) {
            System.out.println("  Imported offers/applications/scores: "
                    + result.importedOffers() + " / "
                    + result.importedApplications() + " / "
                    + result.importedScores());
            System.out.println("  Working database: " + result.databasePath());
            if (result.backupPath() != null) {
                System.out.println("  Previous database backup: " + result.backupPath());
            }
        }
    }

    private static void importLocalData(DatabaseStore database) throws Exception {
        if (ApplicationConfig.IMPORT_LEGACY_JSON) {
            int imported = database.importLegacyJson(
                    ApplicationConfig.DATA_DIRECTORY.resolve("offers")
            );
            System.out.println("Imported legacy JSON files: " + imported);
        }

        if (!ApplicationConfig.hasParquetImport()) {
            return;
        }

        ParquetImporter.ImportResult result = ParquetImporter.importFiles(
                database,
                ApplicationConfig.PARQUET_OFFERS_FILE,
                ApplicationConfig.PARQUET_APPLICATIONS_FILE
        );
        System.out.printf(
                "Parquet import: source offers %d, imported offers %d, "
                        + "imported applications %d, skipped applications %d, "
                        + "failed offers %d%n",
                result.sourceOffers(),
                result.importedOffers(),
                result.importedApplications(),
                result.skippedApplications(),
                result.failedOffers()
        );
    }

    private static void printStatistics(DatabaseStore database) throws Exception {
        System.out.println();
        System.out.println("SQLite statistics:");
        System.out.println("  Completed offers: " + database.completedOfferCount());
        System.out.println("  Applications: " + database.applicationCount());
        System.out.println("  Subject scores: " + database.subjectScoreCount());
        System.out.println(
                "  Exact unique applicants: " + database.estimatedUniqueApplicantCount()
        );
        System.out.println(
                "  Unique names (lower estimate): " + database.estimatedUniqueNameCount()
        );
        System.out.println(
                "  Names with multiple exam signatures: "
                        + database.namesWithMultipleExamSignaturesCount()
        );
        System.out.println(
                "  Applications without a full identity marker: "
                        + database.applicationsWithoutIdentityCount()
        );
    }

    private static void openReport(Path reportFile) {
        try {
            if (!Desktop.isDesktopSupported()) {
                System.out.println("Open the local report manually: " + reportFile);
                return;
            }
            Desktop.getDesktop().browse(reportFile.toUri());
        } catch (IOException | UnsupportedOperationException | SecurityException exception) {
            System.out.println("Could not open the local report: " + exception.getMessage());
            System.out.println("Open it manually: " + reportFile);
        }
    }
}
