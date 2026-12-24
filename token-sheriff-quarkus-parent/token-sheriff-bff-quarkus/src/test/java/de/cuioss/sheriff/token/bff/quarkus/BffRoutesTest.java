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
import io.quarkus.runtime.ShutdownEvent;
import io.vertx.core.Vertx;
import io.vertx.core.http.HttpMethod;
import io.vertx.core.http.HttpServer;
import io.vertx.ext.web.Route;
import io.vertx.ext.web.Router;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The routes of the extension on a real Vert.x HTTP server: which paths are served under the configured root,
 * and that request and response pass the adapter unchanged — the cookie header, {@code Sec-Fetch-Site}, the
 * body, and every header of the answer.
 */
@EnableTestLogger
@DisplayName("Routes on a Vert.x HTTP server")
class BffRoutesTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(10);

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

    private static Map<String, String> allOn(Map<String, String> more) {
        Map<String, String> properties = new HashMap<>(more);
        properties.put(BffRuntimeConfig.STEP_UP_ENABLED, "true");
        properties.put(BffRuntimeConfig.BACK_CHANNEL_LOGOUT_ENABLED, "true");
        return properties;
    }

    @ParameterizedTest(name = "optional features on: {0}")
    @ValueSource(booleans = {false, true})
    @DisplayName("registers exactly the paths and methods that the permissions are opened for")
    void shouldRegisterWhatThePermissionsOpen(boolean features) {
        BffFixture fixture = features
                ? new BffFixture(allOn(Map.of()), UnaryOperator.identity(), LogoutTokens.handler()) : new BffFixture();
        Router router = Router.router(vertx);
        new BffRoutes(fixture.settings, fixture.endpoints).register(router);

        Set<String> forGet = pathsOf(router, route -> Set.of(HttpMethod.GET).equals(route.methods()));
        Set<String> forEveryMethod = pathsOf(router, route -> route.methods() == null || route.methods().isEmpty());

        assertAll(
                () -> assertEquals(Set.copyOf(fixture.settings.paths().servedForGet()), forGet),
                () -> assertEquals(Set.copyOf(fixture.settings.paths().servedForEveryMethod()), forEveryMethod));
    }

    private static Set<String> pathsOf(Router router, Predicate<Route> filter) {
        return router.getRoutes().stream().filter(route -> route.getPath() != null).filter(filter)
                .map(Route::getPath).collect(Collectors.toSet());
    }

    @Test
    @DisplayName("serves the login start under the default root /auth, with every header of the answer")
    void shouldServeLoginUnderDefaultRoot() throws Exception {
        BffFixture fixture = new BffFixture();
        serve(fixture);

        HttpResponse<String> response = send(request("/auth/login?return=%2Fapp"));

        assertAll(
                () -> assertEquals(302, response.statusCode()),
                () -> assertTrue(response.headers().firstValue("Location").orElseThrow()
                        .startsWith(BffFixture.ISSUER + "/authorize?"), "the Location header"),
                () -> assertTrue(response.headers().firstValue("Set-Cookie").orElseThrow()
                        .startsWith("__Host-sheriff-login="), "the pending-login cookie"),
                () -> assertEquals(List.of("no-store"), response.headers().allValues("Cache-Control")),
                () -> assertEquals(List.of("no-referrer"), response.headers().allValues("Referrer-Policy")));
        LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.INFO,
                "TokenSheriffBff-1: BFF endpoints registered under '/auth', session-info at '/auth/session',"
                        + " session cookie SameSite=LAX");
    }

    @Test
    @DisplayName("serves the endpoints under a configured root and the session-info view at its configured path")
    void shouldServeUnderConfiguredPaths() throws Exception {
        BffFixture fixture = new BffFixture(Map.of(BffRuntimeConfig.ROOT_PATH, "/bff/v1",
                BffRuntimeConfig.SESSION_INFO_PATH, "/api/me"));
        serve(fixture);

        assertAll(
                () -> assertEquals(302, send(request("/bff/v1/login")).statusCode()),
                () -> assertEquals(401, send(request("/api/me")).statusCode()),
                () -> assertEquals(404, send(request("/auth/login")).statusCode()),
                () -> assertEquals(404, send(request("/bff/v1/session")).statusCode()));
    }

    @Test
    @DisplayName("completes a login over HTTP: the pending-login cookie comes back on the callback")
    void shouldCompleteLoginOverHttp() throws Exception {
        BffFixture fixture = new BffFixture();
        serve(fixture);
        HttpResponse<String> start = send(request("/auth/login?return=%2Fapp"));
        String pendingCookie = start.headers().firstValue("Set-Cookie").orElseThrow().split(";")[0];
        String state = BffFixture.stateOf(BffResponse.status(302)
                .header(BffResponse.LOCATION, start.headers().firstValue("Location").orElseThrow()).build());

        HttpResponse<String> callback = send(request("/auth/callback?code=c1&state=" + state)
                .header("Cookie", "other=1").header("Cookie", pendingCookie));

        String sessionCookie = callback.headers().allValues("Set-Cookie").stream()
                .filter(value -> value.startsWith("__Host-sheriff-session=")).findFirst().orElseThrow().split(";")[0];
        assertAll(
                () -> assertEquals(302, callback.statusCode()),
                () -> assertEquals("/app", callback.headers().firstValue("Location").orElseThrow()),
                () -> assertEquals(2, callback.headers().allValues("Set-Cookie").size(),
                        "the session cookie and the cleared pending-login cookie"),
                () -> assertEquals(200, send(request("/auth/session").header("Cookie", sessionCookie)).statusCode()));
    }

    @Test
    @DisplayName("renders the session-info 401 with the view's headers and body")
    void shouldRenderSessionInfoUnchanged() throws Exception {
        BffFixture fixture = new BffFixture();
        serve(fixture);
        BffResponse direct = fixture.endpoints.sessionInfo(BffFixture.get(null, null));

        HttpResponse<String> response = send(request("/auth/session"));

        assertAll(
                () -> assertEquals(401, response.statusCode()),
                () -> assertEquals(List.of("no-store"), response.headers().allValues("Cache-Control")),
                () -> assertEquals(direct.body(), response.body()),
                () -> assertAll(direct.headers().stream().map(header -> () -> assertEquals(List.of(header.value()),
                        response.headers().allValues(header.name()), header.name()))));
    }

    @Test
    @DisplayName("serves the logout for POST and answers 405 for GET")
    void shouldServeLogoutForPostOnly() throws Exception {
        BffFixture fixture = new BffFixture();
        serve(fixture);

        HttpResponse<String> get = send(request("/auth/logout"));
        HttpResponse<String> post = send(request("/auth/logout").header("Sec-Fetch-Site", "same-origin")
                .POST(HttpRequest.BodyPublishers.noBody()));

        assertEquals(405, get.statusCode());
        assertEquals(List.of("POST"), get.headers().allValues("Allow"));
        assertEquals(204, post.statusCode());
        assertEquals(List.of("no-store"), post.headers().allValues("Cache-Control"));
    }

    @Test
    @DisplayName("serves neither the step-up nor the back-channel logout while they are off")
    void shouldNotServeSwitchedOffEndpoints() throws Exception {
        serve(new BffFixture());

        assertAll(
                () -> assertEquals(404, send(request("/auth/step-up?max_age=5")).statusCode()),
                () -> assertEquals(404, send(request("/auth/step-up/return?state=s")).statusCode()),
                () -> assertEquals(404, send(request("/auth/backchannel-logout")
                        .POST(HttpRequest.BodyPublishers.ofString("logout_token=x"))).statusCode()));
    }

    @Test
    @DisplayName("hands Sec-Fetch-Site to the step-up start: 403 without it, 401 for a same-origin start without a session")
    void shouldHandFetchSiteToStepUp() throws Exception {
        serve(new BffFixture(allOn(Map.of())));

        HttpResponse<String> crossSite = send(request("/auth/step-up?max_age=5").header("Sec-Fetch-Site", "cross-site"));
        HttpResponse<String> missing = send(request("/auth/step-up?max_age=5"));
        HttpResponse<String> sameOrigin = send(request("/auth/step-up?max_age=5")
                .header("Sec-Fetch-Site", "same-origin"));
        HttpResponse<String> stepUpReturn = send(request("/auth/step-up/return?code=c&state=s"));

        assertAll(
                () -> assertEquals(403, crossSite.statusCode()),
                () -> assertEquals(403, missing.statusCode()),
                () -> assertEquals(401, sameOrigin.statusCode()),
                () -> assertEquals(401, stepUpReturn.statusCode()),
                () -> assertEquals(List.of("no-store"), crossSite.headers().allValues("Cache-Control")));
    }

    @Test
    @DisplayName("hands the form body to the back-channel logout and refuses a body above the limit")
    void shouldHandBodyToBackChannelLogout() throws Exception {
        serve(new BffFixture(allOn(Map.of()), UnaryOperator.identity(), LogoutTokens.handler()));

        HttpResponse<String> accepted = send(request("/auth/backchannel-logout")
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(LogoutTokens.form(LogoutTokens.logoutToken("jti-http")))));
        HttpResponse<String> refused = send(request("/auth/backchannel-logout")
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString("logout_token=not-a-token")));
        HttpResponse<String> oversized = send(request("/auth/backchannel-logout")
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString("logout_token=" + "a".repeat((int) BffRoutes.MAX_BODY_BYTES))));

        assertAll(
                () -> assertEquals(200, accepted.statusCode()),
                () -> assertEquals(400, refused.statusCode()),
                () -> assertEquals(413, oversized.statusCode()),
                () -> assertEquals(List.of("application/problem+json"), oversized.headers().allValues("Content-Type")),
                () -> assertEquals("{\"type\":\"https://cuioss.github.io/TokenSheriff/problems/request-refused\","
                        + "\"title\":\"Request refused\",\"status\":413,"
                        + "\"detail\":\"The request was not accepted.\"}", oversized.body()),
                () -> assertEquals(List.of("no-store"), oversized.headers().allValues("Cache-Control")));
    }

    @Test
    @DisplayName("hands the path the routes are mounted under to the endpoint: the Strict page names it")
    void shouldHandMountPointOn() throws Exception {
        BffFixture fixture = new BffFixture(allOn(Map.of(BffRuntimeConfig.SESSION_COOKIE_SAME_SITE, "strict")));
        Router bff = Router.router(vertx);
        new BffRoutes(fixture.settings, fixture.endpoints).register(bff);
        Router main = Router.router(vertx);
        main.route("/app/*").subRouter(bff);
        server = vertx.createHttpServer().requestHandler(main).listen(0, "127.0.0.1")
                .toCompletionStage().toCompletableFuture().get(TIMEOUT.toSeconds(), TimeUnit.SECONDS);

        HttpResponse<String> page = send(request("/app/auth/callback?code=c2&state=s2"));

        assertEquals(200, page.statusCode());
        assertTrue(page.body().contains("url=/app/auth/step-up/return?code=c2&amp;state=s2\""), page.body());
    }

    @Test
    @DisplayName("logs a sweep that fails by the type of its failure, never by its message")
    void shouldLogFailedSweep() {
        Runnable failing = () -> {
            throw new IllegalStateException("store-detail");
        };
        long seconds = TIMEOUT.toSeconds();

        CompletableFuture<Void> outcome = BffRoutes.sweepOnce(vertx, failing).toCompletionStage()
                .toCompletableFuture();

        ExecutionException failure = assertThrows(ExecutionException.class,
                () -> outcome.get(seconds, TimeUnit.SECONDS));
        assertInstanceOf(IllegalStateException.class, failure.getCause());
        LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN,
                "TokenSheriffBff-106: Sweep of expired sessions failed: IllegalStateException");
        LogAsserts.assertNoLogMessagePresent(TestLogLevel.WARN, "store-detail");
    }

    @Test
    @DisplayName("answers 500 with a constant problem body when an endpoint fails unexpectedly")
    void shouldAnswer500ForUnexpectedFailure() throws Exception {
        String secret = "secret-detail-of-the-failure";
        serve(new BffFixture(Map.of(), sessions -> new DelegatingSessions(sessions) {
            @Override
            public List<String> clearingSetCookieHeaders() {
                throw new UnsupportedOperationException(secret);
            }
        }, null));

        HttpResponse<String> response = send(request("/auth/logout").header("Sec-Fetch-Site", "same-origin")
                .POST(HttpRequest.BodyPublishers.noBody()));

        assertAll(
                () -> assertEquals(500, response.statusCode()),
                () -> assertEquals(BffProblem.UNEXPECTED_FAILURE.body(), response.body()),
                () -> assertEquals(List.of("application/problem+json"), response.headers().allValues("Content-Type")),
                () -> assertEquals(List.of("no-store"), response.headers().allValues("Cache-Control")));
        LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.ERROR,
                "TokenSheriffBff-201: Request to '/auth/logout' failed unexpectedly: UnsupportedOperationException");
        LogAsserts.assertNoLogMessagePresent(TestLogLevel.ERROR, secret);
    }

    @Test
    @DisplayName("the registrar registers no route while the extension is not switched on")
    void shouldRegisterNothingWhileOff() {
        Router router = Router.router(vertx);
        BffRouteRegistrar registrar = new BffRouteRegistrar(BffFixture.rawConfigOf(Map.of()), vertx,
                new FixedInstance<>(), new FixedInstance<>(), new FixedInstance<>());

        registrar.registerRoutes(router);

        assertEquals(List.of(), router.getRoutes());
    }

    @Test
    @DisplayName("registers, with every feature on, exactly the paths the session-info path is checked against")
    void shouldRegisterExactlyTheCataloguedPaths() {
        BffFixture fixture = new BffFixture(allOn(Map.of()));
        Router router = Router.router(vertx);
        Set<String> catalogued = new TreeSet<>(fixture.settings.paths().flowEndpoints());
        catalogued.add(fixture.settings.paths().sessionInfo());

        new BffRoutes(fixture.settings, fixture.endpoints).register(router);

        // The one route without a path is the anti-CSRF check, which sees every request.
        assertEquals(catalogued, router.getRoutes().stream().map(Route::getPath).filter(Objects::nonNull)
                        .collect(Collectors.toCollection(TreeSet::new)),
                "a route the catalogue does not hold could be taken by the session-info path");
    }

    @Test
    @DisplayName("the registrar registers the routes of a switched-on extension")
    void shouldRegisterRoutesWhenOn() {
        BffFixture fixture = new BffFixture();
        Router router = Router.router(vertx);
        BffRouteRegistrar registrar = new BffRouteRegistrar(BffFixture.configOf(Map.of()), vertx,
                new FixedInstance<>(fixture.settings), new FixedInstance<>(fixture.endpoints),
                new FixedInstance<>(fixture.sessionBinding));

        registrar.registerRoutes(router);

        assertEquals(List.of("/auth/login", "/auth/callback", "/auth/login/return", "/auth/logout", "/auth/session"),
                router.getRoutes().stream().map(Route::getPath).filter(Objects::nonNull).toList());
        assertTrue(registrar.isSweepScheduled(), "the tokens of an expired session are cleared only by the sweep");
        long timer = registrar.sweepTimer();

        registrar.cancelSweep(new ShutdownEvent());

        assertFalse(registrar.isSweepScheduled(), "no sweep starts on a stopping application");
        assertFalse(vertx.cancelTimer(timer), "the timer was cancelled at the stop, so nothing is left to cancel");
    }

    @Test
    @DisplayName("runs the sweep again and again, off the event loop")
    void shouldRunSweepPeriodically() throws Exception {
        CountDownLatch sweeps = new CountDownLatch(2);
        List<String> threads = new CopyOnWriteArrayList<>();

        long timer = BffRoutes.scheduleSweep(vertx, () -> {
            threads.add(Thread.currentThread().getName());
            sweeps.countDown();
        }, Duration.ofMillis(20));

        assertTrue(sweeps.await(TIMEOUT.toSeconds(), TimeUnit.SECONDS), "the sweep runs at least twice");
        assertTrue(vertx.cancelTimer(timer));
        assertTrue(threads.stream().noneMatch(name -> name.contains("eventloop")),
                "the sweep takes locks and must not block the event loop: " + threads);
    }
}
