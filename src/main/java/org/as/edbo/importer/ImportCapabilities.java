package org.as.edbo.importer;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.Map;

public record ImportCapabilities(
        boolean peopleView,
        boolean completeUniversityNetwork,
        boolean competitionScoreFilter,
        boolean priorityFilter,
        boolean dateFilter,
        boolean dateTrends,
        boolean budgetContract,
        boolean specialityAnalytics,
        boolean programNetwork
) {
    public static ImportCapabilities full() {
        return new ImportCapabilities(
                true, true, true, true, true,
                true, true, true, true
        );
    }

    public Map<String, Boolean> asMap() {
        Map<String, Boolean> values = new LinkedHashMap<>();
        values.put("peopleView", peopleView);
        values.put("completeUniversityNetwork", completeUniversityNetwork);
        values.put("competitionScoreFilter", competitionScoreFilter);
        values.put("priorityFilter", priorityFilter);
        values.put("dateFilter", dateFilter);
        values.put("dateTrends", dateTrends);
        values.put("budgetContract", budgetContract);
        values.put("specialityAnalytics", specialityAnalytics);
        values.put("programNetwork", programNetwork);
        return Map.copyOf(values);
    }

    public static ImportCapabilities read(Connection connection) throws SQLException {
        if (!tableExists(connection, "import_metadata")) {
            return deriveLegacy(connection);
        }
        Map<String, Boolean> values = new LinkedHashMap<>();
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT metadata_key, metadata_value
                FROM import_metadata
                WHERE metadata_key LIKE 'capability.%'
                """); ResultSet resultSet = statement.executeQuery()) {
            while (resultSet.next()) {
                values.put(
                        resultSet.getString(1).substring("capability.".length()),
                        Boolean.parseBoolean(resultSet.getString(2))
                );
            }
        }
        if (values.isEmpty()) return deriveLegacy(connection);
        return new ImportCapabilities(
                value(values, "peopleView"),
                value(values, "completeUniversityNetwork"),
                value(values, "competitionScoreFilter"),
                value(values, "priorityFilter"),
                value(values, "dateFilter"),
                value(values, "dateTrends"),
                value(values, "budgetContract"),
                value(values, "specialityAnalytics"),
                value(values, "programNetwork")
        );
    }

    private static ImportCapabilities deriveLegacy(Connection connection)
            throws SQLException {
        long dates = scalar(connection, """
                SELECT COUNT(DISTINCT first_seen_date)
                FROM applications
                WHERE first_seen_date GLOB '????-??-??'
                """);
        boolean hasApplications = scalar(connection,
                "SELECT COUNT(*) FROM applications") > 0;
        return new ImportCapabilities(
                hasApplications, hasApplications, true, true,
                dates > 0, dates > 1, true, true, true
        );
    }

    private static long scalar(Connection connection, String sql)
            throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql);
             ResultSet resultSet = statement.executeQuery()) {
            return resultSet.next() ? resultSet.getLong(1) : 0L;
        }
    }

    private static boolean tableExists(Connection connection, String table)
            throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT 1 FROM sqlite_master WHERE type='table' AND name=?
                """)) {
            statement.setString(1, table);
            try (ResultSet resultSet = statement.executeQuery()) {
                return resultSet.next();
            }
        }
    }

    private static boolean value(Map<String, Boolean> values, String key) {
        return Boolean.TRUE.equals(values.get(key));
    }
}
