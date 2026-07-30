package org.as.edbo.report;

import org.as.edbo.importer.ImportCapabilities;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

public final class AnalyticsReportDataReader {
    private AnalyticsReportDataReader() {
    }

    private static final int ANALYTICS_ENTITY_LIMIT = 15;
    private static final int ANALYTICS_HEATMAP_ROWS = 8;
    private static final int ANALYTICS_HEATMAP_COLUMNS = 10;

    public static Map<String, Object> read(
            Connection connection
    ) throws SQLException {
        List<Map<String, Object>> universities = readEntityRanking(
                connection,
                institutionExpression(),
                ANALYTICS_ENTITY_LIMIT
        );
        List<Map<String, Object>> specialities = readEntityRanking(
                connection,
                specialityExpression(),
                ANALYTICS_ENTITY_LIMIT
        );

        Map<String, Object> analytics = new LinkedHashMap<>();
        analytics.put("overview", readAnalyticsOverview(connection));
        analytics.put("universities", universities);
        analytics.put("specialities", specialities);
        analytics.put("scoreDistribution", readScoreDistribution(connection));
        analytics.put("nmtAverageDistribution", readNmtAverageDistribution(connection));
        analytics.put("nmtPerfectScoreDistribution", readNmtPerfectScoreDistribution(connection));
        analytics.put("priorityDistribution", readPriorityDistribution(connection));
        analytics.put(
                "heatmap",
                readIntersectionHeatmap(connection, universities, specialities)
        );
        analytics.put("network", readProgramNetwork(connection));
        analytics.put("filterData", readAnalyticsFilterData(connection));

        Map<String, Object> trends = new LinkedHashMap<>();
        trends.put(
                "universities",
                readTrendAnalysis(connection, institutionExpression())
        );
        trends.put(
                "specialities",
                readTrendAnalysis(connection, specialityExpression())
        );
        trends.put(
                "programs",
                readTrendAnalysis(connection, programExpression())
        );
        analytics.put("trends", trends);

        return analytics;
    }

    private static Map<String, Object> readAnalyticsFilterData(
            Connection connection
    ) throws SQLException {
        List<String> dates = readAnalyticsDates(connection);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("dates", dates);
        data.put("capabilities", ImportCapabilities.read(connection).asMap());
        List<String> universities = readAnalyticsUniversities(connection);
        data.put("universities", universities);
        data.put("offerCatalog", readAnalyticsOfferCatalog(connection));
        data.put("applicationFacts", readAnalyticsApplicationFacts(
                connection, dates, universities
        ));
        return data;
    }

