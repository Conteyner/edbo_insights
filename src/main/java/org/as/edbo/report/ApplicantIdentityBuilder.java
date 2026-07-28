package org.as.edbo.report;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

final class ApplicantIdentityBuilder {
    final String examSignature;
    final String scores;
    final Set<String> signatureParts;
    final int subjectCount;
    final List<Map<String, Object>> applications =
                new ArrayList<>();

    ApplicantIdentityBuilder(
                String examSignature,
                String scores
        ) {
            this.examSignature = examSignature;
            this.scores = scores;
            this.signatureParts =
                    ApplicantProfileBuilder.signatureParts(examSignature);
            this.subjectCount = signatureParts.size();
        }

        void addApplication(
                Map<String, Object> application
        ) {
            applications.add(application);
        }

    Set<Integer> priorities() {
            Set<Integer> priorities = new TreeSet<>();

            for (Map<String, Object> application : applications) {
                Object value = application.get("priority");

                if (value instanceof Number number) {
                    priorities.add(number.intValue());
                }
            }

            return Set.copyOf(priorities);
        }

        Map<String, Object> toMap() {
            Map<String, Object> identity =
                    new LinkedHashMap<>();

            identity.put(
                    "examSignature",
                    examSignature
            );
            identity.put("scores", scores);
            identity.put("confidence", 0.99);
            identity.put(
                    "subjectCount",
                    subjectCount
            );
            identity.put(
                    "applicationsCount",
                    applications.size()
            );
            identity.put(
                    "applications",
                    applications
            );

            return identity;
        }
    }

