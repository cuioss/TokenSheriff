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
import org.junit.jupiter.api.function.Executable;

import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Pins the entry points of {@link StepUpResultVerifier} that take the start of the step-up
 * ({@code CLIENT-12}): a {@code max_age} of {@code 0} is satisfied by an {@code auth_time} that is not older
 * than that start, less the clock-skew allowance, however late the result is verified; every other challenge
 * is verified as the two-argument {@code verify} verifies it; and the subject-bound form binds first
 * ({@code CLIENT-34}).
 */
@EnableGeneratorController
@DisplayName("StepUpResultVerifier: max_age=0 measured from the start of the step-up (CLIENT-12)")
class StepUpResultVerifierStepUpStartTest {

    private static final String ACR = "urn:mace:incommon:iap:silver";
    private static final String CLAIM_ACR = "acr";
    private static final String CLAIM_AUTH_TIME = "auth_time";
    private static final StepUpChallenge REAUTHENTICATE = new StepUpChallenge(null, 0);

    /** The refusal of an {@code auth_time} measured against the start of the step-up. */
    private static final String OLDER_THAN_THE_START = "auth_time is older than the start of the step-up";

    /** The refusal of an {@code auth_time} measured as an age. */
    private static final String OLDER_THAN_MAX_AGE = "auth_time is older than the required max_age";
    private static final String NO_AUTH_TIME = "carries no 'auth_time' claim";

    /** The second the step-up started in. */
    private long startSecond;
    private Instant startedAt;
    /** The instant the result is verified at: some seconds to minutes after the start. */
    private Instant completedAt;
    private String issuer;
    private String subject;
    private StepUpResultVerifier verifier;

    @BeforeEach
    void setUp() {
        startSecond = 1_700_000_000L + Generators.integers(0, 100_000_000).next();
        startedAt = Instant.ofEpochSecond(startSecond, Generators.integers(0, 999_999_999).next());
        completedAt = startedAt.plusSeconds(Generators.integers(2, 300).next());
        issuer = "https://" + Generators.letterStrings(5, 12).next() + ".example.com";
        subject = Generators.letterStrings(8, 24).next();
        verifier = verifierWithSkew(Duration.ZERO);
    }

    private StepUpResultVerifier verifierWithSkew(Duration skew) {
        return new StepUpResultVerifier(InstantSource.fixed(completedAt), skew);
    }

    private IdTokenContent idToken(@Nullable String acr, @Nullable String authTime) {
        return idToken(issuer, subject, acr, authTime);
    }

    private static IdTokenContent idToken(String tokenIssuer, String tokenSubject, @Nullable String acr,
            @Nullable String authTime) {
        TestTokenHolder holder = TestTokenGenerators.idTokens().next();
        holder.withClaim(ClaimName.ISSUER.getName(), ClaimValue.forPlainString(tokenIssuer));
        holder.withClaim(ClaimName.SUBJECT.getName(), ClaimValue.forPlainString(tokenSubject));
        if (acr == null) {
            holder.withoutClaim(CLAIM_ACR);
        } else {
            holder.withClaim(CLAIM_ACR, ClaimValue.forPlainString(acr));
        }
        if (authTime == null) {
            holder.withoutClaim(CLAIM_AUTH_TIME);
        } else {
            holder.withClaim(CLAIM_AUTH_TIME, ClaimValue.forPlainString(authTime));
        }
        return holder.asIdTokenContent();
    }

    private IdTokenContent authenticatedAt(long epochSecond) {
        return idToken(ACR, Long.toString(epochSecond));
    }

    /** Asserts that {@code call} is refused, and for {@code reason}: every refusal has the same type. */
    private static void assertRefusedFor(String reason, Executable call) {
        ClientProtocolException refusal = assertThrows(ClientProtocolException.class, call);
        assertTrue(refusal.getMessage().contains(reason), () -> "refused for another reason: " + refusal.getMessage());
    }

    @Nested
    @DisplayName("max_age = 0")
    class Reauthentication {

        @Test
        @DisplayName("Should accept an auth_time after the start, whatever its age at the verification")
        void shouldAcceptAuthTimeAfterTheStart() {
            var idToken = authenticatedAt(startSecond + 1);

            assertAll("a new authentication, at least a second old when it is verified",
                    () -> assertDoesNotThrow(() -> verifier.verify(REAUTHENTICATE, idToken, startedAt)),
                    () -> assertRefusedFor(OLDER_THAN_MAX_AGE, () -> verifier.verify(REAUTHENTICATE, idToken)));
        }

