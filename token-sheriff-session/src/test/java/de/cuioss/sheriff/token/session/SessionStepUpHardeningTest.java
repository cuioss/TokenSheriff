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

import de.cuioss.sheriff.token.client.flow.FlowContext;
import de.cuioss.sheriff.token.client.flow.StepUpChallengeParser.StepUpChallenge;
import de.cuioss.sheriff.token.client.flow.StepUpHandler.StepUpRequest;
import de.cuioss.sheriff.token.client.flow.StepUpResultVerifier;
import de.cuioss.sheriff.token.client.lifecycle.StoredToken;
import de.cuioss.sheriff.token.client.pending.PendingAuthorizationStoreSaturatedException;
import de.cuioss.sheriff.token.commons.error.ClientProtocolException;
import de.cuioss.sheriff.token.session.SessionCookieBinding.BoundSession;
import de.cuioss.sheriff.token.session.SessionStepUp.Initiation;
import de.cuioss.test.juli.LogAsserts;
import de.cuioss.test.juli.TestLogLevel;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import static de.cuioss.sheriff.token.session.CookieSeamFixture.*;
import static de.cuioss.sheriff.token.session.StepUpFixture.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Pins what keeps a step-up from being bent ({@code SESSION-8}): a challenge that decides nothing is
 * refused, a grant of another flow is not merged, one user cannot fill the bound of started step-ups by
 * logging in again, a refused start builds no authorization request, a {@code state} that is already held
 * is not stored again, a retry never follows the cookie to another session, and the pending action reaches
 * no log line.
 */
@EnableTestLogger(rootLevel = TestLogLevel.DEBUG)
@DisplayName("SessionStepUp hardening")
class SessionStepUpHardeningTest {

    private static final String MARKED_ACTION = "ACTION-MARKER-7f3a91";

    private final StepUpFixture fixture = new StepUpFixture();
    private final CookieSeamFixture seam = fixture.seam;
    private final SessionStepUp stepUp = fixture.stepUp;

    static Stream<StepUpChallenge> undecidableChallenges() {
        return Stream.of(new StepUpChallenge(null, null), new StepUpChallenge("", null),
                new StepUpChallenge("  ", 300), new StepUpChallenge(null, -1), new StepUpChallenge("acr-high", -1));
    }

    @ParameterizedTest(name = "[{index}] {0}")
    @MethodSource("undecidableChallenges")
    @DisplayName("Should refuse a challenge that every session or no session would satisfy")
    void shouldRefuseUndecidableChallenge(StepUpChallenge challenge) {
        String cookie = seam.login();

        assertThrows(IllegalArgumentException.class, () -> stepUp.begin(cookie, challenge, PENDING_ACTION));

        assertEquals(List.of(), fixture.initiation.challenges,
                "neither answered as satisfied nor sent to the identity provider");
    }

    @ParameterizedTest(name = "[{index}] nonce \"{0}\"")
    @NullSource
    @ValueSource(strings = {"", "nonce-of-another-flow"})
    @DisplayName("Should refuse an ID token that does not carry the nonce of the transaction's request")
    void shouldRefuseGrantOfAnotherFlow(@Nullable String nonce) {
        String cookie = seam.login();
        String state = fixture.begin(cookie);
        var exchange = fixture.exchange(StepUpFixture.grant(ISS, SUB, elevatedMembers(), nonce));

        assertThrows(ClientProtocolException.class, () -> stepUp.complete(cookie, state, exchange));

        assertAll("nothing merged",
                () -> assertEquals(loginRecord(), seam.cookieBinding.resolve(cookie).orElseThrow().sessionRecord()),
                () -> assertEquals("at-login", seam.cookieBinding.tokens(
                        seam.cookieBinding.resolve(cookie).orElseThrow()).orElseThrow().accessToken()),
                () -> assertEquals(List.of(), seam.causes()),
                () -> assertEquals(StepUpCompletion.Kind.UNKNOWN_TRANSACTION, stepUp.complete(cookie, state,
                        fixture.exchange(fixture.elevatedGrant())).kind(), "the transaction was used up"));
    }

