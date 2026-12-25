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

import de.cuioss.sheriff.token.client.lifecycle.RefreshScheduler;
import de.cuioss.sheriff.token.client.lifecycle.StoredToken;
import de.cuioss.sheriff.token.client.lifecycle.TokenLifecycleManager;
import de.cuioss.sheriff.token.client.logout.LogoutSessionSelector;
import de.cuioss.sheriff.token.session.ServerSessionBinding.RefreshedRecordWrite;
import de.cuioss.sheriff.token.session.ServerSessionBindingTest.HookClock;
import de.cuioss.sheriff.token.session.ServerSessionBindingTest.MutableClock;
import de.cuioss.sheriff.token.session.ServerSessionBindingTest.RecordingTokenStore;
import de.cuioss.sheriff.token.session.SessionCookieBinding.BoundSession;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static de.cuioss.sheriff.token.session.CookieSeamFixture.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Pins the write of a step-up as one step ({@code SESSION-3}, {@code SESSION-9}) — record, handle and the
 * grant's tokens together, so a refresh that started on the previous tokens writes nothing afterwards, and
 * a failed token write leaves no session behind — and the cost of reading a hostile {@code Cookie} header.
 */
@EnableTestLogger
@DisplayName("ServerSessionCookieBinding hardening")
class ServerSessionCookieHardeningTest {

    private static final SessionRecord STEPPED_UP = SessionRecord.builder().iss(ISS).sub(SUB).sid("sid-step-up")
            .acr("acr-high").amr(List.of("pwd", "otp")).authTime(T0).groups(List.of("g-step-up")).build();

    /** A token store whose writes, and on demand whose clears, fail once {@link #failWrites} is set. */
    private static final class FailingTokenStore extends RecordingTokenStore {

        final AtomicBoolean failWrites = new AtomicBoolean();
        final AtomicBoolean failClears = new AtomicBoolean();

        @Override
        public Optional<StoredToken> store(String sessionId, StoredToken token) {
            if (failWrites.get()) {
                throw new IllegalStateException("store failure");
            }
            return super.store(sessionId, token);
        }

        @Override
        public Optional<StoredToken> remove(String sessionId) {
            if (failClears.get()) {
                throw new IllegalStateException("clear failure");
            }
            return super.remove(sessionId);
        }
    }

    @Test
    @DisplayName("Should replace record, handle and tokens together on the handle-level seam")
    void shouldReissueWithTokensInOneStep() {
        CookieSeamFixture fixture = new CookieSeamFixture();
        ServerSessionBinding sessionBinding = fixture.sessionBinding;
        SessionHandle handle = fixture.cookieBinding.handle(fixture.login()).orElseThrow();
        ResolvedSession basis = sessionBinding.resolve(handle).orElseThrow();
        StoredToken grant = tokens("at-step-up", "id-step-up");

        SessionHandle reissued = sessionBinding.reissue(basis, STEPPED_UP, grant).orElseThrow().handle();

        ResolvedSession after = sessionBinding.resolve(reissued).orElseThrow();
        assertAll("one step",
                () -> assertEquals(STEPPED_UP, after.sessionRecord()),
                () -> assertEquals(basis.sessionReference(), after.sessionReference(), "the same session"),
                () -> assertEquals(Optional.of(grant), sessionBinding.tokens(after)),
                () -> assertTrue(sessionBinding.resolve(handle).isEmpty(), "the previous handle is retired"),
                () -> assertEquals(1, fixture.tokenStore.heldCount()),
                () -> assertEquals(List.of(), fixture.causes()));
    }

