package org.as.edbo.report;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

final class ReportPayloadEncoder {
    static final int VERSION = 2;

    private final Dictionary offerCodes = new Dictionary();
    private final Dictionary dates = new Dictionary();
    private final Dictionary slots = new Dictionary();
    private final Dictionary institutions = new Dictionary();
    private final Dictionary specialities = new Dictionary();
    private final Dictionary programs = new Dictionary();
    private final Dictionary offerNames = new Dictionary();
    private final Dictionary studyForms = new Dictionary();
    private final Dictionary urls = new Dictionary();

    List<List<Object>> packPeopleIndex(List<Map<String, Object>> people) {
        List<List<Object>> packed = new ArrayList<>(people.size());
        for (Map<String, Object> person : people) {
            int flags = flag(person, "possibleDuplicate", 1)
                    | flag(person, "strictSubsetMatch", 2)
                    | flag(person, "hasBudget", 4)
                    | flag(person, "hasContract", 8);
            packed.add(Arrays.asList(
                    person.get("id"),
                    person.get("personUid"),
                    person.get("name"),
                    person.get("normalizedName"),
                    person.get("identityCount"),
                    person.get("applications"),
                    person.get("offers"),
                    flags,
                    person.get("subjectCounts"),
                    person.get("scorePreview"),
                    person.get("signatureIds"),
                    packDailySignatures(person.get("dailySignatureIds")),
                    person.get("offerIds"),
                    person.get("institutionIds"),
                    person.get("specialityIds"),
                    person.get("studyFormIds"),
                    person.get("priorities"),
                    person.get("chunk"),
                    person.get("offset"),
                    person.get("similarityPercent"),
                    person.get("similarityReasons"),
                    person.get("similarityGroupSize"),
                    person.get("similarityTargetId"),
                    person.get("similarityTargetName")
            ));
        }
        return List.copyOf(packed);
    }

    List<List<Object>> packPeople(List<Map<String, Object>> people) {
        List<List<Object>> packed = new ArrayList<>(people.size());
        for (Map<String, Object> person : people) {
            int flags = flag(person, "possibleDuplicate", 1)
                    | flag(person, "strictSubsetMatch", 2);
            packed.add(Arrays.asList(
                    person.get("id"),
                    person.get("personUid"),
                    person.get("name"),
                    person.get("normalizedName"),
                    person.get("identityCount"),
                    person.get("applicationsCount"),
                    person.get("offersCount"),
                    flags,
                    packIdentities(person.get("identities"))
            ));
        }
        return List.copyOf(packed);
    }

