package org.as.edbo.report;

import org.as.edbo.identity.IdentityUtil;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class ReportPeopleCollector {
    private final Path root;
    private final int chunkSize;
    private final ReportPayloadEncoder payloadEncoder;
    private final ReportFacetRegistry facets = new ReportFacetRegistry();
    private final List<Map<String, Object>> peopleIndex = new ArrayList<>();
    private final List<ReportSimilarityAnalyzer.SimilarityProfile> similarityProfiles =
            new ArrayList<>();
    private final List<Map<String, Object>> currentChunk = new ArrayList<>();
    private final Counters counters = new Counters();
    private int chunkNumber;
    private long people;

    ReportPeopleCollector(Path root, int chunkSize, ReportPayloadEncoder payloadEncoder) {
        this.root = root;
        this.chunkSize = chunkSize;
        this.payloadEncoder = payloadEncoder;
    }

    void accept(ApplicantProfileBuilder builder) throws IOException {
        Map<String, Object> person = builder.toMap();
        int offset = currentChunk.size();
        currentChunk.add(person);

        boolean multiple = builder.identityCount() > 1;
        boolean strictSubset = builder.hasStrictSubsetMatch();
        Map<String, Object> indexEntry = new LinkedHashMap<>();
        indexEntry.put("id", builder.id);
        indexEntry.put("personUid", builder.personUid);
        indexEntry.put("name", builder.displayName);
        indexEntry.put("normalizedName", IdentityUtil.normalizeName(builder.displayName));
        indexEntry.put("identityCount", builder.identityCount());
        indexEntry.put("applications", builder.applicationCount());
        indexEntry.put("offers", builder.offerCount());
        indexEntry.put("possibleDuplicate", multiple);
        indexEntry.put("strictSubsetMatch", strictSubset);
        indexEntry.put("subjectCounts", builder.subjectCounts());
        indexEntry.put("scorePreview", builder.scorePreview());
        indexEntry.put("signatureIds", facets.signatureIds(builder.examSignatures()));

        Map<String, List<Integer>> dailySignatureIds = new LinkedHashMap<>();
        for (Map.Entry<String, List<String>> entry : builder.signaturesByFirstSeenDate().entrySet()) {
            dailySignatureIds.put(entry.getKey(), facets.signatureIds(entry.getValue()));
        }
        indexEntry.put("dailySignatureIds", dailySignatureIds);
        indexEntry.put("offerIds", facets.offerIds(builder.offerCodes()));
        indexEntry.put("institutionIds", facets.institutionIds(builder.stringValues("institution")));
        indexEntry.put("specialityIds", facets.specialityIds(builder.stringValues("speciality")));
        indexEntry.put("studyFormIds", facets.studyFormIds(builder.stringValues("studyForm")));
        indexEntry.put("priorities", builder.priorities());
        indexEntry.put("hasBudget", builder.hasFundingType(true));
        indexEntry.put("hasContract", builder.hasFundingType(false));
        indexEntry.put("chunk", chunkNumber);
        indexEntry.put("offset", offset);
        peopleIndex.add(indexEntry);
        similarityProfiles.add(builder.similarityProfile());
        people++;

        counters.exactIdentities += builder.identityCount();
        if (multiple) counters.namesWithMultipleSignatures++;
        if (strictSubset) counters.strictSubsetCandidates++;
        counters.threeSubjectIdentities += builder.threeSubjectIdentityCount();
        counters.fourPlusSubjectIdentities += builder.fourPlusSubjectIdentityCount();

        if (currentChunk.size() >= chunkSize) flushChunk();
    }

    void finish() throws IOException {
        if (!currentChunk.isEmpty()) flushChunk();
    }

    long nextPersonId() {
        return people + 1;
    }

    Snapshot snapshot() {
        return new Snapshot(
                List.copyOf(peopleIndex),
                List.copyOf(similarityProfiles),
                facets.toMap(),
                people,
                counters.exactIdentities,
                counters.namesWithMultipleSignatures,
                counters.strictSubsetCandidates,
                counters.threeSubjectIdentities,
                counters.fourPlusSubjectIdentities
        );
    }

    private void flushChunk() throws IOException {
        ReportFileWriter.writeChunk(root, chunkNumber, currentChunk, payloadEncoder);
        currentChunk.clear();
        chunkNumber++;
    }

    record Snapshot(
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

    private static final class Counters {
        private long exactIdentities;
        private long namesWithMultipleSignatures;
        private long strictSubsetCandidates;
        private long threeSubjectIdentities;
        private long fourPlusSubjectIdentities;
    }
}