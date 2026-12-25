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

import de.cuioss.sheriff.token.bff.quarkus.config.BffConfigMapper;
import de.cuioss.sheriff.token.bff.quarkus.config.BffRuntimeConfig;
import de.cuioss.sheriff.token.client.quarkus.config.ClientRuntimeConfig;
import de.cuioss.sheriff.token.session.SessionRefreshOutcome;
import io.quarkus.vertx.http.runtime.security.HttpCredentialTransport;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link BffAuthenticationMechanism} on a real Vert.x HTTP server ({@code BFF-5}): the identity of a request
 * with a session, the challenge of one without, the session-info path it leaves alone, and that its work
 * runs off the event loop ({@code BFF-10}).
 */
@DisplayName("Identity filter")
class BffAuthenticationMechanismTest {

    private static final String SESSION_INFO = "/auth/session";

    @Test
    @DisplayName("gives a request with a session its identity: subject, groups as roles, identity values")
    void shouldAuthenticateBySession() throws Exception {
        try (ProtectedApplication application = new ProtectedApplication(Map.of())) {
            String session = application.fixture.login();
            Instant before = application.idleDeadline(session);

            HttpResponse<String> response = application.send(application.request("/api/documents")
                    .header("Cookie", session));

            assertAll(
                    () -> assertEquals(200, response.statusCode()),
                    () -> assertEquals("sub=" + BffFixture.SUBJECT + ";roles=[g-login];acr=acr-login", response.body()),
                    () -> assertTrue(application.idleDeadline(session).isAfter(before),
                            "the admitted request is recorded as an access"));
        }
    }

    @Test
    @DisplayName("resolves, refreshes and records off the event loop")
    void shouldWorkOffTheEventLoop() throws Exception {
        try (ProtectedApplication application = new ProtectedApplication(Map.of())) {
            String session = application.fixture.login();

            application.send(application.request("/api/documents").header("Cookie", session));

            assertEquals(1, application.refreshThreads.size());
            assertFalse(application.refreshThreads.getFirst().contains("eventloop"),
                    "a refresh calls the identity provider and blocks: " + application.refreshThreads);
        }
    }

    @Test
    @DisplayName("challenges an API call without a session with 401 and the login address in the body")
    void shouldChallengeApiCall() throws Exception {
        try (ProtectedApplication application = new ProtectedApplication(Map.of())) {
            HttpResponse<String> response = application.send(application.request("/api/documents?a=%22x")
                    .header("Accept", "application/json").header("Sec-Fetch-Mode", "cors"));

            assertAll(
                    () -> assertEquals(401, response.statusCode()),
                    () -> assertEquals("{\"type\":\"https://cuioss.github.io/TokenSheriff/problems/no-session\","
                            + "\"title\":\"No live session\",\"status\":401,"
                            + "\"detail\":\"The request carries no live session.\",\"login\":\"/auth/login\"}",
                            response.body(), "a constant body: nothing of the request is echoed"),
                    () -> assertEquals(List.of("application/problem+json"),
                            response.headers().allValues("Content-Type")),
                    () -> assertEquals(List.of("no-store"), response.headers().allValues("Cache-Control")),
                    () -> assertEquals(List.of(), response.headers().allValues("Location")));
        }
    }

    @ParameterizedTest(name = "Sec-Fetch-Mode {0}, Accept {1}")
    @CsvSource(nullValues = "-", value = {"navigate, -", "navigate, application/json",
            "-, 'text/html,application/xhtml+xml;q=0.9'"})
    @DisplayName("redirects a navigation without a session to the login start, with its address to return to")
    void shouldRedirectNavigation(String mode, String accept) throws Exception {
        try (ProtectedApplication application = new ProtectedApplication(Map.of())) {
            HttpRequest.Builder request = application.request("/api/documents?rev=3&x=a%20b");
            if (mode != null) {
                request.header("Sec-Fetch-Mode", mode);
            }
            if (accept != null) {
                request.header("Accept", accept);
            }

            HttpResponse<String> response = application.send(request);

            assertEquals(302, response.statusCode());
            assertEquals(List.of("/auth/login?return=%2Fapi%2Fdocuments%3Frev%3D3%26x%3Da%2520b"),
                    response.headers().allValues("Location"));
            assertEquals(List.of("no-store"), response.headers().allValues("Cache-Control"));
        }
    }

    @ParameterizedTest(name = "{0} with Sec-Fetch-Mode {1}, Accept {2}")
    @CsvSource(nullValues = "-", value = {"GET, cors, text/html", "GET, -, application/json", "GET, -, -",
            "POST, navigate, text/html"})
    @DisplayName("answers 401, never a redirect, to a request that is no navigation")
    void shouldNotRedirectApiCall(String method, String mode, String accept) throws Exception {
        try (ProtectedApplication application = new ProtectedApplication(Map.of())) {
            HttpRequest.Builder request = application.request("/api/documents")
                    .method(method, HttpRequest.BodyPublishers.noBody());
            if (mode != null) {
                request.header("Sec-Fetch-Mode", mode);
            }
            if (accept != null) {
                request.header("Accept", accept);
            }

            assertEquals(401, application.send(request).statusCode());
        }
    }

