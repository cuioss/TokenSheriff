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
package de.cuioss.sheriff.token.bff.quarkus.deployment;

import de.cuioss.sheriff.token.bff.quarkus.config.BffRuntimeConfig;
import de.cuioss.sheriff.token.client.lifecycle.StoredToken;
import de.cuioss.sheriff.token.session.ServerSessionCookieBinding;
import de.cuioss.sheriff.token.session.SessionInfoOutcome;
import de.cuioss.sheriff.token.session.SessionInfoView;
import de.cuioss.sheriff.token.session.SessionRecord;
import io.quarkus.test.QuarkusExtensionTest;
import io.quarkus.test.common.http.TestHTTPResource;
import jakarta.inject.Inject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.io.IOException;
import java.net.URI;
import java.net.URL;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A started application with the extension switched on: its build steps contributed the beans, the endpoints
 * of {@code BFF-1} are served under the configured root, and the session-info endpoint of {@code BFF-9} is
 * served at its configured path with the {@code 401}, the {@code 403} and {@code no-store} of the session
 * module's view unchanged.
 */
@Tag("quarkus-boot")
@DisplayName("A started application serves the BFF endpoints")
class BffExtensionBootTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(20);

    @RegisterExtension
    static final QuarkusExtensionTest unitTest = BffBootSupport.enabledApplication()
            .overrideConfigKey(BffRuntimeConfig.ROOT_PATH, "/bff")
            .overrideConfigKey(BffRuntimeConfig.SESSION_INFO_PATH, "/api/me")
            .overrideConfigKey(BffRuntimeConfig.SESSION_INFO_ALLOWED_CLAIMS, "name,email")
            .overrideConfigKey(BffRuntimeConfig.SESSION_INFO_DEFAULT_VIEW, "name")
            .overrideConfigKey(BffRuntimeConfig.STEP_UP_ENABLED, "true");

    @TestHTTPResource("/")
    URL base;

    @Inject
    ServerSessionCookieBinding sessions;

    @Inject
    SessionInfoView sessionInfoView;

    private HttpResponse<String> send(String pathAndQuery, String... headers) throws IOException, InterruptedException {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(base.toString()).resolve(pathAndQuery))
                .timeout(TIMEOUT);
        if (headers.length > 0) {
            request.headers(headers);
        }
        try (HttpClient client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()) {
            return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
        }
    }

    private static void assertRendered(SessionInfoOutcome outcome, HttpResponse<String> response) {
        assertAll(
                () -> assertEquals(outcome.status(), response.statusCode()),
                () -> assertEquals(List.of("no-store"), response.headers().allValues("Cache-Control")),
                () -> assertAll(outcome.headers().entrySet().stream().map(header -> () -> assertEquals(
                        List.of(header.getValue()), response.headers().allValues(header.getKey()), header.getKey()))));
    }

    @Test
    @DisplayName("serves the session-info view at its configured path and renders its 401 unchanged")
    void shouldRenderSessionInfo401Unchanged() throws Exception {
        SessionInfoOutcome outcome = sessionInfoView.view(null, null);

        HttpResponse<String> response = send("/api/me");

        assertEquals(401, outcome.status());
        assertRendered(outcome, response);
        assertEquals(404, send("/bff/session").statusCode(), "the default path is not served beside the configured one");
    }

    @Test
    @DisplayName("renders the 403 of the session-info view unchanged")
    void shouldRenderSessionInfo403Unchanged() throws Exception {
        SessionRecord sessionRecord = SessionRecord.builder().iss(BffBootSupport.UNREACHABLE_ISSUER).sub("sub-alice")
                .amr(List.of()).groups(List.of()).build();
        String setCookie = sessions.bind(null, sessionRecord, new StoredToken("at-boot", null, null, null, null,
                "sub-alice")).orElseThrow().setCookieHeaders().getFirst();
        String cookie = setCookie.substring(0, setCookie.indexOf(';'));
        SessionInfoOutcome outcome = sessionInfoView.view(cookie, "phone_number");

        HttpResponse<String> response = send("/api/me?claims=phone_number", "Cookie", cookie);

        assertEquals(403, outcome.status(), "the view refuses a claim outside the configured allowlist");
        assertRendered(outcome, response);
    }

    @Test
    @DisplayName("serves the login start under the configured root: 502 while the identity provider does not answer")
    void shouldServeLoginStart() throws Exception {
        HttpResponse<String> response = send("/bff/login");

        assertAll(
                () -> assertEquals(502, response.statusCode()),
                () -> assertEquals(List.of("application/problem+json"), response.headers().allValues("Content-Type")),
                () -> assertEquals(List.of("no-store"), response.headers().allValues("Cache-Control")),
                () -> assertEquals(404, send("/auth/login").statusCode(), "the default root is not served"));
    }

    @Test
    @DisplayName("refuses a callback without the pending-login cookie")
    void shouldRefuseCallbackWithoutPendingLoginCookie() throws Exception {
        HttpResponse<String> response = send("/bff/callback?code=c1&state=s1");

        assertEquals(401, response.statusCode(),
                "no login's callback, so with the step-up on it is a step-up's return, which needs a session");
        assertTrue(response.headers().allValues("Set-Cookie").isEmpty(), "nothing is set and nothing is cleared");
    }

    @Test
    @DisplayName("never serves the logout for GET, and the step-up start only for a same-origin request")
    void shouldGuardLogoutAndStepUp() throws Exception {
        assertAll(
                () -> assertEquals(405, send("/bff/logout").statusCode()),
                () -> assertEquals(403, send("/bff/step-up?max_age=5").statusCode()),
                () -> assertEquals(401, send("/bff/step-up?max_age=5", "Sec-Fetch-Site", "same-origin").statusCode()),
                () -> assertEquals(404, send("/bff/backchannel-logout").statusCode(),
                        "the back-channel logout is off in this application"));
    }
}
