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

import de.cuioss.sheriff.token.client.flow.StepUpChallengeParser.StepUpChallenge;
import de.cuioss.sheriff.token.client.hardening.HeaderLineBreakAttackDatabase;
import de.cuioss.sheriff.token.client.hardening.HeaderLineBreakAttackDatabase.HeaderLineBreakAttack;
import de.cuioss.sheriff.token.client.internal.ChallengeLexer;
import de.cuioss.test.generator.Generators;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ArgumentsSource;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Exercises the RFC 9110 {@code auth-param} grammar {@link StepUpChallengeParser} implements when it
 * reads an RFC 9470 step-up challenge off a {@code WWW-Authenticate} header: top-level comma
 * splitting that respects quoted-strings, backslash unescaping inside a {@code quoted-string},
 * unquoted {@code token} values, and the fail-safe handling of malformed segments.
 * <p>
 * The header literals are deliberately hand-written rather than generated — the grammar under test is
 * about the exact placement of quotes, commas and backslashes, so the structural characters are the
 * specification. Only the semantically free {@code acr} token values are generated.
 */
@EnableTestLogger
@EnableGeneratorController
@DisplayName("StepUpChallengeParser auth-param grammar")
class StepUpChallengeParserTest {

    private static final String CHALLENGE_PREFIX = "Bearer error=\"insufficient_user_authentication\"";

    private final StepUpChallengeParser parser = new StepUpChallengeParser();

    private static String acrToken() {
        return "urn:acr:" + Generators.letterStrings(3, 10).next();
    }

    private StepUpChallenge parseRequired(String header) {
        Optional<StepUpChallenge> challenge = parser.parse(header);
        assertTrue(challenge.isPresent(), "header must yield an actionable challenge: " + header);
        return challenge.get();
    }

    /**
     * The line-break attack class against the {@code WWW-Authenticate} challenge, at the three places a
     * separator can sit: between two auth-params, inside a quoted {@code acr_values}, and inside the
     * {@code max_age} token. A challenge carrying any of them is malformed and must not become
     * actionable, even where stripping the separator would leave a well-formed challenge.
     */
    @ParameterizedTest(name = "WWW-Authenticate with {0}")
    @ArgumentsSource(HeaderLineBreakAttackDatabase.ArgumentsProvider.class)
    @DisplayName("Should refuse a step-up challenge that carries a line break")
    void shouldRefuseLineBreakInChallenge(HeaderLineBreakAttack attack) {
        var acr = acrToken();

        assertAll(attack.description(),
                () -> assertTrue(parser.parse(attack.inject(CHALLENGE_PREFIX + ",",
                        " acr_values=\"" + acr + "\"")).isEmpty(), "between auth-params"),
                () -> assertTrue(parser.parse(attack.inject(CHALLENGE_PREFIX + ", acr_values=\"" + acr,
                        "urn:acr:forged\"")).isEmpty(), "inside a quoted acr_values"),
                () -> assertTrue(parser.parse(attack.inject(CHALLENGE_PREFIX + ", max_age=3",
                        "00")).isEmpty(), "inside the max_age token"));
    }

    @Test
    @DisplayName("Should parse the line-break test challenges once the separator is removed")
    void shouldParseLineBreakChallengesWithoutSeparator() {
        // Positive control for the attack class above: every shape it injects into is actionable on
        // its own, so a refusal there is the separator's doing.
        var acr = acrToken();

        assertAll("well-formed controls",
                () -> assertEquals(Optional.of(acr),
                        parseRequired(CHALLENGE_PREFIX + ", acr_values=\"" + acr + "\"").getAcrValues()),
                () -> assertEquals(Optional.of(300),
                        parseRequired(CHALLENGE_PREFIX + ", max_age=300").getMaxAge()));
    }

    @Nested
    @DisplayName("Quoted-string values")
    class QuotedStringValues {