    @Test
    @DisplayName("describes the challenge it sends: 401 for an API call, 302 with the login address for a navigation")
    void shouldDescribeChallenge() throws Exception {
        try (ProtectedApplication application = new ProtectedApplication(Map.of())) {
            HttpResponse<String> call = application.send(application.request("/api/documents"));
            HttpResponse<String> navigation = application.send(application.request("/api/documents")
                    .header("Sec-Fetch-Mode", "navigate"));

            assertEquals(List.of("401 Cache-Control: no-store Referrer-Policy: no-referrer"),
                    call.headers().allValues(ProtectedApplication.CHALLENGE));
            assertEquals(List.of("302 Cache-Control: no-store Location: /auth/login?return=%2Fapi%2Fdocuments"
                    + " Referrer-Policy: no-referrer"), navigation.headers().allValues(ProtectedApplication.CHALLENGE));
        }
    }

    @Test
    @DisplayName("asks for no authentication of a request whose session cookie is sent twice")
    void shouldNotAuthenticateAmbiguousCookie() throws Exception {
        try (ProtectedApplication application = new ProtectedApplication(Map.of())) {
            String session = application.fixture.login();

            HttpResponse<String> response = application.send(application.request("/api/documents")
                    .header("Cookie", session + "; " + session));

            assertEquals(401, response.statusCode());
            assertEquals(List.of(), application.refreshThreads);
        }
    }

    @Test
    @DisplayName("fails the request when the authentication fails for a reason other than a refused session")
    void shouldFailRequestOnUnexpectedFailure() throws Exception {
        try (ProtectedApplication application = new ProtectedApplication(Map.of())) {
            String session = application.fixture.login();
            application.authenticationFailure = new IllegalStateException("the session store is unavailable");

            HttpResponse<String> response = application.send(application.request("/api/documents")
                    .header("Cookie", session));

            assertEquals(500, response.statusCode(), "not served as an anonymous request");
            assertEquals(List.of(), application.reached);
        }
    }

    @Test
    @DisplayName("treats a request whose cookie names no live session as one without, and leaves the cookie alone")
    void shouldChallengeStaleCookie() throws Exception {
        try (ProtectedApplication application = new ProtectedApplication(Map.of())) {
            String session = application.fixture.login();
            application.fixture.sessions.end(session);

            HttpResponse<String> response = application.send(application.request("/api/documents")
                    .header("Cookie", session));

            assertEquals(401, response.statusCode());
            assertEquals(List.of(), response.headers().allValues("Set-Cookie"));
        }
    }

    @Test
    @DisplayName("clears the session cookie when the refresh found the session gone")
    void shouldClearCookieOfGoneSession() throws Exception {
        try (ProtectedApplication application = new ProtectedApplication(Map.of())) {
            String session = application.fixture.login();
            application.refreshOutcome = SessionRefreshOutcome.GONE;

            HttpResponse<String> response = application.send(application.request("/api/documents")
                    .header("Cookie", session));

            assertEquals(401, response.statusCode());
            assertEquals(application.fixture.sessions.clearingSetCookieHeaders(),
                    response.headers().allValues("Set-Cookie"));
        }
    }

    @Test
    @DisplayName("lets no cache store an answer of the application that clears the session cookie")
    void shouldNotStoreAnswerThatClearsCookie() throws Exception {
        try (ProtectedApplication application = new ProtectedApplication(Map.of())) {
            String session = application.fixture.login();
            application.refreshOutcome = SessionRefreshOutcome.GONE;

            HttpResponse<String> clearing = application.send(application.request("/public/page")
                    .header("Cookie", session));
            HttpResponse<String> other = application.send(application.request("/public/page"));

            assertAll(
                    () -> assertEquals("page", clearing.body()),
                    () -> assertEquals(application.fixture.sessions.clearingSetCookieHeaders(),
                            clearing.headers().allValues("Set-Cookie")),
                    () -> assertEquals(List.of("no-store"), clearing.headers().allValues("Cache-Control")),
                    () -> assertEquals(List.of("public, max-age=600"), other.headers().allValues("Cache-Control"),
                            "an answer without a cookie stays as the application made it"));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"true", "TRUE", "1", "yes", "Y", "on", "ja", "J", "si", "sim", "oui", " true ", "\tyes", "s\u0130", "\u017Fi",
            "false", " no ", "0", "no", "off", "anything"})
    @DisplayName("is found by Quarkus for exactly the values that switch the extension on")
    void shouldBeLookedUpForEveryTrueValue(String value) {
        boolean enabled = BffConfigMapper.isEnabled(BffFixture.rawConfigOf(Map.of(BffRuntimeConfig.ENABLED, value)));

        assertEquals(enabled, value.matches(BffAuthenticationMechanism.TRUE_VALUES));
    }

