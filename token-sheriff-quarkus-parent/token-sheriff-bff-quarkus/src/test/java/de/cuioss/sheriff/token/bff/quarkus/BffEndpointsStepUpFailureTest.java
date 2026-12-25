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
import de.cuioss.sheriff.token.bff.quarkus.config.BffRuntimeConfig;
import de.cuioss.sheriff.token.client.lifecycle.StoredToken;
import de.cuioss.sheriff.token.commons.error.TransportException;
import de.cuioss.sheriff.token.session.ResolvedSession;
import de.cuioss.sheriff.token.session.SessionCookieBinding.BoundSession;
import de.cuioss.sheriff.token.session.SessionRecord;
import de.cuioss.test.juli.LogAsserts;
import de.cuioss.test.juli.TestLogLevel;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static de.cuioss.sheriff.token.bff.quarkus.BffFixture.get;
import static de.cuioss.sheriff.token.bff.quarkus.BffFixture.sameOriginGet;
import static de.cuioss.sheriff.token.bff.quarkus.BffFixture.stateOf;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A step-up that fails on this side of the identity provider ({@code BFF-1}, {@code BFF-6}): a failure of
 * the application's hook or of the token store is not the browser's request at fault, and a session that was
 * re-issued never stays without its cookie.
 */
@EnableTestLogger
@DisplayName("Step-up: failures of the server")
class BffEndpointsStepUpFailureTest {

    private static final Map<String, String> STEP_UP_ON = Map.of(BffRuntimeConfig.STEP_UP_ENABLED, "true");

    /** A started step-up: the session's cookie and the query of its return. */
    private record Started(String session, String query) {
    }

