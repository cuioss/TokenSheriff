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
import de.cuioss.test.juli.junit5.EnableTestLogger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Acceptance test for the multi-challenge step-up path: a resource server answers with a {@code Basic}
 * challenge and an RFC 9470 {@code insufficient_user_authentication} {@code Bearer} challenge, either on two
 * {@code WWW-Authenticate} field lines or joined into one. {@link WwwAuthenticateParser} reads exactly the one
 * {@code Bearer} challenge off both shapes and {@link StepUpChallengeParser#parseChallenge(ParsedBearerChallenge)}
 * reads the required {@code acr_values} out of it, while the single-value
 * {@link StepUpChallengeParser#parse(String)} keeps refusing a {@code Bearer} challenge followed by another
 * scheme (RFC 9110 §11.6.1 challenge list; RFC 9470 §3 challenge parameters).
 */
@EnableTestLogger
@DisplayName("A Basic plus step-up Bearer response yields the one step-up challenge")
class MultiChallengeStepUpAcceptanceTest {

    private static final String BASIC = "Basic realm=\"x\"";

    private static final String STEP_UP_BEARER =
            "Bearer error=\"insufficient_user_authentication\", acr_values=\"mfa\"";

    private final WwwAuthenticateParser listParser = new WwwAuthenticateParser();

    private final StepUpChallengeParser stepUpParser = new StepUpChallengeParser();

    @Test
    @DisplayName("Two field values, Basic then Bearer, parse into one Bearer challenge requiring acr_values mfa")
    void shouldReadStepUpFromTwoFieldValues() {
        List<ParsedBearerChallenge> challenges = listParser.parse(List.of(BASIC, STEP_UP_BEARER)).orElseThrow();

        assertEquals(1, challenges.size(), "exactly the one Bearer challenge; the Basic challenge is skipped");
        StepUpChallenge stepUp = stepUpParser.parseChallenge(challenges.getFirst()).orElseThrow();
        assertAll("step-up challenge read off the second field value",
                () -> assertEquals(Optional.of("mfa"), stepUp.getAcrValues(), "acr_values = mfa"),
                () -> assertEquals(Optional.empty(), stepUp.getMaxAge(), "no max_age was sent"));
    }

    @Test
    @DisplayName("The same challenges joined into one line, Bearer first and Basic after, still yield the one Bearer challenge")
    void shouldReadStepUpFromJoinedLine() {
        String joined = STEP_UP_BEARER + ", " + BASIC;

        List<ParsedBearerChallenge> challenges = listParser.parse(List.of(joined)).orElseThrow();

        assertEquals(1, challenges.size(), "exactly the one Bearer challenge in " + joined);
        ParsedBearerChallenge bearer = challenges.getFirst();
        assertAll("the Basic realm is not read as a Bearer parameter",
                () -> assertEquals(Optional.empty(), bearer.param("realm"), "realm belongs to the Basic challenge"),
                () -> assertEquals(Optional.of("mfa"),
                        stepUpParser.parseChallenge(bearer).flatMap(StepUpChallenge::getAcrValues),
                        "acr_values = mfa"));
    }

    @Test
    @DisplayName("A Bearer and a DPoP step-up challenge are both read, and the first in field order is taken")
    void shouldTakeTheFirstOfBothSchemesInFieldOrder() {
        String dpop = "DPoP error=\"insufficient_user_authentication\", acr_values=\"gold\", algs=\"ES256\"";

        assertAll("neither scheme is preferred, as among several Bearer challenges",
                () -> assertEquals(List.of("gold", "mfa"), acrValues(List.of(dpop, STEP_UP_BEARER)),
                        "DPoP first, on two field lines"),
                () -> assertEquals(List.of("mfa", "gold"), acrValues(List.of(STEP_UP_BEARER + ", " + dpop)),
                        "Bearer first, joined into one line"),
                () -> assertEquals(List.of("gold"), acrValues(List.of(BASIC, dpop)),
                        "the DPoP challenge alone is the step-up challenge (RFC 9470 section 3)"));
    }

    /** The {@code acr_values} of every step-up challenge of the field values, in field order. */
    private List<String> acrValues(List<String> fieldValues) {
        return listParser.parse(fieldValues).orElseThrow().stream()
                .map(stepUpParser::parseChallenge)
                .flatMap(Optional::stream)
                .map(challenge -> challenge.getAcrValues().orElseThrow())
                .toList();
    }

    @Test
    @DisplayName("The single-value parse(String) still refuses the joined line (contract unchanged)")
    void shouldKeepSingleValueContractForJoinedLine() {
        String joined = STEP_UP_BEARER + ", " + BASIC;

        assertTrue(stepUpParser.parse(STEP_UP_BEARER).isPresent(),
                "control: the Bearer challenge on its own is accepted by parse(String)");
        assertEquals(Optional.empty(), stepUpParser.parse(joined),
                "a Bearer challenge followed by another scheme is refused, never partially read");
    }
}