    @Test
    @DisplayName("Should read no tokens through a snapshot whose handle a re-issue has retired")
    void shouldReadNoTokensUnderARetiredHandle() {
        CookieSeamFixture fixture = new CookieSeamFixture();
        ServerSessionBinding sessionBinding = fixture.sessionBinding;
        SessionHandle handle = fixture.cookieBinding.handle(fixture.login()).orElseThrow();
        ResolvedSession beforeTheStepUp = sessionBinding.resolve(handle).orElseThrow();
        Optional<StoredToken> heldBefore = sessionBinding.tokens(beforeTheStepUp);
        ResolvedSession refreshed = sessionBinding.resolve(handle).orElseThrow();
        StoredToken grant = tokens("at-step-up", "id-step-up");

        SessionHandle reissued = sessionBinding.reissue(refreshed, STEPPED_UP, grant).orElseThrow().handle();

        assertAll("the grant of a step-up is read under the re-issued handle only",
                () -> assertEquals("at-login", heldBefore.orElseThrow().accessToken()),
                () -> assertEquals(Optional.empty(), sessionBinding.tokens(beforeTheStepUp),
                        "a request that carried the previous cookie reads nothing"),
                () -> assertEquals(Optional.of(grant),
                        sessionBinding.tokens(sessionBinding.resolve(reissued).orElseThrow())));
    }

    @Test
    @DisplayName("Should write neither record nor tokens when the basis was superseded or the session ended")
    void shouldWriteNothingForStaleBasis() {
        CookieSeamFixture fixture = new CookieSeamFixture();
        ServerSessionBinding sessionBinding = fixture.sessionBinding;
        SessionHandle handle = fixture.cookieBinding.handle(fixture.login()).orElseThrow();
        ResolvedSession basis = sessionBinding.resolve(handle).orElseThrow();
        SessionRecord refreshed = SessionRecord.builder().iss(ISS).sub(SUB).sid("sid-refreshed").acr("acr-login")
                .amr(List.of("pwd")).authTime(T0.minusSeconds(60)).groups(List.of("g-refreshed")).build();
        assertEquals(PersistOutcome.WRITTEN, sessionBinding.persist(basis, refreshed));
        StoredToken grant = tokens("at-step-up", "id-step-up");

        Optional<SessionBinding.Reissued> onSuperseded = sessionBinding.reissue(basis, STEPPED_UP, grant);
        ResolvedSession current = sessionBinding.resolve(handle).orElseThrow();
        Optional<StoredToken> heldAfterRefusal = sessionBinding.tokens(current);
        sessionBinding.end(handle);
        Optional<SessionBinding.Reissued> onEnded = sessionBinding.reissue(current, STEPPED_UP, grant);

        assertAll("nothing written",
                () -> assertTrue(onSuperseded.isEmpty()),
                () -> assertEquals(refreshed, current.sessionRecord()),
                () -> assertEquals("at-login", heldAfterRefusal.orElseThrow().accessToken(),
                        "the grant's tokens were not stored for a refused write"),
                () -> assertTrue(onEnded.isEmpty()),
                () -> assertEquals(0, fixture.tokenStore.heldCount(), "an ended session takes no tokens"),
                () -> assertThrows(NullPointerException.class, () -> sessionBinding.reissue(basis, STEPPED_UP, null)));
    }

    @Test
    @DisplayName("Should let a refresh that started on the previous tokens write nothing after a step-up")
    void shouldOrderStepUpAgainstRefreshInFlight() {
        CookieSeamFixture fixture = new CookieSeamFixture();
        ServerSessionBinding sessionBinding = fixture.sessionBinding;
        String cookie = fixture.login(loginRecord(), tokens("at-login", "id-login"));
        SessionHandle handle = fixture.cookieBinding.handle(cookie).orElseThrow();
        String internalSessionId = fixture.tokenStore.storedIds.iterator().next();
        ResolvedSession basis = fixture.cookieBinding.resolve(cookie).orElseThrow();
        // The refresh's exchange has stored its bundle; its record write is still to come.
        assertTrue(sessionBinding.storeTokens(handle, tokens("at-refreshed", "id-refreshed")));
        SessionRecord refreshedClaims = SessionRecord.builder().iss(ISS).sub(SUB).sid("sid-of-the-old-grant")
                .acr("acr-high").amr(List.of("pwd", "otp")).authTime(T0).groups(List.of("g-of-the-old-grant")).build();

        BoundSession steppedUp = fixture.cookieBinding.reissue(basis, STEPPED_UP,
                tokens("at-step-up", "id-step-up")).orElseThrow();
        RefreshedRecordWrite lateRefresh = sessionBinding.writeRefreshedRecord(internalSessionId, STEPPED_UP,
                _ -> refreshedClaims, "id-refreshed");

        assertAll("the refresh of the previous grant lost",
                () -> assertEquals(RefreshedRecordWrite.NOT_HELD, lateRefresh),
                () -> assertEquals(STEPPED_UP, fixture.cookieBinding.resolve(cookieHeader(steppedUp))
                        .orElseThrow().sessionRecord(), "sid and groups are those of the step-up"),
                () -> assertEquals(1, sessionBinding.endAll(new LogoutSessionSelector.BySession(ISS, "sid-step-up")),
                        "a back-channel logout by the step-up's sid finds the session"));
    }

