package org.as.edbo.report;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class ReportFacetRegistry {
    private final ReportFacetDictionary institutions = new ReportFacetDictionary();
    private final ReportFacetDictionary specialities = new ReportFacetDictionary();
    private final ReportFacetDictionary studyForms = new ReportFacetDictionary();
    private final ReportFacetDictionary signatures = new ReportFacetDictionary();
    private final ReportFacetDictionary offerCodes = new ReportFacetDictionary();

    List<Integer> signatureIds(Collection<String> values) {
        return signatures.idsFor(values);
    }

    List<Integer> offerIds(Collection<String> values) {
        return offerCodes.idsFor(values);
    }

    List<Integer> institutionIds(Collection<String> values) {
        return institutions.idsFor(values);
    }

    List<Integer> specialityIds(Collection<String> values) {
        return specialities.idsFor(values);
    }

    List<Integer> studyFormIds(Collection<String> values) {
        return studyForms.idsFor(values);
    }

    Map<String, Object> toMap() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("institutions", institutions.values());
        result.put("specialities", specialities.values());
        result.put("studyForms", studyForms.values());
        result.put("signatures", signatures.values());
        result.put("offerCodes", offerCodes.values());
        return result;
    }

    private static final class ReportFacetDictionary {
        private final Map<String, Integer> identifiers = new LinkedHashMap<>();
        private final List<String> values = new ArrayList<>();

        private List<Integer> idsFor(Collection<String> source) {
            List<Integer> result = new ArrayList<>();
            for (String rawValue : source) {
                String value = ApplicantRowMapper.safe(rawValue).trim();
                if (value.isEmpty()) continue;
                Integer id = identifiers.get(value);
                if (id == null) {
                    id = values.size();
                    identifiers.put(value, id);
                    values.add(value);
                }
                result.add(id);
            }
            return List.copyOf(result);
        }

        private List<String> values() {
            return List.copyOf(values);
        }
    }
}