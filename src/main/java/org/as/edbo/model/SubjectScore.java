package org.as.edbo.model;

public record SubjectScore(
        Integer subjectId,
        String name,
        Double score,
        boolean resultNmt
) {
}