    /**
     * A clock that plays a refresh in flight: at every instant the binding reads, the refresh — whose
     * exchange has stored its bundle — tries its record write. While the record is still the one it started
     * on, that write changes nothing here. Once it finds the record replaced while the session still holds
     * its ID token, it re-applies its {@code sid} and {@code groups} onto the newer record, as
     * {@link SessionRefreshCoordinator} does.
     */
    private static final class RefreshInFlightClock extends Clock {

        final List<RefreshedRecordWrite> reapplied = new ArrayList<>();
        private ServerSessionBinding sessionBinding;
        private String internalSessionId;
        private boolean inFlight;
        private boolean probing;

        void refreshInFlightOn(ServerSessionBinding binding, String sessionId) {
            this.sessionBinding = binding;
            this.internalSessionId = sessionId;
            this.inFlight = true;
        }

        @Override
        public Instant instant() {
            if (inFlight && !probing) {
                probing = true;
                try {
                    AtomicBoolean onNewerRecord = new AtomicBoolean();
                    RefreshedRecordWrite write = sessionBinding.writeRefreshedRecord(internalSessionId,
                            loginRecord(), current -> {
                                if (current.equals(loginRecord())) {
                                    return current;
                                }
                                onNewerRecord.set(true);
                                return SessionRecord.builder().iss(current.iss()).sub(current.sub())
                                        .sid("sid-of-the-old-grant").acr(current.acr()).amr(current.amr())
                                        .authTime(current.authTime()).groups(List.of("g-of-the-old-grant")).build();
                            }, "id-refreshed");
                    if (onNewerRecord.get()) {
                        reapplied.add(write);
                    }
                } finally {
                    probing = false;
                }
            }
            return T0;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }
    }

    @Test
    @DisplayName("Should hand back the replaced grant also when the session ends right after the re-issue")
    void shouldHandBackTheReplacedGrantOfASessionThatEndsAtOnce() {
        HookClock clock = new HookClock(T0);
        RecordingTokenStore tokenStore = new RecordingTokenStore();
        ServerSessionBinding sessionBinding = new ServerSessionBinding(
                SessionConfiguration.builder().lifetime(LIFETIME).idleTimeout(IDLE_TIMEOUT).build(),
                new TokenLifecycleManager(tokenStore, new RefreshScheduler()), clock, List.of());
        ServerSessionCookieBinding cookieBinding = new ServerSessionCookieBinding(sessionBinding,
                ServerSessionCookieBinding.DEFAULT_COOKIE_NAME, ServerSessionCookieBinding.SameSite.LAX, clock);
        StoredToken login = tokens("at-login", "id-login");
        ResolvedSession basis = cookieBinding.bind(null, loginRecord(), login).orElseThrow().session();
        List<String> heldAtTheEnd = new ArrayList<>();
        // The first read is that of the write, the second that of the cookie built for it.
        clock.armAt(2, () -> {
            tokenStore.storedIds.forEach(id -> tokenStore.retrieve(id).map(StoredToken::accessToken)
                    .ifPresent(heldAtTheEnd::add));
            sessionBinding.endAll(new LogoutSessionSelector.BySubject(ISS, SUB));
        });

        Optional<BoundSession> reissued = cookieBinding.reissue(basis, STEPPED_UP, tokens("at-step-up", "id-step-up"));

        assertAll("the write took place, so its caller learns which grant to revoke",
                () -> assertEquals(List.of("at-step-up"), heldAtTheEnd, "the session ended after the write"),
                () -> assertEquals(0, tokenStore.heldCount()),
                () -> assertEquals(Optional.of(login), reissued.map(BoundSession::replacedTokens)),
                () -> assertEquals(STEPPED_UP, reissued.orElseThrow().session().sessionRecord()),
                () -> assertTrue(cookieBinding.resolve(cookieHeader(reissued.orElseThrow())).isEmpty(),
                        "the cookie names the ended session"));
    }

