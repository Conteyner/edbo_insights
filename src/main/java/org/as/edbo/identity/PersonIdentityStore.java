package org.as.edbo.identity;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

public final class PersonIdentityStore {
    public static final String ALGORITHM_VERSION = "exact-v2";
    private static final String SEPARATOR = "\u001F";
    private static final Pattern ANONYMOUS_SURNAME = Pattern.compile("^\\d+(?:-\\d+)?$");

    private PersonIdentityStore() {
    }

    public static void ensureSchema(Connection connection) throws SQLException {
        Set<String> columns = columns(connection, "applications");
        try (Statement statement = connection.createStatement()) {
            addColumn(statement, columns, "source_application_id", "TEXT");
            addColumn(statement, columns, "source_person_uid", "TEXT");
            addColumn(statement, columns, "source_identity_key", "TEXT");
            addColumn(statement, columns, "person_id", "INTEGER");
            statement.execute("""
                    CREATE TABLE IF NOT EXISTS persons (
                        person_id INTEGER PRIMARY KEY AUTOINCREMENT,
                        person_uid TEXT NOT NULL UNIQUE,
                        identity_key TEXT NOT NULL UNIQUE,
                        source_identity_key TEXT,
                        display_name TEXT NOT NULL,
                        surname_display TEXT,
                        first_name_initial TEXT,
                        middle_name_initial TEXT,
                        anonymous_surname_id TEXT,
                        identity_confidence REAL NOT NULL,
                        identity_complete INTEGER NOT NULL,
                        identity_algorithm_version TEXT NOT NULL
                    )
                    """);
            statement.execute("""
                    CREATE TABLE IF NOT EXISTS import_metadata (
                        metadata_key TEXT PRIMARY KEY,
                        metadata_value TEXT NOT NULL
                    )
                    """);
            statement.execute("""
                    CREATE TABLE IF NOT EXISTS schema_migrations (
                        migration_id INTEGER PRIMARY KEY,
                        migration_name TEXT NOT NULL,
                        applied_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP
                    )
                    """);
            statement.execute("""
                    INSERT OR IGNORE INTO schema_migrations(migration_id, migration_name)
                    VALUES(1, 'base analytics schema')
                    """);
            statement.execute("""
                    INSERT OR IGNORE INTO schema_migrations(migration_id, migration_name)
                    VALUES(2, 'persistent person identities and import metadata')
                    """);
            statement.execute("CREATE INDEX IF NOT EXISTS idx_applications_person ON applications(person_id)");
        }
    }

