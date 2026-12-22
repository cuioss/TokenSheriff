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
import de.cuioss.sheriff.token.client.flow.StepUpSubjectMismatchException;
import de.cuioss.sheriff.token.client.lifecycle.StoredToken;
import de.cuioss.sheriff.token.client.logout.LogoutSessionSelector;
import de.cuioss.sheriff.token.commons.error.ClientProtocolException;
import de.cuioss.sheriff.token.session.SessionStepUp.Grant;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static de.cuioss.sheriff.token.session.CookieSeamFixture.*;
import static de.cuioss.sheriff.token.session.StepUpFixture.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Pins step-up into the same session ({@code SESSION-8}): a step-up of the session's own user is merged into
 * the live session and re-issues its cookie; a result for another subject or issuer, and one that does not
 * satisfy the challenge, is refused with nothing written; a transaction is single-use and expires; and a
 * session that was logged out during the step-up is not brought back.
 */
@EnableTestLogger
@DisplayName("SessionStepUp")
class SessionStepUpTest {

    private final StepUpFixture fixture = new StepUpFixture();
    private final CookieSeamFixture seam = fixture.seam;
    private final SessionStepUp stepUp = fixture.stepUp;

    private ResolvedSession resolved(String cookie) {
        return seam.cookieBinding.resolve(cookie).orElseThrow(() -> new AssertionError("no live session"));
    }

    private void assertSessionUntouched(String cookie) {
        ResolvedSession session = resolved(cookie);
        assertAll("the session is as the login left it",
                () -> assertEquals(loginRecord(), session.sessionRecord()),
                () -> assertEquals("at-login", seam.cookieBinding.tokens(session).orElseThrow().accessToken()),
                () -> assertEquals(1, seam.tokenStore.heldCount()));
    }

    @Nested
    @DisplayName("Same subject")
    class SameSubject {

        @Test
        @DisplayName("Should redirect for a challenge the session does not satisfy")
        void shouldRedirectWhenNotSatisfied() {
            String cookie = seam.login();

            StepUpStart start = stepUp.begin(cookie, CHALLENGE, PENDING_ACTION);

            assertAll("redirect",
                    () -> assertEquals(StepUpStart.Kind.REDIRECT, start.kind()),
                    () -> assertEquals(ISS + "/authorize?state=" + fixture.initiation.lastState(),
                            start.authorizationUrl()),
                    () -> assertNull(start.verified()),
                    () -> assertEquals(List.of(CHALLENGE), fixture.initiation.challenges),
                    () -> assertSessionUntouched(cookie));
        }

        @Test
        @DisplayName("Should merge the step-up into the session, re-issue its cookie and hand the action back")
        void shouldMergeIntoTheSameSession() {
            String cookie = seam.login();
            ResolvedSession before = resolved(cookie);
            String state = fixture.begin(cookie);
            Grant grant = fixture.elevatedGrant();

            StepUpCompletion completion = stepUp.complete(cookie, state, fixture.exchange(grant));

            String newCookie = cookieHeader(completion.setCookieHeaders());
            ResolvedSession after = resolved(newCookie);
            SessionRecord expected = SessionRecord.builder().iss(ISS).sub(SUB).sid("sid-login").acr("acr-high")
                    .amr(List.of("pwd", "otp")).authTime(T0).groups(List.of("g-step-up")).build();
            assertAll("merged",
                    () -> assertEquals(StepUpCompletion.Kind.COMPLETED, completion.kind()),
                    () -> assertEquals(new VerifiedStepUp(PENDING_ACTION, "acr-high", List.of("pwd", "otp"), T0),
                            completion.verified()),
                    () -> assertEquals(expected, after.sessionRecord()),
                    () -> assertEquals(before.sessionReference(), after.sessionReference(), "the same session"),
                    () -> assertEquals(before.absoluteDeadline(), after.absoluteDeadline()),
                    () -> assertTrue(seam.cookieBinding.resolve(cookie).isEmpty(), "the previous cookie is retired"),
                    () -> assertEquals(Optional.of(grant.tokens()), seam.cookieBinding.tokens(after)),
                    () -> assertEquals(1, seam.tokenStore.heldCount(), "one session, one bundle"),
                    () -> assertEquals(List.of(), seam.causes(), "no session ended"),
                    () -> assertEquals(1, fixture.exchanges.get()));
        }

        @Test
        @DisplayName("Should hand the exchange the flow context the step-up was started with")
        void shouldExchangeOnTheStartedContext() {
            String cookie = seam.login();
            String state = fixture.begin(cookie);
            List<Object> seen = new ArrayList<>();

            stepUp.complete(cookie, state, context -> {
                seen.add(context);
                return fixture.elevatedGrant();
            });

            assertEquals(List.of(fixture.initiation.contexts.getFirst()), seen);
        }

