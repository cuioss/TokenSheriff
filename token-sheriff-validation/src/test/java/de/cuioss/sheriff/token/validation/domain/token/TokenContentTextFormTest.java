/*
 * Copyright © 2025-present CUI-OpenSource-Software (info@cuioss.de)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package de.cuioss.sheriff.token.validation.domain.token;

import de.cuioss.sheriff.token.validation.domain.claim.ClaimName;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimValue;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The text form of a validated token names its type and prints neither a claim nor the raw token, as that of
 * {@link SignatureVerifiedToken} does: claims hold personal data, and a log line that prints the object must
 * not carry them (threat model, "no sensitive data in {@code toString()}").
 */
@DisplayName("Text form of the token content classes")
class TokenContentTextFormTest {

    private static final String RAW_TOKEN = "eyJhbGciOiJSUzI1NiJ9.eyJzdWIiOiJhbGljZSJ9.c2lnbmF0dXJl";
    private static final String SUBJECT = "alice-4711";
    private static final String EMAIL = "alice@example.org";
    private static final Map<String, ClaimValue> CLAIMS = Map.of(
            ClaimName.SUBJECT.getName(), ClaimValue.forPlainString(SUBJECT),
            ClaimName.EMAIL.getName(), ClaimValue.forPlainString(EMAIL),
            ClaimName.ROLES.getName(), ClaimValue.forList("[auditor-role]", List.of("auditor-role")));

    @Test
    @DisplayName("An access token prints its type and no claim")
    void shouldPrintAccessTokenWithoutClaims() {
        String text = new AccessTokenContent(CLAIMS, RAW_TOKEN).toString();

        assertAll(
                () -> assertFreeOfTokenContent(text),
                () -> assertTrue(text.contains("ACCESS_TOKEN"), text),
                () -> assertTrue(text.startsWith("AccessTokenContent("), text));
    }

    @Test
    @DisplayName("An ID token prints its type and its verified algorithm, and no claim")
    void shouldPrintIdTokenWithoutClaims() {
        String text = new IdTokenContent(CLAIMS, RAW_TOKEN, "RS256").toString();

        assertAll(
                () -> assertFreeOfTokenContent(text),
                () -> assertTrue(text.contains("ID_TOKEN"), text),
                () -> assertTrue(text.contains("RS256"), text),
                () -> assertTrue(text.startsWith("IdTokenContent("), text));
    }

    private static void assertFreeOfTokenContent(String text) {
        assertAll(
                () -> assertFalse(text.contains(SUBJECT), "the subject"),
                () -> assertFalse(text.contains(EMAIL), "the e-mail address"),
                () -> assertFalse(text.contains("auditor-role"), "a role"),
                () -> assertFalse(text.contains(RAW_TOKEN), "the raw token"));
    }
}
