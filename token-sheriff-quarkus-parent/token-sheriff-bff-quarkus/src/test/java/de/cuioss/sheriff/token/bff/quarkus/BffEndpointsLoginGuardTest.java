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
package de.cuioss.sheriff.token.bff.quarkus;

import de.cuioss.sheriff.token.bff.quarkus.BffFixture.Application;
import de.cuioss.sheriff.token.bff.quarkus.BffRequest.Proof;
import de.cuioss.sheriff.token.bff.quarkus.config.BffRuntimeConfig;
import de.cuioss.sheriff.token.client.flow.FlowContext;
import de.cuioss.sheriff.token.client.lifecycle.StoredToken;
import de.cuioss.sheriff.token.session.ResolvedSession;
import de.cuioss.sheriff.token.session.SessionCookieBinding.BoundSession;
import de.cuioss.sheriff.token.session.SessionRecord;
import de.cuioss.test.juli.LogAsserts;
import de.cuioss.test.juli.TestLogLevel;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static de.cuioss.sheriff.token.bff.quarkus.BffFixture.cookiePair;
import static de.cuioss.sheriff.token.bff.quarkus.BffFixture.get;
import static de.cuioss.sheriff.token.bff.quarkus.BffFixture.stateOf;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * What a login must not do: replace a live session because a page of another site sent the browser to the
 * login start, ask the identity provider for a login the pending-login store refuses, report a wrong client
 * credential as an outage, or leave a session behind whose cookie the browser never received.
 */
@EnableTestLogger
@DisplayName("Login: what must not happen")
class BffEndpointsLoginGuardTest {

    private static BffRequest from(@Nullable String cookieHeader, @Nullable String fetchSite) {
        return new BffRequest("GET", cookieHeader, "return=%2Fapp", BffFixture.SOURCE, null,
                new Proof(null, fetchSite, null), "");
    }

    @Nested
    @DisplayName("A start another site caused")
    class ForeignStart {

        private final BffFixture lax = new BffFixture();
        private final BffFixture strict = new BffFixture(
                Map.of(BffRuntimeConfig.SESSION_COOKIE_SAME_SITE, "strict"));

        private static int viewStatus(BffFixture fixture, String cookie) {
            return fixture.endpoints.sessionInfo(get(cookie, null)).status();
        }

        @ParameterizedTest(name = "Sec-Fetch-Site: {0}")
        @ValueSource(strings = {"cross-site", "same-site"})
        @DisplayName("starts no login while the browser holds a live session, and sends it to the return address")
        void shouldKeepLiveSession(String fetchSite) {
            String held = lax.login();

            BffResponse response = lax.endpoints.login(from(held, fetchSite));

            assertAll(
                    () -> assertEquals(302, response.status()),
                    () -> assertEquals(List.of("/app"), response.headerValues(BffResponse.LOCATION)),
                    () -> assertEquals(List.of(), response.headerValues(BffResponse.SET_COOKIE)),
                    () -> assertEquals(1, lax.engine.contexts.size(), "the provider is not asked again"),
                    () -> assertEquals(200, viewStatus(lax, held)));
        }

        @Test
        @DisplayName("starts a login when the browser holds no live session")
        void shouldStartWithoutLiveSession() {
            String ended = lax.login();
            lax.sessions.end(ended);

            BffResponse response = lax.endpoints.login(from(ended, "cross-site"));

            assertTrue(response.headerValues(BffResponse.LOCATION).getFirst().startsWith(BffFixture.ISSUER));
        }

        @ParameterizedTest(name = "Sec-Fetch-Site: {0}")
        @NullSource
        @ValueSource(strings = {"same-origin", "none"})
        @DisplayName("a start of this origin, of the user or without the header still replaces the session")
        void shouldReplaceForOwnStart(@Nullable String fetchSite) {
            String held = lax.login();

            BffResponse response = lax.endpoints.login(from(held, fetchSite));

            assertTrue(response.headerValues(BffResponse.LOCATION).getFirst().startsWith(BffFixture.ISSUER));
        }

        @Test
        @DisplayName("starts a login for a session this process holds no augmented values of: it is not admitted either")
        void shouldStartForSessionThatIsNotAdmitted() {
            BffFixture fixture = new BffFixture(Map.of(), sessions -> sessions, null,
                    new Application(BffFixture.SAME_ORIGIN_PATHS, List.of(_ -> Map.of("tenant", "t-1")), List.of()));
            String held = fixture.login();
            BffResponse whileAdmitted = fixture.endpoints.login(from(held, "cross-site"));
            fixture.sideTable.forget(fixture.sessions.resolve(held).orElseThrow().sessionReference());

            BffResponse response = fixture.endpoints.login(from(held, "cross-site"));

            assertEquals(List.of("/app"), whileAdmitted.headerValues(BffResponse.LOCATION));
            assertTrue(response.headerValues(BffResponse.LOCATION).getFirst().startsWith(BffFixture.ISSUER),
                    "sending the browser back would send it here again, without end");
        }

        @Test
        @DisplayName("with Strict, which hides the session from the start, the return keeps the live session")
        void shouldKeepLiveSessionAtStrictReturn() {
            String held = strict.login();
            BffResponse start = strict.endpoints.login(from(null, "cross-site"));
            String pending = cookiePair(start, PendingLoginCookie.NAME);
            int redeemedBefore = strict.engine.redemptions;

            BffResponse response = strict.endpoints.loginReturn(
                    get(held + "; " + pending, "code=c2&state=" + stateOf(start)));

            assertAll(
                    () -> assertEquals(302, response.status()),
                    () -> assertEquals(List.of("/app"), response.headerValues(BffResponse.LOCATION)),
                    () -> assertEquals(List.of(PendingLoginCookie.clearingSetCookieHeader()),
                            response.headerValues(BffResponse.SET_COOKIE), "the pending login is over"),
                    () -> assertEquals(redeemedBefore, strict.engine.redemptions, "the code is not redeemed"),
                    () -> assertEquals(200, viewStatus(strict, held)));
        }

