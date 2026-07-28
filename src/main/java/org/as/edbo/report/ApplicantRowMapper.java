package org.as.edbo.report;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

final class ApplicantRowMapper {
    private ApplicantRowMapper() {
    }
    static Map<String, Object> applicationFrom(
            ResultSet resultSet
    ) throws SQLException {
        Map<String, Object> application =
                new LinkedHashMap<>();

        application.put(
                "personRequestId",
                resultSet.getLong(
                        "person_request_id"
                )
        );
        application.put(
                "offerCode",
                safe(
                        resultSet.getString(
                                "offer_code"
                        )
                )
        );
        application.put(
                "position",
                nullableInteger(
                        resultSet,
                        "position"
                )
        );
        application.put(
                "priority",
                nullableInteger(
                        resultSet,
                        "priority"
                )
        );
        application.put(
                "competitionScore",
                nullableDouble(
                        resultSet,
                        "competition_score"
                )
        );
        application.put(
                "statusId",
                nullableInteger(
                        resultSet,
                        "status_id"
                )
        );
        application.put(
                "claimForBudget",
                resultSet.getInt(
                        "claim_for_budget"
                ) == 1
        );
        application.put(
                "firstSeenDate",
                safe(resultSet.getString("first_seen_date"))
        );
        application.put(
                "firstSeenSlot",
                safe(resultSet.getString("first_seen_slot"))
        );
        application.put(
                "lastChangedDate",
                safe(resultSet.getString("last_changed_date"))
        );
        application.put(
                "lastChangedSlot",
                safe(resultSet.getString("last_changed_slot"))
        );
        application.put(
                "confirmDate",
                safe(resultSet.getString("confirm_date"))
        );
        application.put(
                "institution",
                safe(
                        resultSet.getString(
                                "institution"
                        )
                )
        );
        application.put(
                "speciality",
                safe(
                        resultSet.getString(
                                "speciality"
                        )
                )
        );
        application.put(
                "educationProgram",
                safe(
                        resultSet.getString(
                                "education_program"
                        )
                )
        );
        application.put(
                "offerName",
                safe(
                        resultSet.getString(
                                "offer_name"
                        )
                )
        );
        application.put(
                "studyForm",
                safe(
                        resultSet.getString(
                                "study_form"
                        )
                )
        );
        application.put(
                "url",
                safe(
                        resultSet.getString("url")
                )
        );

        return application;
    }

    static String displayName(
            ResultSet resultSet,
            ReportNameMode nameMode,
            long displayNumber
    ) throws SQLException {
        String persistentDisplay = safe(resultSet.getString("person_display_name"));
        if (nameMode == ReportNameMode.HIDDEN) {
            return "Applicant #" + displayNumber;
        }
        String fullName = String.join(
                        " ",
                        safe(resultSet.getString("last_name")),
                        safe(resultSet.getString("first_name")),
                        safe(resultSet.getString("middle_name"))
                )
                .replaceAll("\\s+", " ")
                .trim();
        if (nameMode == ReportNameMode.FULL) {
            return fullName.isBlank() ? persistentDisplay : fullName;
        }
        if (!persistentDisplay.isBlank()) {
            return persistentDisplay;
        }
        return String.join(
                        " ",
                        safe(resultSet.getString("last_name")),
                        initial(resultSet.getString("first_name")),
                        initial(resultSet.getString("middle_name"))
                )
                .replaceAll("\\s+", " ")
                .trim();
    }

    static String initial(String rawValue) {
        String value = safe(rawValue).trim();
        if (value.isEmpty()) return "";
        int end = value.offsetByCodePoints(0, 1);
        return value.substring(0, end).toUpperCase(Locale.ROOT) + ".";
    }

    static Integer nullableInteger(
            ResultSet resultSet,
            String column
    ) throws SQLException {
        int value = resultSet.getInt(column);

        return resultSet.wasNull()
                ? null
                : value;
    }

    static Double nullableDouble(
            ResultSet resultSet,
            String column
    ) throws SQLException {
        double value = resultSet.getDouble(column);

        return resultSet.wasNull()
                ? null
                : value;
    }

    static String safe(String value) {
        return value == null ? "" : value;
    }

}
