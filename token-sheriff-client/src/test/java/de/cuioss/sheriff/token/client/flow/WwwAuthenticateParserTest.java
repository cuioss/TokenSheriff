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
package de.cuioss.sheriff.token.client.flow;

import de.cuioss.sheriff.token.client.internal.ChallengeLexer;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Exercises the RFC 9110 §11.6.1 challenge-list grammar {@link WwwAuthenticateParser} reads: challenge
 * boundaries inside one field value and across field values, skipping of other schemes, quoted-string
 * unescaping, and the strict refusals and bounds.
 * <p>
 * The header literals are hand-written: the grammar under test is the exact placement of schemes, commas,
 * equals signs, quotes and backslashes, so the structural characters are the specification.
 */
@EnableTestLogger
@DisplayName("WwwAuthenticateParser challenge-list grammar")
class WwwAuthenticateParserTest {

    private final WwwAuthenticateParser parser = new WwwAuthenticateParser();

    private List<ParsedBearerChallenge> parseRequired(String... fieldValues) {
        Optional<List<ParsedBearerChallenge>> parsed = parser.parse(List.of(fieldValues));
        assertTrue(parsed.isPresent(), "field values must be accepted: " + Arrays.toString(fieldValues));
        return parsed.get();
    }

    private void assertRefused(String... fieldValues) {
        assertTrue(parser.parse(List.of(fieldValues)).isEmpty(),
                "field values must be refused: " + Arrays.toString(fieldValues));
    }

    @Nested
    @DisplayName("Accepted challenge lists")
    class Accepted {

        @Test
        @DisplayName("Should read the Bearer challenge from the second of several field values")
        void shouldReadBearerAcrossFieldValues() {
            List<ParsedBearerChallenge> challenges = parseRequired("Basic realm=\"x\"",
                    "Bearer error=\"insufficient_user_authentication\", acr_values=\"mfa\"");

            assertEquals(1, challenges.size());
            assertEquals(Map.of("error", "insufficient_user_authentication", "acr_values", "mfa"),
                    challenges.getFirst().params());
        }

        @Test
        @DisplayName("Should keep a following challenge's parameter out of a leading Bearer challenge")
        void shouldReadBearerBeforeAnotherScheme() {
            List<ParsedBearerChallenge> challenges =
                    parseRequired("Bearer error=\"invalid_token\", Basic realm=\"other\"");

            assertEquals(List.of(new ParsedBearerChallenge("Bearer", Map.of("error", "invalid_token"), Set.of("error"))),
                    challenges, "realm belongs to the Basic challenge, not to Bearer");
        }

        @Test
        @DisplayName("Should read a Bearer challenge that follows another scheme in one value")
        void shouldReadBearerAfterAnotherScheme() {
            List<ParsedBearerChallenge> challenges =
                    parseRequired("Basic realm=\"other\", charset=\"UTF-8\", Bearer realm=\"api\"");

            assertEquals(1, challenges.size());
            assertEquals(Optional.of("api"), challenges.getFirst().param("realm"));
            assertTrue(challenges.getFirst().param("charset").isEmpty(), "charset belongs to Basic");
        }

        @Test
        @DisplayName("Should return two Bearer challenges in field order")
        void shouldReturnTwoBearerChallengesInOrder() {
            List<ParsedBearerChallenge> challenges =
                    parseRequired("Bearer realm=\"first\", Bearer realm=\"second\"", "Bearer realm=\"third\"");

            assertEquals(List.of(Optional.of("first"), Optional.of("second"), Optional.of("third")),
                    challenges.stream().map(c -> c.param("realm")).toList());
        }

        @Test
        @DisplayName("Should return the challenges of the Bearer and the DPoP scheme in field order")
        void shouldReturnDpopChallengesInFieldOrder() {
            List<ParsedBearerChallenge> challenges = parseRequired(
                    "DPoP realm=\"first\", Basic realm=\"skipped\", Bearer realm=\"second\"", "dPoP realm=\"third\"");

            assertEquals(List.of(Optional.of("first"), Optional.of("second"), Optional.of("third")),
                    challenges.stream().map(c -> c.param("realm")).toList(),
                    "neither scheme is preferred: the order is the order of the field");
            assertEquals(List.of("DPoP", "Bearer", "DPoP"),
                    challenges.stream().map(ParsedBearerChallenge::scheme).toList(),
                    "each challenge names its scheme in the registered spelling");
        }

