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
package de.cuioss.sheriff.token.session;

import de.cuioss.sheriff.token.client.flow.StepUpChallengeParser.StepUpChallenge;
import de.cuioss.sheriff.token.client.flow.StepUpResultVerifier;
import de.cuioss.sheriff.token.commons.error.ClientProtocolException;
import de.cuioss.sheriff.token.session.SessionStepUp.Exchange;
import de.cuioss.sheriff.token.session.SessionStepUp.Initiation;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

import java.time.Duration;
import java.time.Instant;

import static de.cuioss.sheriff.token.session.CookieSeamFixture.*;
import static de.cuioss.sheriff.token.session.StepUpFixture.PENDING_ACTION;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Pins what a step-up with {@code max_age=0} measures ({@code SESSION-8}, {@code CLIENT-12}): the
 * authentication is fresh when its {@code auth_time} is not older than the start of the step-up, within the
 * verifier's clock skew, however many seconds pass until the callback; a {@code max_age} above 0 is still an
 * age at completion.
 */
@DisplayName("SessionStepUp: a max_age of 0 is measured from the start of the step-up")
class SessionStepUpReauthenticationTest {

    /** A challenge that asks for a new authentication and names no {@code acr_values}. */
    private static final StepUpChallenge REAUTHENTICATE = new StepUpChallenge(null, 0);

    /** The refusal of an {@code auth_time} measured against the start of the step-up. */
    private static final String OLDER_THAN_THE_START = "auth_time is older than the start of the step-up";

    /** The refusal of an {@code auth_time} measured as an age. */
    private static final String OLDER_THAN_MAX_AGE = "auth_time is older than the required max_age";

    private final StepUpFixture fixture = new StepUpFixture();
    private final CookieSeamFixture seam = fixture.seam;

    /** Begins a step-up for {@code challenge} at the fixture's current instant and answers its {@code state}. */
    private String begin(SessionStepUp stepUp, String cookie, StepUpChallenge challenge) {
        StepUpStart start = stepUp.begin(cookie, challenge, PENDING_ACTION);
        assertEquals(StepUpStart.Kind.REDIRECT, start.kind(), "the login is a minute old and owes a step-up");
        return fixture.initiation.lastState();
    }

    /** The exchange of a step-up of the session's own user whose ID token states {@code members}. */
    private Exchange exchangeStating(String members) {
        return fixture.exchange(fixture.grant(ISS, SUB, members));
    }

    /** Asserts that {@code call} is refused, and for {@code reason}: every refusal has the same type. */
    private static void assertRefusedFor(String reason, Executable call) {
        ClientProtocolException refusal = assertThrows(ClientProtocolException.class, call);
        assertTrue(refusal.getMessage().contains(reason), () -> "refused for another reason: " + refusal.getMessage());
    }

    private static String authTime(Instant authTime) {
        return "\"auth_time\":" + authTime.getEpochSecond();
    }

    private Instant storedAuthTime(String cookie) {
        return seam.cookieBinding.resolve(cookie).orElseThrow(() -> new AssertionError("no live session"))
                .sessionRecord().authTime();
    }

    @Test
    @DisplayName("Should complete a max_age=0 step-up some seconds after its auth_time")
    void shouldCompleteSomeSecondsAfterAuthTime() {
        String cookie = seam.login();
        String state = begin(fixture.stepUp, cookie, REAUTHENTICATE);
        seam.clock.advance(Duration.ofSeconds(12));
        Instant authenticatedAt = seam.clock.instant();
        seam.clock.advance(Duration.ofSeconds(8));
        Exchange exchange = exchangeStating(authTime(authenticatedAt));

        StepUpCompletion completion = fixture.stepUp.complete(cookie, state, exchange);

        assertAll("an authentication made after the step-up began is fresh, eight seconds old or not",
                () -> assertEquals(StepUpCompletion.Kind.COMPLETED, completion.kind()),
                () -> assertEquals(authenticatedAt, completion.verified().authTime()),
                () -> assertEquals(authenticatedAt, storedAuthTime(cookieHeader(completion.setCookieHeaders()))));
    }

    @Test
    @DisplayName("Should accept an auth_time in the second the step-up began in")
    void shouldAcceptAuthTimeOfTheStartSecond() {
        String cookie = seam.login();
        seam.clock.advance(Duration.ofMillis(900));
        String state = begin(fixture.stepUp, cookie, REAUTHENTICATE);
        seam.clock.advance(Duration.ofSeconds(30));
        Exchange exchange = exchangeStating(authTime(T0));

        StepUpCompletion completion = fixture.stepUp.complete(cookie, state, exchange);

        assertEquals(StepUpCompletion.Kind.COMPLETED, completion.kind(),
                "auth_time is a whole second, so the start is compared by its second");
    }