    @Test
    @DisplayName("Should leave a refresh in flight no instant at which the stepped-up record meets the previous tokens")
    void shouldLeaveNoWindowBetweenRecordAndTokens() {
        RefreshInFlightClock clock = new RefreshInFlightClock();
        RecordingTokenStore tokenStore = new RecordingTokenStore();
        ServerSessionBinding sessionBinding = new ServerSessionBinding(
                SessionConfiguration.builder().lifetime(LIFETIME).idleTimeout(IDLE_TIMEOUT).build(),
                new TokenLifecycleManager(tokenStore, new RefreshScheduler()), clock, List.of());
        ServerSessionCookieBinding cookieBinding = new ServerSessionCookieBinding(sessionBinding,
                ServerSessionCookieBinding.DEFAULT_COOKIE_NAME, ServerSessionCookieBinding.SameSite.LAX, clock);
        String cookie = cookieHeader(cookieBinding.bind(null, loginRecord(), tokens("at-login", "id-login"))
                .orElseThrow());
        ResolvedSession basis = cookieBinding.resolve(cookie).orElseThrow();
        assertTrue(sessionBinding.storeTokens(cookieBinding.handle(cookie).orElseThrow(),
                tokens("at-refreshed", "id-refreshed")));
        clock.refreshInFlightOn(sessionBinding, tokenStore.storedIds.iterator().next());

        BoundSession steppedUp = cookieBinding.reissue(basis, STEPPED_UP, tokens("at-step-up", "id-step-up"))
                .orElseThrow();

        assertAll("the refresh never saw the stepped-up record while its own ID token was held",
                () -> assertEquals(List.of(), clock.reapplied),
                () -> assertEquals(STEPPED_UP, steppedUp.session().sessionRecord()),
                () -> assertEquals(STEPPED_UP, cookieBinding.resolve(cookieHeader(steppedUp))
                        .orElseThrow().sessionRecord(), "sid and groups are those of the step-up"));
    }

    @Test
    @DisplayName("Should end the session, with the cause LOGOUT, when the token write of a re-issue fails")
    void shouldEndSessionWhenReissueTokenWriteFails() {
        FailingTokenStore tokenStore = new FailingTokenStore();
        CookieSeamFixture fixture = new CookieSeamFixture(tokenStore);
        String cookie = fixture.login();
        ResolvedSession basis = fixture.cookieBinding.resolve(cookie).orElseThrow();
        StoredToken grant = tokens("at-step-up", null);
        tokenStore.failWrites.set(true);

        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> fixture.cookieBinding.reissue(basis, STEPPED_UP, grant));