        @Test
        @DisplayName("Should keep a comma inside a quoted acr_values with its own parameter rather than splitting on it")
        void shouldNotSplitOnCommaInsideQuotes() {
            var first = acrToken();
            var second = acrToken();
            String header = CHALLENGE_PREFIX + ", acr_values=\"" + first + "," + second + "\"";

            var challenge = parseRequired(header);

            assertEquals(Optional.of(first + "," + second), challenge.getAcrValues(),
                    "a comma inside the quoted-string belongs to the value, not to the auth-param list");
        }

        @Test
        @DisplayName("Should unescape a backslash-escaped quote inside a quoted acr_values (RFC 9110 §5.6.4)")
        void shouldUnescapeEscapedQuote() {
            var acr = acrToken();
            String header = CHALLENGE_PREFIX + ", acr_values=\"\\\"" + acr + "\\\"\"";

            var challenge = parseRequired(header);

            assertEquals(Optional.of("\"" + acr + "\""), challenge.getAcrValues(),
                    "an escaped quote must be unescaped into the value and must not close the quoted-string");
        }

        @Test
        @DisplayName("Should unescape a backslash-escaped backslash inside a quoted acr_values")
        void shouldUnescapeEscapedBackslash() {
            var acr = acrToken();
            String header = CHALLENGE_PREFIX + ", acr_values=\"" + acr + "\\\\\"";

            var challenge = parseRequired(header);

            assertEquals(Optional.of(acr + "\\"), challenge.getAcrValues(),
                    "a doubled backslash must collapse to a single literal backslash");
        }
    }

    @Nested
    @DisplayName("Unquoted token values and malformed segments")
    class UnquotedAndMalformed {

        @Test
        @DisplayName("Should accept unquoted token values for both acr_values and max_age")
        void shouldAcceptUnquotedTokenValues() {
            // A URN holds colons, which no RFC 9110 token does: unquoted, it is refused (see below).
            var acr = Generators.letterStrings(3, 10).next();
            String header = CHALLENGE_PREFIX + ", acr_values=" + acr + ", max_age=5";

            var challenge = parseRequired(header);

            assertAll("unquoted auth-param values",
                    () -> assertEquals(Optional.of(acr), challenge.getAcrValues(),
                            "an unquoted token value is taken as-is"),
                    () -> assertEquals(Optional.of(5), challenge.getMaxAge(),
                            "an unquoted max_age is read as the integer it is"));
        }

        @Test
        @DisplayName("Should refuse the whole challenge when a segment carries no '='")
        void shouldRefuseSegmentWithoutEquals() {
            var acr = acrToken();
            String header = CHALLENGE_PREFIX + ", acr_values=\"" + acr + "\", realm";

            assertTrue(parser.parse(header).isEmpty(),
                    "a valueless segment may be a following scheme, so the whole challenge is refused, not skipped");
        }

        @ParameterizedTest(name = "{0}")
        @ValueSource(strings = {
                "acr_values=\"gold\" Basic realm=\"x\"",
                "acr_values=\"gold",
                "acr_values=\"gold\\\"",
                "acr_values=gold\\, max_age=60",
                "acr_values=go\"ld",
                "acr_values=gold Basic realm=x",
                "acr_values=a=b",
                "acr_values=http://x/y",
                "acr_values=gold\u2003",
                "acr_values=\u2003gold",
                "=orphan, acr_values=\"gold\"",
                "acr_values=\"gold\", max_age=\"60\" Basic realm=\"x\""})
        @DisplayName("Should refuse broken grammar instead of reading around it")
        void shouldRefuseBrokenGrammar(String params) {
            assertAll(params,
                    () -> assertTrue(parser.parse(CHALLENGE_PREFIX + ", " + params).isEmpty(),
                            "a value followed by another scheme, an unterminated quoted value, a quote or a "
                                    + "backslash outside a quoted value, an unquoted value that is no token "
                                    + "and an empty name refuse the whole challenge"),
                    () -> assertEquals(Optional.of("gold"),
                            parseRequired(CHALLENGE_PREFIX + ", acr_values=\"gold\"").getAcrValues(),
                            "positive control: the well-formed challenge parses"));
        }
    }

