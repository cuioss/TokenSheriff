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
import de.cuioss.sheriff.token.commons.error.ClientProtocolException;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimValue;
import de.cuioss.sheriff.token.validation.domain.token.IdTokenContent;
import de.cuioss.sheriff.token.validation.test.TestTokenHolder;
import de.cuioss.sheriff.token.validation.test.generator.TestTokenGenerators;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * {@link StepUpResultVerifier#verify(StepUpChallenge, IdTokenContent)} and
 * {@link StepUpResultVerifier#verifyStoredSession(StepUpChallenge, String, Instant)} decide alike: what the one
 * refuses of an ID token, the other refuses of the values a session kept from it ({@code CLIENT-34}).
 */
@EnableGeneratorController
@DisplayName("StepUpResultVerifier: one decision for an ID token and a stored session")
class StepUpResultVerifierParityTest {

    private static final Instant NOW = Instant.ofEpochSecond(1_750_000_000L);
    private static final Duration SKEW = Duration.ofSeconds(5);

    private final StepUpResultVerifier verifier = new StepUpResultVerifier(InstantSource.fixed(NOW), SKEW);

    static Stream<Arguments> challenges() {
        return Stream.of(null, "", " \t ", "mfa", "other mfa", "MFA").flatMap(acrValues ->
                Stream.of(null, -1, 0, 60, Integer.MAX_VALUE).map(maxAge -> Arguments.of(acrValues, maxAge)));
    }

    @ParameterizedTest(name = "acr_values [{0}], max_age {1}")
    @MethodSource("challenges")
    @DisplayName("Should accept or refuse the same acr and auth_time on both paths")
    void shouldDecideAlike(@Nullable String acrValues, @Nullable Integer maxAge) {
        var challenge = new StepUpChallenge(acrValues, maxAge);

        for (String acr : Arrays.asList(null, "", "  ", "mfa", "pwd")) {
            // On both sides of each limit, ahead of the clock, and beyond the range of an int.
            for (Long age : Arrays.asList(null, -30L, 0L, 5L, 6L, 65L, 66L, 4_000_000_000L)) {
                Instant authTime = age == null ? null : NOW.minusSeconds(age);
                boolean expected = satisfied(acrValues, maxAge, acr, age);
                String values = "acr [" + acr + "], " + age + " s old";

                assertEquals(expected, accepts(() -> verifier.verify(challenge, idToken(acr, authTime))),
                        () -> "ID token: " + values);
                assertEquals(expected, accepts(() -> verifier.verifyStoredSession(challenge, acr, authTime)),
                        () -> "stored session: " + values);
            }
        }
    }

    /**
     * The rule of {@code CLIENT-12}, written down a second time, with that of {@code CLIENT-34}: a challenge
     * without a constraint is satisfied by nothing.
     */
    private static boolean satisfied(@Nullable String acrValues, @Nullable Integer maxAge, @Nullable String acr,
            @Nullable Long age) {
        if (acrValues == null && maxAge == null) {
            return false;
        }
        boolean acrSatisfied = acrValues == null
                || acr != null && !acr.isBlank() && List.of(acrValues.strip().split(" ")).contains(acr);
        boolean ageSatisfied = maxAge == null
                || maxAge >= 0 && age != null && age <= (long) maxAge + SKEW.toSeconds();
        return acrSatisfied && ageSatisfied;
    }

    private static boolean accepts(Runnable check) {
        try {
            check.run();
            return true;
        } catch (ClientProtocolException _) {
            return false;
        }
    }

    private static IdTokenContent idToken(@Nullable String acr, @Nullable Instant authTime) {
        TestTokenHolder holder = TestTokenGenerators.idTokens().next();
        holder.withoutClaim("acr");
        holder.withoutClaim("auth_time");
        if (acr != null) {
            holder.withClaim("acr", ClaimValue.forPlainString(acr));
        }
        if (authTime != null) {
            holder.withClaim("auth_time", ClaimValue.forPlainString(Long.toString(authTime.getEpochSecond())));
        }
        return holder.asIdTokenContent();
    }
}
