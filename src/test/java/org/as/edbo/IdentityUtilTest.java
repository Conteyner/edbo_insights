package org.as.edbo;

import org.as.edbo.identity.IdentityUtil;
import org.as.edbo.model.SubjectScore;
import java.util.List;

import org.as.edbo.model.SubjectScore;

import java.util.List;

public final class IdentityUtilTest {
    private static final String SEPARATOR = "\u001F";

    private IdentityUtilTest() {
    }

    public static void main(String[] args) {
        String givenAndMiddle = "тарас" + SEPARATOR + "григорович";

        expect(
                "шевченко" + SEPARATOR + givenAndMiddle,
                IdentityUtil.normalizedIdentityName(
                        "Шевченко",
                        "Тарас",
                        "Григорович"
                ),
                "text surname participates in the key"
        );
        expect(
                givenAndMiddle,
                IdentityUtil.normalizedIdentityName(
                        "12345",
                        "Тарас",
                        "Григорович"
                ),
                "numeric surname is ignored"
        );
        expect(
                givenAndMiddle,
                IdentityUtil.normalizedIdentityName(
                        " 5 - 12345 ",
                        "Тарас",
                        "Григорович"
                ),
                "anonymous numeric ID is ignored"
        );
        expect(
                givenAndMiddle,
                IdentityUtil.normalizedIdentityName(
                        "",
                        "Тарас",
                        "Григорович"
                ),
                "blank surname is ignored"
        );
        expect(
                "id123" + SEPARATOR + givenAndMiddle,
                IdentityUtil.normalizedIdentityName(
                        "ID123",
                        "Тарас",
                        "Григорович"
                ),
                "mixed textual surname participates in the key"
        );
        expect(
                "",
                IdentityUtil.normalizedIdentityName(
                        "Шевченко",
                        "Тарас",
                        ""
                ),
                "missing patronymic prevents automatic identity"
        );

        String firstPerson = IdentityUtil.normalizedIdentityName(
                "Шевченко",
                "Тарас",
                "Григорович"
        );
        String secondPerson = IdentityUtil.normalizedIdentityName(
                "Франко",
                "Тарас",
                "Григорович"
        );
        if (firstPerson.equals(secondPerson)) {
            throw new AssertionError(
                    "Different textual surnames must create different identities"
            );
        }

        String signature = IdentityUtil.examSignature(List.of(
                new SubjectScore(1, "Subject #1", 180.0, true),
                new SubjectScore(101, "Subject #101", 10.0, true),
                new SubjectScore(14, "Subject #14", 170.0, true)
        ));
        if (!"id:1=180|id:14=170".equals(signature)) {
            throw new AssertionError(
                    "Technical Subject #101 must not participate in an identity signature: "
                            + signature
            );
        }
    }

    private static void expect(
            String expected,
            String actual,
            String message
    ) {
        if (!expected.equals(actual)) {
            throw new AssertionError(
                    message + ": expected [" + expected + "], got [" + actual + "]"
            );
        }
    }
}