    @Test
    @DisplayName("Should refuse an auth_time older than the start of a max_age=0 step-up and write nothing")
    void shouldRefuseAuthTimeOlderThanTheStart() {
        String cookie = seam.login();
        String state = begin(fixture.stepUp, cookie, REAUTHENTICATE);
        seam.clock.advance(Duration.ofSeconds(20));
        Exchange exchange = exchangeStating(authTime(T0.minusSeconds(1)));

        assertRefusedFor(OLDER_THAN_THE_START, () -> fixture.stepUp.complete(cookie, state, exchange));

        assertAll("nothing written, and the transaction is used up",
                () -> assertEquals(loginRecord(), seam.cookieBinding.resolve(cookie).orElseThrow().sessionRecord()),
                () -> assertEquals(StepUpCompletion.Kind.UNKNOWN_TRANSACTION,
                        fixture.stepUp.complete(cookie, state, exchange).kind()),
                () -> assertEquals(1, fixture.exchanges.get(), "the second callback redeems nothing"));
    }

    @Test
    @DisplayName("Should accept an auth_time before the start by the verifier's clock skew, and no further")
    void shouldWidenTheStartByTheClockSkewOnly() {
        SessionStepUp skewed = new SessionStepUp(seam.cookieBinding, ISS, fixture.initiation,
                new StepUpResultVerifier(seam.clock, Duration.ofSeconds(5)), SessionStepUpLimits.defaults(),
                seam.clock);
        String cookie = seam.login();
        String refusedState = begin(skewed, cookie, REAUTHENTICATE);
        String acceptedState = begin(skewed, cookie, REAUTHENTICATE);
        seam.clock.advance(Duration.ofSeconds(20));
        Exchange sixSecondsBefore = fixture.exchange(
                fixture.grantFor(refusedState, ISS, SUB, authTime(T0.minusSeconds(6))));
        Exchange fiveSecondsBefore = fixture.exchange(
                fixture.grantFor(acceptedState, ISS, SUB, authTime(T0.minusSeconds(5))));

        assertRefusedFor(OLDER_THAN_THE_START, () -> skewed.complete(cookie, refusedState, sixSecondsBefore));
        StepUpCompletion completion = skewed.complete(cookie, acceptedState, fiveSecondsBefore);

        assertEquals(StepUpCompletion.Kind.COMPLETED, completion.kind(),
                "the identity provider's clock may lag by the allowed skew");
    }

    @Test
    @DisplayName("Should still measure a max_age above 0 as an age at completion")
    void shouldKeepTheAgeRuleForPositiveMaxAge() {
        StepUpChallenge tenSeconds = new StepUpChallenge(null, 10);
        String cookie = seam.login();
        String refusedState = begin(fixture.stepUp, cookie, tenSeconds);
        String acceptedState = begin(fixture.stepUp, cookie, tenSeconds);
        seam.clock.advance(Duration.ofSeconds(20));
        Exchange nineteenSecondsOld = fixture.exchange(
                fixture.grantFor(refusedState, ISS, SUB, authTime(T0.plusSeconds(1))));
        Exchange tenSecondsOld = fixture.exchange(
                fixture.grantFor(acceptedState, ISS, SUB, authTime(T0.plusSeconds(10))));

        assertRefusedFor(OLDER_THAN_MAX_AGE, () -> fixture.stepUp.complete(cookie, refusedState, nineteenSecondsOld));
        StepUpCompletion completion = fixture.stepUp.complete(cookie, acceptedState, tenSecondsOld);

        assertEquals(StepUpCompletion.Kind.COMPLETED, completion.kind(), "exactly max_age old at completion");
    }

    @Test
    @DisplayName("Should still require the acr of a challenge that also names max_age=0")
    void shouldStillRequireTheAcr() {
        String cookie = seam.login();
        String state = begin(fixture.stepUp, cookie, new StepUpChallenge("acr-high", 0));
        seam.clock.advance(Duration.ofSeconds(20));
        Exchange exchange = exchangeStating("\"acr\":\"acr-login\"," + authTime(T0.plusSeconds(10)));

        assertRefusedFor("'acr' does not satisfy the challenge", () -> fixture.stepUp.complete(cookie, state, exchange));
    }

    @Test
    @DisplayName("Should refuse a max_age=0 step-up whose ID token states no auth_time")
    void shouldRefuseAMissingAuthTime() {
        String cookie = seam.login();
        String state = begin(fixture.stepUp, cookie, REAUTHENTICATE);
        Exchange exchange = exchangeStating("\"acr\":\"acr-high\"");

        assertRefusedFor("carries no 'auth_time' claim", () -> fixture.stepUp.complete(cookie, state, exchange));
    }

    @Test
    @DisplayName("Should measure from the instant read before the authorization request was built")
    void shouldReadTheStartBeforeTheRequestIsBuilt() {
        Initiation pushed = challenge -> {
            var request = fixture.initiation.initiate(challenge);
            seam.clock.advance(Duration.ofSeconds(10));
            return request;
        };
        SessionStepUp stepUp = new SessionStepUp(seam.cookieBinding, ISS, pushed,
                new StepUpResultVerifier(seam.clock, Duration.ZERO), SessionStepUpLimits.defaults(), seam.clock);
        String cookie = seam.login();
        String state = begin(stepUp, cookie, REAUTHENTICATE);
        Exchange exchange = exchangeStating(authTime(T0.plusSeconds(3)));

        StepUpCompletion completion = stepUp.complete(cookie, state, exchange);

        assertEquals(StepUpCompletion.Kind.COMPLETED, completion.kind(),
                "a pushed request takes its time; the step-up started when it was asked for");
    }
}