    @Nested
    @DisplayName("The DPoP scheme")
    class DpopScheme {

        @Test
        @DisplayName("Should read a DPoP challenge with the rules of a Bearer challenge")
        void shouldReadADpopChallenge() {
            assertAll("RFC 9470 section 3 defines the error for the scheme of RFC 9449 too",
                    () -> assertEquals(Optional.of(new StepUpChallenge("mfa", null)),
                            parser.parse("DPoP error=\"insufficient_user_authentication\", acr_values=\"mfa\"")),
                    () -> assertEquals(Optional.of(new StepUpChallenge("mfa", 60)), parser.parse(
                                    "dpop algs=\"ES256\", error=\"insufficient_user_authentication\", "
                                            + "acr_values=\"mfa\", max_age=60"),
                            "the scheme is matched without regard to case, and algs is no step-up parameter"));
        }

        @ParameterizedTest(name = "{0}")
        @ValueSource(strings = {
                "DPoP error=\"insufficient_user_authentication\", acr_values=\"mfa\" Basic realm=\"x\"",
                "DPoP error=\"insufficient_user_authentication\", acr_values=\"mfa\", Bearer realm=\"x\"",
                "DPoP error=\"insufficient_user_authentication\", acr_values=\"mfa\", acr_values=\"low\"",
                "DPoP\terror=\"insufficient_user_authentication\", acr_values=\"mfa\"",
                "DPoPx error=\"insufficient_user_authentication\", acr_values=\"mfa\"",
                "Basic error=\"insufficient_user_authentication\", acr_values=\"mfa\"",
                "DPoP"})
        @DisplayName("Should refuse a DPoP challenge with a defect, and every other scheme")
        void shouldRefuseADefectiveDpopChallenge(String header) {
            assertTrue(parser.parse(header).isEmpty(), header);
        }
    }

    @Nested
    @DisplayName("Constraints that cannot be read")
    class UnreadableConstraints {

        @ParameterizedTest(name = "{0}")
        @ValueSource(strings = {
                "acr_values=\"mfa\", max_age=\"\"",
                "acr_values=\"mfa\", max_age=\"  \"",
                "acr_values=\"mfa\", max_age=abc",
                "acr_values=\"mfa\", max_age=\"300s\"",
                "acr_values=\"mfa\", max_age=\"3e2\"",
                "acr_values=\"mfa\", max_age=\"99999999999\"",
                "acr_values=\"mfa\", max_age=\"300",
                "acr_values=\"mfa\", max_age=+300",
                "acr_values=\"mfa\", max_age=\"+300\"",
                "acr_values=\"mfa\", max_age=\"\u0663\u0660\u0660\"",
                "acr_values=\"mfa\", max_age=\"\uFF13\uFF10\uFF10\"",
                "acr_values=\"mfa\", max_age=\" 300\"",
                "acr_values=\"mfa\", max_age=\"300\u2003\"",
                "acr_values=\"mfa\", max_age=\"-\"",
                "acr_values=\"mfa\", max_age=\"--1\"",
                "acr_values=\"  \", max_age=300",
                "acr_values=\"\", max_age=300",
                "max_age=\"  \"",
                "max_age=abc",
                "acr_values=\"   \""})
        @DisplayName("Should refuse the challenge instead of dropping the constraint")
        void shouldRefuseUnreadableConstraint(String constraints) {
            assertTrue(parser.parse(CHALLENGE_PREFIX + ", " + constraints).isEmpty(),
                    "with the constraint dropped, an old or a weaker authentication would satisfy the challenge");
        }

        /**
         * A minus sign and leading zeros are read as the integer they write. {@code -0} is {@code 0}: the
         * challenge asks for a new authentication, the strictest reading, so nothing is weakened by it.
         */
        @ParameterizedTest(name = "max_age={0} reads as {1}")
        @CsvSource(quoteCharacter = '`', value = {
                "-1, -1",
                "-0, 0",
                "\"-0\", 0",
                "007, 7",
                "\"007\", 7",
                "000, 0",
                "-007, -7"})
        @DisplayName("Should read a minus sign, which the verifier refuses, and leading zeros as their integer")
        void shouldReadSignAndLeadingZeros(String maxAge, int expected) {
            assertEquals(Optional.of(expected),
                    parseRequired(CHALLENGE_PREFIX + ", max_age=" + maxAge).getMaxAge());
        }
    }