    Map<String, Object> dictionaries() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("offerCodes", offerCodes.values());
        result.put("dates", dates.values());
        result.put("slots", slots.values());
        result.put("institutions", institutions.values());
        result.put("specialities", specialities.values());
        result.put("programs", programs.values());
        result.put("offerNames", offerNames.values());
        result.put("studyForms", studyForms.values());
        result.put("urls", urls.values());
        return result;
    }

    Map<String, Object> schema() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("version", VERSION);
        result.put("peopleIndexColumns", List.of(
                "id", "personUid", "name", "normalizedName", "identityCount",
                "applications", "offers", "flags", "subjectCounts", "scorePreview",
                "signatureIds", "dailySignatureIds", "offerIds", "institutionIds",
                "specialityIds", "studyFormIds", "priorities", "chunk", "offset",
                "similarityPercent", "similarityReasons", "similarityGroupSize",
                "similarityTargetId", "similarityTargetName"
        ));
        result.put("personColumns", List.of(
                "id", "personUid", "name", "normalizedName", "identityCount",
                "applicationsCount", "offersCount", "flags", "identities"
        ));
        result.put("identityColumns", List.of(
                "examSignature", "scores", "confidence", "subjectCount",
                "applicationsCount", "applications"
        ));
        result.put("applicationColumns", List.of(
                "personRequestId", "offerCode", "position", "priority",
                "competitionScore", "statusId", "claimForBudget", "firstSeenDate",
                "firstSeenSlot", "lastChangedDate", "lastChangedSlot", "confirmDate",
                "institution", "speciality", "educationProgram", "offerName",
                "studyForm", "url"
        ));
        return result;
    }

    String decoderScript() {
        return """
                window.EDBO_DECODE_PERSON_INDEX = row => {
                    const d = window.EDBO_REPORT.dictionaries;
                    const daily = {};
                    for (const pair of row[11] || []) daily[d.dates[pair[0]] ?? ''] = pair[1];
                    return {
                        id: row[0], personUid: row[1], name: row[2], normalizedName: row[3],
                        identityCount: row[4], applications: row[5], offers: row[6],
                        possibleDuplicate: Boolean(row[7] & 1),
                        strictSubsetMatch: Boolean(row[7] & 2),
                        hasBudget: Boolean(row[7] & 4), hasContract: Boolean(row[7] & 8),
                        subjectCounts: row[8] || [], scorePreview: row[9] || '',
                        signatureIds: row[10] || [], dailySignatureIds: daily,
                        offerIds: row[12] || [], institutionIds: row[13] || [],
                        specialityIds: row[14] || [], studyFormIds: row[15] || [],
                        priorities: row[16] || [], chunk: row[17], offset: row[18],
                        similarityPercent: row[19], similarityReasons: row[20] || [],
                        similarityGroupSize: row[21], similarityTargetId: row[22],
                        similarityTargetName: row[23]
                    };
                };
                window.EDBO_DECODE_PERSON_DETAIL = row => {
                    const d = window.EDBO_REPORT.dictionaries;
                    const decodeApplication = application => ({
                        personRequestId: application[0],
                        offerCode: d.offerCodes[application[1]] ?? '',
                        position: application[2], priority: application[3],
                        competitionScore: application[4], statusId: application[5],
                        claimForBudget: application[6] === 1,
                        firstSeenDate: d.dates[application[7]] ?? '',
                        firstSeenSlot: d.slots[application[8]] ?? '',
                        lastChangedDate: d.dates[application[9]] ?? '',
                        lastChangedSlot: d.slots[application[10]] ?? '',
                        confirmDate: d.dates[application[11]] ?? '',
                        institution: d.institutions[application[12]] ?? '',
                        speciality: d.specialities[application[13]] ?? '',
                        educationProgram: d.programs[application[14]] ?? '',
                        offerName: d.offerNames[application[15]] ?? '',
                        studyForm: d.studyForms[application[16]] ?? '',
                        url: d.urls[application[17]] ?? ''
                    });
                    const identities = (row[8] || []).map(identity => ({
                        examSignature: identity[0], scores: identity[1],
                        confidence: identity[2], subjectCount: identity[3],
                        applicationsCount: identity[4],
                        applications: (identity[5] || []).map(decodeApplication)
                    }));
                    return {
                        id: row[0], personUid: row[1], name: row[2], normalizedName: row[3],
                        identityCount: row[4], applicationsCount: row[5], offersCount: row[6],
                        possibleDuplicate: Boolean(row[7] & 1),
                        strictSubsetMatch: Boolean(row[7] & 2), identities
                    };
                };
                """;
    }

    private List<List<Object>> packIdentities(Object value) {
        List<List<Object>> packed = new ArrayList<>();
        for (Map<String, Object> identity : maps(value)) {
            packed.add(Arrays.asList(
                    identity.get("examSignature"),
                    identity.get("scores"),
                    identity.get("confidence"),
                    identity.get("subjectCount"),
                    identity.get("applicationsCount"),
                    packApplications(identity.get("applications"))
            ));
        }
        return List.copyOf(packed);
    }

    private List<List<Object>> packApplications(Object value) {
        List<List<Object>> packed = new ArrayList<>();
        for (Map<String, Object> application : maps(value)) {
            packed.add(Arrays.asList(
                    application.get("personRequestId"),
                    offerCodes.id(application.get("offerCode")),
                    application.get("position"),
                    application.get("priority"),
                    application.get("competitionScore"),
                    application.get("statusId"),
                    Boolean.TRUE.equals(application.get("claimForBudget")) ? 1 : 0,
                    dates.id(application.get("firstSeenDate")),
                    slots.id(application.get("firstSeenSlot")),
                    dates.id(application.get("lastChangedDate")),
                    slots.id(application.get("lastChangedSlot")),
                    dates.id(application.get("confirmDate")),
                    institutions.id(application.get("institution")),
                    specialities.id(application.get("speciality")),
                    programs.id(application.get("educationProgram")),
                    offerNames.id(application.get("offerName")),
                    studyForms.id(application.get("studyForm")),
                    urls.id(application.get("url"))
            ));
        }
        return List.copyOf(packed);
    }

    private List<List<Object>> packDailySignatures(Object value) {
        if (!(value instanceof Map<?, ?> map)) return List.of();
        List<List<Object>> packed = new ArrayList<>(map.size());
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            packed.add(List.of(dates.id(entry.getKey()), entry.getValue()));
        }
        return List.copyOf(packed);
    }

    private static int flag(Map<String, Object> row, String key, int mask) {
        return Boolean.TRUE.equals(row.get(key)) ? mask : 0;
    }

    private static List<Map<String, Object>> maps(Object value) {
        if (!(value instanceof Collection<?> collection)) return List.of();
        List<Map<String, Object>> result = new ArrayList<>(collection.size());
        for (Object item : collection) {
            if (!(item instanceof Map<?, ?> source)) continue;
            Map<String, Object> row = new LinkedHashMap<>();
            for (Map.Entry<?, ?> entry : source.entrySet()) {
                row.put(String.valueOf(entry.getKey()), entry.getValue());
            }
            result.add(row);
        }
        return result;
    }

    private static final class Dictionary {
        private final Map<String, Integer> indexes = new LinkedHashMap<>();
        private final List<String> values = new ArrayList<>();

        private int id(Object rawValue) {
            String value = Objects.toString(rawValue, "");
            Integer existing = indexes.get(value);
            if (existing != null) return existing;
            int index = values.size();
            indexes.put(value, index);
            values.add(value);
            return index;
        }

        private List<String> values() {
            return List.copyOf(values);
        }
    }
}
