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
import io.vertx.core.Vertx;
import io.vertx.core.http.HttpServer;
import io.vertx.ext.web.Router;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Two defects of the first cut of the routes, on a real Vert.x HTTP server: a login with
 * {@code SameSite=Strict} replaces the session the browser holds although the identity provider's redirect
 * carries no session cookie, and a login start behind a reverse proxy the server does not trust says so once.
 */
@EnableTestLogger
@DisplayName("Routes: a Strict login and a forwarding header")
class BffRoutesLoginTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(10);
    private static final String SESSION_COOKIE = "__Host-sheriff-session=";

    private final HttpClient client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build();
    private Vertx vertx;
    private HttpServer server;

    @BeforeEach
    void startVertx() {
        vertx = Vertx.vertx();
    }

    @AfterEach
    void stopVertx() throws Exception {
        client.close();
        vertx.close().toCompletionStage().toCompletableFuture().get(TIMEOUT.toSeconds(), TimeUnit.SECONDS);
    }

    private void serve(BffFixture fixture) throws Exception {
        Router router = Router.router(vertx);
        new BffRoutes(fixture.settings, fixture.endpoints).register(router);
        server = vertx.createHttpServer().requestHandler(router).listen(0, "127.0.0.1")
                .toCompletionStage().toCompletableFuture().get(TIMEOUT.toSeconds(), TimeUnit.SECONDS);
    }

    private HttpRequest.Builder request(String pathAndQuery) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + server.actualPort() + pathAndQuery))
                .timeout(TIMEOUT);
    }

    private HttpResponse<String> send(HttpRequest.Builder request) throws IOException, InterruptedException {
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static String cookie(HttpResponse<String> response, String prefix) {
        return response.headers().allValues("Set-Cookie").stream().filter(value -> value.startsWith(prefix))
                .findFirst().orElseThrow(() -> new AssertionError("no Set-Cookie for " + prefix)).split(";")[0];
    }

    /** The address a navigation page sends the browser to. */
    private static String targetOf(HttpResponse<String> page) {
        String body = page.body();
        int start = body.indexOf("href=\"") + "href=\"".length();
        return body.substring(start, body.indexOf('"', start)).replace("&amp;", "&");
    }

    private String stateOf(HttpResponse<String> start) {
        return BffFixture.stateOf(BffResponse.status(302)
                .header(BffResponse.LOCATION, start.headers().firstValue("Location").orElseThrow()).build());
    }

    @Test
    @DisplayName("a Strict login replaces the session the browser holds, although the callback carries no session cookie")
    void shouldReplaceHeldSessionWithStrict() throws Exception {
        BffFixture fixture = new BffFixture(Map.of(BffRuntimeConfig.SESSION_COOKIE_SAME_SITE, "strict"));
        serve(fixture);
        String held = fixture.login();
        HttpResponse<String> start = send(request("/auth/login?return=%2Fapp").header("Cookie", held));
        String pending = cookie(start, "__Host-sheriff-login=");

        // The identity provider's redirect is cross-site: the browser sends the Lax pending-login cookie only.
        HttpResponse<String> callback = send(request("/auth/callback?code=c1&state=" + stateOf(start))
                .header("Cookie", pending));
        // The page's navigation is same-site: the browser sends the Strict session cookie too.
        HttpResponse<String> completed = send(request(targetOf(callback)).header("Cookie", held + "; " + pending));

        String replaced = cookie(completed, SESSION_COOKIE);
        assertAll(
                () -> assertEquals(200, callback.statusCode(), "a page, since a redirect would not be same-site"),
                () -> assertTrue(callback.headers().allValues("Set-Cookie").isEmpty(),
                        "the cross-site request completes nothing"),
                () -> assertEquals(302, completed.statusCode()),
                () -> assertEquals("/app", completed.headers().firstValue("Location").orElseThrow()),
                () -> assertNotEquals(held, replaced),
                () -> assertEquals(401, send(request("/auth/session").header("Cookie", held)).statusCode(),
                        "the session the browser held is ended"),
                () -> assertEquals(200, send(request("/auth/session").header("Cookie", replaced)).statusCode()));
    }

    @Test
    @DisplayName("a login start alone ends no session, whatever cookie it carries")
    void shouldNotEndSessionAtLoginStart() throws Exception {
        BffFixture fixture = new BffFixture(Map.of(BffRuntimeConfig.SESSION_COOKIE_SAME_SITE, "strict"));
        serve(fixture);
        String held = fixture.login();

        HttpResponse<String> start = send(request("/auth/login").header("Cookie", held));

        assertEquals(302, start.statusCode());
        assertEquals(200, send(request("/auth/session").header("Cookie", held)).statusCode());
    }

    @Test
    @DisplayName("warns once, without the header's value, when a login start carries a forwarding header that is not honoured")
    void shouldWarnOnceAboutUnhonouredForwardingHeader() throws Exception {
        BffFixture fixture = new BffFixture(Map.of(BffRuntimeConfig.PENDING_LOGIN_MAX_PER_SOURCE, "1"));
        serve(fixture);

        HttpResponse<String> first = send(request("/auth/login").header("X-Forwarded-For", "203.0.113.9"));
        HttpResponse<String> second = send(request("/auth/login").header("Forwarded", "for=203.0.113.10"));
        HttpResponse<String> firstCallback = send(request("/auth/callback?code=c1&state=" + stateOf(first))
                .header("Cookie", cookie(first, "__Host-sheriff-login=")));
        HttpResponse<String> secondCallback = send(request("/auth/callback?code=c2&state=" + stateOf(second))
                .header("Cookie", cookie(second, "__Host-sheriff-login=")));

        assertAll(
                () -> assertEquals(302, first.statusCode()),
                () -> assertEquals(302, second.statusCode()),
                () -> assertEquals(400, firstCallback.statusCode(), "both starts count against the address of the"
                        + " connection, so the second replaced the first; the header never becomes the source key"),
                () -> assertEquals(302, secondCallback.statusCode()));
        LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN, "TokenSheriffBff-107:");
        LogAsserts.assertNoLogMessagePresent(TestLogLevel.WARN, "203.0.113");
    }

    @Test
    @DisplayName("a return address changed in the pending-login cookie is put to the policy before the redirect")
    void shouldCheckAddressOfForgedCookieAtCompletion() {
        BffFixture fixture = new BffFixture();
        BffResponse start = fixture.endpoints.login(BffFixture.get(null, "return=%2Fapp"));
        String pending = BffFixture.cookiePair(start, PendingLoginCookie.NAME);
        String forged = pending.substring(0, pending.lastIndexOf('.') + 1) + Base64.getUrlEncoder()
                .withoutPadding().encodeToString("https://evil.example/".getBytes(StandardCharsets.UTF_8));

        BffResponse callback = fixture.endpoints.callback(BffFixture.get(forged,
                "code=c1&state=" + BffFixture.stateOf(start)));

        assertEquals(302, callback.status());
        assertEquals(List.of("/"), callback.headerValues(BffResponse.LOCATION));
    }

    @Test
    @DisplayName("does not warn about a forwarding header the server honours")
    void shouldNotWarnAboutHonouredForwardingHeader() throws Exception {
        BffFixture fixture = new BffFixture();
        Router router = Router.router(vertx);
        new BffRoutes(fixture.settings, fixture.endpoints, true).register(router);
        server = vertx.createHttpServer().requestHandler(router).listen(0, "127.0.0.1")
                .toCompletionStage().toCompletableFuture().get(TIMEOUT.toSeconds(), TimeUnit.SECONDS);

        assertEquals(302, send(request("/auth/login").header("X-Forwarded-For", "203.0.113.9")).statusCode());

        LogAsserts.assertNoLogMessagePresent(TestLogLevel.WARN, "TokenSheriffBff-107:");
    }

    @Test
    @DisplayName("answers 500 with a problem body, and nothing of the session, when a contributor of the view fails")
    void shouldAnswer500WhenContributorFails() throws Exception {
        BffFixture fixture = new BffFixture(Map.of(), sessions -> sessions, null,
                new BffFixture.Application(ReturnAddresses::checked, List.of(), List.of(_ -> {
                    throw new IllegalStateException("contributor failed for " + BffFixture.SUBJECT);
                })));
        serve(fixture);

        HttpResponse<String> view = send(request("/auth/session").header("Cookie", fixture.login()));

        assertAll(
                () -> assertEquals(500, view.statusCode()),
                () -> assertTrue(view.body().contains("\"status\":500"), view.body()),
                () -> assertFalse(view.body().contains(BffFixture.SUBJECT), view.body()));
        LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.ERROR, "TokenSheriffBff-201:");
        LogAsserts.assertNoLogMessagePresent(TestLogLevel.ERROR, BffFixture.SUBJECT);
    }

    @Test
    @DisplayName("does not warn about a login start without a forwarding header")
    void shouldNotWarnWithoutForwardingHeader() throws Exception {
        BffFixture fixture = new BffFixture();
        serve(fixture);

        assertEquals(302, send(request("/auth/login")).statusCode());

        LogAsserts.assertNoLogMessagePresent(TestLogLevel.WARN, "TokenSheriffBff-107:");
    }
}