        @Test
        @DisplayName("with Strict, the return completes the login when the browser holds no live session")
        void shouldCompleteStrictReturnWithoutLiveSession() {
            BffResponse start = strict.endpoints.login(from(null, "cross-site"));

            BffResponse response = strict.endpoints.loginReturn(
                    get(cookiePair(start, PendingLoginCookie.NAME), "code=c2&state=" + stateOf(start)));

            assertEquals(200, viewStatus(strict, cookiePair(response, strict.settings.sessionCookie().name())));
        }
    }

    @Nested
    @DisplayName("With a pushed authorization request")
    class Pushed {

        private static final int STORE_BOUND = 100;

        private final ProviderStub provider = new ProviderStub(true);
        private final ProducedBff bff = new ProducedBff(provider.issuer(), Map.of(
                BffRuntimeConfig.PENDING_LOGIN_MAX_TOTAL, String.valueOf(STORE_BOUND),
                BffRuntimeConfig.PENDING_LOGIN_MAX_PER_SOURCE, "1"));

        @AfterEach
        void stopProvider() {
            provider.close();
        }

        private void fillStore(int logins) {
            for (int login = 0; login < logins; login++) {
                bff.pendingLogins.put("198.51.100." + login, "binding-" + login,
                        FlowContext.create(BffFixture.REDIRECT_URI));
            }
        }

        private static BffRequest from(String source) {
            return new BffRequest("GET", null, null, source, null, Proof.NONE, "");
        }

        @Test
        @DisplayName("sends the provider nothing for a login the full pending-login store refuses")
        void shouldNotPushForRefusedLogin() {
            fillStore(STORE_BOUND);

            BffResponse refused = bff.endpoints.login(from("203.0.113.1"));

            assertEquals(503, refused.status());
            assertEquals(List.of(), provider.pushedRequests,
                    "an authenticated request for a login that cannot be completed");
        }

        @Test
        @DisplayName("gives the place in the store back when the provider refuses the request, and says why at ERROR")
        void shouldReportRefusedClientAuthentication() {
            fillStore(STORE_BOUND - 1);
            provider.pushedError = "invalid_client";

            BffResponse refused = bff.endpoints.login(from("203.0.113.1"));
            provider.pushedError = null;
            BffResponse next = bff.endpoints.login(from("203.0.113.2"));
            BffResponse overBound = bff.endpoints.login(from("203.0.113.3"));

            assertAll(
                    () -> assertEquals(400, refused.status()),
                    () -> assertEquals(BffProblem.LOGIN_REFUSED.body(), refused.body()),
                    () -> assertEquals(List.of(), refused.headerValues(BffResponse.SET_COOKIE)),
                    () -> assertEquals(302, next.status(), "the refused start holds no place"),
                    () -> assertEquals(503, overBound.status(), "the last place is taken now"));
            LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.ERROR,
                    "TokenSheriffBff-202: The identity provider refused the client authentication during login start");
            LogAsserts.assertNoLogMessagePresent(TestLogLevel.WARN, "TokenSheriffBff-102:");
        }
    }

    @Nested
    @DisplayName("With augmentors")
    class Augmented {

        private final AtomicInteger binds = new AtomicInteger();
        private final AtomicBoolean tokensUnreadable = new AtomicBoolean();

        private BffFixture augmentedBy(SessionAugmentor augmentor) {
            return new BffFixture(Map.of(), sessions -> new DelegatingSessions(sessions) {
                @Override
                public Optional<BoundSession> bind(@Nullable String cookieHeader, SessionRecord sessionRecord,
                        StoredToken tokens) {
                    binds.incrementAndGet();
                    return super.bind(cookieHeader, sessionRecord, tokens);
                }

                @Override
                public Optional<StoredToken> tokens(ResolvedSession session) {
                    if (tokensUnreadable.get()) {
                        throw new IllegalStateException("the token store does not answer");
                    }
                    return super.tokens(session);
                }
            }, null, new Application(BffFixture.SAME_ORIGIN_PATHS, List.of(augmentor), List.of()));
        }

        @Test
        @DisplayName("creates no session when an augmentor returns a null value")
        void shouldCreateNoSessionForNullValue() {
            Map<String, Object> values = new HashMap<>();
            values.put("tenant", null);
            BffFixture fixture = augmentedBy(_ -> values);
            BffResponse start = fixture.endpoints.login(get(null, null));
            BffRequest callback = get(cookiePair(start, PendingLoginCookie.NAME), "code=c1&state=" + stateOf(start));

            assertThrows(NullPointerException.class, () -> fixture.endpoints.callback(callback));

            assertEquals(0, binds.get(), "a session was created whose cookie the browser never received");
        }

        @Test
        @DisplayName("hands out the cookie of a session whose tokens cannot be read back, and keeps no values of it")
        void shouldHandOutCookieWhenTokensAreUnreadable() {
            BffFixture fixture = augmentedBy(_ -> Map.of("tenant", "t-1"));
            tokensUnreadable.set(true);

            String cookie = fixture.login();

            assertEquals(0, fixture.sideTable.valueEntries());
            assertTrue(fixture.sessions.resolve(cookie).isPresent(), "a login or a logout can end it");
        }
    }
}