    /**
     * The three fail-closed tightenings the shared {@link ChallengeLexer} header guard adds to
     * this parser: other control characters, the length bound and a following scheme.
     */
    @Nested
    @DisplayName("Shared header guard tightenings")
    class HeaderGuardTightenings {

        @ParameterizedTest(name = "control character code point {0}")
        @ValueSource(ints = {0x01, 0x1F, 0x7F})
        @DisplayName("Should refuse a challenge carrying a control character other than CR, LF or NUL")
        void shouldRefuseOtherControlCharacter(int codePoint) {
            String control = String.valueOf((char) codePoint);
            String header = CHALLENGE_PREFIX + ", acr_values=\"" + acrToken() + control + "\"";

            assertTrue(parser.parse(header).isEmpty(),
                    "a C0 control character or DEL anywhere in the value refuses the whole challenge");
        }

        @Test
        @DisplayName("Should accept a horizontal tab as optional whitespace and inside a quoted value")
        void shouldAcceptHorizontalTab() {
            var acr = acrToken();
            String header = CHALLENGE_PREFIX + ",\tacr_values=\"" + acr + "\t" + acr + "\"";

            var challenge = parseRequired(header);

            assertEquals(Optional.of(acr + "\t" + acr), challenge.getAcrValues(),
                    "horizontal tab is RFC 9110 optional whitespace and qdtext, so it is tolerated");
        }

        @Test
        @DisplayName("Should parse a challenge of exactly 8192 characters and refuse one character more")
        void shouldBoundHeaderLength() {
            String atBound = headerOfLength(ChallengeLexer.MAX_HEADER_LENGTH);
            String beyondBound = headerOfLength(ChallengeLexer.MAX_HEADER_LENGTH + 1);

            assertAll("8192-character bound",
                    () -> assertTrue(parser.parse(atBound).isPresent(),
                            "a value at the bound is still read"),
                    () -> assertTrue(parser.parse(beyondBound).isEmpty(),
                            "a value beyond the bound is refused before any other work"));
        }

        @Test
        @DisplayName("Should refuse a step-up challenge followed by a Basic challenge carrying acr_values")
        void shouldRefuseSecondSchemeSmugglingAcrValues() {
            // At HEAD before the shared guard, the valueless 'Basic' segment was skipped and the following
            // challenge's acr_values was read as a Bearer parameter — an actionable forged step-up.
            String header = CHALLENGE_PREFIX + ", Basic, acr_values=\"x\"";

            assertTrue(parser.parse(header).isEmpty(),
                    "a parameter after a following scheme must never be read as a Bearer parameter");
        }

        @Test
        @DisplayName("Should refuse a step-up challenge followed by another scheme with parameters")
        void shouldRefuseSecondSchemeWithParameters() {
            var acr = acrToken();
            String withSecondScheme = CHALLENGE_PREFIX + ", acr_values=\"" + acr + "\", Basic realm=\"x\"";
            String withoutSecondScheme = CHALLENGE_PREFIX + ", acr_values=\"" + acr + "\"";

            assertAll("second scheme",
                    () -> assertTrue(parser.parse(withSecondScheme).isEmpty(),
                            "'basic realm' is not an auth-param token name, so the whole value is refused"),
                    () -> assertEquals(Optional.of(acr), parseRequired(withoutSecondScheme).getAcrValues(),
                            "positive control: the same challenge without the second scheme parses"));
        }

        private String headerOfLength(int length) {
            String prefix = CHALLENGE_PREFIX + ", acr_values=\"";
            return prefix + "a".repeat(length - prefix.length() - 1) + "\"";
        }
    }
}