        @Test
        @DisplayName("Should accept an auth_time in the second the step-up started in, and refuse the second before")
        void shouldCompareByTheSecondOfTheStart() {
            var sameSecond = authenticatedAt(startSecond);
            var secondBefore = authenticatedAt(startSecond - 1);

            assertAll("auth_time is a whole second, so the fraction of the start is dropped",
                    () -> assertDoesNotThrow(() -> verifier.verify(REAUTHENTICATE, sameSecond, startedAt)),
                    () -> assertRefusedFor(OLDER_THAN_THE_START,
                            () -> verifier.verify(REAUTHENTICATE, secondBefore, startedAt)));
        }

        @Test
        @DisplayName("Should widen the start by the clock-skew allowance, and no further")
        void shouldWidenTheStartByTheSkewOnly() {
            int skew = Generators.integers(1, 600).next();
            var skewed = verifierWithSkew(Duration.ofSeconds(skew));
            var atTheAllowance = authenticatedAt(startSecond - skew);
            var pastTheAllowance = authenticatedAt(startSecond - skew - 1L);

            assertAll("the provider's clock may lag by the allowance",
                    () -> assertDoesNotThrow(() -> skewed.verify(REAUTHENTICATE, atTheAllowance, startedAt)),
                    () -> assertRefusedFor(OLDER_THAN_THE_START,
                            () -> skewed.verify(REAUTHENTICATE, pastTheAllowance, startedAt)),
                    () -> assertRefusedFor(OLDER_THAN_THE_START,
                            () -> verifier.verify(REAUTHENTICATE, atTheAllowance, startedAt)));
        }

        @Test
        @DisplayName("Should not overflow the earliest fresh second when the skew allowance is at its maximum")
        void shouldSaturateMaximumSkew() {
            var maximalSkew = verifierWithSkew(Duration.ofSeconds(Long.MAX_VALUE));
            var beforeTheEpoch = Instant.EPOCH.minusSeconds(Generators.integers(2, 100_000).next());
            var idToken = authenticatedAt(Long.MIN_VALUE);

            assertDoesNotThrow(() -> maximalSkew.verify(REAUTHENTICATE, idToken, beforeTheEpoch),
                    "the start less a maximal skew saturates instead of wrapping to a late second");
        }

        @Test
        @DisplayName("Should accept an auth_time ahead of the start and of the clock: staleness only is bounded")
        void shouldAcceptFutureDatedAuthTime() {
            var idToken = authenticatedAt(completedAt.getEpochSecond() + Generators.integers(1, 100_000).next());

            assertDoesNotThrow(() -> verifier.verify(REAUTHENTICATE, idToken, startedAt),
                    "as for an age, an auth_time ahead of the clock is not refused");
        }

        @Test
        @DisplayName("Should refuse an ID token without auth_time, or with one that is no number")
        void shouldRefuseAnUnreadableAuthTime() {
            var missing = idToken(ACR, null);
            var noNumber = idToken(ACR, "yesterday");

            assertAll("freshness cannot be verified",
                    () -> assertRefusedFor(NO_AUTH_TIME, () -> verifier.verify(REAUTHENTICATE, missing, startedAt)),
                    () -> assertThrows(ClientProtocolException.class,
                            () -> verifier.verify(REAUTHENTICATE, noNumber, startedAt)));
        }

        @Test
        @DisplayName("Should still require the acr of a challenge that also names max_age=0")
        void shouldStillRequireTheAcr() {
            var challenge = new StepUpChallenge(ACR, 0);
            var satisfied = authenticatedAt(startSecond + 1);
            var weakerAcr = idToken(ACR + "-weaker", Long.toString(startSecond + 1));
            var noAcr = idToken(null, Long.toString(startSecond + 1));

            assertAll("a fresh authentication of the wrong class is refused",
                    () -> assertDoesNotThrow(() -> verifier.verify(challenge, satisfied, startedAt)),
                    () -> assertThrows(ClientProtocolException.class,
                            () -> verifier.verify(challenge, weakerAcr, startedAt)),
                    () -> assertThrows(ClientProtocolException.class,
                            () -> verifier.verify(challenge, noAcr, startedAt)));
        }

