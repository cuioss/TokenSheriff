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
package de.cuioss.sheriff.token.commons.http;

import de.cuioss.sheriff.token.commons.http.BearerChallenge.UserAuthenticationBuilder;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Exercises {@link BearerChallenge#insufficientUserAuthentication()}, the RFC 9470 step-up challenge
 * builder. The expected header values are written out literally: the attribute order, the quoting and the
 * escaping are the contract under test.
 */
@DisplayName("BearerChallenge.insufficientUserAuthentication()")
class BearerChallengeUserAuthenticationTest {

    @Nested
    @DisplayName("Built values")
    class Built {

        @Test
        @DisplayName("Should build a challenge with acr_values only")
        void shouldBuildAcrValuesOnly() {
            assertEquals("Bearer error=\"insufficient_user_authentication\", acr_values=\"mfa\"",
                    BearerChallenge.insufficientUserAuthentication().acrValues("mfa").build());
        }

        @Test
        @DisplayName("Should build a challenge with max_age only, as a quoted decimal")
        void shouldBuildMaxAgeOnly() {
            assertEquals("Bearer error=\"insufficient_user_authentication\", max_age=\"0\"",
                    BearerChallenge.insufficientUserAuthentication().maxAge(0).build());
        }

        @Test
        @DisplayName("Should write every attribute in a stable order whatever the setter order")
        void shouldWriteStableAttributeOrder() {
            String built = BearerChallenge.insufficientUserAuthentication()
                    .maxAge(300)
                    .acrValues("urn:acr:mfa urn:acr:phr")
                    .errorDescription("A stronger authentication is required")
                    .realm("api")
                    .build();

            assertEquals("Bearer realm=\"api\", error=\"insufficient_user_authentication\","
                    + " error_description=\"A stronger authentication is required\","
                    + " acr_values=\"urn:acr:mfa urn:acr:phr\", max_age=\"300\"", built);
        }

        @Test
        @DisplayName("Should escape quote and backslash in every quoted value")
        void shouldEscapeQuoteAndBackslash() {
            String built = BearerChallenge.insufficientUserAuthentication()
                    .realm("a\"b")
                    .errorDescription("c\\d")
                    .acrValues("e\"\\f")
                    .build();

            assertEquals("Bearer realm=\"a\\\"b\", error=\"insufficient_user_authentication\","
                    + " error_description=\"c\\\\d\", acr_values=\"e\\\"\\\\f\"", built);
        }

        @Test
        @DisplayName("Should expose the RFC 9470 error code")
        void shouldExposeErrorCode() {
            assertEquals("insufficient_user_authentication", BearerChallenge.INSUFFICIENT_USER_AUTHENTICATION);
        }

        @Test
        @DisplayName("Should build a challenge of exactly MAX_LENGTH characters")
        void shouldBuildAtLengthBound() {
            int overhead = BearerChallenge.insufficientUserAuthentication().acrValues("a").build().length() - 1;
            String atBound = "a".repeat(BearerChallenge.MAX_LENGTH - overhead);

            assertEquals(BearerChallenge.MAX_LENGTH,
                    BearerChallenge.insufficientUserAuthentication().acrValues(atBound).build().length());
        }
    }

    @Nested
    @DisplayName("Refused values")
    class Refused {

        @Test
        @DisplayName("Should refuse a challenge with neither acr_values nor max_age")
        void shouldRefuseUnconstrainedChallenge() {
            UserAuthenticationBuilder builder = BearerChallenge.insufficientUserAuthentication().realm("api");

            assertThrows(IllegalStateException.class, builder::build);
        }

        @ParameterizedTest(name = "control character U+{0}")
        @ValueSource(ints = {0x00, 0x09, 0x0A, 0x0D, 0x1F, 0x7F})
        @DisplayName("Should refuse a control character in realm, error_description and acr_values")
        void shouldRefuseControlCharacters(int codePoint) {
            String value = "a" + (char) codePoint + "b";
            UserAuthenticationBuilder builder = BearerChallenge.insufficientUserAuthentication();

            assertAll(
                    () -> assertThrows(IllegalArgumentException.class, () -> builder.realm(value), "realm"),
                    () -> assertThrows(IllegalArgumentException.class, () -> builder.errorDescription(value),
                            "error_description"),
                    () -> assertThrows(IllegalArgumentException.class, () -> builder.acrValues(value), "acr_values"));
        }

        @ParameterizedTest(name = "\"{0}\"")
        @ValueSource(strings = {"", " ", "   "})
        @DisplayName("Should refuse a blank acr_values")
        void shouldRefuseBlankAcrValues(String blank) {
            UserAuthenticationBuilder builder = BearerChallenge.insufficientUserAuthentication();

            assertThrows(IllegalArgumentException.class, () -> builder.acrValues(blank));
        }

        @Test
        @DisplayName("Should reject a null acr_values")
        void shouldRejectNullAcrValues() {
            UserAuthenticationBuilder builder = BearerChallenge.insufficientUserAuthentication();

            assertThrows(NullPointerException.class, () -> builder.acrValues(null));
        }

        @ParameterizedTest(name = "max_age {0}")
        @ValueSource(ints = {-1, Integer.MIN_VALUE})
        @DisplayName("Should refuse a negative max_age")
        void shouldRefuseNegativeMaxAge(int maxAge) {
            UserAuthenticationBuilder builder = BearerChallenge.insufficientUserAuthentication();

            assertThrows(IllegalArgumentException.class, () -> builder.maxAge(maxAge));
        }

        @Test
        @DisplayName("Should refuse a challenge one character over MAX_LENGTH")
        void shouldRefuseOneCharacterOverBound() {
            int overhead = BearerChallenge.insufficientUserAuthentication().acrValues("a").build().length() - 1;
            UserAuthenticationBuilder builder = BearerChallenge.insufficientUserAuthentication()
                    .acrValues("a".repeat(BearerChallenge.MAX_LENGTH - overhead + 1));

            assertThrows(IllegalArgumentException.class, builder::build);
        }

        @Test
        @DisplayName("Should refuse a single value longer than MAX_LENGTH before writing it")
        void shouldRefuseOverlongValue() {
            String overlong = "a".repeat(BearerChallenge.MAX_LENGTH + 1);

            assertAll(
                    () -> assertThrows(IllegalArgumentException.class, BearerChallenge.insufficientUserAuthentication()
                            .maxAge(1).realm(overlong)::build, "realm"),
                    () -> assertThrows(IllegalArgumentException.class, BearerChallenge.insufficientUserAuthentication()
                            .maxAge(1).errorDescription(overlong)::build, "error_description"),
                    () -> assertThrows(IllegalArgumentException.class, BearerChallenge.insufficientUserAuthentication()
                            .acrValues(overlong)::build, "acr_values"));
        }
    }
}