        @Test
        @DisplayName("Should read the use_dpop_nonce error off a DPoP challenge beside a Bearer challenge")
        void shouldReadTheDpopNonceError() {
            List<ParsedBearerChallenge> challenges = parseRequired(
                    "Bearer realm=\"api\", DPoP error=\"use_dpop_nonce\", algs=\"ES256 PS256\"");

            assertEquals(List.of(
                            new ParsedBearerChallenge("Bearer", Map.of("realm", "api"), Set.of("realm")),
                            new ParsedBearerChallenge("DPoP", Map.of("error", "use_dpop_nonce", "algs", "ES256 PS256"),
                                    Set.of("error", "algs"))),
                    challenges, "RFC 9449 section 9: the error of a DPoP challenge, and only of that");
        }

        @Test
        @DisplayName("Should skip a Basic token68 challenge")
        void shouldSkipToken68Challenge() {
            List<ParsedBearerChallenge> challenges = parseRequired("Basic abc+/9==, Bearer error=\"invalid_token\"");

            assertEquals(1, challenges.size());
            assertEquals(Optional.of("invalid_token"), challenges.getFirst().param("error"));
        }

        @Test
        @DisplayName("Should unescape a quoted-string and keep a comma inside quotes with its value")
        void shouldUnescapeQuotedStrings() {
            ParsedBearerChallenge challenge = parseRequired(
                    "Bearer realm=\"a\\\"b\", error_description=\"c\\\\d\", scope=\"x,y\", error=invalid_token")
                    .getFirst();

            assertAll(
                    () -> assertEquals(Optional.of("a\"b"), challenge.param("realm"), "escaped quote"),
                    () -> assertEquals(Optional.of("c\\d"), challenge.param("error_description"), "escaped backslash"),
                    () -> assertEquals(Optional.of("x,y"), challenge.param("scope"), "comma inside quotes"),
                    () -> assertTrue(challenge.isQuoted("scope"), "scope was quoted"),
                    () -> assertFalse(challenge.isQuoted("error"), "error was a token"),
                    () -> assertEquals(Optional.of("invalid_token"), challenge.param("error")));
        }

        @Test
        @DisplayName("Should match scheme and parameter names case-insensitively")
        void shouldMatchNamesCaseInsensitively() {
            ParsedBearerChallenge challenge = parseRequired("bEaReR ERROR=\"invalid_token\"").getFirst();

            assertEquals(Optional.of("invalid_token"), challenge.param("Error"));
            assertTrue(challenge.isQuoted("eRRoR"));
        }

        @Test
        @DisplayName("Should read a Bearer challenge without parameters")
        void shouldReadBareBearer() {
            assertEquals(List.of(new ParsedBearerChallenge("Bearer", Map.of(), Set.of())), parseRequired("Bearer"));
        }

        @Test
        @DisplayName("Should accept a horizontal tab as optional whitespace between and around list elements")
        void shouldAcceptHorizontalTabAsOptionalWhitespace() {
            ParsedBearerChallenge challenge =
                    parseRequired("Bearer error=\"insufficient_user_authentication\"\t,\tacr_values=\"mfa\"").getFirst();

            assertEquals(Map.of("error", "insufficient_user_authentication", "acr_values", "mfa"),
                    challenge.params());
        }

        @Test
        @DisplayName("Should accept auth-params after a scheme that is separated from the comma by a space")
        void shouldAcceptParamsAfterSeparatedScheme() {
            ParsedBearerChallenge spaced =
                    parseRequired("Bearer , error=\"x\", acr_values=\"mfa\"").getFirst();

            assertAll(
                    () -> assertEquals(Map.of("error", "x", "acr_values", "mfa"), spaced.params()),
                    () -> assertEquals(List.of(new ParsedBearerChallenge("Bearer", Map.of(), Set.of())),
                            parseRequired("Bearer"), "a standalone scheme stays valid"));
        }

        @Test
        @DisplayName("Should refuse a scheme separated by a horizontal tab instead of a space")
        void shouldRefuseTabSeparatedScheme() {
            assertAll(
                    () -> assertRefused("Bearer\t, error=\"x\", acr_values=\"mfa\""),
                    () -> assertRefused("Bearer\terror=\"x\""),
                    () -> assertRefused("Bearer \terror=\"x\""));
        }

        @Test
        @DisplayName("Should yield a present empty list for no values, values of other schemes and blank values")
        void shouldYieldEmptyListWithoutBearer() {
            assertAll(
                    () -> assertEquals(Optional.of(List.of()), parser.parse(List.of()), "no field values"),
                    () -> assertEquals(List.of(), parseRequired("Basic realm=\"x\"", "Basic abc=="), "Basic only"),
                    () -> assertEquals(List.of(), parseRequired("DPoPx error=\"use_dpop_nonce\"", "Bear realm=\"x\""),
                            "a scheme that only starts like a read one"),
                    () -> assertEquals(List.of(), parseRequired(" ", ", ,"), "blank and empty elements"));
        }