        @Test
        @DisplayName("Should pass the acr_values through an override of the two-argument verify, without the max_age")
        void shouldApplyAnOverrideToTheAcrValues() {
            List<StepUpChallenge> seen = new ArrayList<>();
            var overriding = new StepUpResultVerifier(InstantSource.fixed(completedAt), Duration.ZERO) {
                @Override
                public void verify(StepUpChallenge challenge, IdTokenContent idToken) {
                    seen.add(challenge);
                    super.verify(challenge, idToken);
                }
            };
            var idToken = authenticatedAt(startSecond + 1);

            overriding.verify(new StepUpChallenge(ACR, 0), idToken, startedAt);

            assertEquals(List.of(new StepUpChallenge(ACR, null)), seen,
                    "the override sees the acr constraint; the max_age of 0 is measured against the start");
        }
    }

    @Nested
    @DisplayName("every other challenge")
    class UnchangedChallenges {

        @Test
        @DisplayName("Should measure a max_age above 0 as an age at the verification, not against the start")
        void shouldKeepTheAgeRuleForPositiveMaxAge() {
            long age = completedAt.getEpochSecond() - startSecond;
            var madeAtTheStart = authenticatedAt(startSecond);
            var exactlyThatOld = new StepUpChallenge(null, Math.toIntExact(age));
            var oneSecondLess = new StepUpChallenge(null, Math.toIntExact(age - 1));

            assertAll("an authentication made at the start, verified " + age + " seconds later",
                    () -> assertDoesNotThrow(() -> verifier.verify(exactlyThatOld, madeAtTheStart, startedAt)),
                    () -> assertRefusedFor(OLDER_THAN_MAX_AGE,
                            () -> verifier.verify(oneSecondLess, madeAtTheStart, startedAt)));
        }

        @Test
        @DisplayName("Should refuse a negative max_age, whatever the start")
        void shouldRefuseNegativeMaxAge() {
            var challenge = new StepUpChallenge(null, -Generators.integers(1, 600).next());
            var idToken = authenticatedAt(startSecond + 1);

            assertThrows(ClientProtocolException.class, () -> verifier.verify(challenge, idToken, startedAt));
        }

        @Test
        @DisplayName("Should check the acr alone for a challenge without max_age")
        void shouldVerifyAChallengeWithoutMaxAge() {
            var challenge = new StepUpChallenge(ACR, null);
            var oldAuthentication = authenticatedAt(startSecond - 86_400);
            var weakerAcr = idToken(ACR + "-weaker", Long.toString(startSecond + 1));

            assertAll("no freshness was asked for",
                    () -> assertDoesNotThrow(() -> verifier.verify(challenge, oldAuthentication, startedAt)),
                    () -> assertThrows(ClientProtocolException.class,
                            () -> verifier.verify(challenge, weakerAcr, startedAt)));
        }

        @Test
        @DisplayName("Should pass such a challenge to an override of the two-argument verify unchanged")
        void shouldDelegateUnchanged() {
            List<StepUpChallenge> seen = new ArrayList<>();
            var overriding = new StepUpResultVerifier(InstantSource.fixed(completedAt), Duration.ZERO) {
                @Override
                public void verify(StepUpChallenge challenge, IdTokenContent idToken) {
                    seen.add(challenge);
                    super.verify(challenge, idToken);
                }
            };
            var challenge = new StepUpChallenge(ACR, 3600);

            overriding.verify(challenge, authenticatedAt(startSecond), startedAt);

            assertEquals(List.of(challenge), seen);
        }
    }

    @Nested
    @DisplayName("subject-bound")
    class SubjectBound {

        @Test
        @DisplayName("Should accept a max_age=0 step-up of the session's own subject made after the start")
        void shouldAcceptTheSessionsOwnSubject() {
            var idToken = authenticatedAt(startSecond + 1);

            assertDoesNotThrow(() -> verifier.verify(REAUTHENTICATE, idToken, issuer, subject, startedAt));
        }

        @Test
        @DisplayName("Should refuse another subject or issuer before the freshness is looked at")
        void shouldBindBeforeTheChallenge() {
            var staleAndForeign = authenticatedAt(startSecond - 1);
            String otherSubject = subject + "-other";
            String otherIssuer = issuer + "/other";

            assertAll("the mismatch is reported, not the stale authentication",
                    () -> assertThrows(StepUpSubjectMismatchException.class,
                            () -> verifier.verify(REAUTHENTICATE, staleAndForeign, issuer, otherSubject, startedAt)),
                    () -> assertThrows(StepUpSubjectMismatchException.class,
                            () -> verifier.verify(REAUTHENTICATE, staleAndForeign, otherIssuer, subject, startedAt)));
        }