        @Test
        @DisplayName("Should clear acr, amr and auth_time the step-up's ID token omits, and keep its sid")
        void shouldTakeTheNewAuthenticationAsOneSet() {
            String cookie = seam.login();
            StepUpChallenge acrOnly = new StepUpChallenge("acr-high", null);
            stepUp.begin(cookie, acrOnly, PENDING_ACTION);
            Grant grant = fixture.grant(ISS, SUB, "\"acr\":\"acr-high\",\"sid\":\"sid-step-up\"");

            StepUpCompletion completion = stepUp.complete(cookie, fixture.initiation.lastState(),
                    fixture.exchange(grant));

            SessionRecord after = resolved(cookieHeader(completion.setCookieHeaders())).sessionRecord();
            assertAll("one set",
                    () -> assertEquals("acr-high", after.acr()),
                    () -> assertEquals(List.of(), after.amr(), "the login's amr does not describe the step-up"),
                    () -> assertNull(after.authTime(), "nor does its auth_time"),
                    () -> assertEquals("sid-step-up", after.sid()),
                    () -> assertEquals(List.of(), after.groups()),
                    () -> assertEquals(new VerifiedStepUp(PENDING_ACTION, "acr-high", List.of(), null),
                            completion.verified()));
        }

        @Test
        @DisplayName("Should answer at once, without a redirect, when the session already satisfies the challenge")
        void shouldAnswerSatisfiedWithoutRedirect() {
            String cookie = seam.login();
            StepUpChallenge satisfied = new StepUpChallenge("acr-other acr-login", 120);

            StepUpStart start = stepUp.begin(cookie, satisfied, PENDING_ACTION);

            assertAll("already satisfied",
                    () -> assertEquals(StepUpStart.Kind.SATISFIED, start.kind()),
                    () -> assertEquals(new VerifiedStepUp(PENDING_ACTION, "acr-login", List.of("pwd"),
                            T0.minusSeconds(60)), start.verified()),
                    () -> assertNull(start.authorizationUrl()),
                    () -> assertEquals(List.of(), fixture.initiation.challenges, "no request was started"),
                    () -> assertSessionUntouched(cookie));
        }

        @Test
        @DisplayName("Should redirect once the session's authentication is older than the challenge's max_age")
        void shouldRedirectForStaleAuthentication() {
            String cookie = seam.login();
            StepUpChallenge fresh = new StepUpChallenge("acr-login", 120);
            seam.clock.advance(Duration.ofSeconds(61));

            StepUpStart start = stepUp.begin(cookie, fresh, PENDING_ACTION);

            assertEquals(StepUpStart.Kind.REDIRECT, start.kind(), "auth_time is 121 s old, max_age is 120 s");
        }
    }

    @Nested
    @DisplayName("Refused results")
    class RefusedResults {

        @Test
        @DisplayName("Should refuse the result of another subject and write nothing")
        void shouldRefuseAnotherSubject() {
            String cookie = seam.login();
            String state = fixture.begin(cookie);
            Grant mallory = fixture.grant(ISS, "sub-mallory", elevatedMembers());

            assertThrows(StepUpSubjectMismatchException.class,
                    () -> stepUp.complete(cookie, state, fixture.exchange(mallory)));

            assertAll("nothing written",
                    () -> assertSessionUntouched(cookie),
                    () -> assertEquals(StepUpCompletion.Kind.UNKNOWN_TRANSACTION,
                            stepUp.complete(cookie, state, fixture.exchange(fixture.elevatedGrant())).kind(),
                            "the refused transaction is used up"),
                    () -> assertEquals(1, fixture.exchanges.get()));
        }

        @Test
        @DisplayName("Should refuse the result of another issuer and write nothing")
        void shouldRefuseAnotherIssuer() {
            String cookie = seam.login();
            String state = fixture.begin(cookie);
            Grant otherIssuer = fixture.grant("https://other-issuer.example.com", SUB, elevatedMembers());

            assertThrows(StepUpSubjectMismatchException.class,
                    () -> stepUp.complete(cookie, state, fixture.exchange(otherIssuer)));

            assertSessionUntouched(cookie);
        }

