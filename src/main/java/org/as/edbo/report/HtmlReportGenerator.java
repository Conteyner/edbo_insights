package org.as.edbo.report;

import java.nio.file.Path;
import java.sql.Connection;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

public final class HtmlReportGenerator {
    private HtmlReportGenerator() {
    }

    public static void generate(Connection connection, Path reportDirectory)
            throws Exception {
        generate(connection, reportDirectory, ReportNameMode.INITIALS);
    }

    public static void generate(
            Connection connection,
            Path reportDirectory,
            ReportNameMode nameMode
    ) throws Exception {
        Objects.requireNonNull(reportDirectory, "reportDirectory");
        Objects.requireNonNull(nameMode, "nameMode");
        Path root = ReportFileWriter.recreateDirectory(reportDirectory);

        Map<String, Object> summary = ReportSummaryReader.read(connection);
        ReportPayloadEncoder payloadEncoder = new ReportPayloadEncoder();
        ApplicantReportExporter.Result applicants = ApplicantReportExporter.export(
                connection, root, nameMode, payloadEncoder);
        ReportSimilarityAnalyzer.SimilaritySummary similarity =
                ReportSimilarityAnalyzer.enrich(
                        applicants.peopleIndex(), applicants.similarityProfiles());

        summary.put("peopleInReport", applicants.people());
        summary.put("exactIdentitiesInReport", applicants.exactIdentities());
        summary.put("namesWithMultipleSignaturesInReport",
                applicants.namesWithMultipleSignatures());
        summary.put("strictSubsetCandidates", applicants.strictSubsetCandidates());
        summary.put("similarityCandidates", similarity.people());
        summary.put("similarityPairs", similarity.pairs());
        summary.put("threeSubjectIdentities", applicants.threeSubjectIdentities());
        summary.put("fourPlusSubjectIdentities", applicants.fourPlusSubjectIdentities());
        summary.put("generatedAt", Instant.now().toString());
        summary.put("reportNameMode", nameMode.name().toLowerCase(Locale.ROOT));

        List<String> dataScripts = ReportFileWriter.writeIndex(
                root,
                summary,
                applicants.peopleIndex(),
                applicants.facets(),
                ApplicantReportExporter.PEOPLE_PER_CHUNK,
                payloadEncoder
        );
        ReportFileWriter.writeHtml(root, dataScripts);
        ReportFileWriter.writeManifest(root, summary);
        System.out.println("HTML report created: " + root.resolve("index.html"));
    }
}