        @Test
        @DisplayName("Should refuse the session's own subject with an auth_time older than the start")
        void shouldRefuseAnOlderAuthTimeOfTheOwnSubject() {
            var idToken = authenticatedAt(startSecond - 1);

            assertRefusedFor(OLDER_THAN_THE_START,
                    () -> verifier.verify(REAUTHENTICATE, idToken, issuer, subject, startedAt));
        }

        @Test
        @DisplayName("Should go through an override of the subject-bound verify, with and without a max_age of 0")
        void shouldApplyAnOverrideOfTheSubjectBoundForm() {
            List<StepUpChallenge> seen = new ArrayList<>();
            var overriding = new StepUpResultVerifier(InstantSource.fixed(completedAt), Duration.ZERO) {
                @Override
                public void verify(StepUpChallenge challenge, IdTokenContent idToken, String expectedIssuer,
                        String expectedSubject) {
                    seen.add(challenge);
                    super.verify(challenge, idToken, expectedIssuer, expectedSubject);
                }
            };
            var anHour = new StepUpChallenge(ACR, 3600);
            var idToken = authenticatedAt(startSecond + 1);

            overriding.verify(new StepUpChallenge(ACR, 0), idToken, issuer, subject, startedAt);
            overriding.verify(anHour, idToken, issuer, subject, startedAt);

            assertEquals(List.of(new StepUpChallenge(ACR, null), anHour), seen,
                    "the override sees the acr constraint alone for a max_age of 0, and every other challenge whole");
        }
    }

    @Nested
    @DisplayName("a challenge without a constraint")
    class EmptyChallenge {

        private static final StepUpChallenge EMPTY = new StepUpChallenge(null, null);
        private static final String NO_CONSTRAINT = "names neither 'acr_values' nor 'max_age'";

        @Test
        @DisplayName("Should refuse it on every form a caller can hand it to")
        void shouldRefuseAnEmptyChallengeOnEveryForm() {
            var idToken = authenticatedAt(startSecond + 1);

            assertAll("nothing would be checked, so nothing is verified",
                    () -> assertRefusedFor(NO_CONSTRAINT, () -> verifier.verify(EMPTY, idToken)),
                    () -> assertRefusedFor(NO_CONSTRAINT, () -> verifier.verify(EMPTY, idToken, issuer, subject)),
                    () -> assertRefusedFor(NO_CONSTRAINT, () -> verifier.verify(EMPTY, idToken, startedAt)),
                    () -> assertRefusedFor(NO_CONSTRAINT,
                            () -> verifier.verify(EMPTY, idToken, issuer, subject, startedAt)),
                    () -> assertRefusedFor(NO_CONSTRAINT,
                            () -> verifier.verifyStoredSession(EMPTY, ACR, startedAt)));
        }

        @Test
        @DisplayName("Should still verify max_age=0 alone through overrides of the forms without a start")
        void shouldStillVerifyMaxAgeZeroAloneThroughOverrides() {
            List<StepUpChallenge> seen = new ArrayList<>();
            var overriding = new StepUpResultVerifier(InstantSource.fixed(completedAt), Duration.ZERO) {
                @Override
                public void verify(StepUpChallenge challenge, IdTokenContent idToken) {
                    seen.add(challenge);
                    super.verify(challenge, idToken);
                }

                @Override
                public void verify(StepUpChallenge challenge, IdTokenContent idToken, String expectedIssuer,
                        String expectedSubject) {
                    seen.add(challenge);
                    super.verify(challenge, idToken, expectedIssuer, expectedSubject);
                }
            };
            var fresh = authenticatedAt(startSecond + 1);
            var stale = authenticatedAt(startSecond - 1);

            overriding.verify(REAUTHENTICATE, fresh, startedAt);
            overriding.verify(REAUTHENTICATE, fresh, issuer, subject, startedAt);

            assertAll("the challenge the verifier emptied itself passes the forms that refuse a caller's",
                    () -> assertEquals(List.of(EMPTY, EMPTY, EMPTY), seen,
                            "the two-argument form once, then the subject-bound form and the two-argument form"),
                    () -> assertRefusedFor(OLDER_THAN_THE_START,
                            () -> overriding.verify(REAUTHENTICATE, stale, startedAt)),
                    () -> assertRefusedFor(OLDER_THAN_THE_START,
                            () -> overriding.verify(REAUTHENTICATE, stale, issuer, subject, startedAt)),
                    () -> assertRefusedFor(NO_CONSTRAINT, () -> overriding.verify(EMPTY, fresh)));
        }