    @Test
    @DisplayName("authenticates on the path of a feature that is switched off: the path is the application's")
    void shouldAuthenticateOnPathOfSwitchedOffFeature() throws Exception {
        Map<String, String> under = Map.of(BffRuntimeConfig.ROOT_PATH, "/api",
                ClientRuntimeConfig.REDIRECT_URI, "https://app.example.com/api/callback");
        try (ProtectedApplication application = new ProtectedApplication(under)) {
            String session = application.fixture.login();

            HttpResponse<String> stepUp = application.send(application.request("/api/step-up")
                    .header("Cookie", session));
            HttpResponse<String> foreignPost = application.send(application.request("/api/backchannel-logout")
                    .header("Cookie", session).header("Origin", "https://evil.example")
                    .POST(HttpRequest.BodyPublishers.ofString("x=1")));

            assertEquals(200, stepUp.statusCode(), "the request has its identity");
            assertEquals(403, foreignPost.statusCode(), "the anti-CSRF check covers the application's own path");
        }
    }

    @Test
    @DisplayName("sends no clearing cookie when the refresh found the handle retired")
    void shouldNotClearCookieOfRetiredHandle() throws Exception {
        try (ProtectedApplication application = new ProtectedApplication(Map.of())) {
            String session = application.fixture.login();
            application.refreshOutcome = SessionRefreshOutcome.HANDLE_RETIRED;

            HttpResponse<String> response = application.send(application.request("/api/documents")
                    .header("Cookie", session));

            assertEquals(401, response.statusCode());
            assertEquals(List.of(), response.headers().allValues("Set-Cookie"));
        }
    }

    @Test
    @DisplayName("leaves the session-info path alone: no access recorded, no token refreshed")
    void shouldNotRenewSessionOnSessionInfoPath() throws Exception {
        try (ProtectedApplication application = new ProtectedApplication(Map.of())) {
            String session = application.fixture.login();
            Instant before = application.idleDeadline(session);

            HttpResponse<String> first = application.send(application.request(SESSION_INFO).header("Cookie", session));
            HttpResponse<String> second = application.send(application.request(SESSION_INFO).header("Cookie", session));

            assertAll(
                    () -> assertEquals(200, first.statusCode()),
                    () -> assertEquals(200, second.statusCode()),
                    () -> assertEquals(before, application.idleDeadline(session), "a poll keeps no session alive"),
                    () -> assertEquals(List.of(), application.refreshThreads));
        }
    }

    @Test
    @DisplayName("never redirects the session-info path: a navigation without a session gets 401 there")
    void shouldNeverRedirectSessionInfoPath() throws Exception {
        try (ProtectedApplication application = new ProtectedApplication(
                     Map.of(BffRuntimeConfig.SESSION_INFO_PATH, "/api/session"))) {
            HttpResponse<String> view = application.send(application.request("/api/session")
                    .header("Sec-Fetch-Mode", "navigate").header("Accept", "text/html"));

            assertEquals(401, view.statusCode());
            assertEquals(List.of(), view.headers().allValues("Location"));
            assertTrue(view.body().contains("\"status\":401"), "the view's own answer: " + view.body());
        }
    }

    @Test
    @DisplayName("does nothing while the extension is switched off")
    void shouldBeInertWhileOff() {
        BffAuthenticationMechanism mechanism = new BffAuthenticationMechanism(BffFixture.rawConfigOf(Map.of()),
                new FixedInstance<>(), new FixedInstance<>());

        assertAll(
                () -> assertNull(mechanism.authenticate(null, null).await().indefinitely()),
                () -> assertNull(mechanism.getChallenge(null).await().indefinitely()),
                () -> assertFalse(mechanism.sendChallenge(null).await().indefinitely()),
                () -> assertNull(mechanism.getCredentialTransport(null).await().indefinitely()),
                () -> assertEquals(Set.of(SessionAuthenticationRequest.class), mechanism.getCredentialTypes()));
    }

    @Test
    @DisplayName("names the session cookie as its credential transport")
    void shouldNameCookieTransport() {
        BffFixture fixture = new BffFixture();
        BffAuthenticationMechanism mechanism = new BffAuthenticationMechanism(BffFixture.configOf(Map.of()),
                new FixedInstance<>(fixture.settings), new FixedInstance<>(fixture.sessions));

        assertEquals(new HttpCredentialTransport(HttpCredentialTransport.Type.COOKIE, "__Host-sheriff-session"),
                mechanism.getCredentialTransport(null).await().indefinitely());
    }
}
