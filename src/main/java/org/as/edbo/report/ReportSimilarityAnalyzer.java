package org.as.edbo.report;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class ReportSimilarityAnalyzer {
    private static final int LIKELY_MATCH_THRESHOLD = 70;
    private static final Pattern ANONYMIZED_NAME_PATTERN =
            Pattern.compile("^\\d+-(\\d+)\\s+(.+)$");

    private ReportSimilarityAnalyzer() {
    }
    static SimilaritySummary enrich(
            List<Map<String, Object>> peopleIndex,
            List<SimilarityProfile> profiles
    ) {
        Map<Long, Map<String, Object>> entriesById =
                new HashMap<>();

        for (Map<String, Object> entry : peopleIndex) {
            entriesById.put(
                    ((Number) entry.get("id")).longValue(),
                    entry
            );
        }

        Map<String, List<SimilarityProfile>> anonymousGroups =
                new LinkedHashMap<>();

        for (SimilarityProfile profile : profiles) {
            if (profile.identities().size() > 1) {
                applySimilarity(
                        entriesById.get(profile.id()),
                        internalSimilarity(profile),
                        null,
                        null,
                        1
                );
            }

            anonymizedName(profile.normalizedName())
                    .ifPresent(name ->
                            anonymousGroups.computeIfAbsent(
                                    name.matchKey(),
                                    ignored -> new ArrayList<>()
                            ).add(profile)
                    );
        }

        Set<String> likelyPairs = new HashSet<>();

        for (List<SimilarityProfile> group
                : anonymousGroups.values()) {
            if (group.size() < 2) {
                continue;
            }

            for (int left = 0; left < group.size(); left++) {
                for (
                        int right = left + 1;
                        right < group.size();
                        right++
                ) {
                    SimilarityProfile first = group.get(left);
                    SimilarityProfile second = group.get(right);
                    SimilarityAssessment assessment =
                            crossRowSimilarity(first, second);

                    applySimilarity(
                            entriesById.get(first.id()),
                            assessment,
                            second.id(),
                            displayName(entriesById.get(second.id())),
                            group.size()
                    );
                    applySimilarity(
                            entriesById.get(second.id()),
                            assessment,
                            first.id(),
                            displayName(entriesById.get(first.id())),
                            group.size()
                    );

                    if (assessment.percent()
                            >= LIKELY_MATCH_THRESHOLD) {
                        likelyPairs.add(
                                Math.min(first.id(), second.id())
                                        + ":"
                                        + Math.max(first.id(), second.id())
                        );
                    }
                }
            }
        }

        long likelyPeople = peopleIndex.stream()
                .filter(entry ->
                        numericValue(
                                entry.get("similarityPercent")
                        ) >= LIKELY_MATCH_THRESHOLD
                )
                .count();

        return new SimilaritySummary(
                likelyPeople,
                likelyPairs.size()
        );
    }

    private static SimilarityAssessment crossRowSimilarity(
            SimilarityProfile left,
            SimilarityProfile right
    ) {
        if (
                left.identities().size() != 1 ||
                right.identities().size() != 1
        ) {
            return zeroSimilarity(
                    "Запис містить кілька різних наборів балів — "
                            + "його не об’єднуємо з іншим профілем (0%)."
            );
        }

        AnonymizedName leftName = anonymizedName(
                left.normalizedName()
        ).orElseThrow();

        double signatureOverlap = bestSignatureOverlap(
                left.identities(),
                right.identities()
        );

        if (!hasExactScoreMatch(left.identities(), right.identities())) {
            return zeroSimilarity(
                    "Набори предметів або бали різні — це різні люди (0%)."
            );
        }

        int score = 70;
        List<String> reasons = new ArrayList<>();

        reasons.add(
                "Збігається стабільна частина анонімного ID "
                        + leftName.stableId()
                        + " (+50)"
        );
        reasons.add(
                "Ім’я та по батькові збігаються (+20)"
        );

        if (signatureOverlap > 0.0) {
            int signaturePoints = (int) Math.round(
                    signatureOverlap * 25.0
            );
            score += signaturePoints;
            reasons.add(
                    signatureReason(
                            signatureOverlap,
                            signaturePoints
                    )
            );
        }

        PriorityAssessment priority = priorityAssessment(
                left.priorities(),
                right.priorities(),
                5
        );
        score += priority.points();

        if (!priority.reason().isBlank()) {
            reasons.add(priority.reason());
        }

        return new SimilarityAssessment(
                Math.min(100, score),
                List.copyOf(reasons)
        );
    }

    private static SimilarityAssessment internalSimilarity(
            SimilarityProfile profile
    ) {
        SimilarityAssessment best = zeroSimilarity(
                "Набори предметів або бали різні — це різні люди (0%)."
        );

        List<IdentityProfile> identities = profile.identities();

        for (int left = 0; left < identities.size(); left++) {
            for (
                    int right = left + 1;
                    right < identities.size();
                    right++
            ) {
                IdentityProfile first = identities.get(left);
                IdentityProfile second = identities.get(right);

                if (!sameScoreSet(first, second)) {
                    continue;
                }

                double overlap = signatureOverlap(
                        first.signatureParts(),
                        second.signatureParts()
                );
                int signaturePoints = (int) Math.round(
                        overlap * 50.0
                );
                int score = 45 + signaturePoints;
                List<String> reasons = new ArrayList<>();
                reasons.add("Повне ПІБ збігається (+45)");

                if (signaturePoints > 0) {
                    reasons.add(
                            signatureReason(
                                    overlap,
                                    signaturePoints
                            )
                    );
                }

                PriorityAssessment priority = priorityAssessment(
                        first.priorities(),
                        second.priorities(),
                        5
                );
                score += priority.points();

                if (!priority.reason().isBlank()) {
                    reasons.add(priority.reason());
                }

                if (score > best.percent()) {
                    best = new SimilarityAssessment(
                            Math.min(100, score),
                            List.copyOf(reasons)
                    );
                }
            }
        }

        return best;
    }

    private static PriorityAssessment priorityAssessment(
            Set<Integer> left,
            Set<Integer> right,
            int maximumPoints
    ) {
        if (left.isEmpty() || right.isEmpty()) {
            return new PriorityAssessment(0, "");
        }

        Set<Integer> intersection = new HashSet<>(left);
        intersection.retainAll(right);

        if (!intersection.isEmpty()) {
            return new PriorityAssessment(0, "");
        }

        Set<Integer> union = new TreeSet<>(left);
        union.addAll(right);

        boolean continuous = union.size() >= 4;

        if (continuous) {
            int maximum = Collections.max(union);

            for (int priority = 1; priority <= maximum; priority++) {
                if (!union.contains(priority)) {
                    continuous = false;
                    break;
                }
            }
        }

        int points = continuous
                ? maximumPoints
                : Math.max(1, maximumPoints - 2);

        String reason = continuous
                ? "Пріоритети не перетинаються й разом утворюють "
                        + priorityRange(union)
                        + " (+"
                        + points
                        + ")"
                : "Пріоритети не перетинаються та доповнюють один "
                        + "одного (+"
                        + points
                        + ")";

        return new PriorityAssessment(points, reason);
    }

    private static String priorityRange(Set<Integer> priorities) {
        int maximum = Collections.max(priorities);
        return maximum == 1
                ? "пріоритет 1"
                : "пріоритети 1–" + maximum;
    }

    private static String signatureReason(
            double overlap,
            int points
    ) {
        if (overlap >= 0.999) {
            return "Набори предметів і балів збігаються повністю (+"
                    + points
                    + ")";
        }

        return "Збіг предметів і балів: "
                + Math.round(overlap * 100.0)
                + "% (+"
                + points
                + ")";
    }

    private static double bestSignatureOverlap(
            List<IdentityProfile> left,
            List<IdentityProfile> right
    ) {
        double best = 0.0;

        for (IdentityProfile first : left) {
            for (IdentityProfile second : right) {
                best = Math.max(
                        best,
                        signatureOverlap(
                                first.signatureParts(),
                                second.signatureParts()
                        )
                );
            }
        }

        return best;
    }

    private static boolean hasExactScoreMatch(
            List<IdentityProfile> left,
            List<IdentityProfile> right
    ) {
        for (IdentityProfile first : left) {
            for (IdentityProfile second : right) {
                if (sameScoreSet(first, second)) {
                    return true;
                }
            }
        }

        return false;
    }

    private static boolean sameScoreSet(
            IdentityProfile left,
            IdentityProfile right
    ) {
        return !left.signatureParts().isEmpty()
                && left.signatureParts().equals(right.signatureParts());
    }

    private static SimilarityAssessment zeroSimilarity(
            String reason
    ) {
        return new SimilarityAssessment(0, List.of(reason));
    }

    private static double signatureOverlap(
            Set<String> left,
            Set<String> right
    ) {
        if (left.isEmpty() || right.isEmpty()) {
            return 0.0;
        }

        Set<String> intersection = new HashSet<>(left);
        intersection.retainAll(right);

        return (double) intersection.size()
                / Math.max(left.size(), right.size());
    }

    private static Optional<AnonymizedName> anonymizedName(
            String normalizedName
    ) {
        Matcher matcher = ANONYMIZED_NAME_PATTERN.matcher(
                safe(normalizedName).trim()
        );

        if (!matcher.matches()) {
            return Optional.empty();
        }

        return Optional.of(
                new AnonymizedName(
                        matcher.group(1),
                        matcher.group(2)
                )
        );
    }

    private static void applySimilarity(
            Map<String, Object> entry,
            SimilarityAssessment assessment,
            Long targetId,
            String targetName,
            int groupSize
    ) {
        if (entry == null || assessment == null) {
            return;
        }

        int existing = numericValue(
                entry.get("similarityPercent")
        );

        if (
                entry.containsKey("similarityPercent") &&
                existing >= assessment.percent()
        ) {
            return;
        }

        entry.put(
                "similarityPercent",
                assessment.percent()
        );
        entry.put(
                "similarityReasons",
                assessment.reasons()
        );
        entry.put(
                "similarityGroupSize",
                groupSize
        );

        if (targetId != null) {
            entry.put("similarityTargetId", targetId);
            entry.put(
                    "similarityTargetName",
                    safe(targetName)
            );
        } else {
            entry.remove("similarityTargetId");
            entry.remove("similarityTargetName");
        }
    }

    private static int numericValue(Object value) {
        return value instanceof Number number
                ? number.intValue()
                : 0;
    }

    private static String displayName(
            Map<String, Object> entry
    ) {
        return entry == null
                ? ""
                : safe(Objects.toString(entry.get("name"), ""));
    }

    record SimilaritySummary(
            long people,
            long pairs
    ) {
    }

    private record SimilarityAssessment(
            int percent,
            List<String> reasons
    ) {
    }

    private record PriorityAssessment(
            int points,
            String reason
    ) {
    }

    private record AnonymizedName(
            String stableId,
            String visibleName
    ) {
        private String matchKey() {
            return stableId + "\u0000" + visibleName;
        }
    }

    record SimilarityProfile(
            long id,
            String normalizedName,
            List<IdentityProfile> identities
    ) {
        private Set<Integer> priorities() {
            Set<Integer> result = new TreeSet<>();

            for (IdentityProfile identity : identities) {
                result.addAll(identity.priorities());
            }

            return Set.copyOf(result);
        }
    }

    record IdentityProfile(
            Set<String> signatureParts,
            Set<Integer> priorities
    ) {
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }
}