        @Test
        @DisplayName("Should accept exactly the field-value, challenge and length bounds")
        void shouldAcceptExactlyTheBounds() {
            String[] maxValues = Collections.nCopies(WwwAuthenticateParser.MAX_FIELD_VALUES, "Bearer")
                    .toArray(String[]::new);
            String maxChallenges = String.join(", ", Collections.nCopies(WwwAuthenticateParser.MAX_CHALLENGES, "Basic"));
            String prefix = "Bearer realm=\"";
            String maxLength = prefix + "a".repeat(ChallengeLexer.MAX_HEADER_LENGTH - prefix.length() - 1) + "\"";

            assertEquals(WwwAuthenticateParser.MAX_FIELD_VALUES, parseRequired(maxValues).size());
            assertEquals(List.of(), parseRequired(maxChallenges));
            assertEquals(ChallengeLexer.MAX_HEADER_LENGTH, maxLength.length());
            assertEquals(1, parseRequired(maxLength).size());
        }
    }

    @Nested
    @DisplayName("A defect in a challenge of another scheme")
    class DefectOfAnotherScheme {

        private static final String BEARER = "Bearer error=\"invalid_token\"";

        @ParameterizedTest(name = "{0}")
        @ValueSource(strings = {
                "Basic abc==, realm=\"x\"",
                "Basic, realm=\"x\"",
                "Basic realm=x y",
                "Basic realm=",
                "Basic realm=\"a\", realm=\"b\"",
                "Basic realm=\"a\" charset=\"UTF-8\"",
                "Basic realm=\"x\", =orphan",
                "Basic\trealm=\"x\"",
                "NTLM abc def, error=\"insufficient_scope\"",
                "DPoPx abc==, realm=\"x\""
        })
        @DisplayName("Should cost that challenge only, whether it comes first, last or on a line of its own")
        void shouldSkipDefectiveChallenge(String defective) {
            Map<String, String> expected = Map.of("error", "invalid_token");

            assertAll(
                    () -> assertEquals(List.of(expected), params(parseRequired(defective + ", " + BEARER))),
                    () -> assertEquals(List.of(expected), params(parseRequired(BEARER + ", " + defective))),
                    () -> assertEquals(List.of(expected), params(parseRequired(defective, BEARER))));
        }

        private static List<Map<String, String>> params(List<ParsedBearerChallenge> challenges) {
            return challenges.stream().map(ParsedBearerChallenge::params).toList();
        }
    }

    @Nested
    @DisplayName("Refused challenge lists")
    class Refused {

        @ParameterizedTest(name = "control character U+{0}")
        @ValueSource(ints = {0x0D, 0x0A, 0x00, 0x01, 0x1F, 0x7F})
        @DisplayName("Should refuse CR, LF, NUL, any other control character and DEL")
        void shouldRefuseControlCharacters(int codePoint) {
            assertRefused("Bearer error=\"invalid_token\"," + (char) codePoint + " realm=\"x\"");
        }

        @Test
        @DisplayName("Should refuse a field value longer than 8192 characters")
        void shouldRefuseOverlongValue() {
            String prefix = "Bearer realm=\"";
            String overBound = prefix + "a".repeat(ChallengeLexer.MAX_HEADER_LENGTH - prefix.length()) + "\"";

            assertEquals(ChallengeLexer.MAX_HEADER_LENGTH + 1, overBound.length());
            assertRefused(overBound);
        }

        @ParameterizedTest(name = "{0}")
        @ValueSource(strings = {
                "realm=\"x\", Bearer error=\"invalid_token\"",
                "Bearer realm=\"a\", realm=\"b\"",
                "Bearer realm=\"a\", REALM=\"b\"",
                "Bearer realm=\"abc",
                "Bearer realm=\"a\"b\"",
                "Bearer realm=a\\b",
                "Bearer error=invalid token",
                "Bearer error=",
                "Bearer abc==",
                "Bearer =orphan",
                "Bearer realm=\"x\", =orphan",
                "Bearer\"x\"",
                "\"quoted\", Bearer",
                "Bearer error=\"insufficient_user_authentication\", \u2003acr_values=\"mfa\"",
                "Bearer error=\"insufficient_user_authentication\",\u2003 acr_values=\"mfa\"",
                "Bearer error=\"insufficient_user_authentication\", acr_values\u2003=\"mfa\"",
                "Bearer error=\"insufficient_user_authentication\", acr_values=\u2003\"mfa\"",
                "Bearer error=\"insufficient_user_authentication\", acr_values=\"mfa\"\u2003",
                "Bearer\u2003error=\"insufficient_user_authentication\"",
                "Bearer, error=\"insufficient_user_authentication\", acr_values=\"mfa\"",
                "Bearer,realm=\"x\"",
                "Basic realm=\"a\"b\", Bearer error=\"invalid_token\"",
                "Basic realm=a\"b, Bearer error=\"invalid_token\"",
                "Basic realm=a\\b, Bearer error=\"invalid_token\"",
                "Basic abc==, \"x, Bearer error=\"invalid_token\"",
                "Basic realm=x y, Bearer realm=x y",
                "Basic realm=\"x\", Bearer\u2003error=\"invalid_token\"",
                "Bearer error=\"insufficient_user_authentication\", max_age\u2003=60, acr_values=\"mfa\"",
                "Basic realm=x y, Bearer error=\"invalid_token\", error=\"other\"",
                "DPoP abc==",
                "DPoP =orphan",
                "DPoP realm=\"a\", realm=\"b\"",
                "DPoP error=invalid token",
                "DPoP, error=\"use_dpop_nonce\"",
                "DPoP\terror=\"use_dpop_nonce\"",
                "Bearer error=\"invalid_token\", DPoP realm=\"abc",
                "DPoP realm=x y, Bearer error=\"invalid_token\""
        })
        @DisplayName("Should refuse a malformed challenge list")
        void shouldRefuseMalformedList(String fieldValue) {
            assertRefused(fieldValue);
        }