    private static Started start(BffFixture fixture) {
        String session = fixture.login();
        String state = stateOf(fixture.endpoints.stepUp(
                sameOriginGet(session, "acr_values=acr-high&return=%2Fapp%2Fsign")));
        fixture.engine.idTokenMembers = "\"sid\":\"sid-1\",\"acr\":\"acr-high\",\"amr\":[\"pwd\",\"otp\"],\"auth_time\":"
                + Instant.now().minusSeconds(5).getEpochSecond();
        return new Started(session, "code=c2&state=" + state);
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"throws", "returns null"})
    @DisplayName("a return-address policy that fails at the end answers 500 with the re-issued session cookie")
    void shouldHandOutCookieWhenPolicyFails(String failure) {
        AtomicInteger asked = new AtomicInteger();
        // Asked for the login's start and end and for the step-up's start first; the fourth is the step-up's end.
        ReturnAddressPolicy policy = requested -> {
            if (asked.incrementAndGet() < 4) {
                return requested == null ? "/" : requested;
            }
            if ("throws".equals(failure)) {
                throw new UnsupportedOperationException("policy failed for " + requested);
            }
            return absent();
        };
        BffFixture fixture = new BffFixture(STEP_UP_ON, sessions -> sessions, null,
                new Application(policy, List.of(), List.of()));
        Started started = start(fixture);

        BffResponse response = fixture.endpoints.callback(get(started.session(), started.query()));

        String reissued = BffFixture.cookiePair(response, fixture.settings.sessionCookie().name());
        assertAll(
                () -> assertEquals(500, response.status()),
                () -> assertEquals(BffProblem.UNEXPECTED_FAILURE.body(), response.body()),
                () -> assertTrue(fixture.sessions.resolve(reissued).isPresent(), "the session goes on"));
        LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.ERROR,
                "TokenSheriffBff-201: Request to '/auth/callback' failed unexpectedly:");
        LogAsserts.assertNoLogMessagePresent(TestLogLevel.ERROR, "/app/sign");
    }

    @Test
    @DisplayName("the grant the step-up replaced is revoked")
    void shouldRevokeTheReplacedGrant() {
        BffFixture fixture = new BffFixture(STEP_UP_ON);
        Started started = start(fixture);

        fixture.endpoints.callback(get(started.session(), started.query()));

        assertAll(
                () -> assertEquals(1, fixture.engine.revoked.size()),
                () -> assertTrue(fixture.engine.revoked.getFirst().sameProviderSession(), "both name sid-1"));
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(classes = {TransportException.class, IllegalStateException.class})
    @DisplayName("a revocation that fails is a WARN with its type; the step-up stays completed")
    void shouldCompleteWhenRevocationFails(Class<? extends RuntimeException> type) {
        BffFixture fixture = new BffFixture(STEP_UP_ON);
        Started started = start(fixture);
        fixture.engine.revokeFailure = type == TransportException.class
                ? new TransportException("revocation of at-login failed")
                : new IllegalStateException("revocation of at-login failed");

        BffResponse response = fixture.endpoints.callback(get(started.session(), started.query()));

        String reissued = BffFixture.cookiePair(response, fixture.settings.sessionCookie().name());
        assertAll(
                () -> assertEquals(302, response.status()),
                () -> assertTrue(fixture.sessions.resolve(reissued).isPresent(), "the session goes on"));
        LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN, "TokenSheriffBff-111:");
        LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN, type.getSimpleName());
        LogAsserts.assertNoLogMessagePresent(TestLogLevel.WARN, "at-login");
    }

    /** What a policy that breaks its contract returns. */
    @SuppressWarnings("NullAway")
    private static String absent() {
        @Nullable
        String nothing = null;
        return nothing;
    }

    @Test
    @DisplayName("a token store that fails while the session is re-issued is a server error, not a refused request")
    void shouldNotAnswerTokenStoreFailureAsRefusal() {
        BffFixture fixture = new BffFixture(STEP_UP_ON, sessions -> new DelegatingSessions(sessions) {
            @Override
            public Optional<BoundSession> reissue(ResolvedSession basis, SessionRecord replacement,
                    StoredToken tokens) {
                throw new IllegalStateException("the token store does not answer");
            }
        }, null);
        Started started = start(fixture);
        BffRequest request = get(started.session(), started.query());

        // The routes answer it with the 500 problem, as they answer every failure no rule covers.
        assertThrows(IllegalStateException.class, () -> fixture.endpoints.callback(request));

        LogAsserts.assertNoLogMessagePresent(TestLogLevel.WARN, "TokenSheriffBff-105:");
    }

    @Test
    @DisplayName("an exchange that ends without an ID token stays a refused step-up")
    void shouldRefuseUnusableExchange() {
        BffFixture fixture = new BffFixture(STEP_UP_ON);
        Started started = start(fixture);
        fixture.engine.redeemFailure = new IllegalStateException("the response carries no ID token");

        assertEquals(400, fixture.endpoints.callback(get(started.session(), started.query())).status());
    }

    @Test
    @DisplayName("an ID token whose claims cannot be read into the session stays a refused step-up")
    void shouldRefuseUnreadableClaim() {
        BffFixture fixture = new BffFixture(STEP_UP_ON);
        Started started = start(fixture);
        fixture.engine.idTokenMembers = fixture.engine.idTokenMembers.replace("\"sid\":\"sid-1\"", "\"sid\":7");

        assertEquals(400, fixture.endpoints.callback(get(started.session(), started.query())).status());
    }

    @Test
    @DisplayName("a start the provider refuses for the client's authentication is an ERROR, not an outage")
    void shouldReportRefusedClientAuthenticationAtStart() {
        try (ProviderStub provider = new ProviderStub(true)) {
            provider.pushedError = "invalid_client";
            ProducedBff bff = new ProducedBff(provider.issuer(), STEP_UP_ON);
            SessionRecord sessionRecord = SessionRecord.builder().iss(provider.issuer()).sub("sub-alice")
                    .amr(List.of()).groups(List.of()).build();
            String setCookie = bff.sessions.bind(null, sessionRecord, new StoredToken("at-1", null, null, null, null,
                    "sub-alice")).orElseThrow().setCookieHeaders().getFirst();
            String cookie = setCookie.substring(0, setCookie.indexOf(';'));

            BffResponse response = bff.endpoints.stepUp(sameOriginGet(cookie, "max_age=5"));

            assertAll(
                    () -> assertEquals(400, response.status()),
                    () -> assertEquals(BffProblem.STEP_UP_REFUSED.body(), response.body()));
            LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.ERROR,
                    "TokenSheriffBff-202: The identity provider refused the client authentication during step-up start");
        }
    }
}
