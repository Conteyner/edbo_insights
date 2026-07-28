package org.as.edbo.model;

import java.util.List;

public record OfferSnapshot(
        String url,
        String pageTitle,
        String offerCode,
        String institution,
        String offerName,
        String speciality,
        String educationProgram,
        String studyForm,
        String collectedAt,
        List<Applicant> applicants
) {
}
