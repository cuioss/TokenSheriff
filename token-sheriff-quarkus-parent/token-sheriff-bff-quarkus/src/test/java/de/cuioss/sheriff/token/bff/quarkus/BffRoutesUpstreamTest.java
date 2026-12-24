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
import io.vertx.core.http.HttpServerRequest;
import io.vertx.core.internal.http.HttpServerRequestInternal;
import io.vertx.core.internal.http.HttpServerRequestWrapper;
import io.vertx.core.net.SocketAddress;
import io.vertx.ext.web.Router;
import io.vertx.ext.web.handler.BodyHandler;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.UnaryOperator;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The routes behind what a server puts in front of them: a body handler of the whole application that read
 * the request first, and a proxy whose forwarding header the server applied or did not.
 */
@EnableTestLogger
@DisplayName("Routes behind the application's body handler and a proxy")
class BffRoutesUpstreamTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(10);
    private static final String FORM = "application/x-www-form-urlencoded";

    private final HttpClient client = HttpClient.newHttpClient();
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

    private void serve(BffFixture fixture, Router router, UnaryOperator<HttpServerRequest> front) throws Exception {
        new BffRoutes(fixture.settings, fixture.endpoints).register(router);
        server = vertx.createHttpServer().requestHandler(request -> router.handle(front.apply(request)))
                .listen(0, "127.0.0.1")
                .toCompletionStage().toCompletableFuture().get(TIMEOUT.toSeconds(), TimeUnit.SECONDS);
    }

    private HttpRequest.Builder request(String pathAndQuery) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + server.actualPort() + pathAndQuery))
                .timeout(TIMEOUT);
    }

    private int logout(String form) throws IOException, InterruptedException {
        return client.send(request("/auth/backchannel-logout").header("Content-Type", FORM)
                        .POST(HttpRequest.BodyPublishers.ofString(form)).build(),
                HttpResponse.BodyHandlers.discarding()).statusCode();
    }

    @Test
    @DisplayName("reads a logout token an application-wide body handler consumed first, up to the same limit")
    void shouldReadBodyTheApplicationConsumed() throws Exception {
        BffFixture fixture = new BffFixture(Map.of(BffRuntimeConfig.BACK_CHANNEL_LOGOUT_ENABLED, "true"),
                UnaryOperator.identity(), LogoutTokens.handler());
        Router router = Router.router(vertx);
        router.route().order(-1).handler(BodyHandler.create(false));
        serve(fixture, router, UnaryOperator.identity());

        int accepted = logout(LogoutTokens.form(LogoutTokens.logoutToken("jti-consumed")));
        int empty = logout("");
        // Many attributes, each within the server's own bound of 2048 characters.
        int oversized = logout("logout_token=x" + ("&a=" + "b".repeat(2_000)).repeat(40));

        assertAll(
                () -> assertEquals(200, accepted),
                () -> assertEquals(400, empty),
                () -> assertEquals(413, oversized));
    }

    @Test
    @DisplayName("does not warn when the server took the address from the forwarding header")
    void shouldNotWarnWhenHeaderWasApplied() throws Exception {
        serve(new BffFixture(), Router.router(vertx), Forwarded::new);

        client.send(request("/auth/login").header("X-Forwarded-For", "203.0.113.9").build(),
                HttpResponse.BodyHandlers.discarding());

        LogAsserts.assertNoLogMessagePresent(TestLogLevel.WARN, "TokenSheriffBff-107:");
    }

    @ParameterizedTest(name = "{0}: {1}")
    @DisplayName("warns when the header names another client, whatever else it names")
    @CsvSource(delimiter = '|', value = {
            "Forwarded | for=203.0.113.9;by=127.0.0.1",
            "Forwarded | proto=https;For=\"[2001:db8::7]:4711\", for=127.0.0.1",
            "X-Forwarded-For | 203.0.113.9, 127.0.0.1",
            "X-Forwarded-For | 127.0.0.11"})
    void shouldWarnWhenTheClientIsAnother(String header, String value) throws Exception {
        serve(new BffFixture(), Router.router(vertx), UnaryOperator.identity());

        client.send(request("/auth/login").header(header, value).build(), HttpResponse.BodyHandlers.discarding());

        LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN, "TokenSheriffBff-107:");
    }

    @ParameterizedTest(name = "{0}: {1}")
    @DisplayName("does not warn when the header names the address of the connection as the client")
    @CsvSource(delimiter = '|', value = {
            "Forwarded | by=203.0.113.9;for=\"127.0.0.1:4711\"",
            "Forwarded | by=203.0.113.9",
            "X-Forwarded-For | 127.0.0.1, 203.0.113.9"})
    void shouldNotWarnWhenTheClientIsTheConnection(String header, String value) throws Exception {
        serve(new BffFixture(), Router.router(vertx), UnaryOperator.identity());

        client.send(request("/auth/login").header(header, value).build(), HttpResponse.BodyHandlers.discarding());

        LogAsserts.assertNoLogMessagePresent(TestLogLevel.WARN, "TokenSheriffBff-107:");
    }

    /** A request whose address a server took from the header of a proxy it trusts. */
    private static final class Forwarded extends HttpServerRequestWrapper {

        private Forwarded(HttpServerRequest request) {
            super((HttpServerRequestInternal) request);
        }

        @Override
        public SocketAddress remoteAddress() {
            return SocketAddress.inetSocketAddress(4711, "203.0.113.9");
        }
    }
}