        @Test
        @DisplayName("Should refuse the verifier's own instance on the forms that take the start")
        void shouldRefuseTheOwnInstanceOnTheFormsWithAStart() {
            List<StepUpChallenge> seen = new ArrayList<>();
            var keeping = new StepUpResultVerifier(InstantSource.fixed(completedAt), Duration.ZERO) {
                @Override
                public void verify(StepUpChallenge challenge, IdTokenContent idToken) {
                    seen.add(challenge);
                    super.verify(challenge, idToken);
                }
            };
            keeping.verify(REAUTHENTICATE, authenticatedAt(startSecond + 1), startedAt);
            StepUpChallenge kept = seen.getFirst();
            var stale = authenticatedAt(startSecond - 1);

            assertAll("an override can keep the instance, and with it no auth_time would be checked",
                    () -> assertRefusedFor(NO_CONSTRAINT, () -> verifier.verify(kept, stale, startedAt)),
                    () -> assertRefusedFor(NO_CONSTRAINT,
                            () -> verifier.verify(kept, stale, issuer, subject, startedAt)),
                    () -> assertDoesNotThrow(() -> verifier.verify(kept, stale),
                            "control: it is the instance that the forms without a start accept"));
        }

        @Test
        @DisplayName("Should refuse max_age=0 alone when an override passes on a challenge it rebuilt")
        void shouldRefuseMaxAgeZeroAloneThroughAnOverrideThatRebuildsTheChallenge() {
            var rebuilding = new StepUpResultVerifier(InstantSource.fixed(completedAt), Duration.ZERO) {
                @Override
                public void verify(StepUpChallenge challenge, IdTokenContent idToken) {
                    super.verify(new StepUpChallenge(challenge.acrValues(), challenge.maxAge()), idToken);
                }
            };
            var fresh = authenticatedAt(startSecond + 1);

            assertAll("the copy is equal to the verifier's own instance, but it is not that instance",
                    () -> assertRefusedFor(NO_CONSTRAINT, () -> rebuilding.verify(REAUTHENTICATE, fresh, startedAt)),
                    () -> assertRefusedFor(NO_CONSTRAINT,
                            () -> rebuilding.verify(REAUTHENTICATE, fresh, issuer, subject, startedAt)),
                    () -> assertDoesNotThrow(
                            () -> rebuilding.verify(new StepUpChallenge(ACR, 0), fresh, startedAt),
                            "control: with acr_values the rebuilt challenge names a constraint and is verified"));
        }
    }

    @Nested
    @DisplayName("arguments")
    class Arguments {

        @Test
        @DisplayName("Should reject absent arguments on both entry points")
        void shouldRejectAbsentArguments() {
            var idToken = authenticatedAt(startSecond + 1);

            assertAll("null arguments",
                    () -> assertThrows(NullPointerException.class, () -> verifier.verify(null, idToken, startedAt)),
                    () -> assertThrows(NullPointerException.class,
                            () -> verifier.verify(REAUTHENTICATE, null, startedAt)),
                    () -> assertThrows(NullPointerException.class,
                            () -> verifier.verify(REAUTHENTICATE, idToken, (Instant) null)),
                    () -> assertThrows(NullPointerException.class,
                            () -> verifier.verify(null, idToken, issuer, subject, startedAt)),
                    () -> assertThrows(NullPointerException.class,
                            () -> verifier.verify(REAUTHENTICATE, null, issuer, subject, startedAt)),
                    () -> assertThrows(NullPointerException.class,
                            () -> verifier.verify(REAUTHENTICATE, idToken, null, subject, startedAt)),
                    () -> assertThrows(NullPointerException.class,
                            () -> verifier.verify(REAUTHENTICATE, idToken, issuer, null, startedAt)),
                    () -> assertThrows(NullPointerException.class,
                            () -> verifier.verify(REAUTHENTICATE, idToken, issuer, subject, null)));
        }
    }
}
