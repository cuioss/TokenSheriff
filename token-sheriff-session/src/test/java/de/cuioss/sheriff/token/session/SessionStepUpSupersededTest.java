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

import de.cuioss.sheriff.token.client.lifecycle.StoredToken;
import de.cuioss.sheriff.token.client.logout.LogoutSessionSelector;
import de.cuioss.sheriff.token.session.SessionStepUp.Grant;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static de.cuioss.sheriff.token.session.CookieSeamFixture.*;
import static de.cuioss.sheriff.token.session.StepUpFixture.elevatedGrant;
import static de.cuioss.sheriff.token.session.StepUpFixture.grant;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Pins what {@link SessionStepUp#complete} does when its write is superseded ({@code SESSION-8}): a record
 * another write replaced while the code was redeemed takes the step-up on the record that write left; the
 * write is attempted a bounded number of times; a cookie another re-issue retired is not followed; and the
 * token-store read of {@link SessionBinding#tokens} sees the session as it is now.
 */
@EnableTestLogger
@DisplayName("SessionStepUp superseded writes")
class SessionStepUpSupersededTest {

    private final StepUpFixture fixture = new StepUpFixture();
    private final CookieSeamFixture seam = fixture.seam;

    private ResolvedSession resolved(String cookie) {
        return seam.cookieBinding.resolve(cookie).orElseThrow(() -> new AssertionError("no live session"));
    }

    private static SessionRecord refreshed(String sid, String group) {
        return SessionRecord.builder().iss(ISS).sub(SUB).sid(sid).acr("acr-login").amr(List.of("pwd"))
                .authTime(T0.minusSeconds(60)).groups(List.of(group)).build();
    }

    @Test
    @DisplayName("Should apply the step-up to the record a refresh wrote while the code was redeemed")
    void shouldRetryOnTheRecordAnotherWriteLeft() {
        String cookie = seam.login();
        String state = fixture.begin(cookie);
        ResolvedSession basis = resolved(cookie);
        Runnable refresh = () -> assertEquals(PersistOutcome.WRITTEN,
                seam.sessionBinding.persist(basis, refreshed("sid-refreshed", "g-refreshed")));
        Grant grant = grant(ISS, SUB, "\"acr\":\"acr-high\",\"auth_time\":" + T0.getEpochSecond());

        StepUpCompletion completion = fixture.stepUp.complete(cookie, state, fixture.exchange(refresh, grant));

        SessionRecord after = resolved(cookieHeader(completion.setCookieHeaders())).sessionRecord();
        assertAll("the step-up lands on the refreshed record",
                () -> assertEquals(StepUpCompletion.Kind.COMPLETED, completion.kind()),
                () -> assertEquals("sid-refreshed", after.sid(), "the sid the refresh wrote is kept"),
                () -> assertEquals("acr-high", after.acr()),
                () -> assertEquals(T0, after.authTime()),
                () -> assertEquals(List.of(), after.groups(), "groups are those of the step-up's ID token"),
                () -> assertEquals(1, seam.tokenStore.heldCount()));
    }

    @Test
    @DisplayName("Should give up after three writes that other writes keep superseding, and write nothing")
    void shouldGiveUpAfterBoundedAttempts() {
        String cookie = seam.login();
        AtomicInteger reissues = new AtomicInteger();
        SessionCookieBinding alwaysSuperseded = new DelegatingCookieBinding(seam.cookieBinding) {
            @Override
            public Optional<BoundSession> reissue(ResolvedSession basis, SessionRecord replacement,
                    StoredToken tokens) {
                reissues.incrementAndGet();
                return Optional.empty();
            }
        };
        SessionStepUp stepUp = fixture.stepUp(alwaysSuperseded, SessionStepUpLimits.defaults());
        stepUp.begin(cookie, StepUpFixture.CHALLENGE, StepUpFixture.PENDING_ACTION);

        StepUpCompletion completion = stepUp.complete(cookie, fixture.initiation.lastState(),
                fixture.exchange(elevatedGrant()));

        assertAll("bounded attempts",
                () -> assertEquals(StepUpCompletion.Kind.SUPERSEDED, completion.kind()),
                () -> assertEquals(3, reissues.get()),
                () -> assertEquals(SessionStepUp.WRITE_ATTEMPTS, reissues.get()),
                () -> assertNull(completion.verified()),
                () -> assertEquals(loginRecord(), resolved(cookie).sessionRecord(), "the session lives on unchanged"),
                () -> assertEquals(1, fixture.exchanges.get(), "the code is redeemed once, whatever the attempts"));
    }

    @Test
    @DisplayName("Should not follow a cookie another re-issue retired while the code was redeemed")
    void shouldReportSessionGoneWhenTheCookieWasRetired() {
        String cookie = seam.login();
        String state = fixture.begin(cookie);
        ResolvedSession basis = resolved(cookie);
        Runnable otherReissue = () -> assertTrue(seam.cookieBinding.reissue(basis, loginRecord(),
                CookieSeamFixture.tokens("at-other", null)).isPresent());

        StepUpCompletion completion = fixture.stepUp.complete(cookie, state,
                fixture.exchange(otherReissue, elevatedGrant()));

        assertAll("the presented cookie names no session any more",
                () -> assertEquals(StepUpCompletion.Kind.SESSION_GONE, completion.kind()),
                () -> assertEquals(List.of(), completion.setCookieHeaders()),
                () -> assertEquals(1, seam.sessionBinding.endAll(new LogoutSessionSelector.BySubject(ISS, SUB)),
                        "the session lives on under the other re-issue's cookie, not elevated"));
    }

    @Test
    @DisplayName("Should read the bundle a live session holds now, and none once it ended or expired")
    void shouldReadTokensOfTheLiveSession() {
        String cookie = seam.login();
        String endedCookie = seam.login(loginRecord("sub-bob"), CookieSeamFixture.tokens("at-bob", null));
        ResolvedSession live = resolved(cookie);
        ResolvedSession ended = resolved(endedCookie);
        SessionHandle handle = seam.cookieBinding.handle(cookie).orElseThrow();
        assertTrue(seam.sessionBinding.storeTokens(handle, CookieSeamFixture.tokens("at-newer", null)));
        seam.cookieBinding.end(endedCookie);

        Optional<StoredToken> held = seam.sessionBinding.tokens(live);
        Optional<StoredToken> ofEnded = seam.sessionBinding.tokens(ended);
        seam.clock.advance(CookieSeamFixture.IDLE_TIMEOUT);
        Optional<StoredToken> ofExpired = seam.sessionBinding.tokens(live);

        assertAll("token read",
                () -> assertEquals("at-newer", held.orElseThrow().accessToken(), "the bundle held now"),
                () -> assertTrue(ofEnded.isEmpty()),
                () -> assertTrue(ofExpired.isEmpty(), "an expired session hands out no token"));
    }

    /** A cookie binding that hands every call to another one, for a test to override a single operation. */
    private static class DelegatingCookieBinding implements SessionCookieBinding {

        private final SessionCookieBinding delegate;

        DelegatingCookieBinding(SessionCookieBinding delegate) {
            this.delegate = delegate;
        }

        @Override
        public Optional<BoundSession> bind(@Nullable String cookieHeader, SessionRecord sessionRecord,
                StoredToken tokens) {
            return delegate.bind(cookieHeader, sessionRecord, tokens);
        }

        @Override
        public Optional<ResolvedSession> resolve(@Nullable String cookieHeader) {
            return delegate.resolve(cookieHeader);
        }

        @Override
        public List<String> recordAccess(@Nullable String cookieHeader) {
            return delegate.recordAccess(cookieHeader);
        }

        @Override
        public PersistResult persist(ResolvedSession basis, SessionRecord replacement) {
            return delegate.persist(basis, replacement);
        }

        @Override
        public Optional<BoundSession> reissue(ResolvedSession basis, SessionRecord replacement, StoredToken tokens) {
            return delegate.reissue(basis, replacement, tokens);
        }

        @Override
        public Optional<StoredToken> tokens(ResolvedSession session) {
            return delegate.tokens(session);
        }

        @Override
        public Optional<StoredToken> end(@Nullable String cookieHeader) {
            return delegate.end(cookieHeader);
        }

        @Override
        public int endAll(LogoutSessionSelector selector) {
            return delegate.endAll(selector);
        }

        @Override
        public IdpTermination idpTermination() {
            return delegate.idpTermination();
        }

        @Override
        public List<String> clearingSetCookieHeaders() {
            return delegate.clearingSetCookieHeaders();
        }
    }
}
