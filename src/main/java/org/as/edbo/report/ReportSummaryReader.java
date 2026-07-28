package org.as.edbo.report;

import java.sql.*;
import java.util.*;

final class ReportSummaryReader {
    private ReportSummaryReader() {
    }
    static Map<String, Object> read(
            Connection connection
    ) throws SQLException {
        Map<String, Object> summary =
                new LinkedHashMap<>();

        long exactIdentities = queryLong(
                connection,
                "SELECT COUNT(*) FROM applicant_identities"
        );

        long uniqueNames = queryLong(
                connection,
                "SELECT COUNT(*) FROM applicant_name_groups"
        );

        summary.put("exactIdentities", exactIdentities);
        summary.put("uniqueNames", uniqueNames);
        summary.put(
                "possibleExtraIdentities",
                Math.max(0L, exactIdentities - uniqueNames)
        );

        summary.put(
                "completedOffers",
                queryLong(
                        connection,
                        """
                        SELECT COUNT(*)
                        FROM offers
                        WHERE status = 'DONE'
                        """
                )
        );

        summary.put(
                "applications",
                queryLong(
                        connection,
                        "SELECT COUNT(*) FROM applications"
                )
        );

        summary.put(
                "priorityAssignments",
                queryLong(
                        connection,
                        """
                        SELECT COUNT(*)
                        FROM (
                            SELECT
                                normalized_name,
                                exam_signature,
                                priority
                            FROM applications
                            WHERE normalized_name <> ''
                              AND exam_signature <> ''
                              AND priority IS NOT NULL
                              AND priority > 0
                            GROUP BY
                                normalized_name,
                                exam_signature,
                                priority
                        )
                        """
                )
        );

        summary.put(
                "subjectScores",
                queryLong(
                        connection,
                        "SELECT COUNT(*) FROM subject_scores"
                )
        );

        summary.put(
                "applicationsWithIdentity",
                queryLong(
                        connection,
                        """
                        SELECT COUNT(*)
                        FROM applications
                        WHERE normalized_name <> ''
                          AND exam_signature <> ''
                        """
                )
        );

        summary.put(
                "applicationsWithoutIdentity",
                queryLong(
                        connection,
                        """
                        SELECT COUNT(*)
                        FROM applications
                        WHERE normalized_name = ''
                           OR exam_signature = ''
                        """
                )
        );

        summary.put(
                "institutions",
                queryLong(
                        connection,
                        """
                        SELECT COUNT(DISTINCT institution)
                        FROM offers
                        WHERE status = 'DONE'
                          AND institution IS NOT NULL
                          AND TRIM(institution) <> ''
                        """
                )
        );

        summary.put(
                "specialities",
                queryLong(
                        connection,
                        """
                        SELECT COUNT(DISTINCT speciality)
                        FROM offers
                        WHERE status = 'DONE'
                          AND speciality IS NOT NULL
                          AND TRIM(speciality) <> ''
                        """
                )
        );

        summary.put(
                "namesWithMultipleSignatures",
                queryLong(
                        connection,
                        """
                        SELECT COUNT(*)
                        FROM applicant_name_groups
                        WHERE identity_count > 1
                        """
                )
        );
        summary.put(
                "dailyFirstSeen",
                readDailyFirstSeen(connection)
        );
        summary.put(
                "priorityStats",
                readPriorityStats(connection)
        );
        summary.put("analytics", AnalyticsReportDataReader.read(connection));

        return summary;
    }

    private static List<Map<String, Object>> readPriorityStats(
            Connection connection
    ) throws SQLException {
        String query = """
                SELECT
                    priority,
                    COUNT(
                        DISTINCT normalized_name
                            || char(31)
                            || exam_signature
                    ) AS people_count
                FROM applications
                WHERE normalized_name <> ''
                  AND exam_signature <> ''
                  AND priority IS NOT NULL
                  AND priority > 0
                GROUP BY priority
                ORDER BY priority
                """;

        List<Map<String, Object>> result = new ArrayList<>();

        try (
                PreparedStatement statement = connection.prepareStatement(query);
                ResultSet resultSet = statement.executeQuery()
        ) {
            while (resultSet.next()) {
                Map<String, Object> priority = new LinkedHashMap<>();
                priority.put("priority", resultSet.getInt("priority"));
                priority.put("people", resultSet.getLong("people_count"));
                result.add(priority);
            }
        }

        return List.copyOf(result);
    }

    private static List<Map<String, Object>> readDailyFirstSeen(
            Connection connection
    ) throws SQLException {
        String query = """
                WITH dated_applications AS (
                    SELECT first_seen_date AS date,
                           normalized_name,
                           exam_signature
                    FROM applications
                    WHERE first_seen_date GLOB '????-??-??'
                ), daily_applications AS (
                    SELECT date, COUNT(*) AS applications_count
                    FROM dated_applications
                    GROUP BY date
                ), identity_first_seen AS (
                    SELECT normalized_name || char(31) || exam_signature AS identity_key,
                           MIN(date) AS date
                    FROM dated_applications
                    WHERE normalized_name <> '' AND exam_signature <> ''
                    GROUP BY identity_key
                ), daily_identities AS (
                    SELECT date, COUNT(*) AS unique_identities_count
                    FROM identity_first_seen
                    GROUP BY date
                ), name_first_seen AS (
                    SELECT normalized_name, MIN(date) AS date
                    FROM dated_applications
                    WHERE normalized_name <> '' AND exam_signature <> ''
                    GROUP BY normalized_name
                ), daily_names AS (
                    SELECT date, COUNT(*) AS unique_names_count
                    FROM name_first_seen
                    GROUP BY date
                )
                SELECT applications.date AS first_seen_date,
                       applications.applications_count,
                       COALESCE(names.unique_names_count, 0) AS unique_names_count,
                       COALESCE(identities.unique_identities_count, 0) AS unique_identities_count
                FROM daily_applications AS applications
                LEFT JOIN daily_names AS names ON names.date = applications.date
                LEFT JOIN daily_identities AS identities ON identities.date = applications.date
                ORDER BY applications.date
                """;

        List<Map<String, Object>> result = new ArrayList<>();

        try (
                PreparedStatement statement = connection.prepareStatement(query);
                ResultSet resultSet = statement.executeQuery()
        ) {
            while (resultSet.next()) {
                Map<String, Object> day = new LinkedHashMap<>();
                day.put("date", resultSet.getString("first_seen_date"));
                day.put(
                        "applications",
                        resultSet.getLong("applications_count")
                );
                day.put(
                        "uniqueNames",
                        resultSet.getLong("unique_names_count")
                );
                day.put(
                        "uniqueIdentities",
                        resultSet.getLong("unique_identities_count")
                );
                result.add(day);
            }
        }

        return List.copyOf(result);
    }

    private static long queryLong(
            Connection connection,
            String sql
    ) throws SQLException {
        try (
                PreparedStatement statement =
                        connection.prepareStatement(sql);
                ResultSet resultSet =
                        statement.executeQuery()
        ) {
            return resultSet.next()
                    ? resultSet.getLong(1)
                    : 0L;
        }
    }

}
