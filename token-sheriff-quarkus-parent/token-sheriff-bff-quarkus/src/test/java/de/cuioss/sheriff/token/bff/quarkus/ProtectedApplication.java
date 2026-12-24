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

import de.cuioss.sheriff.token.session.ResolvedSession;
import de.cuioss.sheriff.token.session.SessionRefreshOutcome;
import io.quarkus.security.identity.IdentityProviderManager;
import io.quarkus.security.identity.SecurityIdentity;
import io.quarkus.security.identity.request.AuthenticationRequest;
import io.smallrye.mutiny.Uni;
import io.vertx.core.Vertx;
import io.vertx.core.http.HttpServer;
import io.vertx.ext.web.Router;
import io.vertx.ext.web.RoutingContext;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeSet;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/**
 * An application behind the extension on a real Vert.x HTTP server, wired as Quarkus wires it: the anti-CSRF
 * check first, then the authentication through {@link BffAuthenticationMechanism} and
 * {@link BffIdentityProvider}, then a route under {@code /api} that needs an identity and challenges a
 * request without one.
 */
final class ProtectedApplication implements AutoCloseable {

    /** The order Quarkus gives its authentication handler: the negative of its priority, 200. */
    static final int AUTHENTICATION_ORDER = -200;

    /** The response header that carries what {@code getChallenge} answered for the request. */
    static final String CHALLENGE = "X-Test-Challenge";

    private static final Duration TIMEOUT = Duration.ofSeconds(10);

    final BffFixture fixture;

    /** The outcome the next refresh reports. */
    volatile SessionRefreshOutcome refreshOutcome = SessionRefreshOutcome.NOT_DUE;

    /** The name of the thread of every call to the refresh, and with it of the gate. */
    final List<String> refreshThreads = new CopyOnWriteArrayList<>();

    /** A failure of the authentication that is no refused credential, for the next requests. */
    volatile RuntimeException authenticationFailure;

    /** A failure of the session lookup of the anti-CSRF token check, for the next requests. */
    volatile RuntimeException tokenCheckFailure;

    /** The method of every request that reached the application's route. */
    final List<String> reached = new CopyOnWriteArrayList<>();

    private final HttpClient client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build();
    private final Vertx vertx = Vertx.vertx();
    private final HttpServer server;

    ProtectedApplication(Map<String, String> properties) throws Exception {
        fixture = new BffFixture(properties, sessions -> new DelegatingSessions(sessions) {
            @Override
            public Optional<ResolvedSession> resolve(@Nullable String cookieHeader) {
                RuntimeException failure = tokenCheckFailure;
                if (failure != null) {
                    throw failure;
                }
                return super.resolve(cookieHeader);
            }
        }, null);
        SessionGate gate = new SessionGate(fixture.sessions, _ -> {
            refreshThreads.add(Thread.currentThread().getName());
            return refreshOutcome;
        }, fixture.sideTable, false);
        BffIdentityProvider provider = new BffIdentityProvider(new FixedInstance<>(gate));
        BffAuthenticationMechanism mechanism = new BffAuthenticationMechanism(BffFixture.configOf(properties),
                new FixedInstance<>(fixture.settings), new FixedInstance<>(fixture.sessions));
        IdentityProviderManager manager = new IdentityProviderManager() {
            @Override
            public Uni<SecurityIdentity> authenticate(AuthenticationRequest request) {
                RuntimeException failure = authenticationFailure;
                if (failure != null) {
                    return Uni.createFrom().failure(failure);
                }
                return provider.authenticate((SessionAuthenticationRequest) request,
                        work -> Uni.createFrom().completionStage(
                                () -> vertx.executeBlocking(work::get, false).toCompletionStage()));
            }

            @Override
            public SecurityIdentity authenticateBlocking(AuthenticationRequest request) {
                throw new UnsupportedOperationException();
            }
        };
        Router router = Router.router(vertx);
        new BffRoutes(fixture.settings, fixture.endpoints).register(router);
        router.route().order(AUTHENTICATION_ORDER).handler(context -> mechanism.authenticate(context, manager)
                .subscribe().with(identity -> {
            context.put(SecurityIdentity.class.getName(), identity);
            context.next();
        }, context::fail));
        router.route("/api/*").handler(context -> {
            SecurityIdentity identity = context.get(SecurityIdentity.class.getName());
            if (identity == null) {
                mechanism.getChallenge(context).subscribe().with(challenge -> context.response().putHeader(
                        CHALLENGE, challenge.status + challenge.getHeaders().entrySet().stream()
                        .map(header -> " " + header.getKey() + ": " + header.getValue()).sorted()
                        .collect(Collectors.joining())), context::fail);
                mechanism.sendChallenge(context).subscribe().with(_ -> {
                }, context::fail);
            } else {
                answer(context, identity);
            }
        });
        // A resource every request gets, which the application lets a cache store.
        router.route("/public/*").handler(context -> context.response()
                .putHeader("Cache-Control", "public, max-age=600").end("page"));
        server = vertx.createHttpServer().requestHandler(router).listen(0, "127.0.0.1")
                .toCompletionStage().toCompletableFuture().get(TIMEOUT.toSeconds(), TimeUnit.SECONDS);
    }

    private void answer(RoutingContext context, SecurityIdentity identity) {
        reached.add(context.request().method().name());
        context.response().end("sub=" + identity.getPrincipal().getName() + ";roles="
                + new TreeSet<>(identity.getRoles()) + ";acr=" + identity.getAttribute(BffIdentityProvider.ACR));
    }

    HttpRequest.Builder request(String pathAndQuery) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + server.actualPort() + pathAndQuery))
                .timeout(TIMEOUT);
    }

    HttpResponse<String> send(HttpRequest.Builder request) throws IOException, InterruptedException {
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    /** A {@code POST} to the application's route with the session cookie and these headers, as name-value pairs. */
    HttpResponse<String> post(String cookie, String... headers) throws IOException, InterruptedException {
        HttpRequest.Builder request = request("/api/documents").header("Cookie", cookie)
                .POST(HttpRequest.BodyPublishers.ofString("{\"title\":\"x\"}"));
        if (headers.length > 0) {
            request.headers(headers);
        }
        return send(request);
    }

    Instant idleDeadline(String cookie) {
        return fixture.sessions.resolve(cookie).orElseThrow(() -> new AssertionError("the session is not live"))
                .idleDeadline();
    }

    @Override
    public void close() throws Exception {
        client.close();
        vertx.close().toCompletionStage().toCompletableFuture().get(TIMEOUT.toSeconds(), TimeUnit.SECONDS);
    }
}
