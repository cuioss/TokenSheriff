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

import de.cuioss.sheriff.token.client.flow.InsufficientScopeChallengeParser.InsufficientScopeChallenge;
import de.cuioss.sheriff.token.client.flow.StepUpChallengeParser.StepUpChallenge;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Checks that {@link StepUpChallengeParser#parseChallenge(ParsedBearerChallenge)} and
 * {@link InsufficientScopeChallengeParser#parseChallenge(ParsedBearerChallenge)} apply the same rules as
 * the single-value {@code parse(String)} of the same parser: every well-formed single-challenge value
 * below, of the {@code Bearer} and of the {@code DPoP} scheme, yields on both paths the outcome its row
 * states, a challenge or none.
 */
@EnableTestLogger
@DisplayName("parseChallenge reads a ParsedBearerChallenge with the parse(String) rules")
class ParsedChallengeParserMethodsTest {

    private final WwwAuthenticateParser listParser = new WwwAuthenticateParser();

    private ParsedBearerChallenge single(String fieldValue) {
        List<ParsedBearerChallenge> challenges = listParser.parse(List.of(fieldValue)).orElseThrow();
        assertEquals(1, challenges.size(), "exactly one challenge in " + fieldValue);
        return challenges.getFirst();
    }

    private static String scopeTokens(int count) {
        return IntStream.rangeClosed(1, count).mapToObj(i -> "s" + i).collect(Collectors.joining(" "));
    }

    /**
     * RFC 9110 section 11.6.1: {@code challenge = auth-scheme [ 1*SP ( token68 / #auth-param ) ]}. Spaces
     * alone stand between the scheme and its first {@code auth-param}. A horizontal tab is optional
     * whitespace of the list, which section 5.6.1 allows around a comma only, so it may stand before the
     * comma of an empty first list element and nowhere else after the scheme.
     */
    @ParameterizedTest(name = "[{index}] read: {1}")
    @CsvSource(delimiter = '|', ignoreLeadingAndTrailingWhitespace = false, value = {
            "Bearer error=insufficient_scope|true",
            "Bearer  error=insufficient_scope|true",
            "Bearer , error=insufficient_scope|true",
            "Bearer \t, error=insufficient_scope|true",
            "Bearer  \t ,\terror=insufficient_scope|true",
            "\tBearer error=insufficient_scope \t|true",
            "Bearer \terror=insufficient_scope|false",
            "Bearer  \t error=insufficient_scope|false",
            "Bearer\terror=insufficient_scope|false",
            "Bearer\t error=insufficient_scope|false",
            "DPoP \terror=insufficient_scope|false"})
    @DisplayName("Should apply one rule on both paths to the whitespace after the scheme")
    void shouldSeparateTheSchemeAlikeOnBothPaths(String fieldValue, boolean read) {
        var parser = new InsufficientScopeChallengeParser();
        Optional<InsufficientScopeChallenge> outcome = read
                ? Optional.of(new InsufficientScopeChallenge(Set.of(), null, null))
                : Optional.empty();

        assertAll(fieldValue,
                () -> assertEquals(outcome, parser.parse(fieldValue), "parse(String)"),
                () -> assertEquals(outcome, listParser.parse(List.of(fieldValue))
                                .flatMap(challenges -> parser.parseChallenge(challenges.getFirst())),
                        "WwwAuthenticateParser"));
    }

    @Nested
    @DisplayName("StepUpChallengeParser")
    class StepUp {

        private final StepUpChallengeParser parser = new StepUpChallengeParser();

        private static final String STEP_UP = "error=\"insufficient_user_authentication\"";

        static Stream<Arguments> outcomes() {
            return Stream.of(
                    Arguments.of("Bearer " + STEP_UP + ", acr_values=\"mfa\"", new StepUpChallenge("mfa", null)),
                    Arguments.of("Bearer " + STEP_UP + ", max_age=\"300\"", new StepUpChallenge(null, 300)),
                    Arguments.of("Bearer " + STEP_UP + ", max_age=300", new StepUpChallenge(null, 300)),
                    Arguments.of("Bearer error=insufficient_user_authentication, max_age=5",
                            new StepUpChallenge(null, 5)),
                    Arguments.of("Bearer error=insufficient_user_authentication, acr_values=gold",
                            new StepUpChallenge("gold", null)),
                    Arguments.of("Bearer " + STEP_UP + ", acr_values=\"urn:a urn:b\", max_age=\"0\"",
                            new StepUpChallenge("urn:a urn:b", 0)),
                    Arguments.of("DPoP " + STEP_UP + ", acr_values=\"mfa\", max_age=60",
                            new StepUpChallenge("mfa", 60)),
                    Arguments.of("Bearer " + STEP_UP + ", acr_values=\"mfa\", max_age=\"abc\"", null),
                    Arguments.of("DPoP " + STEP_UP + ", acr_values=\"mfa\", max_age=\"abc\"", null),
                    Arguments.of("Bearer " + STEP_UP + ", acr_values=\"  \"", null),
                    Arguments.of("Bearer " + STEP_UP + ", acr_values=\" \", max_age=\" \"", null),
                    Arguments.of("Bearer " + STEP_UP, null),
                    Arguments.of("Bearer error=\"invalid_token\", acr_values=\"mfa\"", null),
                    Arguments.of("Bearer realm=\"api\"", null));
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("outcomes")
        @DisplayName("Should give the stated outcome on both paths")
        void shouldGiveTheStatedOutcomeOnBothPaths(String fieldValue, @Nullable StepUpChallenge expected) {
            Optional<StepUpChallenge> outcome = Optional.ofNullable(expected);

            assertAll(fieldValue,
                    () -> assertEquals(outcome, parser.parse(fieldValue), "parse(String)"),
                    () -> assertEquals(outcome, parser.parseChallenge(single(fieldValue)), "parseChallenge"));
        }

        @ParameterizedTest(name = "{0}")
        @ValueSource(strings = {
                "acr_values=gold Basic realm=x",
                "acr_values=a=b",
                "acr_values=http://x/y",
                "acr_values=gold\u2003",
                "acr_values=\u2003gold",
                "acr_values=gold\u2003, max_age=5",
                "acr_values=\"gold\", max_age=5 0"})
        @DisplayName("Should refuse an unquoted value that is no RFC 9110 token on both paths")
        void shouldRefuseUnquotedValueThatIsNoTokenOnBothPaths(String params) {
            String fieldValue = "Bearer error=insufficient_user_authentication, " + params;

            assertAll(params,
                    () -> assertEquals(Optional.empty(), parser.parse(fieldValue), "parse(String)"),
                    () -> assertEquals(Optional.empty(), listParser.parse(List.of(fieldValue)),
                            "WwwAuthenticateParser"),
                    () -> assertEquals(Optional.of(new StepUpChallenge("gold", null)),
                            parser.parse("Bearer error=insufficient_user_authentication, acr_values=gold"),
                            "positive control: an unquoted token is read"));
        }

        @Test
        @DisplayName("Should refuse a blank acr_values without max_age")
        void shouldRefuseBlankAcrValuesWithoutMaxAge() {
            ParsedBearerChallenge blank = new ParsedBearerChallenge("Bearer",
                    Map.of("error", StepUpChallengeParser.INSUFFICIENT_USER_AUTHENTICATION, "acr_values", "   "),
                    Set.of("error", "acr_values"));

            assertTrue(parser.parseChallenge(blank).isEmpty());
        }

        @Test
        @DisplayName("Should read acr_values and max_age")
        void shouldReadConstraints() {
            Optional<StepUpChallenge> challenge = parser.parseChallenge(single(
                    "Bearer error=\"insufficient_user_authentication\", acr_values=\"mfa\", max_age=\"60\""));

            assertEquals(Optional.of(new StepUpChallenge("mfa", 60)), challenge);
        }

        @Test
        @DisplayName("Should reject a null challenge")
        void shouldRejectNull() {
            assertThrows(NullPointerException.class, () -> parser.parseChallenge(null));
        }
    }

    @Nested
    @DisplayName("InsufficientScopeChallengeParser")
    class InsufficientScope {

        private final InsufficientScopeChallengeParser parser = new InsufficientScopeChallengeParser();

        private static final String SCOPE_ERROR = "error=\"insufficient_scope\"";

        private static InsufficientScopeChallenge scopes(String... scopes) {
            return new InsufficientScopeChallenge(Set.of(scopes), null, null);
        }

        static Stream<Arguments> outcomes() {
            return Stream.of(
                    Arguments.of("Bearer " + SCOPE_ERROR + ", scope=\"read write\"", scopes("read", "write")),
                    Arguments.of("Bearer realm=\"api\", " + SCOPE_ERROR + ", error_description=\"needs more\"",
                            new InsufficientScopeChallenge(Set.of(), "api", "needs more")),
                    Arguments.of("Bearer " + SCOPE_ERROR + ", scope=\"  \"", scopes()),
                    Arguments.of("Bearer " + SCOPE_ERROR + ", scope=\"read read  write\"", scopes("read", "write")),
                    Arguments.of("DPoP " + SCOPE_ERROR + ", scope=\"read\", algs=\"ES256\"", scopes("read")),
                    Arguments.of("Bearer " + SCOPE_ERROR + ", scope=read", null),
                    Arguments.of("DPoP " + SCOPE_ERROR + ", scope=read", null),
                    Arguments.of("Bearer " + SCOPE_ERROR + ", scope=\"a\\\"b\"", null),
                    Arguments.of("Bearer " + SCOPE_ERROR + ", scope=\"café\"", null),
                    Arguments.of("Bearer error=\"invalid_token\", scope=\"read\"", null),
                    Arguments.of("Bearer realm=\"api\"", null));
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("outcomes")
        @DisplayName("Should give the stated outcome on both paths")
        void shouldGiveTheStatedOutcomeOnBothPaths(String fieldValue, @Nullable InsufficientScopeChallenge expected) {
            Optional<InsufficientScopeChallenge> outcome = Optional.ofNullable(expected);

            assertAll(fieldValue,
                    () -> assertEquals(outcome, parser.parse(fieldValue), "parse(String)"),
                    () -> assertEquals(outcome, parser.parseChallenge(single(fieldValue)), "parseChallenge"));
        }

        @ParameterizedTest(name = "{0}")
        @ValueSource(strings = {
                "realm=x Basic a=b",
                "realm=a=b",
                "realm=",
                "realm=x\u2003",
                "error_description=needs more"})
        @DisplayName("Should refuse an unquoted value that is no RFC 9110 token on both paths")
        void shouldRefuseUnquotedValueThatIsNoTokenOnBothPaths(String params) {
            String fieldValue = "Bearer error=insufficient_scope, " + params;

            assertAll(params,
                    () -> assertEquals(Optional.empty(), parser.parse(fieldValue), "parse(String)"),
                    () -> assertEquals(Optional.empty(), listParser.parse(List.of(fieldValue)),
                            "WwwAuthenticateParser"),
                    () -> assertEquals(Optional.of(new InsufficientScopeChallenge(Set.of(), "x", null)),
                            parser.parse("Bearer error=insufficient_scope, realm=x"),
                            "positive control: an unquoted token is read"));
        }

        @Test
        @DisplayName("Should refuse an unquoted scope")
        void shouldRefuseUnquotedScope() {
            ParsedBearerChallenge unquoted = new ParsedBearerChallenge("DPoP",
                    Map.of("error", InsufficientScopeChallengeParser.INSUFFICIENT_SCOPE, "scope", "read"),
                    Set.of("error"));

            assertTrue(parser.parseChallenge(unquoted).isEmpty());
        }

        @Test
        @DisplayName("Should refuse 65 scope tokens and accept 64")
        void shouldApplyTheScopeTokenBound() {
            String prefix = "Bearer error=\"insufficient_scope\", scope=\"";
            int max = InsufficientScopeChallengeParser.MAX_SCOPE_TOKENS;

            assertTrue(parser.parseChallenge(single(prefix + scopeTokens(max + 1) + "\"")).isEmpty(),
                    "65 scope tokens are refused");
            assertEquals(max, parser.parseChallenge(single(prefix + scopeTokens(max) + "\""))
                    .map(InsufficientScopeChallenge::scopes).orElseThrow().size(), "control: 64 tokens are read");
        }

        @Test
        @DisplayName("Should reject a null challenge")
        void shouldRejectNull() {
            assertThrows(NullPointerException.class, () -> parser.parseChallenge(null));
        }
    }
}
