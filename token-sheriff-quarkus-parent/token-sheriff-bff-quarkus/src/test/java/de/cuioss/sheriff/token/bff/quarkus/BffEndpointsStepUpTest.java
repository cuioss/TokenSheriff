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

import de.cuioss.sheriff.token.bff.quarkus.config.BffRuntimeConfig;
import de.cuioss.sheriff.token.client.lifecycle.StoredToken;
import de.cuioss.sheriff.token.commons.error.TransportException;
import de.cuioss.sheriff.token.session.ResolvedSession;
import de.cuioss.sheriff.token.session.SessionRecord;
import de.cuioss.test.juli.LogAsserts;
import de.cuioss.test.juli.TestLogLevel;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static de.cuioss.sheriff.token.bff.quarkus.BffFixture.get;
import static de.cuioss.sheriff.token.bff.quarkus.BffFixture.sameOriginGet;
import static de.cuioss.sheriff.token.bff.quarkus.BffFixture.stateOf;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The step-up start and return of {@code BFF-1} over {@code SESSION-8}: the cross-site refusal of the start,
 * the outcomes of the session module rendered as answers, and the clock-skew allowance a {@code max_age} of
 * {@code 0} needs.
 */
@EnableTestLogger
@DisplayName("Step-up")
class BffEndpointsStepUpTest {

    private static final String START = "acr_values=acr-high&return=%2Fapp%2Fsign";

    private static Map<String, String> on(Map<String, String> more) {
        Map<String, String> properties = new HashMap<>(more);
        properties.put(BffRuntimeConfig.STEP_UP_ENABLED, "true");
        return properties;
    }

    private static BffFixture fixture() {
        return new BffFixture(on(Map.of()));
    }

    /** The members of an ID token that satisfies {@code acr-high}, authenticated {@code ageSeconds} ago. */
    private static String elevated(long ageSeconds) {
        return "\"sid\":\"sid-1\",\"acr\":\"acr-high\",\"amr\":[\"pwd\",\"otp\"],\"auth_time\":"
                + Instant.now().minusSeconds(ageSeconds).getEpochSecond();
    }

    @Nested
    @DisplayName("Start")
    class Start {

        @Test
        @DisplayName("answers 404 when the step-up is off")
        void shouldAnswer404WhenOff() {
            BffFixture fixture = new BffFixture();

            assertEquals(404, fixture.endpoints.stepUp(sameOriginGet(fixture.login(), START)).status());
        }

        @ParameterizedTest(name = "Sec-Fetch-Site: {0}")
        @NullSource
        @ValueSource(strings = {"cross-site", "same-site", "none", "Same-Origin"})
        @DisplayName("refuses a start that is not a same-origin request, before anything is stored")
        void shouldRefuseCrossSiteStart(@Nullable String fetchSite) {
            BffFixture fixture = fixture();
            String session = fixture.login();

            BffResponse response = fixture.endpoints.stepUp(
                    new BffRequest("GET", session, START, BffFixture.SOURCE, null,
                            new BffRequest.Proof(null, fetchSite, null), ""));

            assertAll(
                    () -> assertEquals(403, response.status()),
                    () -> assertEquals(List.of("application/problem+json"),
                            response.headerValues(BffResponse.CONTENT_TYPE)),
                    () -> assertEquals(List.of(), fixture.engine.challenges,
                            "no step-up is begun, so the forged start cannot push the user's own out"),
                    () -> assertEquals(List.of("no-store"), response.headerValues(BffResponse.CACHE_CONTROL)));
            LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN,
                    BffLogMessages.WARN.STEP_UP_REFUSED.resolveIdentifierString());
        }

        @Test
        @DisplayName("redirects a same-origin start to the identity provider")
        void shouldRedirectToProvider() {
            BffFixture fixture = fixture();

            BffResponse response = fixture.endpoints.stepUp(sameOriginGet(fixture.login(), START));

            assertAll(
                    () -> assertEquals(302, response.status()),
                    () -> assertEquals(List.of(BffFixture.ISSUER + "/authorize?step-up=true&state="
                            + fixture.engine.contexts.getLast().state()), response.headerValues(BffResponse.LOCATION)),
                    () -> assertEquals("acr-high", fixture.engine.challenges.getFirst().getAcrValues().orElseThrow()),
                    () -> assertEquals(List.of("no-referrer"), response.headerValues("Referrer-Policy")));
        }

