package org.as.edbo;

import org.as.edbo.report.AnalyticsReportDataReader;

import java.util.LinkedHashMap;
import java.util.Map;

public final class AnalyticsRankTest {
    private AnalyticsRankTest() {
    }

    public static void main(String[] args) {
        Map<String, Long> applications = new LinkedHashMap<>();
        applications.put("Leader", 20L);
        applications.put("Tie B", 10L);
        applications.put("Tie A", 10L);
        applications.put("Fourth", 5L);
        applications.put("Zero", 0L);

        Map<String, Integer> ranks =
                AnalyticsReportDataReader.positiveCompetitionRanks(applications);
        expect(1, ranks.get("Leader"), "leader rank");
        expect(2, ranks.get("Tie A"), "first tied rank");
        expect(2, ranks.get("Tie B"), "second tied rank");
        expect(4, ranks.get("Fourth"), "competition rank after a tie");
        if (ranks.containsKey("Zero")) {
            throw new AssertionError("Zero applications must not receive a rank");
        }
    }

    private static void expect(int expected, Integer actual, String message) {
        if (actual == null || actual != expected) {
            throw new AssertionError(
                    message + ": expected " + expected + ", got " + actual
            );
        }
    }
}