package org.as.edbo.identity;

import org.as.edbo.model.SubjectScore;

public final class SubjectScoreRules {
    public static final int TECHNICAL_SUBJECT_ID = 101;

    private SubjectScoreRules() {
    }

    public static boolean isTechnicalSubjectId(Integer subjectId) {
        return subjectId != null && subjectId == TECHNICAL_SUBJECT_ID;
    }

    public static boolean isUsable(SubjectScore subject) {
        return subject != null
                && subject.score() != null
                && Double.isFinite(subject.score())
                && !isTechnicalSubjectId(subject.subjectId())
                && (subject.subjectId() != null
                || (subject.name() != null && !subject.name().isBlank()));
    }
}