    @Test
    @DisplayName("Should not let one user fill the bound of started step-ups by logging in again and again")
    void shouldBoundOneUserAcrossSessions() {
        StepUpFixture bounded = new StepUpFixture(SessionStepUpLimits.builder()
                .maxTransactions(4).maxTransactionsPerSubject(2).build());
        String bobCookie = bounded.seam.login(loginRecord("sub-bob"), tokens("at-bob", null));
        String bobState = bounded.begin(bobCookie);
        String carolCookie = bounded.seam.login(loginRecord("sub-carol"), tokens("at-carol", null));

        for (int login = 0;login < 6;login++) {
            bounded.begin(bounded.seam.login());
        }

        assertAll("one user holds two transactions, whatever the number of their sessions",
                () -> assertEquals(StepUpStart.Kind.REDIRECT,
                        bounded.stepUp.begin(carolCookie, CHALLENGE, PENDING_ACTION).kind(),
                        "another user still starts a step-up"),
                () -> assertEquals(StepUpCompletion.Kind.COMPLETED, bounded.stepUp.complete(bobCookie, bobState,
                                bounded.exchange(bounded.grantFor(bobState, ISS, "sub-bob", elevatedMembers()))).kind(),
                        "another user's started step-up was kept"));
    }

    @Test
    @DisplayName("Should build no authorization request for a start the total bound refuses")
    void shouldNotInitiateWhenSaturated() {
        StepUpFixture bounded = new StepUpFixture(SessionStepUpLimits.builder().maxTransactions(1).build());
        String aliceCookie = bounded.seam.login();
        String bobCookie = bounded.seam.login(loginRecord("sub-bob"), tokens("at-bob", null));
        bounded.begin(aliceCookie);

        assertThrows(PendingAuthorizationStoreSaturatedException.class,
                () -> bounded.stepUp.begin(bobCookie, CHALLENGE, PENDING_ACTION));

        assertEquals(1, bounded.initiation.challenges.size(), "nothing was built or pushed for the refused start");
    }

    @Test
    @DisplayName("Should refuse a start that arrives while another holds the last slot, before its request is built")
    void shouldReserveTheSlotBeforeTheRequestIsBuilt() {
        String aliceCookie = seam.login();
        String bobCookie = seam.login(loginRecord("sub-bob"), tokens("at-bob", null));
        List<FlowContext> built = new ArrayList<>();
        List<Throwable> refusedWhileBuilding = new ArrayList<>();
        SessionStepUp[] oneSlot = new SessionStepUp[1];
        // While the first start builds its request, a second start arrives.
        Initiation overlapping = _ -> {
            if (built.isEmpty()) {
                built.add(FlowContext.create("https://rp.example.com/callback", "acr-high", 300));
                refusedWhileBuilding.add(assertThrows(PendingAuthorizationStoreSaturatedException.class,
                        () -> oneSlot[0].begin(bobCookie, CHALLENGE, PENDING_ACTION)));
            } else {
                built.add(FlowContext.create("https://rp.example.com/callback", "acr-high", 300));
            }
            return new StepUpRequest(ISS + "/authorize", built.getLast());
        };
        oneSlot[0] = new SessionStepUp(seam.cookieBinding, ISS, overlapping,
                new StepUpResultVerifier(seam.clock, Duration.ZERO),
                SessionStepUpLimits.builder().maxTransactions(1).build(), seam.clock);

        StepUpStart first = oneSlot[0].begin(aliceCookie, CHALLENGE, PENDING_ACTION);

        FlowContext context = built.getFirst();
        assertAll("the slot was held from before the request was built",
                () -> assertEquals(StepUpStart.Kind.REDIRECT, first.kind()),
                () -> assertEquals(1, refusedWhileBuilding.size(), "the second start was refused"),
                () -> assertEquals(1, built.size(), "and built no request"),
                () -> assertEquals(StepUpCompletion.Kind.COMPLETED, oneSlot[0].complete(aliceCookie, context.state(),
                        _ -> StepUpFixture.grant(ISS, SUB, elevatedMembers(), context.nonce())).kind()),
                () -> assertEquals(StepUpStart.Kind.REDIRECT,
                        oneSlot[0].begin(bobCookie, CHALLENGE, PENDING_ACTION).kind(), "the slot is free again"));
    }

