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
import de.cuioss.sheriff.token.validation.domain.claim.ClaimName;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimValue;
import de.cuioss.sheriff.token.validation.domain.token.IdTokenContent;
import de.cuioss.sheriff.token.validation.test.TestTokenHolder;
import de.cuioss.sheriff.token.validation.test.generator.TestTokenGenerators;
import de.cuioss.test.generator.Generators;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Pins the subject-bound entry point
 * {@link StepUpResultVerifier#verify(StepUpChallenge, IdTokenContent, String, String)} ({@code CLIENT-34}):
 * the ID token's {@code iss} and {@code sub} must match the session's expected values before the
 * {@code acr} / {@code auth_time} rules are applied, a mismatch is a caller-safe
 * {@link StepUpSubjectMismatchException}, and the two-argument {@code verify} — including any override of
 * it — still runs once the binding holds.
 */
@EnableGeneratorController
@DisplayName("StepUpResultVerifier: subject-bound step-up verification (CLIENT-34)")
class StepUpResultVerifierSubjectBindingTest {

    private static final String ACR = "urn:mace:incommon:iap:silver";
    private static final String CLAIM_ACR = "acr";
    private static final String CLAIM_AUTH_TIME = "auth_time";

    private Instant now;
    private int maxAge;
    private String issuer;
    private String subject;
    private StepUpResultVerifier verifier;

    @BeforeEach
    void setUp() {
        now = Instant.ofEpochSecond(1_700_000_000L + Generators.integers(0, 100_000_000).next());
        maxAge = Generators.integers(60, 3600).next();
        issuer = "https://" + Generators.letterStrings(5, 12).next() + ".example.com/realms/"
                + Generators.letterStrings(3, 8).next();
        subject = Generators.letterStrings(8, 24).next();
        verifier = new StepUpResultVerifier(InstantSource.fixed(now), Duration.ZERO);
    }

    private IdTokenContent idToken(@Nullable String tokenIssuer, @Nullable String tokenSubject, long ageSeconds) {
        TestTokenHolder holder = TestTokenGenerators.idTokens().next();
        if (tokenIssuer == null) {
            holder.withoutClaim(ClaimName.ISSUER.getName());
        } else {
            holder.withClaim(ClaimName.ISSUER.getName(), ClaimValue.forPlainString(tokenIssuer));
        }
        if (tokenSubject == null) {
            holder.withoutClaim(ClaimName.SUBJECT.getName());
        } else {
            holder.withClaim(ClaimName.SUBJECT.getName(), ClaimValue.forPlainString(tokenSubject));
        }
        holder.withClaim(CLAIM_ACR, ClaimValue.forPlainString(ACR));
        holder.withClaim(CLAIM_AUTH_TIME, ClaimValue.forPlainString(Long.toString(now.getEpochSecond() - ageSeconds)));
        return holder.asIdTokenContent();
    }

    private IdTokenContent boundToken() {
        return idToken(issuer, subject, 0);
    }

    /**
     * Flips one character so the value keeps its length but differs in exactly one byte.
     */
    private static String differingInOneByte(String value) {
        char[] chars = value.toCharArray();
        int index = chars.length - 1;
        chars[index] = chars[index] == 'a' ? 'b' : 'a';
        return new String(chars);
    }

    private static void assertCallerSafe(StepUpSubjectMismatchException e, String... secrets) {
        String message = e.getMessage();
        for (String secret : secrets) {
            assertFalse(message.contains(secret), "the mismatch message must carry no claim value");
        }
    }

    @Nested
    @DisplayName("matching binding")
    class MatchingBinding {

        @Test
        @DisplayName("Should accept a token whose iss and sub match and that satisfies the challenge")
        void shouldAcceptMatchingIssuerAndSubject() {
            var challenge = new StepUpChallenge(ACR, maxAge);
            var idToken = boundToken();

            assertDoesNotThrow(() -> verifier.verify(challenge, idToken, issuer, subject));
        }

        @Test
        @DisplayName("Should still apply the acr rule once the binding holds")
        void shouldApplyAcrRuleAfterBinding() {
            var challenge = new StepUpChallenge("urn:mace:incommon:iap:gold", null);
            var idToken = boundToken();

            var thrown = assertThrows(ClientProtocolException.class,
                    () -> verifier.verify(challenge, idToken, issuer, subject),
                    "a matching subject does not substitute for an unsatisfied acr");
            assertFalse(thrown instanceof StepUpSubjectMismatchException,
                    "an unsatisfied acr is not a subject mismatch");
        }

        @Test
        @DisplayName("Should still apply the auth_time rule once the binding holds")
        void shouldApplyAuthTimeRuleAfterBinding() {
            var challenge = new StepUpChallenge(null, maxAge);
            var idToken = idToken(issuer, subject, maxAge + 1L);

            var thrown = assertThrows(ClientProtocolException.class,
                    () -> verifier.verify(challenge, idToken, issuer, subject),
                    "a matching subject does not substitute for a fresh authentication");
            assertFalse(thrown instanceof StepUpSubjectMismatchException,
                    "a stale auth_time is not a subject mismatch");
        }
    }

    @Nested
    @DisplayName("mismatched binding")
    class MismatchedBinding {

        @Test
        @DisplayName("Should reject a token issued by a different issuer")
        void shouldRejectMismatchedIssuer() {
            var challenge = new StepUpChallenge(ACR, maxAge);
            String otherIssuer = issuer + "-other";
            var idToken = idToken(otherIssuer, subject, 0);

            var thrown = assertThrows(StepUpSubjectMismatchException.class,
                    () -> verifier.verify(challenge, idToken, issuer, subject));
            assertCallerSafe(thrown, issuer, otherIssuer, subject);
        }

        @Test
        @DisplayName("Should reject a token naming a different subject")
        void shouldRejectMismatchedSubject() {
            var challenge = new StepUpChallenge(ACR, maxAge);
            String otherSubject = Generators.letterStrings(8, 24).next() + "-other";
            var idToken = idToken(issuer, otherSubject, 0);

            var thrown = assertThrows(StepUpSubjectMismatchException.class,
                    () -> verifier.verify(challenge, idToken, issuer, subject));
            assertCallerSafe(thrown, issuer, subject, otherSubject);
        }

        @Test
        @DisplayName("Should reject a token without a sub claim")
        void shouldRejectAbsentSubject() {
            var challenge = new StepUpChallenge(ACR, maxAge);
            var idToken = idToken(issuer, null, 0);

            var thrown = assertThrows(StepUpSubjectMismatchException.class,
                    () -> verifier.verify(challenge, idToken, issuer, subject),
                    "an absent sub never matches");
            assertCallerSafe(thrown, issuer, subject);
        }

        @Test
        @DisplayName("Should reject a token without an iss claim")
        void shouldRejectAbsentIssuer() {
            var challenge = new StepUpChallenge(ACR, maxAge);
            var idToken = idToken(null, subject, 0);

            var thrown = assertThrows(StepUpSubjectMismatchException.class,
                    () -> verifier.verify(challenge, idToken, issuer, subject),
                    "an absent iss never matches");
            assertCallerSafe(thrown, issuer, subject);
        }

        @Test
        @DisplayName("Should reject a same-length subject differing in one byte")
        void shouldRejectSubjectDifferingInOneByte() {
            var challenge = new StepUpChallenge(ACR, maxAge);
            String nearSubject = differingInOneByte(subject);
            var idToken = idToken(issuer, nearSubject, 0);

            var thrown = assertThrows(StepUpSubjectMismatchException.class,
                    () -> verifier.verify(challenge, idToken, issuer, subject));
            assertCallerSafe(thrown, subject, nearSubject);
        }

        @ParameterizedTest
        @EnumSource(NearMiss.class)
        @DisplayName("Should reject a subject that differs in the case of one letter or by a trailing space")
        void shouldRejectNearMissOfSubject(NearMiss nearMiss) {
            var challenge = new StepUpChallenge(ACR, maxAge);
            String nearSubject = nearMiss.of(subject);
            var idToken = idToken(issuer, nearSubject, 0);

            var thrown = assertThrows(StepUpSubjectMismatchException.class,
                    () -> verifier.verify(challenge, idToken, issuer, subject));

            assertCallerSafe(thrown, subject, nearSubject);
        }

        @Test
        @DisplayName("Should raise the mismatch before the acr / auth_time rules are evaluated")
        void shouldRejectMismatchBeforeChallengeRules() {
            var unsatisfiable = new StepUpChallenge("urn:mace:incommon:iap:gold", maxAge);
            var idToken = idToken(issuer, subject + "-other", maxAge + 1L);

            assertThrows(StepUpSubjectMismatchException.class,
                    () -> verifier.verify(unsatisfiable, idToken, issuer, subject),
                    "the binding is checked first, so a foreign token is reported as a mismatch");
        }

        @Test
        @DisplayName("Should be catchable as a ClientProtocolException")
        void shouldBeAClientProtocolException() {
            var challenge = new StepUpChallenge(ACR, maxAge);
            var idToken = idToken(issuer, subject + "-other", 0);

            var thrown = assertThrows(ClientProtocolException.class,
                    () -> verifier.verify(challenge, idToken, issuer, subject));
            assertInstanceOf(StepUpSubjectMismatchException.class, thrown);
        }
    }

    @Nested
    @DisplayName("null arguments")
    class NullArguments {

        @Test
        @DisplayName("Should reject a null challenge")
        void shouldRejectNullChallenge() {
            var idToken = boundToken();

            assertThrows(NullPointerException.class, () -> verifier.verify(null, idToken, issuer, subject));
        }

        @Test
        @DisplayName("Should reject a null ID token")
        void shouldRejectNullIdToken() {
            var challenge = new StepUpChallenge(ACR, maxAge);

            assertThrows(NullPointerException.class, () -> verifier.verify(challenge, null, issuer, subject));
        }

        @Test
        @DisplayName("Should reject a null expected issuer")
        void shouldRejectNullExpectedIssuer() {
            var challenge = new StepUpChallenge(ACR, maxAge);
            var idToken = boundToken();

            assertThrows(NullPointerException.class, () -> verifier.verify(challenge, idToken, null, subject));
        }

        @Test
        @DisplayName("Should reject a null expected subject")
        void shouldRejectNullExpectedSubject() {
            var challenge = new StepUpChallenge(ACR, maxAge);
            var idToken = boundToken();

            assertThrows(NullPointerException.class, () -> verifier.verify(challenge, idToken, issuer, null));
        }
    }

    @Nested
    @DisplayName("delegation")
    class Delegation {

        @Test
        @DisplayName("Should invoke an override of the two-argument verify from the subject-bound path")
        void shouldInvokeOverriddenTwoArgumentVerify() {
            var invocations = new AtomicInteger();
            var overriding = new StepUpResultVerifier(InstantSource.fixed(now), Duration.ZERO) {
                @Override
                public void verify(StepUpChallenge challenge, IdTokenContent idToken) {
                    invocations.incrementAndGet();
                    super.verify(challenge, idToken);
                }
            };
            var challenge = new StepUpChallenge(ACR, maxAge);
            var idToken = boundToken();

            overriding.verify(challenge, idToken, issuer, subject);

            assertEquals(1, invocations.get(), "the subject-bound path delegates to the overridable method");
        }

        @Test
        @DisplayName("Should not invoke the two-argument verify when the binding fails")
        void shouldNotDelegateOnMismatch() {
            var invocations = new AtomicInteger();
            var overriding = new StepUpResultVerifier(InstantSource.fixed(now), Duration.ZERO) {
                @Override
                public void verify(StepUpChallenge challenge, IdTokenContent idToken) {
                    invocations.incrementAndGet();
                    super.verify(challenge, idToken);
                }
            };
            var challenge = new StepUpChallenge(ACR, maxAge);
            var idToken = idToken(issuer, subject + "-other", 0);

            assertThrows(StepUpSubjectMismatchException.class,
                    () -> overriding.verify(challenge, idToken, issuer, subject));
            assertEquals(0, invocations.get(), "a mismatched token never reaches the challenge rules");
        }
    }
}
