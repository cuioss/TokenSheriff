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
import de.cuioss.test.generator.Generators;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Pins {@link StepUpResultVerifier#verifyStoredSession(StepUpChallenge, String, Instant)} ({@code CLIENT-34}):
 * a stored session {@code acr} / {@code auth_time} is checked against a new challenge with the same
 * fail-closed rules as the ID-token path, on a fixed clock so the {@code max_age} boundary is exact.
 */
@EnableGeneratorController
@DisplayName("StepUpResultVerifier: stored-session acr and auth_time verification (CLIENT-34)")
class StepUpResultVerifierStoredSessionTest {

    private static final String ACR = "urn:mace:incommon:iap:silver";

    private Instant now;
    private int maxAge;

    @BeforeEach
    void setUp() {
        now = Instant.ofEpochSecond(1_700_000_000L + Generators.integers(0, 100_000_000).next());
        maxAge = Generators.integers(60, 3600).next();
    }

    private StepUpResultVerifier verifierWithSkew(Duration skew) {
        return new StepUpResultVerifier(InstantSource.fixed(now), skew);
    }

    private Instant secondsAgo(long ageSeconds) {
        return now.minusSeconds(ageSeconds);
    }

    @Nested
    @DisplayName("acr")
    class Acr {

        @Test
        @DisplayName("Should accept a stored acr among the required values")
        void shouldAcceptRequiredAcr() {
            var verifier = verifierWithSkew(Duration.ZERO);
            var challenge = new StepUpChallenge("urn:other " + ACR, null);

            assertDoesNotThrow(() -> verifier.verifyStoredSession(challenge, ACR, null));
        }

        @Test
        @DisplayName("Should reject a stored acr that is not among the required values")
        void shouldRejectAcrNotInSet() {
            var verifier = verifierWithSkew(Duration.ZERO);
            var challenge = new StepUpChallenge(ACR, null);

            assertThrows(ClientProtocolException.class,
                    () -> verifier.verifyStoredSession(challenge, "urn:mace:incommon:iap:bronze", secondsAgo(0)));
        }

        @Test
        @DisplayName("Should reject an absent stored acr against an acr_values constraint")
        void shouldRejectAbsentAcr() {
            var verifier = verifierWithSkew(Duration.ZERO);
            var challenge = new StepUpChallenge(ACR, null);

            assertThrows(ClientProtocolException.class,
                    () -> verifier.verifyStoredSession(challenge, null, secondsAgo(0)));
        }

        @Test
        @DisplayName("Should reject a blank stored acr against an acr_values constraint")
        void shouldRejectBlankAcr() {
            var verifier = verifierWithSkew(Duration.ZERO);
            var challenge = new StepUpChallenge(ACR, null);

            assertThrows(ClientProtocolException.class,
                    () -> verifier.verifyStoredSession(challenge, "   ", secondsAgo(0)));
        }

        @Test
        @DisplayName("Should reject an empty acr_values constraint, which cannot be met")
        void shouldRejectEmptyAcrValues() {
            var verifier = verifierWithSkew(Duration.ZERO);
            var challenge = new StepUpChallenge("", null);

            assertThrows(ClientProtocolException.class,
                    () -> verifier.verifyStoredSession(challenge, ACR, secondsAgo(0)),
                    "a constraint that names no value fails closed");
        }

        @Test
        @DisplayName("Should reject a whitespace-only acr_values constraint, which cannot be met")
        void shouldRejectWhitespaceOnlyAcrValues() {
            var verifier = verifierWithSkew(Duration.ZERO);
            var challenge = new StepUpChallenge(" \t  ", null);

            assertThrows(ClientProtocolException.class,
                    () -> verifier.verifyStoredSession(challenge, ACR, secondsAgo(0)),
                    "a constraint that names no value fails closed");
        }
    }

    @Nested
    @DisplayName("auth_time")
    class AuthTime {

        @Test
        @DisplayName("Should accept a fresh stored auth_time")
        void shouldAcceptFreshAuthTime() {
            var verifier = verifierWithSkew(Duration.ZERO);
            var challenge = new StepUpChallenge(null, maxAge);

            assertDoesNotThrow(() -> verifier.verifyStoredSession(challenge, ACR,
                    secondsAgo(Generators.integers(0, maxAge - 1).next())));
        }

        @Test
        @DisplayName("Should reject a stale stored auth_time")
        void shouldRejectStaleAuthTime() {
            var verifier = verifierWithSkew(Duration.ZERO);
            var challenge = new StepUpChallenge(null, maxAge);

            assertThrows(ClientProtocolException.class, () -> verifier.verifyStoredSession(challenge, ACR,
                    secondsAgo((long) maxAge + Generators.integers(1, 100_000).next())));
        }

        @Test
        @DisplayName("Should reject an absent stored auth_time against a max_age constraint")
        void shouldRejectAbsentAuthTime() {
            var verifier = verifierWithSkew(Duration.ofSeconds(Generators.integers(1, 600).next()));
            var challenge = new StepUpChallenge(null, maxAge);

            assertThrows(ClientProtocolException.class, () -> verifier.verifyStoredSession(challenge, ACR, null),
                    "a skew allowance never substitutes for a missing auth_time");
        }

        @Test
        @DisplayName("Should accept a stored auth_time exactly max_age old when no skew is allowed")
        void shouldAcceptExactlyMaxAgeWithoutSkew() {
            var verifier = verifierWithSkew(Duration.ZERO);
            var challenge = new StepUpChallenge(null, maxAge);

            assertDoesNotThrow(() -> verifier.verifyStoredSession(challenge, ACR, secondsAgo(maxAge)));
        }

        @Test
        @DisplayName("Should reject a stored auth_time one second older than max_age when no skew is allowed")
        void shouldRejectOneSecondPastMaxAgeWithoutSkew() {
            var verifier = verifierWithSkew(Duration.ZERO);
            var challenge = new StepUpChallenge(null, maxAge);

            assertThrows(ClientProtocolException.class,
                    () -> verifier.verifyStoredSession(challenge, ACR, secondsAgo(maxAge + 1L)));
        }

        @Test
        @DisplayName("Should accept a stored auth_time max_age + skew old when the skew is allowed")
        void shouldAcceptMaxAgePlusSkew() {
            int skew = Generators.integers(1, 600).next();
            var verifier = verifierWithSkew(Duration.ofSeconds(skew));
            var challenge = new StepUpChallenge(null, maxAge);

            assertDoesNotThrow(() -> verifier.verifyStoredSession(challenge, ACR, secondsAgo((long) maxAge + skew)),
                    "the opted-in skew widens the max_age boundary by exactly the allowance");
        }

        @Test
        @DisplayName("Should reject a stored auth_time one second older than max_age + skew")
        void shouldRejectOneSecondPastMaxAgePlusSkew() {
            int skew = Generators.integers(1, 600).next();
            var verifier = verifierWithSkew(Duration.ofSeconds(skew));
            var challenge = new StepUpChallenge(null, maxAge);

            assertThrows(ClientProtocolException.class,
                    () -> verifier.verifyStoredSession(challenge, ACR, secondsAgo((long) maxAge + skew + 1L)),
                    "the skew widens the boundary by the allowance and no further");
        }

        @Test
        @DisplayName("Should reject a negative max_age even when the skew would make the limit non-negative")
        void shouldRejectNegativeMaxAge() {
            int negativeMaxAge = -Generators.integers(1, 600).next();
            var challenge = new StepUpChallenge(null, negativeMaxAge);
            var skewedVerifier = verifierWithSkew(Duration.ofSeconds(Math.abs((long) negativeMaxAge) + 60L));
            var zeroSkewVerifier = verifierWithSkew(Duration.ZERO);
            var fresh = secondsAgo(0);

            assertThrows(ClientProtocolException.class,
                    () -> skewedVerifier.verifyStoredSession(challenge, ACR, fresh));
            assertThrows(ClientProtocolException.class,
                    () -> zeroSkewVerifier.verifyStoredSession(challenge, ACR, fresh));
        }

        @Test
        @DisplayName("Should reject a negative max_age before looking at an absent auth_time")
        void shouldRejectNegativeMaxAgeWithAbsentAuthTime() {
            var verifier = verifierWithSkew(Duration.ZERO);
            var challenge = new StepUpChallenge(null, -Generators.integers(1, 600).next());

            assertThrows(ClientProtocolException.class, () -> verifier.verifyStoredSession(challenge, ACR, null));
        }
    }

    @Nested
    @DisplayName("unconstrained challenge and arguments")
    class Unconstrained {

        @Test
        @DisplayName("Should accept null stored values for a challenge without constraints")
        void shouldAcceptNullsWithoutConstraints() {
            var verifier = verifierWithSkew(Duration.ZERO);
            var challenge = new StepUpChallenge(null, null);

            assertDoesNotThrow(() -> verifier.verifyStoredSession(challenge, null, null));
        }

        @Test
        @DisplayName("Should accept a combined constraint when both stored values satisfy it")
        void shouldAcceptCombinedConstraint() {
            var verifier = verifierWithSkew(Duration.ZERO);
            var challenge = new StepUpChallenge(ACR, maxAge);

            assertDoesNotThrow(() -> verifier.verifyStoredSession(challenge, ACR, secondsAgo(maxAge)));
        }

        @Test
        @DisplayName("Should reject a null challenge")
        void shouldRejectNullChallenge() {
            var verifier = verifierWithSkew(Duration.ZERO);
            var authTime = secondsAgo(0);

            assertThrows(NullPointerException.class, () -> verifier.verifyStoredSession(null, ACR, authTime));
        }
    }
}