        assertAll("no session with the new record and the old tokens",
                () -> assertEquals("store failure", failure.getMessage()),
                () -> assertTrue(fixture.cookieBinding.resolve(cookie).isEmpty(), "the previous cookie is retired"),
                () -> assertEquals(0, fixture.sessionBinding.endAll(new LogoutSessionSelector.BySubject(ISS, SUB)),
                        "the session was ended, none is left"),
                () -> assertEquals(List.of(SessionEndCause.LOGOUT), fixture.causes()),
                () -> assertEquals(0, tokenStore.heldCount(), "the previous tokens were cleared"));
    }

    @Test
    @DisplayName("Should surface the failed token write, not the failed clear that followed it")
    void shouldSurfaceTheWriteFailureWhenTheClearFailsToo() {
        FailingTokenStore tokenStore = new FailingTokenStore();
        CookieSeamFixture fixture = new CookieSeamFixture(tokenStore);
        String cookie = fixture.login();
        ResolvedSession basis = fixture.cookieBinding.resolve(cookie).orElseThrow();
        StoredToken grant = tokens("at-step-up", null);
        tokenStore.failWrites.set(true);
        tokenStore.failClears.set(true);

        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> fixture.cookieBinding.reissue(basis, STEPPED_UP, grant));

        assertAll("the session is ended all the same",
                () -> assertEquals("store failure", failure.getMessage()),
                () -> assertEquals(0, fixture.sessionBinding.endAll(new LogoutSessionSelector.BySubject(ISS, SUB))),
                () -> assertEquals(List.of(SessionEndCause.LOGOUT), fixture.causes()));
    }

    @Test
    @DisplayName("Should end nothing when a re-issue is refused before anything is written")
    void shouldEndNothingForRefusedIdentityChange() {
        CookieSeamFixture fixture = new CookieSeamFixture();
        String cookie = fixture.login();
        ResolvedSession basis = fixture.cookieBinding.resolve(cookie).orElseThrow();
        SessionRecord otherUser = loginRecord("sub-mallory");
        StoredToken grant = tokens("at-mallory", null);

        assertThrows(IllegalArgumentException.class, () -> fixture.cookieBinding.reissue(basis, otherUser, grant));

        assertAll("the session lives on unchanged",
                () -> assertEquals(loginRecord(), fixture.cookieBinding.resolve(cookie).orElseThrow().sessionRecord()),
                () -> assertEquals(List.of(), fixture.causes()),
                () -> assertEquals("at-login", fixture.cookieBinding.tokens(
                        fixture.cookieBinding.resolve(cookie).orElseThrow()).orElseThrow().accessToken()));
    }

    @Test
    @DisplayName("Should round Max-Age up, so a live session never gets a cookie the browser deletes")
    void shouldRoundMaxAgeUp() {
        MutableClock clock = new MutableClock(T0);
        ServerSessionBinding sessionBinding = new ServerSessionBinding(
                SessionConfiguration.builder().lifetime(Duration.ofSeconds(2)).idleTimeout(Duration.ofSeconds(2))
                        .build(),
                new TokenLifecycleManager(new RecordingTokenStore(), new RefreshScheduler()), clock, List.of());
        ServerSessionCookieBinding cookieBinding = new ServerSessionCookieBinding(sessionBinding,
                ServerSessionCookieBinding.DEFAULT_COOKIE_NAME, ServerSessionCookieBinding.SameSite.LAX, clock);
        BoundSession login = cookieBinding.bind(null, loginRecord(), tokens("at-login", null)).orElseThrow();
        clock.advance(Duration.ofMillis(100));
        BoundSession early = cookieBinding.reissue(login.session(), loginRecord(), tokens("at-2", null))
                .orElseThrow();
        clock.advance(Duration.ofMillis(1400));

        BoundSession inTheLastHalfSecond = cookieBinding.reissue(early.session(), loginRecord(),
                tokens("at-3", null)).orElseThrow();

        assertAll("whole seconds, rounded up",
                () -> assertTrue(login.setCookieHeaders().getFirst().contains("; Max-Age=2;"),
                        login.setCookieHeaders().toString()),
                () -> assertTrue(early.setCookieHeaders().getFirst().contains("; Max-Age=2;"),
                        "1.9 s left: " + early.setCookieHeaders()),
                () -> assertTrue(inTheLastHalfSecond.setCookieHeaders().getFirst().contains("; Max-Age=1;"),
                        "0.5 s left is a live session, not a cleared cookie: "
                                + inTheLastHalfSecond.setCookieHeaders()),
                () -> assertTrue(cookieBinding.resolve(cookieHeader(inTheLastHalfSecond)).isPresent()));
    }

    @Test
    @Timeout(value = 5, unit = TimeUnit.SECONDS)
    @DisplayName("Should read a header of a million empty pairs once, and still find the cookie behind them")
    void shouldReadHostileHeaderInLinearTime() {
        CookieSeamFixture fixture = new CookieSeamFixture();
        String cookie = fixture.login();
        String emptyPairs = ";".repeat(1_000_000);

        Optional<ResolvedSession> withoutCookie = fixture.cookieBinding.resolve(emptyPairs);
        Optional<ResolvedSession> behindThem = fixture.cookieBinding.resolve(emptyPairs + cookie);

        assertAll("a scan that reads each pair once",
                () -> assertTrue(withoutCookie.isEmpty()),
                () -> assertEquals(SUB, behindThem.orElseThrow().sessionRecord().sub()));
    }
}