    private static List<String> readAnalyticsDates(
            Connection connection
    ) throws SQLException {
        List<String> dates = new ArrayList<>();
        try (
                PreparedStatement statement = connection.prepareStatement("""
                        SELECT DISTINCT first_seen_date
                        FROM applications
                        WHERE first_seen_date GLOB '????-??-??'
                        ORDER BY first_seen_date
                        """);
                ResultSet resultSet = statement.executeQuery()
        ) {
            while (resultSet.next()) {
                dates.add(resultSet.getString("first_seen_date"));
            }
        }
        if (dates.isEmpty()) {
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT EXISTS(SELECT 1 FROM applications)");
                 ResultSet resultSet = statement.executeQuery()) {
                if (resultSet.next() && resultSet.getBoolean(1)) {
                    dates.add("undated");
                }
            }
        }
        return List.copyOf(dates);
    }

    private static List<String> readAnalyticsUniversities(
            Connection connection
    ) throws SQLException {
        String query = """
                SELECT DISTINCT %s AS label
                FROM offers AS o
                ORDER BY label
                """.formatted(institutionExpression());
        List<String> universities = new ArrayList<>();
        try (
                PreparedStatement statement = connection.prepareStatement(query);
                ResultSet resultSet = statement.executeQuery()
        ) {
            while (resultSet.next()) {
                universities.add(resultSet.getString("label"));
            }
        }
        return List.copyOf(universities);
    }

    private static List<Map<String, Object>> readAnalyticsOfferCatalog(
            Connection connection
    ) throws SQLException {
        String query = """
                SELECT %s AS university, COUNT(*) AS offers
                FROM offers AS o
                GROUP BY university
                ORDER BY university
                """.formatted(institutionExpression());
        List<Map<String, Object>> rows = new ArrayList<>();
        try (
                PreparedStatement statement = connection.prepareStatement(query);
                ResultSet resultSet = statement.executeQuery()
        ) {
            while (resultSet.next()) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("university", resultSet.getString("university"));
                row.put("offers", resultSet.getLong("offers"));
                rows.add(row);
            }
        }
        return List.copyOf(rows);
    }

    private static Map<String, Object> readAnalyticsApplicationFacts(
            Connection connection,
            List<String> dates,
            List<String> universities
    ) throws SQLException {
        Map<String, Integer> dateIndexes = indexesOf(dates);
        Map<String, Integer> universityIndexes = indexesOf(universities);
        Map<String, Integer> specialityIndexes = new LinkedHashMap<>();
        Map<String, Integer> programIndexes = new LinkedHashMap<>();
        Map<String, Integer> identityIndexes = new HashMap<>();
        Map<String, Integer> reportPersonIds = readReportPersonIds(connection);
        Map<String, Integer> offerIndexes = new HashMap<>();
        Set<Integer> priorities = new TreeSet<>();
        List<List<Object>> rows = new ArrayList<>();
        Double minimumScore = null;
        Double maximumScore = null;

        String query = """
                SELECT
                    CASE WHEN a.first_seen_date GLOB '????-??-??'
                         THEN a.first_seen_date ELSE 'undated' END AS date,
                    %s AS university,
                    %s AS speciality,
                    %s AS program,
                    CASE
                        WHEN a.person_id IS NOT NULL THEN CAST(a.person_id AS TEXT)
                        WHEN a.normalized_name <> '' AND a.exam_signature <> ''
                        THEN a.normalized_name || char(31) || a.exam_signature
                    END AS identity_key,
                    a.priority,
                    a.competition_score,
                    a.claim_for_budget,
                    a.offer_code,
                    (SELECT AVG(ss.score)
                     FROM subject_scores AS ss
                     WHERE ss.person_request_id = a.person_request_id
                       AND ss.result_nmt = 1) AS average_nmt_score,
                    (SELECT COUNT(*)
                     FROM subject_scores AS ss
                     WHERE ss.person_request_id = a.person_request_id
                       AND ss.result_nmt = 1
                       AND ss.score = 200) AS nmt_perfect_score_count
                FROM applications AS a
                JOIN offers AS o ON o.offer_code = a.offer_code
                ORDER BY date, a.offer_code
                """.formatted(
                institutionExpression(),
                specialityExpression(),
                programNameExpression()
        );
        try (
                PreparedStatement statement = connection.prepareStatement(query);
                ResultSet resultSet = statement.executeQuery()
        ) {
            while (resultSet.next()) {
                Integer date = dateIndexes.get(resultSet.getString("date"));
                Integer university = universityIndexes.get(
                        resultSet.getString("university")
                );
                if (date == null || university == null) {
                    continue;
                }
                int speciality = dictionaryIndex(
                        specialityIndexes,
                        resultSet.getString("speciality")
                );
                int program = dictionaryIndex(
                        programIndexes,
                        resultSet.getString("program")
                );
                String identityKey = resultSet.getString("identity_key");
                int identity = identityKey == null
                        ? -1
                        : dictionaryIndex(identityIndexes, identityKey);
                int priority = resultSet.getInt("priority");
                if (resultSet.wasNull()) {
                    priority = 0;
                } else if (priority > 0) {
                    priorities.add(priority);
                }
                double scoreValue = resultSet.getDouble("competition_score");
                Double score = resultSet.wasNull() ? null : scoreValue;
                if (score != null) {
                    minimumScore = minimumScore == null
                            ? score : Math.min(minimumScore, score);
                    maximumScore = maximumScore == null
                            ? score : Math.max(maximumScore, score);
                }
                int budget = resultSet.getInt("claim_for_budget");
                if (resultSet.wasNull()) {
                    budget = -1;
                }
                int offer = dictionaryIndex(
                        offerIndexes,
                        resultSet.getString("offer_code")
                );
                double averageNmtScoreValue = resultSet.getDouble(
                        "average_nmt_score"
                );
                Double averageNmtScore = resultSet.wasNull()
                        ? null : averageNmtScoreValue;
                int nmtPerfectScoreCount = resultSet.getInt(
                        "nmt_perfect_score_count"
                );
                int reportPersonId = identityKey == null
                        ? -1
                        : reportPersonIds.getOrDefault(identityKey, -1);
                List<Object> row = new ArrayList<>(12);
                row.add(date);
                row.add(university);
                row.add(speciality);
                row.add(program);
                row.add(identity);
                row.add(priority);
                row.add(score);
                row.add(budget);
                row.add(offer);
                row.add(averageNmtScore);
                row.add(nmtPerfectScoreCount);
                row.add(reportPersonId);
                rows.add(row);
            }
        }

        Map<String, Object> facts = new LinkedHashMap<>();
        facts.put("specialities", List.copyOf(specialityIndexes.keySet()));
        facts.put("programs", List.copyOf(programIndexes.keySet()));
        facts.put("priorities", List.copyOf(priorities));
        facts.put("minimumScore", minimumScore);
        facts.put("maximumScore", maximumScore);
        facts.put("rows", List.copyOf(rows));
        return facts;
    }

    private static Map<String, Integer> readReportPersonIds(
            Connection connection
    ) throws SQLException {
        Map<String, Integer> ids = new HashMap<>();
        try (
                PreparedStatement statement = connection.prepareStatement("""
                        SELECT person_id
                        FROM persons
                        WHERE identity_complete = 1
                        ORDER BY person_id
                        """);
                ResultSet resultSet = statement.executeQuery()
        ) {
            int reportId = 1;
            while (resultSet.next()) {
                ids.put(resultSet.getString("person_id"), reportId++);
            }
        }
        return Map.copyOf(ids);
    }

    private static Map<String, Integer> indexesOf(List<String> values) {
        Map<String, Integer> indexes = new LinkedHashMap<>();
        for (int index = 0; index < values.size(); index++) {
            indexes.put(values.get(index), index);
        }
        return indexes;
    }

    private static int dictionaryIndex(
            Map<String, Integer> indexes,
            String value
    ) {
        String key = value == null ? "" : value;
        return indexes.computeIfAbsent(key, ignored -> indexes.size());
    }

    private static List<Map<String, Object>> readDailyUniversityAnalytics(
            Connection connection
    ) throws SQLException {
        String query = """
                WITH base AS (
                    SELECT
                        a.first_seen_date AS date,
                        %s AS label,
                        CASE
                            WHEN a.normalized_name <> ''
                             AND a.exam_signature <> ''
                            THEN a.normalized_name || char(31) || a.exam_signature
                        END AS identity_key,
                        a.priority,
                        a.claim_for_budget,
                        a.competition_score
                    FROM applications AS a
                    JOIN offers AS o ON o.offer_code = a.offer_code
                    WHERE a.first_seen_date GLOB '????-??-??'
                ), daily AS (
                    SELECT
                        date,
                        label,
                        COUNT(*) AS applications,
                        SUM(CASE WHEN priority = 1 THEN 1 ELSE 0 END)
                            AS first_priorities,
                        SUM(CASE WHEN claim_for_budget = 1 THEN 1 ELSE 0 END)
                            AS budget,
                        SUM(CASE WHEN claim_for_budget = 0 THEN 1 ELSE 0 END)
                            AS contract,
                        COALESCE(SUM(competition_score), 0) AS score_sum,
                        COUNT(competition_score) AS score_count
                    FROM base
                    GROUP BY date, label
                ), first_people AS (
                    SELECT label, identity_key, MIN(date) AS date
                    FROM base
                    WHERE identity_key IS NOT NULL
                    GROUP BY label, identity_key
                ), people AS (
                    SELECT date, label, COUNT(*) AS people
                    FROM first_people
                    GROUP BY date, label
                )
                SELECT
                    d.date,
                    d.label,
                    d.applications,
                    COALESCE(p.people, 0) AS people,
                    d.first_priorities,
                    d.budget,
                    d.contract,
                    d.score_sum,
                    d.score_count
                FROM daily AS d
                LEFT JOIN people AS p
                  ON p.date = d.date AND p.label = d.label
                ORDER BY d.date, d.label
                """.formatted(institutionExpression());
        List<Map<String, Object>> rows = new ArrayList<>();
        try (
                PreparedStatement statement = connection.prepareStatement(query);
                ResultSet resultSet = statement.executeQuery()
        ) {
            while (resultSet.next()) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("date", resultSet.getString("date"));
                row.put("label", resultSet.getString("label"));
                row.put("applications", resultSet.getLong("applications"));
                row.put("people", resultSet.getLong("people"));
                row.put("firstPriorities", resultSet.getLong("first_priorities"));
                row.put("budget", resultSet.getLong("budget"));
                row.put("contract", resultSet.getLong("contract"));
                row.put("scoreSum", resultSet.getDouble("score_sum"));
                row.put("scoreCount", resultSet.getLong("score_count"));
                rows.add(row);
            }
        }
        return List.copyOf(rows);
    }

    static List<Map<String, Object>> readNmtAverageDistribution(
            Connection connection
    ) throws SQLException {
        String query = """
                WITH application_nmt AS (
                    SELECT
                        a.person_id,
                        AVG(ss.score) AS average_nmt_score
                    FROM applications AS a
                    JOIN persons AS p
                      ON p.person_id = a.person_id
                    JOIN subject_scores AS ss
                      ON ss.person_request_id = a.person_request_id
                    WHERE a.person_id IS NOT NULL
                      AND p.identity_complete = 1
                      AND ss.result_nmt = 1
                    GROUP BY a.person_id, a.person_request_id
                ), distinct_results AS (
                    SELECT DISTINCT person_id, average_nmt_score
                    FROM application_nmt
                ), person_nmt AS (
                    SELECT person_id, AVG(average_nmt_score) AS average_nmt_score
                    FROM distinct_results
                    GROUP BY person_id
                )
                SELECT
                    CAST(average_nmt_score / 10 AS INTEGER) * 10 AS lower_bound,
                    COUNT(*) AS people
                FROM person_nmt
                WHERE average_nmt_score >= 100
                GROUP BY lower_bound
                ORDER BY lower_bound
                """;
        List<Map<String, Object>> rows = new ArrayList<>();
        try (
                PreparedStatement statement = connection.prepareStatement(query);
                ResultSet resultSet = statement.executeQuery()
        ) {
            while (resultSet.next()) {
                int lower = resultSet.getInt("lower_bound");
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("label", lower + "-" + (lower + 9));
                row.put("people", resultSet.getLong("people"));
                rows.add(row);
            }
        }
        return List.copyOf(rows);
    }

    static List<Map<String, Object>> readNmtPerfectScoreDistribution(
            Connection connection
    ) throws SQLException {
        String query = """
                WITH thresholds(value) AS (
                    VALUES (1), (2), (3), (4)
                ), application_counts AS (
                    SELECT
                        a.person_id,
                        COUNT(*) AS perfect_scores
                    FROM applications AS a
                    JOIN persons AS p
                      ON p.person_id = a.person_id
                    JOIN subject_scores AS ss
                      ON ss.person_request_id = a.person_request_id
                    WHERE a.person_id IS NOT NULL
                      AND p.identity_complete = 1
                      AND ss.result_nmt = 1
                      AND ss.score = 200
                    GROUP BY a.person_id, a.person_request_id
                ), person_counts AS (
                    SELECT person_id, MAX(perfect_scores) AS perfect_scores
                    FROM application_counts
                    GROUP BY person_id
                )
                SELECT
                    thresholds.value AS threshold,
                    COUNT(person_counts.person_id) AS people
                FROM thresholds
                LEFT JOIN person_counts
                  ON person_counts.perfect_scores >= thresholds.value
                GROUP BY thresholds.value
                ORDER BY thresholds.value
                """;
        List<Map<String, Object>> rows = new ArrayList<>();
        try (
                PreparedStatement statement = connection.prepareStatement(query);
                ResultSet resultSet = statement.executeQuery()
        ) {
            while (resultSet.next()) {
                int threshold = resultSet.getInt("threshold");
                Map<String, Object> row = new LinkedHashMap<>();
                row.put(
                        "label",
                        "At least " + threshold + (threshold == 1
                                ? " subject" : " subjects")
                );
                row.put("people", resultSet.getLong("people"));
                rows.add(row);
            }
        }
        return List.copyOf(rows);
    }

    private static List<Map<String, Object>> readDailySpecialityAnalytics(
            Connection connection
    ) throws SQLException {
        return readDailyEntityAnalytics(
                connection,
                dailyEntityAnalyticsQuery(specialityExpression())
        );
    }

    private static List<Map<String, Object>> readDailyProgramAnalytics(
            Connection connection
    ) throws SQLException {
        return readDailyEntityAnalytics(
                connection,
                dailyEntityAnalyticsQuery(programNameExpression())
        );
    }

    private static String dailyEntityAnalyticsQuery(String entityExpression) {
        return """
                WITH base AS (
                    SELECT
                        a.first_seen_date AS date,
                        %s AS university,
                        %s AS label,
                        CASE
                            WHEN a.normalized_name <> ''
                             AND a.exam_signature <> ''
                            THEN a.normalized_name || char(31) || a.exam_signature
                        END AS identity_key,
                        a.priority
                    FROM applications AS a
                    JOIN offers AS o ON o.offer_code = a.offer_code
                    WHERE a.first_seen_date GLOB '????-??-??'
                ), daily AS (
                    SELECT
                        date,
                        university,
                        label,
                        COUNT(*) AS applications,
                        SUM(CASE WHEN priority = 1 THEN 1 ELSE 0 END)
                            AS first_priorities
                    FROM base
                    GROUP BY date, university, label
                ), first_people AS (
                    SELECT
                        university,
                        label,
                        identity_key,
                        MIN(date) AS date
                    FROM base
                    WHERE identity_key IS NOT NULL
                    GROUP BY university, label, identity_key
                ), people AS (
                    SELECT date, university, label, COUNT(*) AS people
                    FROM first_people
                    GROUP BY date, university, label
                )
                SELECT
                    d.date,
                    d.university,
                    d.label,
                    d.applications,
                    COALESCE(p.people, 0) AS people,
                    d.first_priorities
                FROM daily AS d
                LEFT JOIN people AS p
                  ON p.date = d.date
                 AND p.university = d.university
                 AND p.label = d.label
                ORDER BY d.date, d.university, d.label
                """.formatted(institutionExpression(), entityExpression);
    }

    private static List<Map<String, Object>> readDailyEntityAnalytics(
            Connection connection,
            String query
    ) throws SQLException {
        List<Map<String, Object>> rows = new ArrayList<>();
        try (
                PreparedStatement statement = connection.prepareStatement(query);
                ResultSet resultSet = statement.executeQuery()
        ) {
            while (resultSet.next()) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("date", resultSet.getString("date"));
                row.put("university", resultSet.getString("university"));
                row.put("label", resultSet.getString("label"));
                row.put("applications", resultSet.getLong("applications"));
                row.put("people", resultSet.getLong("people"));
                row.put("firstPriorities", resultSet.getLong("first_priorities"));
                rows.add(row);
            }
        }
        return List.copyOf(rows);
    }

    private static List<Map<String, Object>> readDailyPriorityAnalytics(
            Connection connection
    ) throws SQLException {
        String query = """
                SELECT
                    a.first_seen_date AS date,
                    %s AS university,
                    a.priority,
                    COUNT(*) AS applications
                FROM applications AS a
                JOIN offers AS o ON o.offer_code = a.offer_code
                WHERE a.first_seen_date GLOB '????-??-??'
                  AND a.priority IS NOT NULL
                  AND a.priority > 0
                GROUP BY date, university, a.priority
                ORDER BY date, university, a.priority
                """.formatted(institutionExpression());
        List<Map<String, Object>> rows = new ArrayList<>();
        try (
                PreparedStatement statement = connection.prepareStatement(query);
                ResultSet resultSet = statement.executeQuery()
        ) {
            while (resultSet.next()) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("date", resultSet.getString("date"));
                row.put("university", resultSet.getString("university"));
                row.put("priority", resultSet.getInt("priority"));
                row.put("applications", resultSet.getLong("applications"));
                rows.add(row);
            }
        }
        return List.copyOf(rows);
    }

    private static List<Map<String, Object>> readDailyScoreAnalytics(
            Connection connection
    ) throws SQLException {
        String query = """
                SELECT
                    a.first_seen_date AS date,
                    %s AS university,
                    CAST(a.competition_score / 10 AS INTEGER) * 10 AS lower_bound,
                    COUNT(*) AS applications
                FROM applications AS a
                JOIN offers AS o ON o.offer_code = a.offer_code
                WHERE a.first_seen_date GLOB '????-??-??'
                  AND a.competition_score IS NOT NULL
                GROUP BY date, university, lower_bound
                ORDER BY date, university, lower_bound
                """.formatted(institutionExpression());
        List<Map<String, Object>> rows = new ArrayList<>();
        try (
                PreparedStatement statement = connection.prepareStatement(query);
                ResultSet resultSet = statement.executeQuery()
        ) {
            while (resultSet.next()) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("date", resultSet.getString("date"));
                row.put("university", resultSet.getString("university"));
                row.put("lower", resultSet.getInt("lower_bound"));
                row.put("applications", resultSet.getLong("applications"));
                rows.add(row);
            }
        }
        return List.copyOf(rows);
    }
    private static List<Map<String, Object>> readUniversityCompetitionRanges(
            Connection connection,
            List<String> dates
    ) throws SQLException {
        List<Map<String, Object>> ranges = new ArrayList<>();
        for (int startIndex = 0; startIndex < dates.size(); startIndex++) {
            for (int endIndex = startIndex; endIndex < dates.size(); endIndex++) {
                if (startIndex == 0 && endIndex == dates.size() - 1) {
                    continue;
                }
                String startDate = dates.get(startIndex);
                String endDate = dates.get(endIndex);
                ranges.add(compactUniversityCompetitionRange(
                        startDate,
                        endDate,
                        dates,
                        readUniversityPeople(connection, startDate, endDate),
                        readDailyUniversityCompetition(
                                connection,
                                startDate,
                                endDate
                        ),
                        readDailyUniversityCompetitionDirections(
                                connection,
                                startDate,
                                endDate
                        )
                ));
            }
        }
        return List.copyOf(ranges);
    }

    private static Map<String, Object> compactUniversityCompetitionRange(
            String startDate,
            String endDate,
            List<String> dates,
            List<List<Object>> peopleRows,
            List<List<Object>> dailyRows,
            List<List<Object>> directionRows
    ) {
        List<String> universities = new ArrayList<>();
        Map<String, Integer> universityIndexes = new LinkedHashMap<>();
        List<List<Object>> compactPeople = new ArrayList<>();
        for (List<Object> row : peopleRows) {
            int university = dictionaryIndex(
                    universityIndexes,
                    universities,
                    String.valueOf(row.get(0))
            );
            compactPeople.add(List.of(university, row.get(1)));
        }

        List<List<Object>> compactDaily = new ArrayList<>();
        for (List<Object> row : dailyRows) {
            int source = dictionaryIndex(
                    universityIndexes,
                    universities,
                    String.valueOf(row.get(1))
            );
            int target = dictionaryIndex(
                    universityIndexes,
                    universities,
                    String.valueOf(row.get(2))
            );
            compactDaily.add(List.of(
                    dates.indexOf(String.valueOf(row.get(0))),
                    source,
                    target,
                    row.get(3),
                    row.get(4),
                    row.get(5)
            ));
        }

        Map<String, Map<String, Long>> directionsByPair = new LinkedHashMap<>();
        Map<String, List<String>> pairUniversities = new LinkedHashMap<>();
        for (List<Object> row : directionRows) {
            String source = String.valueOf(row.get(1));
            String target = String.valueOf(row.get(2));
            String pairKey = source + '\u001F' + target;
            String speciality = String.valueOf(row.get(3));
            long people = ((Number) row.get(4)).longValue();
            pairUniversities.putIfAbsent(pairKey, List.of(source, target));
            directionsByPair.computeIfAbsent(
                    pairKey,
                    ignored -> new HashMap<>()
            ).merge(speciality, people, Long::sum);
        }

        List<String> specialities = new ArrayList<>();
        Map<String, Integer> specialityIndexes = new LinkedHashMap<>();
        List<List<Object>> compactDirections = new ArrayList<>();
        for (Map.Entry<String, Map<String, Long>> pair
                : directionsByPair.entrySet()) {
            List<String> endpoints = pairUniversities.get(pair.getKey());
            int source = dictionaryIndex(
                    universityIndexes,
                    universities,
                    endpoints.get(0)
            );
            int target = dictionaryIndex(
                    universityIndexes,
                    universities,
                    endpoints.get(1)
            );
            pair.getValue().entrySet().stream()
                    .sorted(Map.Entry.<String, Long>comparingByValue()
                            .reversed()
                            .thenComparing(Map.Entry.comparingByKey()))
                    .forEach(direction -> compactDirections.add(List.of(
                            source,
                            target,
                            dictionaryIndex(
                                    specialityIndexes,
                                    specialities,
                                    direction.getKey()
                            ),
                            direction.getValue()
                    )));
        }

        Map<String, Object> range = new LinkedHashMap<>();
        range.put("startDate", startDate);
        range.put("endDate", endDate);
        range.put("universities", List.copyOf(universities));
        range.put("specialities", List.copyOf(specialities));
        range.put("universityPeople", List.copyOf(compactPeople));
        range.put("daily", List.copyOf(compactDaily));
        range.put("directions", List.copyOf(compactDirections));
        return Map.copyOf(range);
    }

    private static int dictionaryIndex(
            Map<String, Integer> indexes,
            List<String> values,
            String value
    ) {
        Integer existing = indexes.get(value);
        if (existing != null) {
            return existing;
        }
        int index = values.size();
        values.add(value);
        indexes.put(value, index);
        return index;
    }
    private static List<List<Object>> readUniversityPeople(
            Connection connection,
            String startDate,
            String endDate
    ) throws SQLException {
        String query = """
                WITH memberships AS (
                    SELECT
                        a.normalized_name || char(31) || a.exam_signature
                            AS identity_key,
                        %s AS university
                    FROM applications AS a
                    JOIN offers AS o ON o.offer_code = a.offer_code
                    WHERE a.first_seen_date BETWEEN ? AND ?
                      AND a.normalized_name <> ''
                      AND a.exam_signature <> ''
                    GROUP BY identity_key, university
                )
                SELECT university, COUNT(*) AS people
                FROM memberships
                GROUP BY university
                ORDER BY university
                """.formatted(institutionExpression());
        List<List<Object>> rows = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement(query)) {
            statement.setString(1, startDate);
            statement.setString(2, endDate);
            try (ResultSet resultSet = statement.executeQuery()) {
                while (resultSet.next()) {
                    rows.add(List.of(
                            resultSet.getString("university"),
                            resultSet.getLong("people")
                    ));
                }
            }
        }
        return List.copyOf(rows);
    }    private static List<List<Object>> readDailyUniversityCompetition(
            Connection connection,
            String startDate,
            String endDate
    ) throws SQLException {
        String query = """
                WITH memberships AS (
                    SELECT
                        a.normalized_name || char(31) || a.exam_signature
                            AS identity_key,
                        %s AS university,
                        MIN(a.first_seen_date) AS first_date,
                        MAX(CASE WHEN a.priority = 1 THEN 1 ELSE 0 END)
                            AS has_first_priority
                    FROM applications AS a
                    JOIN offers AS o ON o.offer_code = a.offer_code
                    WHERE a.first_seen_date BETWEEN ? AND ?
                      AND a.normalized_name <> ''
                      AND a.exam_signature <> ''
                    GROUP BY identity_key, university
                )
                SELECT
                    CASE
                        WHEN left_membership.first_date
                           > right_membership.first_date
                        THEN left_membership.first_date
                        ELSE right_membership.first_date
                    END AS date,
                    left_membership.university AS source,
                    right_membership.university AS target,
                    COUNT(*) AS people,
                    SUM(left_membership.has_first_priority)
                        AS source_first_priorities,
                    SUM(right_membership.has_first_priority)
                        AS target_first_priorities
                FROM memberships AS left_membership
                JOIN memberships AS right_membership
                  ON right_membership.identity_key
                     = left_membership.identity_key
                 AND left_membership.university
                     < right_membership.university
                GROUP BY date, source, target
                ORDER BY date, people DESC, source, target
                """.formatted(institutionExpression());
        return readDailyUniversityCompetitionRows(
                connection, query, false, startDate, endDate
        );
    }

    private static List<List<Object>>
            readDailyUniversityCompetitionDirections(
                    Connection connection,
                    String startDate,
                    String endDate
            ) throws SQLException {
        String query = """
                WITH memberships AS (
                    SELECT
                        a.normalized_name || char(31) || a.exam_signature
                            AS identity_key,
                        %s AS university,
                        %s AS speciality,
                        MIN(a.first_seen_date) AS first_date,
                        MAX(CASE WHEN a.priority = 1 THEN 1 ELSE 0 END)
                            AS has_first_priority
                    FROM applications AS a
                    JOIN offers AS o ON o.offer_code = a.offer_code
                    WHERE a.first_seen_date BETWEEN ? AND ?
                      AND a.normalized_name <> ''
                      AND a.exam_signature <> ''
                    GROUP BY identity_key, university, speciality
                )
                SELECT
                    CASE
                        WHEN left_membership.first_date
                           > right_membership.first_date
                        THEN left_membership.first_date
                        ELSE right_membership.first_date
                    END AS date,
                    left_membership.university AS source,
                    right_membership.university AS target,
                    left_membership.speciality AS speciality,
                    COUNT(*) AS people
                FROM memberships AS left_membership
                JOIN memberships AS right_membership
                  ON right_membership.identity_key
                     = left_membership.identity_key
                 AND right_membership.speciality
                     = left_membership.speciality
                 AND left_membership.university
                     < right_membership.university
                GROUP BY date, source, target, left_membership.speciality
                ORDER BY date, people DESC, source, target, speciality
                """.formatted(
                institutionExpression(),
                specialityExpression()
        );
        return readDailyUniversityCompetitionRows(
                connection, query, true, startDate, endDate
        );
    }

    private static List<List<Object>> readDailyUniversityCompetitionRows(
            Connection connection,
            String query,
            boolean includeSpeciality,
            String startDate,
            String endDate
    ) throws SQLException {
        List<List<Object>> rows = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement(query)) {
            statement.setString(1, startDate);
            statement.setString(2, endDate);
            try (ResultSet resultSet = statement.executeQuery()) {
            while (resultSet.next()) {
                List<Object> row = new ArrayList<>(includeSpeciality ? 5 : 6);
                row.add(resultSet.getString("date"));
                row.add(resultSet.getString("source"));
                row.add(resultSet.getString("target"));
                if (includeSpeciality) {
                    row.add(resultSet.getString("speciality"));
                }
                row.add(resultSet.getLong("people"));
                if (!includeSpeciality) {
                    row.add(resultSet.getLong("source_first_priorities"));
                    row.add(resultSet.getLong("target_first_priorities"));
                }
                rows.add(List.copyOf(row));
            }
            }
        }
        return List.copyOf(rows);
    }
    private static Map<String, Object> readAnalyticsOverview(
            Connection connection
    ) throws SQLException {
        String query = """
                WITH ranked_scores AS (
                    SELECT
                        competition_score,
                        ROW_NUMBER() OVER (
                            ORDER BY competition_score
                        ) AS score_position,
                        COUNT(*) OVER () AS score_count
                    FROM applications
                    WHERE competition_score IS NOT NULL
                )
                SELECT
                    (SELECT COUNT(*) FROM applications) AS applications,
                    (SELECT COUNT(*) FROM applicant_identities) AS people,
                    (SELECT COUNT(DISTINCT normalized_name || char(31)
                        || exam_signature || char(31) || priority)
                     FROM applications
                     WHERE normalized_name <> ''
                       AND exam_signature <> ''
                       AND priority IS NOT NULL
                       AND priority > 0) AS priority_assignments,
                    (SELECT SUM(CASE WHEN claim_for_budget = 1 THEN 1 ELSE 0 END)
                     FROM applications) AS budget,
                    (SELECT SUM(CASE WHEN claim_for_budget = 0 THEN 1 ELSE 0 END)
                     FROM applications) AS contract,
                    (SELECT AVG(competition_score)
                     FROM ranked_scores
                     WHERE score_position IN (
                         CAST((score_count + 1) / 2 AS INTEGER),
                         CAST((score_count + 2) / 2 AS INTEGER)
                     )) AS median_score
                """;
        Map<String, Object> overview = new LinkedHashMap<>();
        try (
                PreparedStatement statement = connection.prepareStatement(query);
                ResultSet resultSet = statement.executeQuery()
        ) {
            if (resultSet.next()) {
                long people = resultSet.getLong("people");
                overview.put("people", people);
                overview.put("applications", resultSet.getLong("applications"));
                overview.put("budget", resultSet.getLong("budget"));
                overview.put("contract", resultSet.getLong("contract"));
                overview.put(
                        "averagePriorities",
                        people == 0L
                                ? 0.0
                                : (double) resultSet.getLong(
                                        "priority_assignments"
                                ) / people
                );
                double median = resultSet.getDouble("median_score");
                overview.put(
                        "medianScore",
                        resultSet.wasNull() ? null : median
                );
            }
        }
        return overview;
    }
    private static List<Map<String, Object>> readEntityRanking(
            Connection connection,
            String expression,
            int limit
    ) throws SQLException {
        String query = """
                SELECT
                    %s AS label,
                    COUNT(*) AS applications,
                    COUNT(DISTINCT CASE
                        WHEN a.normalized_name <> ''
                         AND a.exam_signature <> ''
                        THEN a.normalized_name
                            || char(31)
                            || a.exam_signature
                    END) AS people,
                    SUM(CASE WHEN a.priority = 1 THEN 1 ELSE 0 END)
                        AS first_priorities,
                    SUM(CASE WHEN a.claim_for_budget = 1 THEN 1 ELSE 0 END)
                        AS budget,
                    SUM(CASE WHEN a.claim_for_budget = 0 THEN 1 ELSE 0 END)
                        AS contract
                FROM applications AS a
                JOIN offers AS o ON o.offer_code = a.offer_code
                GROUP BY label
                ORDER BY applications DESC, label
                LIMIT ?
                """.formatted(expression);

        List<Map<String, Object>> rows = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement(query)) {
            statement.setInt(1, limit);
            try (ResultSet resultSet = statement.executeQuery()) {
                while (resultSet.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("label", resultSet.getString("label"));
                    row.put("applications", resultSet.getLong("applications"));
                    row.put("people", resultSet.getLong("people"));
                    row.put(
                            "firstPriorities",
                            resultSet.getLong("first_priorities")
                    );
                    row.put("budget", resultSet.getLong("budget"));
                    row.put("contract", resultSet.getLong("contract"));
                    rows.add(row);
                }
            }
        }
        return List.copyOf(rows);
    }

    private static List<Map<String, Object>> readScoreDistribution(
            Connection connection
    ) throws SQLException {
        String query = """
                SELECT
                    CAST(competition_score / 10 AS INTEGER) * 10 AS lower_bound,
                    COUNT(*) AS applications
                FROM applications
                WHERE competition_score IS NOT NULL
                GROUP BY lower_bound
                ORDER BY lower_bound
                """;
        List<Map<String, Object>> rows = new ArrayList<>();
        try (
                PreparedStatement statement = connection.prepareStatement(query);
                ResultSet resultSet = statement.executeQuery()
        ) {
            while (resultSet.next()) {
                int lower = resultSet.getInt("lower_bound");
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("label", lower + "-" + (lower + 9));
                row.put("applications", resultSet.getLong("applications"));
                rows.add(row);
            }
        }
        return List.copyOf(rows);
    }

    private static List<Map<String, Object>> readPriorityDistribution(
            Connection connection
    ) throws SQLException {
        String query = """
                SELECT priority, COUNT(*) AS applications
                FROM applications
                WHERE priority IS NOT NULL
                  AND priority > 0
                GROUP BY priority
                ORDER BY priority
                """;
        List<Map<String, Object>> rows = new ArrayList<>();
        try (
                PreparedStatement statement = connection.prepareStatement(query);
                ResultSet resultSet = statement.executeQuery()
        ) {
            while (resultSet.next()) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("priority", resultSet.getInt("priority"));
                row.put("applications", resultSet.getLong("applications"));
                rows.add(row);
            }
        }
        return List.copyOf(rows);
    }

    private static Map<String, Object> readIntersectionHeatmap(
            Connection connection,
            List<Map<String, Object>> universities,
            List<Map<String, Object>> specialities
    ) throws SQLException {
        List<String> rows = labels(universities, ANALYTICS_HEATMAP_ROWS);
        List<String> columns = labels(specialities, ANALYTICS_HEATMAP_COLUMNS);
        Map<String, Object> heatmap = new LinkedHashMap<>();
        heatmap.put("rows", rows);
        heatmap.put("columns", columns);

        if (rows.isEmpty() || columns.isEmpty()) {
            heatmap.put("cells", List.of());
            return heatmap;
        }

        Set<String> rowSet = Set.copyOf(rows);
        Set<String> columnSet = Set.copyOf(columns);
        String query = """
                SELECT
                    %s AS institution,
                    %s AS speciality,
                    COUNT(*) AS applications
                FROM applications AS a
                JOIN offers AS o ON o.offer_code = a.offer_code
                GROUP BY institution, speciality
                """.formatted(institutionExpression(), specialityExpression());
        List<Map<String, Object>> cells = new ArrayList<>();
        try (
                PreparedStatement statement = connection.prepareStatement(query);
                ResultSet resultSet = statement.executeQuery()
        ) {
            while (resultSet.next()) {
                String institution = resultSet.getString("institution");
                String speciality = resultSet.getString("speciality");
                if (!rowSet.contains(institution) || !columnSet.contains(speciality)) {
                    continue;
                }
                Map<String, Object> cell = new LinkedHashMap<>();
                cell.put("row", institution);
                cell.put("column", speciality);
                cell.put("applications", resultSet.getLong("applications"));
                cells.add(cell);
            }
        }
        heatmap.put("cells", List.copyOf(cells));
        return heatmap;
    }

    private static List<Map<String, Object>> readProgramNetwork(
            Connection connection
    ) throws SQLException {
        String query = """
                SELECT
                    %s AS source,
                    %s AS target,
                    COUNT(*) AS applications
                FROM applications AS a
                JOIN offers AS o ON o.offer_code = a.offer_code
                GROUP BY source, target
                ORDER BY applications DESC, source, target
                LIMIT 48
                """.formatted(institutionExpression(), programNameExpression());
        List<Map<String, Object>> edges = new ArrayList<>();
        try (
                PreparedStatement statement = connection.prepareStatement(query);
                ResultSet resultSet = statement.executeQuery()
        ) {
            while (resultSet.next()) {
                Map<String, Object> edge = new LinkedHashMap<>();
                edge.put("source", resultSet.getString("source"));
                edge.put("target", resultSet.getString("target"));
                edge.put("applications", resultSet.getLong("applications"));
                edges.add(edge);
            }
        }
        return List.copyOf(edges);
    }

    private static Map<String, Object> readTrendAnalysis(
            Connection connection,
            String expression
    ) throws SQLException {
        String query = """
                SELECT
                    a.first_seen_date AS date,
                    %s AS label,
                    COUNT(DISTINCT CASE
                        WHEN a.normalized_name <> ''
                         AND a.exam_signature <> ''
                        THEN a.normalized_name
                            || char(31)
                            || a.exam_signature
                    END) AS people,
                    COUNT(*) AS applications,
                    SUM(CASE WHEN a.priority = 1 THEN 1 ELSE 0 END)
                        AS first_priorities
                FROM applications AS a
                JOIN offers AS o ON o.offer_code = a.offer_code
                WHERE a.first_seen_date GLOB '????-??-??'
                GROUP BY date, label
                """.formatted(expression);
        Map<String, Map<String, TrendCounts>> byLabel = new TreeMap<>();
        Set<String> dates = new TreeSet<>();
        try (
                PreparedStatement statement = connection.prepareStatement(query);
                ResultSet resultSet = statement.executeQuery()
        ) {
            while (resultSet.next()) {
                String date = resultSet.getString("date");
                String label = resultSet.getString("label");
                dates.add(date);
                byLabel.computeIfAbsent(label, ignored -> new TreeMap<>())
                        .put(date, new TrendCounts(
                                resultSet.getLong("people"),
                                resultSet.getLong("applications"),
                                resultSet.getLong("first_priorities")
                        ));
            }
        }

        Map<String, Object> result = new LinkedHashMap<>();
        if (dates.size() < 2) {
            result.put("available", false);
            result.put("entities", List.of());
            result.put("rapidGrowth", List.of());
            result.put("stalled", List.of());
            return result;
        }

        List<String> orderedDates = List.copyOf(dates);
        String latestDate = orderedDates.get(orderedDates.size() - 1);
        String previousDate = orderedDates.get(orderedDates.size() - 2);
        String firstDate = orderedDates.get(0);
        Map<String, Long> totalApplications = new HashMap<>();
        Map<String, Long> firstApplications = new HashMap<>();
        Map<String, Long> endApplications = new HashMap<>();
        for (Map.Entry<String, Map<String, TrendCounts>> entry : byLabel.entrySet()) {
            long total = entry.getValue().values().stream()
                    .mapToLong(TrendCounts::applications)
                    .sum();
            totalApplications.put(entry.getKey(), total);
            firstApplications.put(
                    entry.getKey(),
                    entry.getValue().getOrDefault(firstDate, TrendCounts.ZERO).applications()
            );
            endApplications.put(
                    entry.getKey(),
                    entry.getValue().getOrDefault(latestDate, TrendCounts.ZERO).applications()
            );
        }
        Map<String, Integer> endRanks = positiveCompetitionRanks(endApplications);
        Map<String, Integer> startRanks = positiveCompetitionRanks(firstApplications);

        List<Map<String, Object>> rows = new ArrayList<>();
        for (Map.Entry<String, Map<String, TrendCounts>> entry : byLabel.entrySet()) {
            TrendCounts latest = entry.getValue().getOrDefault(
                    latestDate,
                    TrendCounts.ZERO
            );
            TrendCounts previous = entry.getValue().getOrDefault(
                    previousDate,
                    TrendCounts.ZERO
            );
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("label", entry.getKey());
            row.put("applications", totalApplications.get(entry.getKey()));
            row.put("peopleGrowth", latest.people());
            row.put("applicationGrowth", latest.applications());
            row.put("firstPriorityGrowth", latest.firstPriorities());
            Integer endRank = endRanks.get(entry.getKey());
            Integer startRank = startRanks.get(entry.getKey());
            String rankStatus = latest.applications() <= 0L
                    ? "inactive"
                    : firstApplications.get(entry.getKey()) <= 0L
                            ? "new"
                            : "ranked";
            row.put("rank", endRank);
            row.put("rankStatus", rankStatus);
            row.put(
                    "rankChange",
                    "ranked".equals(rankStatus) ? startRank - endRank : null
            );
            row.put(
                    "acceleration",
                    latest.applications() - previous.applications()
            );
            row.put(
                    "rapidGrowth",
                    latest.applications() >= 5
                            && latest.applications()
                            >= Math.max(1L, previous.applications() * 2L)
            );
            row.put(
                    "stalled",
                    latest.applications() == 0L
                            && previous.applications() > 0L
            );
            rows.add(row);
        }
        rows.sort(Comparator
                .<Map<String, Object>>comparingInt(row -> row.get("rank") instanceof Number rank
                        ? rank.intValue()
                        : Integer.MAX_VALUE)
                .thenComparing(row -> (String) row.get("label")));

        result.put("available", true);
        result.put("firstDate", firstDate);
        result.put("latestDate", latestDate);
        result.put("previousDate", previousDate);
        result.put("entities", rows.stream().limit(20).toList());
        result.put(
                "rapidGrowth",
                rows.stream()
                        .filter(row -> (Boolean) row.get("rapidGrowth"))
                        .sorted(Comparator.<Map<String, Object>>comparingLong(row -> (Long) row.get(
                                        "acceleration"
                                ))
                                .reversed())
                        .limit(10)
                        .toList()
        );
        result.put(
                "stalled",
                rows.stream()
                        .filter(row -> (Boolean) row.get("stalled"))
                        .sorted(Comparator.<Map<String, Object>>comparingLong(row -> (Long) row.get(
                                        "applications"
                                ))
                                .reversed())
                        .limit(10)
                        .toList()
        );
        return result;
    }

    private static List<String> labels(
            List<Map<String, Object>> rows,
            int limit
    ) {
        return rows.stream()
                .map(row -> Objects.toString(row.get("label"), ""))
                .filter(label -> !label.isBlank())
                .limit(limit)
                .toList();
    }

    public static Map<String, Integer> positiveCompetitionRanks(
            Map<String, Long> totals
    ) {
        List<Map.Entry<String, Long>> ordered = totals.entrySet().stream()
                .filter(entry -> entry.getValue() != null && entry.getValue() > 0L)
                .sorted(Map.Entry.<String, Long>comparingByValue()
                        .reversed()
                        .thenComparing(Map.Entry.comparingByKey()))
                .toList();
        Map<String, Integer> ranks = new HashMap<>();
        Long previousApplications = null;
        int rank = 0;
        for (int index = 0; index < ordered.size(); index++) {
            long applications = ordered.get(index).getValue();
            if (previousApplications == null || applications != previousApplications) {
                rank = index + 1;
                previousApplications = applications;
            }
            ranks.put(ordered.get(index).getKey(), rank);
        }
        return ranks;
    }

    private static String institutionExpression() {
        return "COALESCE(NULLIF(TRIM(o.institution), ''), 'Без назви')";
    }

    private static String specialityExpression() {
        return "COALESCE(NULLIF(TRIM(o.speciality), ''), 'Без спеціальності')";
    }

    private static String programNameExpression() {
        return "COALESCE("
                + meaningfulProgramColumn("o.education_program") + ", "
                + meaningfulProgramColumn("o.offer_name") + ", "
                + "NULLIF(TRIM(o.speciality), ''), "
                + "'Освітня програма не вказана')";
    }
    private static String programExpression() {
        return "COALESCE(NULLIF(TRIM(o.institution), ''), 'Без назви')"
                + " || ' — ' || "
                + programNameExpression();
    }

    private static String meaningfulProgramColumn(String column) {
        String trimmed = "TRIM(" + column + ")";
        return "CASE "
                + "WHEN NULLIF(" + trimmed + ", '') IS NULL THEN NULL "
                + "WHEN " + trimmed + " LIKE 'Вступ на основі%' THEN NULL "
                + "WHEN " + trimmed + " LIKE 'Вступ на базі%' THEN NULL "
                + "ELSE " + trimmed + " END";
    }

    private record TrendCounts(
            long people,
            long applications,
            long firstPriorities
    ) {
        private static final TrendCounts ZERO = new TrendCounts(0L, 0L, 0L);
    }
}