package org.as.edbo.report;

import org.as.edbo.identity.IdentityUtil;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

final class ApplicantProfileBuilder {
    int identityCount() {
        return identities.size();
    }

    int offerCount() {
        return offerCodes.size();
    }

    long threeSubjectIdentityCount() {
        return identities.values().stream()
                .filter(identity -> identity.subjectCount == 3)
                .count();
    }

    long fourPlusSubjectIdentityCount() {
        return identities.values().stream()
                .filter(identity -> identity.subjectCount >= 4)
                .count();
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }

    static Set<String> signatureParts(String signature) {
        if (signature == null || signature.isBlank()) return Set.of();
        Set<String> parts = new LinkedHashSet<>();
        for (String part : signature.split("\\|")) {
            String normalized = part.trim();
            if (!normalized.isEmpty()) parts.add(normalized);
        }
        return Set.copyOf(parts);
    }

    private static boolean isStrictSubset(Set<String> left, Set<String> right) {
        return left.size() < right.size() && right.containsAll(left);
    }
        final long id;
        final String normalizedName;
        final String displayName;
        final String personUid;
        final Map<String, ApplicantIdentityBuilder> identities =
                new LinkedHashMap<>();
        final Set<String> offerCodes =
                new LinkedHashSet<>();
        final Map<String, Set<String>>
                signaturesByFirstSeenDate = new TreeMap<>();

        ApplicantProfileBuilder(
                long id,
                String normalizedName,
                String displayName,
                String personUid
        ) {
            this.id = id;
            this.normalizedName = normalizedName;
            this.displayName = displayName;
            this.personUid = personUid;
        }

        void addApplication(
                String examSignature,
                String scores,
                Map<String, Object> application
        ) {
            ApplicantIdentityBuilder identity =
                    identities.computeIfAbsent(
                            examSignature,
                            ignored -> new ApplicantIdentityBuilder(
                                    examSignature,
                                    scores
                            )
                    );

            identity.addApplication(application);

            String firstSeenDate = safe(
                    Objects.toString(
                            application.get("firstSeenDate"),
                            ""
                    )
            ).trim();

            if (
                    firstSeenDate.matches("\\d{4}-\\d{2}-\\d{2}") &&
                    !examSignature.isBlank()
            ) {
                signaturesByFirstSeenDate.computeIfAbsent(
                        firstSeenDate,
                        ignored -> new TreeSet<>()
                ).add(examSignature);
            }

            Object offerCode = application.get("offerCode");

            if (offerCode != null) {
                String value = offerCode.toString();

                if (!value.isBlank()) {
                    offerCodes.add(value);
                }
            }
        }

        int applicationCount() {
            return identities.values()
                    .stream()
                    .mapToInt(identity ->
                            identity.applications.size()
                    )
                    .sum();
        }

        List<Integer> subjectCounts() {
            return identities.values()
                    .stream()
                    .map(identity -> identity.subjectCount)
                    .distinct()
                    .sorted()
                    .toList();
        }

        boolean hasStrictSubsetMatch() {
            List<ApplicantIdentityBuilder> values =
                    new ArrayList<>(identities.values());

            for (int left = 0; left < values.size(); left++) {
                for (
                        int right = left + 1;
                        right < values.size();
                        right++
                ) {
                    Set<String> first =
                            values.get(left).signatureParts;
                    Set<String> second =
                            values.get(right).signatureParts;

                    if (
                            isStrictSubset(first, second) ||
                            isStrictSubset(second, first)
                    ) {
                        return true;
                    }
                }
            }

            return false;
        }

        String scorePreview() {
            if (identities.isEmpty()) {
                return "";
            }

            List<String> previews = identities.values()
                    .stream()
                    .limit(3)
                    .map(identity ->
                            identity.subjectCount
                                    + " предм.: "
                                    + identity.scores
                    )
                    .toList();

            String suffix = identities.size() > 3
                    ? " · ще " + (identities.size() - 3)
                    : "";

            return String.join(" | ", previews) + suffix;
        }

        List<String> examSignatures() {
            return List.copyOf(identities.keySet());
        }

        List<String> offerCodes() {
            return offerCodes.stream()
                    .sorted()
                    .toList();
        }

        Map<String, List<String>>
                signaturesByFirstSeenDate() {
            Map<String, List<String>> result = new LinkedHashMap<>();

            for (Map.Entry<String, Set<String>> entry
                    : signaturesByFirstSeenDate.entrySet()) {
                result.put(entry.getKey(), List.copyOf(entry.getValue()));
            }

            return result;
        }

        List<String> stringValues(String key) {
            Set<String> values = new TreeSet<>();

            for (ApplicantIdentityBuilder identity : identities.values()) {
                for (Map<String, Object> application
                        : identity.applications) {
                    String value = safe(
                            Objects.toString(
                                    application.get(key),
                                    ""
                            )
                    ).trim();

                    if (!value.isEmpty()) {
                        values.add(value);
                    }
                }
            }

            return List.copyOf(values);
        }

        List<Integer> priorities() {
            Set<Integer> priorities = new TreeSet<>();

            for (ApplicantIdentityBuilder identity : identities.values()) {
                priorities.addAll(identity.priorities());
            }

            return List.copyOf(priorities);
        }

        boolean hasFundingType(boolean budget) {
            for (ApplicantIdentityBuilder identity : identities.values()) {
                for (Map<String, Object> application
                        : identity.applications) {
                    if (
                            Objects.equals(
                                    application.get("claimForBudget"),
                                    budget
                            )
                    ) {
                        return true;
                    }
                }
            }

            return false;
        }

        ReportSimilarityAnalyzer.SimilarityProfile similarityProfile() {
            return new ReportSimilarityAnalyzer.SimilarityProfile(
                    id,
                    normalizedName,
                    identities.values()
                            .stream()
                            .map(identity ->
                                    new ReportSimilarityAnalyzer.IdentityProfile(
                                            identity.signatureParts,
                                            identity.priorities()
                                    )
                            )
                            .toList()
            );
        }

        Map<String, Object> toMap() {
            Map<String, Object> person =
                    new LinkedHashMap<>();

            boolean possibleDuplicate =
                    identities.size() > 1;
            boolean strictSubset =
                    hasStrictSubsetMatch();

            person.put("id", id);
            person.put("personUid", personUid);
            person.put("name", displayName);
            person.put("normalizedName", IdentityUtil.normalizeName(displayName));
            person.put(
                    "identityCount",
                    identities.size()
            );
            person.put(
                    "applicationsCount",
                    applicationCount()
            );
            person.put(
                    "offersCount",
                    offerCodes.size()
            );
            person.put(
                    "possibleDuplicate",
                    possibleDuplicate
            );
            person.put(
                    "strictSubsetMatch",
                    strictSubset
            );
            person.put(
                    "identities",
                    identities.values()
                            .stream()
                            .map(ApplicantIdentityBuilder::toMap)
                            .toList()
            );

            return person;
        }
    }