        @ParameterizedTest(name = "[{index}] {0}")
        @ValueSource(strings = {
                "\"acr\":\"acr-low\",\"auth_time\":1784800800",
                "\"auth_time\":1784800800",
                "\"acr\":\"acr-high\"",
                "\"acr\":\"acr-high\",\"auth_time\":1784800499"})
        @DisplayName("Should refuse a result that does not satisfy the challenge and write nothing")
        void shouldRefuseUnsatisfiedChallenge(String members) {
            assertEquals(1_784_800_800L, T0.getEpochSecond(), "the scripted auth_time values are relative to T0");
            String cookie = seam.login();
            String state = fixture.begin(cookie);
            Grant insufficient = fixture.grant(ISS, SUB, members);

            assertThrows(ClientProtocolException.class,
                    () -> stepUp.complete(cookie, state, fixture.exchange(insufficient)));

            assertSessionUntouched(cookie);
        }

        @Test
        @DisplayName("Should surface a failed exchange, use the transaction up and write nothing")
        void shouldSurfaceFailedExchange() {
            String cookie = seam.login();
            String state = fixture.begin(cookie);

            assertThrows(ClientProtocolException.class, () -> stepUp.complete(cookie, state, _ -> {
                throw new ClientProtocolException("code refused");
            }));

            assertAll("failed exchange",
                    () -> assertSessionUntouched(cookie),
                    () -> assertEquals(StepUpCompletion.Kind.UNKNOWN_TRANSACTION,
                            stepUp.complete(cookie, state, fixture.exchange(fixture.elevatedGrant())).kind()));
        }
    }

    @Nested
    @DisplayName("Transaction")
    class Transaction {

        @Test
        @DisplayName("Should complete a transaction once and refuse its replay")
        void shouldRefuseReplayedTransaction() {
            String cookie = seam.login();
            String state = fixture.begin(cookie);
            StepUpCompletion first = stepUp.complete(cookie, state, fixture.exchange(fixture.elevatedGrant()));
            String newCookie = cookieHeader(first.setCookieHeaders());
            StoredToken held = seam.cookieBinding.tokens(resolved(newCookie)).orElseThrow();

            StepUpCompletion replayOnNewCookie = stepUp.complete(newCookie, state,
                    fixture.exchange(fixture.grant(ISS, SUB, elevatedMembers())));
            StepUpCompletion replayOnOldCookie = stepUp.complete(cookie, state, fixture.exchange(fixture.elevatedGrant()));

            assertAll("replay",
                    () -> assertEquals(StepUpCompletion.Kind.COMPLETED, first.kind()),
                    () -> assertEquals(StepUpCompletion.Kind.UNKNOWN_TRANSACTION, replayOnNewCookie.kind()),
                    () -> assertEquals(StepUpCompletion.Kind.NO_SESSION, replayOnOldCookie.kind(),
                            "the retired cookie names no session"),
                    () -> assertEquals(List.of(), replayOnNewCookie.setCookieHeaders()),
                    () -> assertNull(replayOnNewCookie.verified(), "a replay hands back no action"),
                    () -> assertEquals(1, fixture.exchanges.get(), "the code is redeemed once"),
                    () -> assertEquals(Optional.of(held), seam.cookieBinding.tokens(resolved(newCookie))));
        }

        @Test
        @DisplayName("Should refuse a transaction whose lifetime has passed, and accept it a second earlier")
        void shouldRefuseExpiredTransaction() {
            String expiredCookie = seam.login();
            String liveCookie = seam.login(loginRecord("sub-bob"), tokens("at-bob", null));
            String expiredState = fixture.begin(expiredCookie);
            seam.clock.advance(Duration.ofSeconds(1));
            String liveState = fixture.begin(liveCookie);
            seam.clock.advance(SessionStepUpLimits.DEFAULT_LIFETIME.minusSeconds(1));

            StepUpCompletion expired = stepUp.complete(expiredCookie, expiredState,
                    fixture.exchange(fixture.elevatedGrant()));
            StepUpCompletion live = stepUp.complete(liveCookie, liveState, fixture.exchange(
                    fixture.grant(ISS, "sub-bob", "\"acr\":\"acr-high\",\"auth_time\":" + T0.plusSeconds(200).getEpochSecond())));

            assertAll("lifetime",
                    () -> assertEquals(StepUpCompletion.Kind.UNKNOWN_TRANSACTION, expired.kind()),
                    () -> assertEquals(StepUpCompletion.Kind.COMPLETED, live.kind(),
                            "one second inside the lifetime"),
                    () -> assertEquals(1, fixture.exchanges.get(), "an expired transaction redeems no code"),
                    () -> assertEquals(loginRecord(), resolved(expiredCookie).sessionRecord()));
        }

