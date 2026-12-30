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
import de.cuioss.sheriff.token.client.internal.ChallengeLexer;
import de.cuioss.sheriff.token.commons.http.BearerChallenge;
import de.cuioss.test.generator.Generators;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Round-trips the commons {@link BearerChallenge#insufficientUserAuthentication()} builder through the
 * client's step-up parsing on both entry points: the single-value {@link StepUpChallengeParser#parse(String)}
 * and the multi-challenge {@link WwwAuthenticateParser} followed by
 * {@link StepUpChallengeParser#parseChallenge(ParsedBearerChallenge)}. For every generated input the builder
 * accepts, both paths return the same {@code acr_values} and {@code max_age} (RFC 9470 §3).
 * <p>
 * <strong>Generated-input restriction.</strong> The generated {@code realm}, {@code error_description} and
 * {@code acr_values} are printable ASCII (U+0020 to U+007E, quote and backslash included), the range the
 * builder accepts without refusal. {@code acr_values} is additionally non-blank, since the builder refuses a
 * blank value. Lengths stay well inside the {@value BearerChallenge#MAX_LENGTH}-character bound; the bound
 * itself is covered by its own test.
 * <p>
 * Positive controls (the round trip) are paired with negative controls: the challenges the builder refuses
 * to produce for a blank constraint, a missing constraint or an oversized header are ones both parser paths
 * refuse to read, so the two ends agree on that boundary and not only on the accepted inside. The claim is
 * limited to those cases: {@code max_age=-1} is read as {@code -1} by both paths and is rejected only by
 * result verification.
 */
@EnableTestLogger
@EnableGeneratorController
@DisplayName("BearerChallenge step-up output parses back through StepUpChallengeParser")
class StepUpChallengeRoundTripTest {

    private static final int ITERATIONS = 200;

    private static final int MAX_GENERATED_LENGTH = 200;

    private static final String PRINTABLE_ASCII = IntStream.rangeClosed(0x20, 0x7E)
            .mapToObj(c -> String.valueOf((char) c))
            .collect(Collectors.joining());

    private final StepUpChallengeParser parser = new StepUpChallengeParser();

    private final WwwAuthenticateParser listParser = new WwwAuthenticateParser();

    private static String printableAscii(int minLength, int maxLength) {
        int length = Generators.integers(minLength, maxLength).next();
        StringBuilder value = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            value.append(PRINTABLE_ASCII.charAt(Generators.integers(0, PRINTABLE_ASCII.length() - 1).next()));
        }
        return value.toString();
    }

    private static @Nullable String optionalPrintable() {
        return Generators.booleans().next() ? printableAscii(0, MAX_GENERATED_LENGTH) : null;
    }

    private static String nonBlankPrintable() {
        String value;
        do {
            value = printableAscii(1, MAX_GENERATED_LENGTH);
        } while (value.isBlank());
        return value;
    }

    private Optional<StepUpChallenge> parseThroughList(String header) {
        Optional<List<ParsedBearerChallenge>> challenges = listParser.parse(List.of(header));
        assertTrue(challenges.isPresent(), "the multi-challenge parser accepts the builder output: " + header);
        assertEquals(1, challenges.get().size(), "exactly one Bearer challenge in " + header);
        return parser.parseChallenge(challenges.get().getFirst());
    }

    @Test
    @DisplayName("Every accepted builder input parses back to the same acr_values and max_age on both paths")
    void shouldRoundTripGeneratedInputs() {
        for (int i = 0; i < ITERATIONS; i++) {
            boolean withAcrValues = Generators.booleans().next();
            boolean withMaxAge = !withAcrValues || Generators.booleans().next();
            String acrValues = withAcrValues ? nonBlankPrintable() : null;
            Integer maxAge = withMaxAge ? Generators.integers(0, Integer.MAX_VALUE).next() : null;
            BearerChallenge.UserAuthenticationBuilder builder = BearerChallenge.insufficientUserAuthentication()
                    .realm(optionalPrintable())
                    .errorDescription(optionalPrintable());
            if (acrValues != null) {
                builder.acrValues(acrValues);
            }
            if (maxAge != null) {
                builder.maxAge(maxAge);
            }
            String header = builder.build();
            StepUpChallenge expected = new StepUpChallenge(acrValues, maxAge);

            Optional<StepUpChallenge> single = parser.parse(header);
            Optional<StepUpChallenge> listed = parseThroughList(header);

            assertAll("round trip of " + header,
                    () -> assertEquals(Optional.of(expected), single, "parse(String) reads the built challenge"),
                    () -> assertEquals(Optional.of(expected), listed,
                            "WwwAuthenticateParser + parseChallenge reads the built challenge"));
        }
    }

    @Test
    @DisplayName("Quote and backslash in acr_values survive the round trip on both paths")
    void shouldRoundTripEscapedCharacters() {
        String acrValues = "\\\"urn:a\" b\\c\\";
        String header = BearerChallenge.insufficientUserAuthentication()
                .realm("a\"b\\c").acrValues(acrValues).maxAge(300).build();
        StepUpChallenge expected = new StepUpChallenge(acrValues, 300);

        assertEquals(Optional.of(expected), parser.parse(header),
                "parse(String) unescapes the quote and backslash to the input");
        assertEquals(Optional.of(expected), parseThroughList(header),
                "parseChallenge unescapes the quote and backslash to the input");
    }

    @Test
    @DisplayName("The built challenge is still read when it arrives after a Basic challenge on another field line")
    void shouldRoundTripBesideAnotherScheme() {
        String header = BearerChallenge.insufficientUserAuthentication().acrValues("mfa").maxAge(0).build();

        List<ParsedBearerChallenge> challenges = listParser.parse(List.of("Basic realm=\"x\"", header))
                .orElseThrow();

        assertEquals(1, challenges.size(), "the Basic challenge is skipped");
        assertEquals(Optional.of(new StepUpChallenge("mfa", 0)), parser.parseChallenge(challenges.getFirst()),
                "acr_values = mfa and max_age = 0 survive");
    }

    @Test
    @DisplayName("Negative control: a blank acr_values without max_age is refused by both ends")
    void shouldAgreeOnBlankAcrValues() {
        BearerChallenge.UserAuthenticationBuilder builder = BearerChallenge.insufficientUserAuthentication();
        String handWritten = "Bearer error=\"insufficient_user_authentication\", acr_values=\"   \"";

        assertThrows(IllegalArgumentException.class, () -> builder.acrValues("   "),
                "the builder refuses a blank acr_values");
        assertEquals(Optional.empty(), parser.parse(handWritten), "parse(String) reads no constraint");
        assertEquals(Optional.empty(), parseThroughList(handWritten), "parseChallenge reads no constraint");
    }

    @Test
    @DisplayName("Negative control: a challenge constraining nothing is refused by both ends")
    void shouldAgreeOnUnconstrainedChallenge() {
        BearerChallenge.UserAuthenticationBuilder builder =
                BearerChallenge.insufficientUserAuthentication().realm("api");
        String handWritten = "Bearer realm=\"api\", error=\"insufficient_user_authentication\"";

        assertThrows(IllegalStateException.class, builder::build,
                "the builder refuses a challenge with neither acr_values nor max_age");
        assertEquals(Optional.empty(), parser.parse(handWritten), "parse(String) refuses it");
        assertEquals(Optional.empty(), parseThroughList(handWritten), "parseChallenge refuses it");
    }

    @Test
    @DisplayName("A challenge of exactly the length bound round-trips; one character more is refused by both ends")
    void shouldAgreeOnHeaderLengthBound() {
        int overhead = BearerChallenge.insufficientUserAuthentication().acrValues("a").build().length() - 1;
        String atBoundAcr = "a".repeat(BearerChallenge.MAX_LENGTH - overhead);
        String atBound = BearerChallenge.insufficientUserAuthentication().acrValues(atBoundAcr).build();
        BearerChallenge.UserAuthenticationBuilder overBound =
                BearerChallenge.insufficientUserAuthentication().acrValues(atBoundAcr + "a");
        String overBoundHeader = "Bearer error=\"insufficient_user_authentication\", acr_values=\""
                + atBoundAcr + "a\"";

        assertEquals(ChallengeLexer.MAX_HEADER_LENGTH, BearerChallenge.MAX_LENGTH,
                "the builder and the parser share one header length bound");
        assertEquals(BearerChallenge.MAX_LENGTH, atBound.length(), "the built challenge is exactly the bound long");
        assertEquals(Optional.of(atBoundAcr), parser.parse(atBound).flatMap(StepUpChallenge::getAcrValues),
                "parse(String) reads a challenge of exactly the bound");
        assertEquals(Optional.of(atBoundAcr), parseThroughList(atBound).flatMap(StepUpChallenge::getAcrValues),
                "parseChallenge reads a challenge of exactly the bound");
        assertThrows(IllegalArgumentException.class, overBound::build, "the builder refuses one character more");
        assertEquals(BearerChallenge.MAX_LENGTH + 1, overBoundHeader.length());
        assertEquals(Optional.empty(), parser.parse(overBoundHeader), "parse(String) refuses one character more");
        assertEquals(Optional.empty(), listParser.parse(List.of(overBoundHeader)),
                "the multi-challenge parser refuses one character more");
    }
}
