package org.as.edbo.report;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.List;
import java.util.Map;

final class ApplicantReportExporter {
    static final int PEOPLE_PER_CHUNK = 350;

    private ApplicantReportExporter() {
    }

    static Result export(
            Connection connection,
            Path root,
            ReportNameMode nameMode,
            ReportPayloadEncoder payloadEncoder
    ) throws Exception {
        ReportPeopleCollector collector = new ReportPeopleCollector(
                root, PEOPLE_PER_CHUNK, payloadEncoder);
        try (PreparedStatement statement = connection.prepareStatement(PEOPLE_QUERY);
             ResultSet resultSet = statement.executeQuery()) {
            String currentIdentityKey = null;
            ApplicantProfileBuilder currentProfile = null;
            while (resultSet.next()) {
                String identityGroupKey = ApplicantRowMapper.safe(
                        resultSet.getString("identity_group_key"));
                if (!identityGroupKey.equals(currentIdentityKey)) {
                    if (currentProfile != null) collector.accept(currentProfile);
                    currentIdentityKey = identityGroupKey;
                    long displayNumber = collector.nextPersonId();
                    currentProfile = new ApplicantProfileBuilder(
                            displayNumber,
                            ApplicantRowMapper.safe(resultSet.getString("normalized_name")),
                            ApplicantRowMapper.displayName(
                                    resultSet, nameMode, displayNumber),
                            ApplicantRowMapper.safe(resultSet.getString("person_uid"))
                    );
                }
                currentProfile.addApplication(
                        ApplicantRowMapper.safe(resultSet.getString("exam_signature")),
                        ApplicantRowMapper.safe(resultSet.getString("scores")),
                        ApplicantRowMapper.applicationFrom(resultSet)
                );
            }
            if (currentProfile != null) collector.accept(currentProfile);
        }
        collector.finish();
        ReportPeopleCollector.Snapshot snapshot = collector.snapshot();
        return new Result(
                snapshot.peopleIndex(), snapshot.similarityProfiles(), snapshot.facets(),
                snapshot.people(), snapshot.exactIdentities(),
                snapshot.namesWithMultipleSignatures(), snapshot.strictSubsetCandidates(),
                snapshot.threeSubjectIdentities(), snapshot.fourPlusSubjectIdentities()
        );
    }

    record Result(
            List<Map<String, Object>> peopleIndex,
            List<ReportSimilarityAnalyzer.SimilarityProfile> similarityProfiles,
            Map<String, Object> facets,
            long people,
            long exactIdentities,
            long namesWithMultipleSignatures,
            long strictSubsetCandidates,
            long threeSubjectIdentities,
            long fourPlusSubjectIdentities
    ) {
    }
    private static final String PEOPLE_QUERY = """
            SELECT
                a.normalized_name,
                CAST(a.person_id AS TEXT) AS identity_group_key,
                p.person_uid,
                p.display_name AS person_display_name,
                a.exam_signature,
                a.person_request_id,
                a.last_name,
                a.first_name,
                a.middle_name,
                a.position,
                a.priority,
                a.competition_score,
                a.status_id,
                a.claim_for_budget,
                a.first_seen_date,
                a.first_seen_slot,
                a.last_changed_date,
                a.last_changed_slot,
                a.confirm_date,
                o.offer_code,
                o.institution,
                o.speciality,
                o.education_program,
                o.offer_name,
                o.study_form,
                o.url,
                COALESCE(
                    (
                        SELECT group_concat(item, ' · ')
                        FROM (
                            SELECT
                                ss.subject_name
                                    || ': '
                                    || printf('%g', ss.score)
                                    AS item
                            FROM subject_scores AS ss
                            WHERE ss.person_request_id = a.person_request_id
                              AND (ss.subject_id IS NULL OR ss.subject_id <> 101)
                            ORDER BY ss.subject_name
                        )
                    ),
                    ''
                ) AS scores
            FROM applications AS a
            JOIN persons AS p ON p.person_id = a.person_id
            JOIN offers AS o
              ON o.offer_code = a.offer_code
            WHERE a.person_id IS NOT NULL
              AND p.identity_complete = 1
            ORDER BY
                a.person_id,
                CASE
                    WHEN a.priority IS NULL THEN 999
                    ELSE a.priority
                END,
                o.offer_code
            """;


}