        @Test
        @DisplayName("redirects to the return address when the session already satisfies the challenge")
        void shouldReturnWhenSatisfied() {
            BffFixture fixture = fixture();

            BffResponse response = fixture.endpoints.stepUp(
                    sameOriginGet(fixture.login(), "acr_values=acr-login&return=%2Fapp%2Fsign"));

            assertEquals(302, response.status());
            assertEquals(List.of("/app/sign"), response.headerValues(BffResponse.LOCATION));
            assertEquals(List.of(), fixture.engine.challenges, "the identity provider is not asked");
        }

        @Test
        @DisplayName("answers 401 without a session")
        void shouldAnswer401WithoutSession() {
            assertEquals(401, fixture().endpoints.stepUp(sameOriginGet(null, START)).status());
        }

        @Test
        @DisplayName("answers 403 for a session of another issuer")
        void shouldAnswer403ForOtherIssuer() {
            BffFixture fixture = fixture();
            fixture.engine.issuer = "https://other-issuer.example.com";

            assertEquals(403, fixture.endpoints.stepUp(sameOriginGet(fixture.login(), START)).status());
        }

        @ParameterizedTest(name = "{0}")
        @ValueSource(strings = {"return=%2Fapp", "max_age=soon", "max_age=-1", "acr_values=a&acr_values=b"})
        @DisplayName("answers 400 for a challenge that cannot be evaluated")
        void shouldAnswer400ForUnusableChallenge(String query) {
            BffFixture fixture = fixture();

            BffResponse response = fixture.endpoints.stepUp(sameOriginGet(fixture.login(), query));

            assertEquals(400, response.status());
            LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN,
                    BffLogMessages.WARN.STEP_UP_REFUSED.resolveIdentifierString());
        }

        @Test
        @DisplayName("answers 503 with Retry-After when the transaction store is at its bound")
        void shouldAnswer503WhenTransactionStoreIsFull() {
            BffFixture fixture = new BffFixture(on(Map.of(BffRuntimeConfig.STEP_UP_MAX_TRANSACTIONS, "1")));
            fixture.endpoints.stepUp(sameOriginGet(fixture.login(), START));
            fixture.engine.subject = "sub-bob";

            BffResponse response = fixture.endpoints.stepUp(sameOriginGet(fixture.login(), START));

            assertEquals(503, response.status());
            assertEquals(List.of("60"), response.headerValues("Retry-After"));
        }

        @Test
        @DisplayName("answers 502 when the identity provider cannot be reached")
        void shouldAnswer502WhenProviderIsUnreachable() {
            BffFixture fixture = fixture();
            String session = fixture.login();
            fixture.engine.authorizeFailure = new TransportException("discovery failed");

            assertEquals(502, fixture.endpoints.stepUp(sameOriginGet(session, START)).status());
        }
    }

    @Nested
    @DisplayName("Return")
    class Return {

        /** Starts a step-up and answers the query of its return. */
        private static String returnQuery(BffFixture fixture, String session, String startQuery) {
            return "code=c2&state=" + stateOf(fixture.endpoints.stepUp(sameOriginGet(session, startQuery)));
        }

        @Test
        @DisplayName("completes at the callback path and redirects to the address the step-up was started for")
        void shouldCompleteAtCallback() {
            BffFixture fixture = fixture();
            String session = fixture.login();
            String query = returnQuery(fixture, session, START);
            fixture.engine.idTokenMembers = elevated(5);

            BffResponse response = fixture.endpoints.callback(get(session, query));

            assertAll(
                    () -> assertEquals(302, response.status()),
                    () -> assertEquals(List.of("/app/sign"), response.headerValues(BffResponse.LOCATION)),
                    () -> assertEquals(1, response.headerValues(BffResponse.SET_COOKIE).size(),
                            "the session cookie is issued again"),
                    () -> assertEquals(List.of("no-store"), response.headerValues(BffResponse.CACHE_CONTROL)));
            LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.INFO,
                    BffLogMessages.INFO.STEP_UP_COMPLETED.resolveIdentifierString());
        }

        @Test
        @DisplayName("accepts a max_age of 0 for an authentication made after the step-up started, with no allowance")
        void shouldAcceptMaxAgeZeroForNewAuthentication() {
            BffFixture fixture = fixture();
            String session = fixture.login();
            String query = returnQuery(fixture, session, "max_age=0&return=%2Fapp%2Fsign");
            fixture.engine.idTokenMembers = elevated(0);

            BffResponse response = fixture.endpoints.callback(get(session, query));

            assertEquals(302, response.status(), "the default allows no clock skew, and max_age=0 needs none");
            assertEquals(0, fixture.engine.challenges.getFirst().getMaxAge().orElseThrow());
        }

        @Test
        @DisplayName("refuses a max_age of 0 for an authentication older than the start of the step-up")
        void shouldRefuseMaxAgeZeroForOlderAuthentication() {
            BffFixture fixture = fixture();
            String session = fixture.login();
            String query = returnQuery(fixture, session, "max_age=0&return=%2Fapp%2Fsign");
            fixture.engine.idTokenMembers = elevated(5);

            BffResponse response = fixture.endpoints.callback(get(session, query));

            assertEquals(400, response.status(), "the provider answered with the authentication it already had");
        }

        @Test
        @DisplayName("widens a max_age of 0 by the configured clock-skew allowance")
        void shouldWidenMaxAgeZeroByAllowance() {
            BffFixture fixture = new BffFixture(on(Map.of(BffRuntimeConfig.STEP_UP_ALLOWED_CLOCK_SKEW, "PT30S")));
            String session = fixture.login();
            String query = returnQuery(fixture, session, "max_age=0&return=%2Fapp%2Fsign");
            fixture.engine.idTokenMembers = elevated(5);

            BffResponse response = fixture.endpoints.callback(get(session, query));

            assertEquals(302, response.status(), "a provider clock 5 s behind is within the 30 s allowed");
        }

        @Test
        @DisplayName("refuses a return no started step-up matches")
        void shouldRefuseUnknownTransaction() {
            BffFixture fixture = fixture();

            BffResponse response = fixture.endpoints.callback(get(fixture.login(), "code=c2&state=never-started"));

            assertEquals(400, response.status());
            assertEquals(1, fixture.engine.redemptions, "only the login's code was redeemed");
            LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN,
                    BffLogMessages.WARN.STEP_UP_REFUSED.resolveIdentifierString());
        }

        @Test
        @DisplayName("answers 401 for a return without the session")
        void shouldAnswer401WithoutSession() {
            BffFixture fixture = fixture();
            String query = returnQuery(fixture, fixture.login(), START);

            assertEquals(401, fixture.endpoints.callback(get(null, query)).status());
        }

        @Test
        @DisplayName("refuses a step-up another user completed")
        void shouldRefuseOtherSubject() {
            BffFixture fixture = fixture();
            String session = fixture.login();
            String query = returnQuery(fixture, session, START);
            fixture.engine.idTokenMembers = elevated(5);
            fixture.engine.subject = "sub-mallory";

            BffResponse response = fixture.endpoints.callback(get(session, query));

            assertEquals(400, response.status());
            assertEquals(List.of(), response.headerValues(BffResponse.SET_COOKIE));
        }

        @Test
        @DisplayName("answers 502 when the token endpoint cannot be reached")
        void shouldAnswer502WhenTokenEndpointIsUnreachable() {
            BffFixture fixture = fixture();
            String session = fixture.login();
            String query = returnQuery(fixture, session, START);
            fixture.engine.redeemFailure = new TransportException("connection refused");

            assertEquals(502, fixture.endpoints.callback(get(session, query)).status());
        }

        @Test
        @DisplayName("answers 401 when the session ended while the code was redeemed")
        void shouldAnswer401WhenSessionEndedMeanwhile() {
            BffFixture fixture = fixture();
            String session = fixture.login();
            String query = returnQuery(fixture, session, START);
            fixture.engine.idTokenMembers = elevated(5);
            fixture.engine.duringRedeem = () -> fixture.sessions.end(session);

            assertEquals(401, fixture.endpoints.callback(get(session, query)).status());
        }

        @Test
        @DisplayName("answers 409 when another write replaced the session while the code was redeemed")
        void shouldAnswer409WhenSuperseded() {
            BffFixture fixture = new BffFixture(on(Map.of()), sessions -> new DelegatingSessions(sessions) {
                @Override
                public Optional<BoundSession> reissue(ResolvedSession basis, SessionRecord replacement,
                        StoredToken tokens) {
                    return Optional.empty();
                }
            }, null);
            String session = fixture.login();
            String query = returnQuery(fixture, session, START);
            fixture.engine.idTokenMembers = elevated(5);

            BffResponse response = fixture.endpoints.callback(get(session, query));

            assertEquals(409, response.status());
            assertEquals(List.of(), response.headerValues(BffResponse.SET_COOKIE));
        }
    }

    @Nested
    @DisplayName("Return with SameSite=Strict")
    class StrictReturn {

        private static final Map<String, String> STRICT = on(Map.of(BffRuntimeConfig.SESSION_COOKIE_SAME_SITE,
                "strict"));

        @Test
        @DisplayName("the callback answers a page that navigates to the return endpoint, which completes the step-up")
        void shouldCompleteThroughNavigationPage() {
            BffFixture fixture = new BffFixture(STRICT);
            String session = fixture.login();
            String query = "code=c2&state=" + stateOf(fixture.endpoints.stepUp(sameOriginGet(session, START)));
            fixture.engine.idTokenMembers = elevated(5);

            BffResponse page = fixture.endpoints.callback(get(null, query));
            int redeemedByPage = fixture.engine.redemptions - 1;
            BffResponse completed = fixture.endpoints.stepUpReturn(get(session, query));

            String body = page.body();
            assertNotNull(body);
            assertAll(
                    () -> assertEquals(200, page.status()),
                    () -> assertTrue(body.contains("content=\"0;url=/auth/step-up/return?"
                            + query.replace("&", "&amp;") + "\""), body),
                    () -> assertEquals(0, redeemedByPage,
                            "the page redeems nothing: the request it answers carries no Strict cookie"),
                    () -> assertEquals(302, completed.status()),
                    () -> assertEquals(List.of("/app/sign"), completed.headerValues(BffResponse.LOCATION)));
        }

        @Test
        @DisplayName("the page names the return endpoint below the path the application is mounted under")
        void shouldPrefixMountPointOnNavigationPage() {
            BffFixture fixture = new BffFixture(STRICT);
            String query = "code=c2&state=s2";

            BffResponse page = fixture.endpoints.callback(
                    new BffRequest("GET", null, query, BffFixture.SOURCE, null, BffRequest.Proof.NONE, "/app"));

            String body = page.body();
            assertNotNull(body);
            assertTrue(body.contains("content=\"0;url=/app/auth/step-up/return?code=c2&amp;state=s2\""), body);
        }

        @Test
        @DisplayName("the return endpoint answers 404 when the step-up is off")
        void shouldAnswer404WhenOff() {
            BffFixture fixture = new BffFixture();

            assertEquals(404, fixture.endpoints.stepUpReturn(get(null, "code=c2&state=s")).status());
        }

        @Test
        @DisplayName("the return endpoint refuses a query that repeats a parameter")
        void shouldRefuseRepeatedParameter() {
            BffFixture fixture = new BffFixture(STRICT);

            BffResponse response = fixture.endpoints.stepUpReturn(
                    get(fixture.login(), "code=c2&state=s&state=t"));

            assertEquals(400, response.status());
            LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN,
                    BffLogMessages.WARN.STEP_UP_REFUSED.resolveIdentifierString());
        }
    }
}