    @Test
    @DisplayName("Should refuse a user's concurrent starts beyond the per-user bound, and no other user's")
    void shouldBoundOneUsersStartsInFlight() {
        String aliceCookie = seam.login();
        String aliceOtherSession = seam.login();
        String bobCookie = seam.login(loginRecord("sub-bob"), tokens("at-bob", null));
        List<StepUpStart.Kind> startedWhileBuilding = new ArrayList<>();
        List<Throwable> refusedWhileBuilding = new ArrayList<>();
        SessionStepUp[] perUserOne = new SessionStepUp[1];
        boolean[] outermost = {true};
        // While the user's first start builds its request, a second one of theirs and one of another user arrive.
        Initiation overlapping = _ -> {
            if (outermost[0]) {
                outermost[0] = false;
                refusedWhileBuilding.add(assertThrows(PendingAuthorizationStoreSaturatedException.class,
                        () -> perUserOne[0].begin(aliceOtherSession, CHALLENGE, PENDING_ACTION)));
                startedWhileBuilding.add(perUserOne[0].begin(bobCookie, CHALLENGE, PENDING_ACTION).kind());
            }
            return new StepUpRequest(ISS + "/authorize",
                    FlowContext.create("https://rp.example.com/callback", "acr-high", 300));
        };
        perUserOne[0] = new SessionStepUp(seam.cookieBinding, ISS, overlapping,
                new StepUpResultVerifier(seam.clock, Duration.ZERO),
                SessionStepUpLimits.builder().maxTransactionsPerSubject(1).build(), seam.clock);

        StepUpStart first = perUserOne[0].begin(aliceCookie, CHALLENGE, PENDING_ACTION);

        assertAll("a user's starts in flight take no more of the pool than their stored transactions may",
                () -> assertEquals(StepUpStart.Kind.REDIRECT, first.kind()),
                () -> assertEquals(1, refusedWhileBuilding.size(), "the user's second start was refused"),
                () -> assertEquals(List.of(StepUpStart.Kind.REDIRECT), startedWhileBuilding,
                        "another user's start was not"),
                () -> assertEquals(StepUpStart.Kind.REDIRECT,
                        perUserOne[0].begin(aliceOtherSession, CHALLENGE, PENDING_ACTION).kind(),
                        "the slot is free once the start is stored"));
    }

    @Test
    @DisplayName("Should let a logout under the cookie a completed step-up replaced end the stepped-up session")
    void shouldLetLogoutUnderTheReplacedCookieWin() {
        String cookie = seam.login();
        String state = fixture.begin(cookie);
        StepUpCompletion completion = stepUp.complete(cookie, state, fixture.exchange(fixture.elevatedGrant()));
        String elevated = cookieHeader(completion.setCookieHeaders());
        boolean replacedCookieResolves = seam.cookieBinding.resolve(cookie).isPresent();

        Optional<StoredToken> handedToTheLogout = seam.cookieBinding.end(cookie);

        assertAll("a logout that was in flight when the cookie was re-issued",
                () -> assertEquals(StepUpCompletion.Kind.COMPLETED, completion.kind()),
                () -> assertFalse(replacedCookieResolves, "the replaced cookie names no session to act in"),
                () -> assertEquals(fixture.elevatedGrant().tokens().accessToken(),
                        handedToTheLogout.orElseThrow().accessToken(), "the step-up's grant goes to the logout"),
                () -> assertTrue(seam.cookieBinding.resolve(elevated).isEmpty(), "the stepped-up session ended"),
                () -> assertEquals(List.of(SessionEndCause.LOGOUT), seam.causes()),
                () -> assertEquals(0, seam.tokenStore.heldCount()));
    }

    @Test
    @DisplayName("Should not store a state a started step-up already holds, and keep that step-up")
    void shouldRefuseRepeatedState() {
        FlowContext context = FlowContext.create("https://rp.example.com/callback", "acr-high", 300);
        Initiation repeating = _ -> new StepUpRequest(ISS + "/authorize", context);
        SessionStepUp repeatingStepUp = new SessionStepUp(seam.cookieBinding, ISS, repeating,
                new StepUpResultVerifier(seam.clock, Duration.ZERO), SessionStepUpLimits.defaults(), seam.clock);
        String aliceCookie = seam.login();
        String bobCookie = seam.login(loginRecord("sub-bob"), tokens("at-bob", null));
        repeatingStepUp.begin(aliceCookie, CHALLENGE, PENDING_ACTION);

        assertThrows(IllegalStateException.class,
                () -> repeatingStepUp.begin(bobCookie, CHALLENGE, PENDING_ACTION));

        StepUpCompletion ofTheFirst = repeatingStepUp.complete(aliceCookie, context.state(),
                _ -> StepUpFixture.grant(ISS, SUB, elevatedMembers(), context.nonce()));
        assertEquals(StepUpCompletion.Kind.COMPLETED, ofTheFirst.kind(), "the first start was not burned");
    }

