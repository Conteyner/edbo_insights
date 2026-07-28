package org.as.edbo;

import org.as.edbo.report.ReportDirectoryGuardTest;
import org.junit.jupiter.api.Test;

final class LegacyMainTests {

    @Test
    void analyticsRanks() {
        AnalyticsRankTest.main(new String[0]);
    }

    @Test
    void identityUtilities() {
        IdentityUtilTest.main(new String[0]);
    }

    @Test
    void reportConfiguration() {
        ReportConfigurationTest.main(new String[0]);
    }

    @Test
    void reportDirectorySafety() throws Exception {
        ReportDirectoryGuardTest.main(new String[0]);
    }

    @Test
    void optionalImportCapabilities() throws Exception {
        ImportOptionalCapabilitiesTest.main(new String[0]);
    }

    @Test
    void universalImportService() throws Exception {
        UniversalImportServiceTest.main(new String[0]);
    }
}
