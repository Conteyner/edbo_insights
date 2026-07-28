package org.as.edbo;

import org.as.edbo.importer.ImportSchemaV1;

import org.as.edbo.report.ReportNameMode;

import java.util.Map;
import java.util.Set;

public final class ReportConfigurationTest {
    private ReportConfigurationTest() {
    }

    public static void main(String[] args) {
        check(ReportNameMode.parse(null) == ReportNameMode.INITIALS,
                "default name mode");
        check(ReportNameMode.parse(" FULL ") == ReportNameMode.FULL,
                "full name mode");
        check(ReportNameMode.parse("hidden") == ReportNameMode.HIDDEN,
                "hidden name mode");
        expectFailure(() -> ReportNameMode.parse("unsafe"),
                "Expected initials, full, or hidden");
        expectFailure(() -> ImportSchemaV1.resolve(
                        ImportSchemaV1.Role.OFFER,
                        Set.of("school_code", "school_title"),
                        Map.of()),
                "offer.offer_id (accepted aliases: offer_id, offer_code, id)");
        expectFailure(() -> ImportSchemaV1.resolve(
                        ImportSchemaV1.Role.OFFER,
                        Set.of("school_code", "school_title"),
                        Map.of()),
                "Available columns: school_code,school_title");
        System.out.println("ReportConfigurationTest: OK");
    }

    private static void expectFailure(Runnable action, String expected) {
        try {
            action.run();
            throw new AssertionError("Expected failure containing: " + expected);
        } catch (IllegalArgumentException exception) {
            check(exception.getMessage().contains(expected), exception.getMessage());
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