    @Test
    @DisplayName("Should not carry a retry over to another session the cookie resolves to")
    void shouldNotRetryOnAnotherSession() {
        String cookie = seam.login();
        String otherSession = seam.login();
        AtomicBoolean superseded = new AtomicBoolean();
        AtomicInteger reissues = new AtomicInteger();
        SessionCookieBinding swapping = new DelegatingCookieBinding(seam.cookieBinding) {

            @Override
            public Optional<ResolvedSession> resolve(@Nullable String cookieHeader) {
                return super.resolve(superseded.get() ? otherSession : cookieHeader);
            }

            @Override
            public Optional<BoundSession> reissue(ResolvedSession basis, SessionRecord replacement,
                    StoredToken tokens) {
                reissues.incrementAndGet();
                superseded.set(true);
                return Optional.empty();
            }
        };
        SessionStepUp overSwapping = fixture.stepUp(swapping, SessionStepUpLimits.defaults());
        overSwapping.begin(cookie, CHALLENGE, PENDING_ACTION);

        StepUpCompletion completion = overSwapping.complete(cookie, fixture.initiation.lastState(),
                fixture.exchange(fixture.elevatedGrant()));

        assertAll("the other session is not the one that was stepped up",
                () -> assertEquals(StepUpCompletion.Kind.SESSION_GONE, completion.kind()),
                () -> assertEquals(1, reissues.get(), "no write was attempted on the other session"),
                () -> assertEquals(loginRecord(),
                        seam.cookieBinding.resolve(otherSession).orElseThrow().sessionRecord()));
    }

    @Test
    @DisplayName("Should not cut the life of another step-up short when a start took long at the provider")
    void shouldStoreASlowStartAtTheInstantItIsStored() {
        String slowCookie = seam.login();
        String otherCookie = seam.login();
        Deque<Runnable> duringTheStart = new ArrayDeque<>();
        SessionStepUp shared = new SessionStepUp(seam.cookieBinding, ISS, challenge -> {
            Runnable meanwhile = duringTheStart.poll();
            if (meanwhile != null) {
                meanwhile.run();
            }
            return fixture.initiation.initiate(challenge);
        }, new StepUpResultVerifier(seam.clock, Duration.ZERO), SessionStepUpLimits.defaults(), seam.clock);
        AtomicReference<String> otherState = new AtomicReference<>();
        duringTheStart.add(() -> {
            seam.clock.advance(SessionStepUpLimits.DEFAULT_LIFETIME.plusSeconds(1));
            shared.begin(otherCookie, CHALLENGE, PENDING_ACTION);
            otherState.set(fixture.initiation.lastState());
        });
        shared.begin(slowCookie, CHALLENGE, PENDING_ACTION);
        SessionStepUp.Grant grant = fixture.grantFor(otherState.get(), ISS, SUB, "\"acr\":\"acr-high\",\"auth_time\":"
                + seam.clock.instant().getEpochSecond());

        StepUpCompletion completion = shared.complete(otherCookie, otherState.get(), fixture.exchange(grant));

        assertEquals(StepUpCompletion.Kind.COMPLETED, completion.kind(),
                "the other step-up was started a moment ago");
    }

    @Test
    @DisplayName("Should keep the pending action and the state out of every log line")
    void shouldNotLogThePendingAction() {
        String cookie = seam.login();
        stepUp.begin(cookie, CHALLENGE, MARKED_ACTION);
        String state = fixture.initiation.lastState();
        StepUpCompletion completion = stepUp.complete(cookie, state, fixture.exchange(fixture.elevatedGrant()));
        String elevated = cookieHeader(completion.setCookieHeaders());
        StepUpStart satisfied = stepUp.begin(elevated, CHALLENGE, MARKED_ACTION);
        seam.cookieBinding.end(elevated);
        stepUp.begin(seam.login(), CHALLENGE, MARKED_ACTION);
        String orphaned = fixture.initiation.lastState();

        assertAll("the paths that log ran",
                () -> assertEquals(StepUpCompletion.Kind.COMPLETED, completion.kind()),
                () -> assertEquals(StepUpStart.Kind.SATISFIED, satisfied.kind()),
                () -> assertEquals(MARKED_ACTION, satisfied.verified().pendingAction()));
        LogAsserts.assertLogMessagePresentContaining(TestLogLevel.DEBUG, "already satisfied by the session");
        for (TestLogLevel level : TestLogLevel.values()) {
            LogAsserts.assertNoLogMessagePresent(level, MARKED_ACTION);
            LogAsserts.assertNoLogMessagePresent(level, state);
            LogAsserts.assertNoLogMessagePresent(level, orphaned);
        }
    }
}