        @ParameterizedTest(name = "[{index}] state \"{0}\"")
        @NullSource
        @ValueSource(strings = {"", "unknown-state", " "})
        @DisplayName("Should refuse a callback whose state names no transaction")
        void shouldRefuseUnknownState(@Nullable String state) {
            String cookie = seam.login();
            fixture.begin(cookie);

            StepUpCompletion completion = stepUp.complete(cookie, state, fixture.exchange(fixture.elevatedGrant()));

            assertAll("unknown state",
                    () -> assertEquals(StepUpCompletion.Kind.UNKNOWN_TRANSACTION, completion.kind()),
                    () -> assertEquals(0, fixture.exchanges.get()),
                    () -> assertSessionUntouched(cookie));
        }

        @Test
        @DisplayName("Should neither complete nor burn a transaction for a callback under another session")
        void shouldBindTransactionToItsSession() {
            String aliceCookie = seam.login();
            String malloryCookie = seam.login(loginRecord("sub-mallory"), tokens("at-mallory", null));
            String aliceState = fixture.begin(aliceCookie);

            StepUpCompletion underMallory = stepUp.complete(malloryCookie, aliceState,
                    fixture.exchange(fixture.grant(ISS, "sub-mallory", elevatedMembers())));
            StepUpCompletion underAlice = stepUp.complete(aliceCookie, aliceState,
                    fixture.exchange(fixture.elevatedGrant()));

            assertAll("session-bound transaction",
                    () -> assertEquals(StepUpCompletion.Kind.UNKNOWN_TRANSACTION, underMallory.kind()),
                    () -> assertEquals("acr-login", resolved(malloryCookie).sessionRecord().acr(),
                            "the other session was not elevated"),
                    () -> assertEquals(StepUpCompletion.Kind.COMPLETED, underAlice.kind(),
                            "the owner's transaction was not burned"),
                    () -> assertEquals(1, fixture.exchanges.get()));
        }
    }

    @Nested
    @DisplayName("Logout during step-up")
    class LogoutDuringStepUp {

        @Test
        @DisplayName("Should find no session when the user was logged out before the return")
        void shouldNotCompleteAfterLogout() {
            String cookie = seam.login();
            String state = fixture.begin(cookie);
            seam.cookieBinding.end(cookie);

            StepUpCompletion completion = stepUp.complete(cookie, state, fixture.exchange(fixture.elevatedGrant()));

            assertAll("logout before the return",
                    () -> assertEquals(StepUpCompletion.Kind.NO_SESSION, completion.kind()),
                    () -> assertEquals(0, fixture.exchanges.get(), "no code is redeemed for a session that ended"),
                    () -> assertEquals(0, seam.tokenStore.heldCount()),
                    () -> assertTrue(seam.cookieBinding.resolve(cookie).isEmpty()));
        }

        @ParameterizedTest(name = "[{index}] ended by {0}")
        @EnumSource(value = SessionEndCause.class, names = {"LOGOUT", "BACK_CHANNEL", "EXPIRY"})
        @DisplayName("Should not bring back a session that ended while the code was redeemed")
        void shouldLetAnEndDuringTheExchangeWin(SessionEndCause cause) {
            String cookie = seam.login();
            String state = fixture.begin(cookie);
            Runnable end = switch (cause) {
                case LOGOUT -> () -> seam.cookieBinding.end(cookie);
                case BACK_CHANNEL -> () -> seam.cookieBinding.endAll(new LogoutSessionSelector.BySubject(ISS, SUB));
                default -> () -> seam.clock.advance(CookieSeamFixture.IDLE_TIMEOUT);
            };
            Grant grant = fixture.grant(ISS, SUB, "\"acr\":\"acr-high\",\"auth_time\":"
                    + T0.plus(CookieSeamFixture.IDLE_TIMEOUT).getEpochSecond());

            StepUpCompletion completion = stepUp.complete(cookie, state, fixture.exchange(end, grant));

            assertAll("the end wins",
                    () -> assertEquals(StepUpCompletion.Kind.SESSION_GONE, completion.kind()),
                    () -> assertEquals(List.of(), completion.setCookieHeaders(), "no cookie for a session that ended"),
                    () -> assertNull(completion.verified(), "no action is handed back"),
                    () -> assertTrue(seam.cookieBinding.resolve(cookie).isEmpty(), "no session was created"),
                    () -> assertEquals(0, seam.tokenStore.heldCount(), "the step-up's tokens were not stored"),
                    () -> assertEquals(List.of(cause), seam.causes()),
                    () -> assertEquals(0, seam.sessionBinding.endAll(new LogoutSessionSelector.BySubject(ISS, SUB)),
                            "the subject holds no session"));
        }
    }
}
