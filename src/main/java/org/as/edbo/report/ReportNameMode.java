package org.as.edbo.report;

import java.util.Locale;

public enum ReportNameMode {
    INITIALS,
    FULL,
    HIDDEN;

    public static ReportNameMode parse(String value) {
        String normalized = value == null
                ? "initials"
                : value.trim().toLowerCase(Locale.ROOT);
        return switch (normalized) {
            case "", "initials" -> INITIALS;
            case "full" -> FULL;
            case "hidden" -> HIDDEN;
            default -> throw new IllegalArgumentException(
                    "Unknown edbo.reportNames value '" + value
                            + "'. Expected initials, full, or hidden."
            );
        };
    }
}