    public static void refresh(Connection connection) throws SQLException {
        ensureSchema(connection);
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT EXISTS(SELECT 1 FROM applications WHERE person_id IS NULL)");
             ResultSet resultSet = statement.executeQuery()) {
            if (resultSet.next() && !resultSet.getBoolean(1)) {
                return;
            }
        }
        Map<String, Long> personByKey = new HashMap<>();
        Map<String, Long> personByUid = new HashMap<>();
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT person_id, person_uid, identity_key FROM persons");
             ResultSet resultSet = statement.executeQuery()) {
            while (resultSet.next()) {
                long id = resultSet.getLong("person_id");
                personByUid.put(resultSet.getString("person_uid"), id);
                personByKey.put(resultSet.getString("identity_key"), id);
            }
        }
        boolean oldAutoCommit = connection.getAutoCommit();
        connection.setAutoCommit(false);
        try (PreparedStatement read = connection.prepareStatement("""
                SELECT person_request_id, source_application_id,
                       source_person_uid, source_identity_key,
                       last_name, first_name, middle_name,
                       normalized_name, exam_signature, person_id
                FROM applications ORDER BY person_request_id
                """);
             PreparedStatement insert = connection.prepareStatement("""
                INSERT INTO persons (
                    person_uid, identity_key, source_identity_key,
                    display_name, surname_display, first_name_initial,
                    middle_name_initial, anonymous_surname_id,
                    identity_confidence, identity_complete,
                    identity_algorithm_version
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, Statement.RETURN_GENERATED_KEYS);
             PreparedStatement update = connection.prepareStatement(
                     "UPDATE applications SET person_id=? WHERE person_request_id=?");
             ResultSet rows = read.executeQuery()) {
            int pending = 0;
            while (rows.next()) {
                Long existing = nullableLong(rows, "person_id");
                if (existing != null && existing > 0) continue;
                long applicationId = rows.getLong("person_request_id");
                String sourceApplicationId = trim(rows.getString("source_application_id"));
                String sourceUid = trim(rows.getString("source_person_uid"));
                String sourceKey = trim(rows.getString("source_identity_key"));
                String normalizedName = trim(rows.getString("normalized_name"));
                String examSignature = trim(rows.getString("exam_signature"));
                boolean complete;
                String identityKey;
                String personUid;
                double confidence;
                if (!sourceUid.isEmpty()) {
                    complete = true;
                    identityKey = "source-uid:" + sourceUid;
                    personUid = sourceUid;
                    confidence = 1.0;
                } else if (!sourceKey.isEmpty()) {
                    complete = true;
                    identityKey = "source-key:" + sourceKey;
                    personUid = stableUid(identityKey);
                    confidence = 0.99;
                } else if (!normalizedName.isEmpty() && !examSignature.isEmpty()) {
                    complete = true;
                    identityKey = "exact:" + normalizedName + SEPARATOR + examSignature;
                    personUid = stableUid(identityKey);
                    confidence = 0.99;
                } else {
                    complete = false;
                    String key = sourceApplicationId.isEmpty()
                            ? Long.toString(applicationId) : sourceApplicationId;
                    identityKey = "application:" + key;
                    personUid = stableUid(identityKey);
                    confidence = 0.0;
                }
                Long personId = personByUid.get(personUid);
                if (personId == null) personId = personByKey.get(identityKey);
                if (personId == null) {
                    String surname = trim(rows.getString("last_name"));
                    String firstInitial = initial(rows.getString("first_name"));
                    String middleInitial = initial(rows.getString("middle_name"));
                    insert.setString(1, personUid);
                    insert.setString(2, identityKey);
                    insert.setString(3, sourceKey.isEmpty() ? null : sourceKey);
                    insert.setString(4, displayName(surname, firstInitial, middleInitial));
                    insert.setString(5, surname.isEmpty() ? null : surname);
                    insert.setString(6, firstInitial.isEmpty() ? null : firstInitial);
                    insert.setString(7, middleInitial.isEmpty() ? null : middleInitial);
                    insert.setString(8, isAnonymousSurname(surname) ? surname : null);
                    insert.setDouble(9, confidence);
                    insert.setInt(10, complete ? 1 : 0);
                    insert.setString(11, ALGORITHM_VERSION);
                    insert.executeUpdate();
                    try (ResultSet keys = insert.getGeneratedKeys()) {
                        if (!keys.next()) throw new SQLException("Missing generated person_id");
                        personId = keys.getLong(1);
                    }
                    personByUid.put(personUid, personId);
                    personByKey.put(identityKey, personId);
                }
                update.setLong(1, personId);
                update.setLong(2, applicationId);
                update.addBatch();
                if (++pending == 2_000) {
                    update.executeBatch();
                    pending = 0;
                }
            }
            if (pending > 0) update.executeBatch();
            connection.commit();
        } catch (Exception exception) {
            connection.rollback();
            if (exception instanceof SQLException sqlException) throw sqlException;
            throw new SQLException("Failed to assign persistent people", exception);
        } finally {
            connection.setAutoCommit(oldAutoCommit);
        }
    }

    static String stableUid(String identityKey) {
        try {
            byte[] bytes = MessageDigest.getInstance("SHA-256").digest(
                    ("edbo-person-v1:" + identityKey).getBytes(StandardCharsets.UTF_8));
            long most = 0;
            long least = 0;
            for (int index = 0; index < 8; index++) {
                most = (most << 8) | (bytes[index] & 0xffL);
                least = (least << 8) | (bytes[index + 8] & 0xffL);
            }
            most = (most & 0xffffffffffff0fffL) | 0x0000000000005000L;
            least = (least & 0x3fffffffffffffffL) | 0x8000000000000000L;
            return new UUID(most, least).toString();
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private static Set<String> columns(Connection connection, String table) throws SQLException {
        Set<String> values = new HashSet<>();
        try (Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery("PRAGMA table_info(" + table + ")")) {
            while (resultSet.next()) values.add(resultSet.getString("name").toLowerCase(Locale.ROOT));
        }
        return values;
    }

    private static void addColumn(Statement statement, Set<String> columns,
                                  String name, String type) throws SQLException {
        if (!columns.contains(name.toLowerCase(Locale.ROOT))) {
            statement.execute("ALTER TABLE applications ADD COLUMN " + name + " " + type);
            columns.add(name.toLowerCase(Locale.ROOT));
        }
    }

    private static Long nullableLong(ResultSet rows, String column) throws SQLException {
        long value = rows.getLong(column);
        return rows.wasNull() ? null : value;
    }

    private static String displayName(String surname, String first, String middle) {
        StringBuilder value = new StringBuilder();
        if (!surname.isEmpty()) value.append(surname);
        if (!first.isEmpty()) {
            if (!value.isEmpty()) value.append(' ');
            value.append(first).append('.');
        }
        if (!middle.isEmpty()) {
            if (!value.isEmpty()) value.append(' ');
            value.append(middle).append('.');
        }
        return value.toString();
    }

    private static String initial(String value) {
        String text = trim(value);
        if (text.isEmpty()) return "";
        int codePoint = text.codePointAt(0);
        return new String(Character.toChars(codePoint)).toUpperCase(Locale.ROOT);
    }

    private static boolean isAnonymousSurname(String value) {
        return !value.isEmpty() && ANONYMOUS_SURNAME.matcher(
                IdentityUtil.normalizeName(value)).matches();
    }

    private static String trim(String value) {
        return value == null ? "" : value.trim();
    }
}
