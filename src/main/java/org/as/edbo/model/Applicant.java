package org.as.edbo.model;

import java.util.List;

public record Applicant(
        long personRequestId,
        Integer position,
        String lastName,
        String firstName,
        String middleName,
        Integer priority,
        Double competitionScore,
        Integer statusId,
        boolean claimForBudget,
        String firstSeenDate,
        String firstSeenSlot,
        String lastChangedDate,
        String lastChangedSlot,
        String confirmDate,
        List<SubjectScore> subjects
) {
    public String fullName() {
        return String.join(
                        " ",
                        nullToEmpty(lastName),
                        nullToEmpty(firstName),
                        nullToEmpty(middleName)
                )
                .replaceAll("\\s+", " ")
                .trim();
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }
}
