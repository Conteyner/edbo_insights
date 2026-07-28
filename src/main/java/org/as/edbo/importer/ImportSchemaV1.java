package org.as.edbo.importer;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public final class ImportSchemaV1 {
    public static final int VERSION = 1;

    public enum Role { OFFER, APPLICATION }

    record Field(Role role, String key, boolean required, List<String> aliases) {
        Field(Role role, String key, boolean required, String... aliases) {
            this(role, key, required, List.of(aliases));
        }

        String qualifiedKey() {
            return role.name().toLowerCase(Locale.ROOT) + "." + key;
        }
    }

    private static final List<Field> FIELDS = List.of(
            new Field(Role.OFFER, "offer_id", true,
                    "offer_id", "offer_code", "id"),
            new Field(Role.OFFER, "university_name", true,
                    "university_name", "institution", "university", "institution_name"),
            new Field(Role.OFFER, "url", false,
                    "url", "offer_url", "source_url"),
            new Field(Role.OFFER, "speciality_code", false,
                    "speciality_code", "specialty_code"),
            new Field(Role.OFFER, "speciality_name", false,
                    "speciality_name", "specialty_name", "speciality", "specialty"),
            new Field(Role.OFFER, "program_name", false,
                    "program_name", "education_program", "offer_name", "program"),
            new Field(Role.OFFER, "education_form", false,
                    "education_form", "study_form", "education_form_id"),
            new Field(Role.OFFER, "scraped_at", false,
                    "scraped_at", "collected_at", "observed_at"),

            new Field(Role.APPLICATION, "application_id", true,
                    "application_id", "req_key", "person_request_id", "request_id", "id"),
            new Field(Role.APPLICATION, "offer_id", true,
                    "offer_id", "offer_code"),
            new Field(Role.APPLICATION, "person_uid", false,
                    "person_uid", "applicant_uid", "unique_person_id"),
            new Field(Role.APPLICATION, "identity_key", false,
                    "identity_key", "source_identity_key"),
            new Field(Role.APPLICATION, "last_name", false,
                    "last_name", "surname", "family_name"),
            new Field(Role.APPLICATION, "first_name", false,
                    "first_name", "given_name"),
            new Field(Role.APPLICATION, "middle_name", false,
                    "middle_name", "patronymic"),
            new Field(Role.APPLICATION, "subject_scores", false,
                    "scores_json", "subject_scores", "subjects_json"),
            new Field(Role.APPLICATION, "position", false,
                    "position", "person_request_n"),
            new Field(Role.APPLICATION, "priority", false, "priority"),
            new Field(Role.APPLICATION, "competition_score", false,
                    "competition_score", "konkurs_value", "competitive_score"),
            new Field(Role.APPLICATION, "status_id", false,
                    "status_id", "person_request_status_id"),
            new Field(Role.APPLICATION, "claim_for_budget", false,
                    "claim_for_budget", "is_claim_for_budget", "budget"),
            new Field(Role.APPLICATION, "first_seen_date", false,
                    "first_seen_date", "application_date", "observed_date", "date"),
            new Field(Role.APPLICATION, "first_seen_slot", false, "first_seen_slot"),
            new Field(Role.APPLICATION, "last_changed_date", false, "last_changed_date"),
            new Field(Role.APPLICATION, "last_changed_slot", false, "last_changed_slot"),
            new Field(Role.APPLICATION, "confirm_date", false,
                    "confirm_date", "confirmation_date")
    );

    private ImportSchemaV1() {
    }

    static List<Field> fields(Role role) {
        return FIELDS.stream().filter(field -> field.role() == role).toList();
    }

    public static Map<String, String> resolve(
            Role role,
            Set<String> actualColumns,
            Map<String, String> overrides
    ) {
        Map<String, String> actualByLower = new LinkedHashMap<>();
        for (String column : actualColumns) {
            actualByLower.put(column.toLowerCase(Locale.ROOT), column);
        }
        Map<String, String> resolved = new LinkedHashMap<>();
        List<Field> missing = new ArrayList<>();
        for (Field field : fields(role)) {
            String override = firstNonBlank(
                    overrides.get(field.qualifiedKey()),
                    overrides.get(field.key())
            );
            String selected = null;
            if (override != null) {
                selected = actualByLower.get(override.toLowerCase(Locale.ROOT));
                if (selected == null) {
                    throw new IllegalArgumentException(
                            "Mapped column " + override + " for "
                                    + field.qualifiedKey() + " does not exist. Available columns: "
                                    + availableColumns(actualColumns)
                    );
                }
            } else {
                for (String alias : field.aliases()) {
                    selected = actualByLower.get(alias.toLowerCase(Locale.ROOT));
                    if (selected != null) break;
                }
            }
            if (selected != null) resolved.put(field.key(), selected);
            else if (field.required()) missing.add(field);
        }
        if (!missing.isEmpty()) {
            throw new IllegalArgumentException(
                    "Missing required logical fields: "
                            + missing.stream().map(ImportSchemaV1::fieldHint)
                            .collect(java.util.stream.Collectors.joining("; "))
                            + ". Available columns: " + availableColumns(actualColumns)
            );
        }
        return Map.copyOf(resolved);
    }

    private static String fieldHint(Field field) {
        return field.qualifiedKey() + " (accepted aliases: "
                + String.join(", ", field.aliases()) + ")";
    }

    private static String availableColumns(Set<String> columns) {
        if (columns.isEmpty()) return "<none>";
        return columns.stream()
                .sorted(String.CASE_INSENSITIVE_ORDER)
                .collect(java.util.stream.Collectors.joining(","));
    }

    static Set<String> normalizedColumns(Iterable<String> columns) {
        Set<String> values = new LinkedHashSet<>();
        for (String column : columns) {
            if (column != null && !column.isBlank()) values.add(column.trim());
        }
        return Set.copyOf(values);
    }

    private static String firstNonBlank(String first, String second) {
        if (first != null && !first.isBlank()) return first.trim();
        if (second != null && !second.isBlank()) return second.trim();
        return null;
    }
}
