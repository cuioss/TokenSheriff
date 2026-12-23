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
import de.cuioss.sheriff.token.session.SessionRecord;
import io.quarkus.test.QuarkusExtensionTest;
import io.quarkus.test.common.http.TestHTTPResource;
import io.vertx.core.buffer.Buffer;
import io.vertx.ext.web.Router;
import io.vertx.ext.web.RoutingContext;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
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
import java.time.Instant;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A started application mounted under {@code quarkus.http.root-path}, with the anti-CSRF token switched on
 * ({@code BFF-4}): the token check resolves the session off the event loop, and the body of the request it
 * passes still reaches the application's route. The extension's own paths are told from the application's
 * under the mount point, with and without a trailing slash ({@code BFF-9}).
 */
@Tag("quarkus-boot")
@DisplayName("A started application under a root path checks the anti-CSRF token")
class BffCsrfTokenBootTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(20);
    private static final Pattern TOKEN = Pattern.compile("\"csrf_token\":\"([^\"]+)\"");
    private static final String ECHO = "/app/api/echo";
    private static final String SAME_ORIGIN = "same-origin";
    private static final String FETCH_SITE = "Sec-Fetch-Site";
    private static final String COOKIE = "Cookie";

    @RegisterExtension
    static final QuarkusExtensionTest unitTest = BffBootSupport.enabledApplication()
            .withApplicationRoot(jar -> jar.addClasses(BffBootSupport.class, EchoRoutes.class))
            .overrideConfigKey("quarkus.http.root-path", "/app")
            .overrideConfigKey(BffRuntimeConfig.CSRF_TOKEN_ENABLED, "true");

    @TestHTTPResource("/")
    URL base;

    @Inject
    ServerSessionCookieBinding sessions;

    private String session() {
        SessionRecord sessionRecord = SessionRecord.builder().iss(BffBootSupport.UNREACHABLE_ISSUER).sub("sub-alice")
                .acr("acr-1").amr(List.of("pwd")).groups(List.of("g-readers")).build();
        String setCookie = sessions.bind(null, sessionRecord,
                new StoredToken("at-1", null, null, null, null, "sub-alice")).orElseThrow().setCookieHeaders()
                .getFirst();
        return setCookie.substring(0, setCookie.indexOf(';'));
    }

    private HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create(base.toString()).resolve(path)).timeout(TIMEOUT);
    }

    private static HttpResponse<String> send(HttpRequest.Builder request) throws IOException, InterruptedException {
        try (HttpClient client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()) {
            return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
        }
    }

    private Instant idleDeadline(String cookie) {
        return sessions.resolve(cookie).orElseThrow().idleDeadline();
    }

    private String tokenOf(String cookie) throws IOException, InterruptedException {
        HttpResponse<String> view = send(request("/app/auth/session").header(COOKIE, cookie));
        Matcher matcher = TOKEN.matcher(view.body());
        assertTrue(matcher.find(), view.body());
        return matcher.group(1);
    }

    @Test
    @DisplayName("hands the body of a request with the session's token to the application's route")
    void shouldKeepBodyOfRequestWithToken() throws Exception {
        String cookie = session();
        String token = tokenOf(cookie);

        HttpResponse<String> response = send(request(ECHO).header(COOKIE, cookie)
                .header(FETCH_SITE, SAME_ORIGIN).header("X-CSRF-Token", token)
                .POST(HttpRequest.BodyPublishers.ofString("{\"amount\":42}")));

        assertEquals(200, response.statusCode());
        assertEquals("{\"amount\":42}", response.body());
    }

    @Test
    @DisplayName("refuses a same-origin POST without the token, which is no access to the session")
    void shouldRefuseRequestWithoutToken() throws Exception {
        String cookie = session();
        Instant before = idleDeadline(cookie);

        HttpResponse<String> response = send(request(ECHO).header(COOKIE, cookie)
                .header(FETCH_SITE, SAME_ORIGIN).POST(HttpRequest.BodyPublishers.ofString("{\"amount\":42}")));

        assertAll(
                () -> assertEquals(403, response.statusCode()),
                () -> assertTrue(response.body().contains("/problems/cross-site-request"), response.body()),
                () -> assertEquals(before, idleDeadline(cookie)));
    }

    @Test
    @DisplayName("counts no read of the session-info view as an access, with a trailing slash either")
    void shouldNotRenewSessionOnSessionInfoPathWithTrailingSlash() throws Exception {
        String cookie = session();
        Instant before = idleDeadline(cookie);

        HttpResponse<String> exact = send(request("/app/auth/session").header(COOKIE, cookie));
        HttpResponse<String> slashed = send(request("/app/auth/session/").header(COOKIE, cookie));

        assertAll(
                () -> assertEquals(200, exact.statusCode()),
                () -> assertTrue(List.of(200, 404).contains(slashed.statusCode()), "status " + slashed.statusCode()),
                () -> assertEquals(before, idleDeadline(cookie)));
    }

    /** A route of the application that answers the body it was sent. */
    @ApplicationScoped
    public static class EchoRoutes {

        void register(@Observes Router router) {
            router.route("/api/*").handler(EchoRoutes::echo);
        }

        private static void echo(RoutingContext context) {
            // Read as a body handler reads: Quarkus resumes the paused request when the handlers are set.
            Buffer body = Buffer.buffer();
            context.request().handler(body::appendBuffer);
            context.request().endHandler(_ -> context.response().end(body));
        }
    }
}
