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
import de.cuioss.test.juli.LogAsserts;
import de.cuioss.test.juli.TestLogLevel;
import de.cuioss.test.juli.junit5.EnableTestLogger;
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

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The anti-CSRF check on the application's own paths, on a real Vert.x HTTP server ({@code BFF-4}): what it
 * refuses, what it passes, its two exceptions, and that a request it refuses is neither authenticated nor
 * counted as an access.
 */
@EnableTestLogger
@DisplayName("Routes: the anti-CSRF check of the application's paths")
class BffRoutesCsrfTest {

    private static final String ORIGIN = "Origin";
    private static final String FETCH_SITE = "Sec-Fetch-Site";
    private static final String EVIL = "https://evil.example";

    @ParameterizedTest(name = "{0}: {1}")
    @CsvSource({"Origin, https://evil.example", "Origin, null", "Sec-Fetch-Site, cross-site",
            "Sec-Fetch-Site, same-site", "X-Unrelated, 1"})
    @DisplayName("refuses an unsafe request of a session from a foreign origin, or with neither proof, with 403")
    void shouldRefuseUnsafeRequest(String header, String value) throws Exception {
        try (ProtectedApplication application = new ProtectedApplication(Map.of())) {
            String session = application.fixture.login();
            Instant before = application.idleDeadline(session);

            HttpResponse<String> response = application.post(session, header, value);

            assertAll(
                    () -> assertEquals(403, response.statusCode()),
                    () -> assertEquals(BffProblem.CROSS_SITE_REQUEST.body(), response.body()),
                    () -> assertEquals(List.of("no-store"), response.headers().allValues("Cache-Control")),
                    () -> assertEquals(List.of(), response.headers().allValues("Set-Cookie")),
                    () -> assertEquals(List.of(), application.reached, "the application never sees the request"),
                    () -> assertEquals(List.of(), application.refreshThreads,
                            "a refused request is not authenticated, so it starts no token refresh"),
                    () -> assertEquals(before, application.idleDeadline(session),
                            "a refused request does not move the idle deadline"));
            LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN, "TokenSheriffBff-108:");
            LogAsserts.assertNoLogMessagePresent(TestLogLevel.WARN, EVIL);
        }
    }

    @ParameterizedTest(name = "{0}: {1}")
    @CsvSource({"Sec-Fetch-Site, same-origin", "Origin, https://app.example.com"})
    @DisplayName("passes an unsafe request of a session from this origin, which then counts as an access")
    void shouldPassSameOriginRequest(String header, String value) throws Exception {
        try (ProtectedApplication application = new ProtectedApplication(Map.of())) {
            String session = application.fixture.login();
            Instant before = application.idleDeadline(session);

            HttpResponse<String> response = application.post(session, header, value);

            assertAll(
                    () -> assertEquals(200, response.statusCode()),
                    () -> assertEquals(List.of("POST"), application.reached),
                    () -> assertTrue(application.idleDeadline(session).isAfter(before),
                            "the admitted request moves the idle deadline"));
        }
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"GET", "HEAD", "OPTIONS"})
    @DisplayName("passes a safe method whatever origin it names")
    void shouldPassSafeMethod(String method) throws Exception {
        try (ProtectedApplication application = new ProtectedApplication(Map.of())) {
            String session = application.fixture.login();

            HttpResponse<String> response = application.send(application.request("/api/documents")
                    .header("Cookie", session).header(ORIGIN, EVIL).header(FETCH_SITE, "cross-site")
                    .method(method, HttpRequest.BodyPublishers.noBody()));

            assertEquals(200, response.statusCode());
            assertEquals(List.of(method), application.reached);
        }
    }

    @Test
    @DisplayName("checks no request that carries no session cookie: it rides on no session and gets no identity")
    void shouldNotCheckRequestWithoutSessionCookie() throws Exception {
        try (ProtectedApplication application = new ProtectedApplication(Map.of())) {
            HttpResponse<String> response = application.post("other=1", ORIGIN, EVIL);

            assertEquals(401, response.statusCode(), "challenged for a login, not refused as cross-site");
            assertEquals(List.of(), application.reached);
        }
    }

    @Test
    @DisplayName("checks a request whose session cookie is unreadable or doubled: the name decides, not the value")
    void shouldCheckByCookieName() throws Exception {
        try (ProtectedApplication application = new ProtectedApplication(Map.of())) {
            String session = application.fixture.login();

            assertEquals(403, application.post("__Host-sheriff-session=garbage", ORIGIN, EVIL).statusCode());
            assertEquals(403, application.post(session + "; " + session, ORIGIN, EVIL).statusCode());
            assertEquals(403, application.post(session.replace("=", " ="), ORIGIN, EVIL).statusCode(),
                    "the session module reads a name with blanks around it too");
            assertEquals(403, application.post("__Host-sheriff-session", ORIGIN, EVIL).statusCode());
        }
    }

    @Test
    @DisplayName("with the token enabled, refuses a same-origin request without the session's token and passes one with it")
    void shouldAskForToken() throws Exception {
        try (ProtectedApplication application = new ProtectedApplication(
                     Map.of(BffRuntimeConfig.CSRF_TOKEN_ENABLED, "true"))) {
            String session = application.fixture.login();
            String token = application.fixture.csrfTokens
                    .csrfToken(application.fixture.sessions.resolve(session).orElseThrow()).orElseThrow();
            Instant before = application.idleDeadline(session);

            HttpResponse<String> missing = application.post(session, FETCH_SITE, "same-origin");
            HttpResponse<String> wrong = application.post(session, FETCH_SITE, "same-origin", "X-CSRF-Token", "A" + token);
            Instant afterRefusals = application.idleDeadline(session);
            HttpResponse<String> right = application.post(session, FETCH_SITE, "same-origin", "X-CSRF-Token", token);

            assertAll(
                    () -> assertEquals(403, missing.statusCode()),
                    () -> assertEquals(403, wrong.statusCode()),
                    () -> assertEquals(before, afterRefusals),
                    () -> assertEquals(200, right.statusCode()),
                    () -> assertEquals(List.of("POST"), application.reached));
        }
    }

    @Test
    @DisplayName("fails the request, and never passes it, when the token check itself fails")
    void shouldFailClosedWhenTokenCheckFails() throws Exception {
        try (ProtectedApplication application = new ProtectedApplication(
                     Map.of(BffRuntimeConfig.CSRF_TOKEN_ENABLED, "true"))) {
            String session = application.fixture.login();
            String token = application.fixture.csrfTokens
                    .csrfToken(application.fixture.sessions.resolve(session).orElseThrow()).orElseThrow();
            application.tokenCheckFailure = new IllegalStateException("the session store is unavailable");

            HttpResponse<String> response = application.post(session, FETCH_SITE, "same-origin", "X-CSRF-Token", token);

            assertEquals(500, response.statusCode());
            assertEquals(List.of(), application.reached);
        }
    }

    @ParameterizedTest(name = "POST {0}")
    @ValueSource(strings = {"/auth/login", "/auth/session", "/auth/session/", "/auth/step-up"})
    @DisplayName("checks an unsafe request to a path of the extension that serves GET only, or serves nothing")
    void shouldCheckUnsafeRequestToOwnPath(String path) throws Exception {
        try (ProtectedApplication application = new ProtectedApplication(Map.of())) {
            String session = application.fixture.login();

            HttpResponse<String> response = application.send(application.request(path).header("Cookie", session)
                    .header(ORIGIN, EVIL).POST(HttpRequest.BodyPublishers.noBody()));

            assertEquals(403, response.statusCode());
            assertEquals(BffProblem.CROSS_SITE_REQUEST.body(), response.body());
        }
    }

    @Test
    @DisplayName("exception: the authorization callback is reached cross-site, and is protected by its own checks")
    void shouldNotCheckCallback() throws Exception {
        try (ProtectedApplication application = new ProtectedApplication(Map.of())) {
            String session = application.fixture.login();

            HttpResponse<String> response = application.send(application.request("/auth/callback?code=c&state=s")
                    .header("Cookie", session).header(ORIGIN, EVIL).header(FETCH_SITE, "cross-site"));

            assertEquals(400, response.statusCode());
            assertEquals(BffProblem.LOGIN_REFUSED.body(), response.body(),
                    "refused for the missing pending-login cookie of its state, not as a cross-site request");
        }
    }

    @Test
    @DisplayName("exception: the back-channel receiver is reached without any proof, and is protected by its token")
    void shouldNotCheckBackChannelLogout() throws Exception {
        try (ProtectedApplication application = new ProtectedApplication(
                     Map.of(BffRuntimeConfig.BACK_CHANNEL_LOGOUT_ENABLED, "true"))) {
            String session = application.fixture.login();

            HttpResponse<String> response = application.send(application.request("/auth/backchannel-logout")
                    .header("Cookie", session).header(ORIGIN, EVIL)
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(HttpRequest.BodyPublishers.ofString("logout_token=x.y.z")));

            assertNotEquals(403, response.statusCode());
            assertEquals(200, application.fixture.endpoints.sessionInfo(BffFixture.get(session, null)).status(),
                    "a forged call ends no session");
        }
    }

    @Test
    @DisplayName("the logout is checked by its endpoint, also for a request without a session cookie")
    void shouldCheckLogoutWithoutCookie() throws Exception {
        try (ProtectedApplication application = new ProtectedApplication(Map.of())) {
            HttpResponse<String> foreign = application.send(application.request("/auth/logout")
                    .header(ORIGIN, EVIL).POST(HttpRequest.BodyPublishers.noBody()));
            HttpResponse<String> own = application.send(application.request("/auth/logout")
                    .header(FETCH_SITE, "same-origin").POST(HttpRequest.BodyPublishers.noBody()));

            assertEquals(403, foreign.statusCode());
            assertEquals(List.of(), foreign.headers().allValues("Set-Cookie"));
            assertEquals(204, own.statusCode());
        }
    }
}
