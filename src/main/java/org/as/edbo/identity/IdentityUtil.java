package org.as.edbo.identity;

import org.as.edbo.model.SubjectScore;

import java.math.BigDecimal;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;

public final class IdentityUtil {
    private static final String IDENTITY_SEPARATOR = "\u001F";
    private static final Pattern ANONYMOUS_SURNAME =
            Pattern.compile("^\\d+(?:-\\d+)?$");

    private IdentityUtil() {
    }

    public static String normalizeName(String value) {
        if (value == null) {
            return "";
        }

        return Normalizer.normalize(value, Normalizer.Form.NFKC)
                .toLowerCase(Locale.ROOT)
                .replace('’', '\'')
                .replace('ʼ', '\'')
                .replace('`', '\'')
                .replace('–', '-')
                .replace('—', '-')
                .replace('\u00A0', ' ')
                .replaceAll("\\s+", " ")
                .replaceAll("\\s*([-'])\\s*", "$1")
                .trim();
    }

    public static String normalizedGivenAndMiddleName(
            String firstName,
            String middleName
    ) {
        String normalizedFirstName = normalizeName(firstName);
        String normalizedMiddleName = normalizeName(middleName);

        if (normalizedFirstName.isEmpty() || normalizedMiddleName.isEmpty()) {
            return "";
        }

        return normalizedFirstName + IDENTITY_SEPARATOR + normalizedMiddleName;
    }

    public static String normalizedIdentityName(
            String lastName,
            String firstName,
            String middleName
    ) {
        String givenAndMiddle = normalizedGivenAndMiddleName(
                firstName,
                middleName
        );

        if (givenAndMiddle.isEmpty()) {
            return "";
        }

        String normalizedLastName = normalizeName(lastName);
        if (normalizedLastName.isEmpty()
                || ANONYMOUS_SURNAME.matcher(normalizedLastName).matches()) {
            return givenAndMiddle;
        }

        return normalizedLastName + IDENTITY_SEPARATOR + givenAndMiddle;
    }

    public static String examSignature(List<SubjectScore> subjects) {
        if (subjects == null || subjects.isEmpty()) {
            return "";
        }

        List<SubjectScore> valid = subjects.stream()
                .filter(IdentityUtil::hasUsableScore)
                .toList();

        if (valid.isEmpty()) {
            return "";
        }

        Map<String, List<String>> valuesBySubject = new TreeMap<>();

        for (SubjectScore subject : valid) {
            String key = subjectKey(subject);
            String score = formatScore(subject.score());
            valuesBySubject.computeIfAbsent(key, ignored -> new ArrayList<>())
                    .add(score);
        }

        List<String> parts = new ArrayList<>();
        for (Map.Entry<String, List<String>> entry : valuesBySubject.entrySet()) {
            List<String> scores = entry.getValue().stream()
                    .distinct()
                    .sorted()
                    .toList();
            parts.add(entry.getKey() + "=" + String.join(",", scores));
        }

        return String.join("|", parts);
    }

    private static boolean hasUsableScore(SubjectScore subject) {
        return SubjectScoreRules.isUsable(subject);
    }

    private static String subjectKey(SubjectScore score) {
        if (score.subjectId() != null) {
            return "id:" + score.subjectId();
        }

        return "name:" + normalizeName(score.name());
    }

    private static String formatScore(Double score) {
        return BigDecimal.valueOf(score)
                .stripTrailingZeros()
                .toPlainString();
    }
}