        @Test
        @DisplayName("Should refuse the whole parse when one of several field values is malformed")
        void shouldRefuseWhenOneValueIsMalformed() {
            assertRefused("Bearer error=\"invalid_token\"", "realm=\"x\"");
        }

        @Test
        @DisplayName("Should refuse more than MAX_FIELD_VALUES field values")
        void shouldRefuseTooManyFieldValues() {
            assertRefused(Collections.nCopies(WwwAuthenticateParser.MAX_FIELD_VALUES + 1, "Basic")
                    .toArray(String[]::new));
        }

        @Test
        @DisplayName("Should refuse more than MAX_CHALLENGES challenges, within one value and across values")
        void shouldRefuseTooManyChallenges() {
            int half = WwwAuthenticateParser.MAX_CHALLENGES / 2;

            assertRefused(String.join(", ", Collections.nCopies(WwwAuthenticateParser.MAX_CHALLENGES + 1, "Basic")));
            assertRefused(String.join(", ", Collections.nCopies(half, "Basic")),
                    String.join(", ", Collections.nCopies(half + 1, "Bearer")));
        }

        @Test
        @DisplayName("Should refuse a null field value and reject a null list")
        void shouldRefuseNulls() {
            assertTrue(parser.parse(Arrays.asList("Bearer", null)).isEmpty(), "a null element refuses the parse");
            assertThrows(NullPointerException.class, () -> parser.parse(null));
        }
    }

    @Nested
    @DisplayName("ParsedBearerChallenge record")
    class Record {

        @Test
        @DisplayName("Should store lower-case names in field order and unmodifiable views")
        void shouldNormaliseNames() {
            Map<String, String> params = new LinkedHashMap<>();
            params.put("Realm", "api");
            params.put("ERROR", "invalid_token");

            ParsedBearerChallenge challenge = new ParsedBearerChallenge("bearer", params, Set.of("REALM"));

            assertEquals(ParsedBearerChallenge.SCHEME_BEARER, challenge.scheme(), "the registered spelling");
            assertEquals(List.of("realm", "error"), List.copyOf(challenge.params().keySet()));
            assertEquals(Set.of("realm"), challenge.quotedNames());
            Map<String, String> paramsView = challenge.params();
            Set<String> quotedView = challenge.quotedNames();
            assertThrows(UnsupportedOperationException.class, () -> paramsView.put("x", "y"));
            assertThrows(UnsupportedOperationException.class, () -> quotedView.add("x"));
        }

        @Test
        @DisplayName("Should refuse names differing in case only and a quoted name without a parameter")
        void shouldRefuseInconsistentInput() {
            Map<String, String> duplicate = new LinkedHashMap<>();
            duplicate.put("realm", "a");
            duplicate.put("REALM", "b");
            Map<String, String> realmOnly = Map.of("realm", "a");
            Set<String> scopeQuoted = Set.of("scope");

            Set<String> none = Set.of();

            assertThrows(IllegalArgumentException.class, () -> new ParsedBearerChallenge("Bearer", duplicate, none));
            assertThrows(IllegalArgumentException.class,
                    () -> new ParsedBearerChallenge("Bearer", realmOnly, scopeQuoted));
            assertThrows(NullPointerException.class, () -> new ParsedBearerChallenge("Bearer", null, none));
            assertThrows(NullPointerException.class, () -> new ParsedBearerChallenge("Bearer", realmOnly, null));
            assertThrows(NullPointerException.class, () -> new ParsedBearerChallenge(null, realmOnly, none));
            assertThrows(IllegalArgumentException.class, () -> new ParsedBearerChallenge("Basic", realmOnly, none));
        }
    }
}
