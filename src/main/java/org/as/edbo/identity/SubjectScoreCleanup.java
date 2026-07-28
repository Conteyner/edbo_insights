package org.as.edbo.identity;

import org.as.edbo.model.SubjectScore;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

public final class SubjectScoreCleanup {
    private static final int BATCH_SIZE = 500;

    private SubjectScoreCleanup() {
    }

    public static void removeTechnicalScoresAndRefreshSignatures(Connection connection)
            throws SQLException {
        int removed;
        try (PreparedStatement delete = connection.prepareStatement(
                "DELETE FROM subject_scores WHERE subject_id=?")) {
            delete.setInt(1, SubjectScoreRules.TECHNICAL_SUBJECT_ID);
            removed = delete.executeUpdate();
        }
        if (removed == 0) return;

        try (PreparedStatement read = connection.prepareStatement("""
                SELECT person_request_id, subject_id, subject_name, score, result_nmt
                FROM subject_scores
                ORDER BY person_request_id, subject_name
                """);
             PreparedStatement update = connection.prepareStatement(
                     "UPDATE applications SET exam_signature=? WHERE person_request_id=?");
             ResultSet rows = read.executeQuery()) {
            long currentId = Long.MIN_VALUE;
            List<SubjectScore> scores = new ArrayList<>();
            int pending = 0;
            while (rows.next()) {
                long id = rows.getLong(1);
                if (currentId != Long.MIN_VALUE && id != currentId) {
                    update.setString(1, IdentityUtil.examSignature(scores));
                    update.setLong(2, currentId);
                    update.addBatch();
                    if (++pending == BATCH_SIZE) {
                        update.executeBatch();
                        pending = 0;
                    }
                    scores.clear();
                }
                currentId = id;
                Object subjectId = rows.getObject(2);
                scores.add(new SubjectScore(
                        subjectId instanceof Number number
                                ? number.intValue() : null,
                        rows.getString(3),
                        rows.getDouble(4), rows.getInt(5) != 0));
            }
            if (currentId != Long.MIN_VALUE) {
                update.setString(1, IdentityUtil.examSignature(scores));
                update.setLong(2, currentId);
                update.addBatch();
                pending++;
            }
            if (pending > 0) update.executeBatch();
        }
    }
}
