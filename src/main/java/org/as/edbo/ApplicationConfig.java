package org.as.edbo;

import org.as.edbo.report.ReportNameMode;

import java.nio.file.Path;

public final class ApplicationConfig {
    private ApplicationConfig() {
    }

    public static final Path DATA_DIRECTORY = Path.of(
            System.getProperty("edbo.dataDir", "edbo-data")
    );

    public static final Path DATABASE_PATH = DATA_DIRECTORY.resolve(
            System.getProperty("edbo.databaseName", "edbo.db")
    );

    public static final Path PARQUET_OFFERS_FILE = optionalPathProperty(
            "edbo.parquetOffers"
    );

    public static final Path PARQUET_APPLICATIONS_FILE = optionalPathProperty(
            "edbo.parquetApplications"
    );

    public static final boolean IMPORT_LEGACY_JSON = Boolean.parseBoolean(
            System.getProperty("edbo.importLegacyJson", "false")
    );

    public static final Path IMPORT_MANIFEST = optionalPathProperty(
            "edbo.importManifest"
    );

    public static final boolean IMPORT_DRY_RUN = Boolean.parseBoolean(
            System.getProperty("edbo.importDryRun", "false")
    );

    public static final Path GITHUB_EXPORT_DIRECTORY = optionalPathProperty(
            "edbo.githubExportDirectory"
    );
    public static final ReportNameMode REPORT_NAME_MODE = ReportNameMode.parse(
            System.getProperty("edbo.reportNames", "initials")
    );


    public static final Path REPORT_DIRECTORY = reportDirectoryProperty();

    public static final boolean GENERATE_REPORT = Boolean.parseBoolean(
            System.getProperty("edbo.generateReport", "true")
    );

    public static final boolean OPEN_REPORT = Boolean.parseBoolean(
            System.getProperty("edbo.openReport", "true")
    );

    static {
        if ((PARQUET_OFFERS_FILE == null) != (PARQUET_APPLICATIONS_FILE == null)) {
            throw new IllegalArgumentException(
                    "For Parquet import, specify both edbo.parquetOffers and "
                            + "edbo.parquetApplications."
            );
        }
        if (REPORT_NAME_MODE == ReportNameMode.FULL
                && GITHUB_EXPORT_DIRECTORY != null) {
            throw new IllegalArgumentException(
                    "edbo.reportNames=full cannot be combined with "
                            + "edbo.githubExportDirectory. Generate the local report separately."
            );
        }
    }

    public static boolean hasParquetImport() {
        return PARQUET_OFFERS_FILE != null;
    }

    private static Path reportDirectoryProperty() {
        String value = System.getProperty("edbo.reportDirectory", "report").trim();
        if (value.isEmpty()) {
            return DATA_DIRECTORY.resolve("report");
        }

        Path requested = Path.of(value);
        return requested.isAbsolute() ? requested : DATA_DIRECTORY.resolve(requested);
    }

    private static Path optionalPathProperty(String name) {
        String value = System.getProperty(name, "").trim();
        return value.isEmpty() ? null : Path.of(value);
    }
}
