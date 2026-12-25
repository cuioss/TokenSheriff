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

import de.cuioss.sheriff.token.bff.quarkus.BffLogMessages.ERROR;
import de.cuioss.sheriff.token.bff.quarkus.BffLogMessages.INFO;
import de.cuioss.sheriff.token.bff.quarkus.BffLogMessages.WARN;
import de.cuioss.sheriff.token.bff.quarkus.config.BffSettings;
import de.cuioss.tools.logging.CuiLogger;
import io.vertx.core.Future;
import io.vertx.core.Vertx;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.http.HttpServerRequest;
import io.vertx.core.http.HttpServerResponse;
import io.vertx.core.net.SocketAddress;
import io.vertx.ext.web.Route;
import io.vertx.ext.web.Router;
import io.vertx.ext.web.RoutingContext;
import org.jspecify.annotations.Nullable;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;

/**
 * Registers the endpoints of {@link BffEndpoints} as routes ({@code BFF-1}), applies the anti-CSRF check to
 * the application's own paths ({@code BFF-4}) and schedules the sweep of expired sessions.
 * <p>
 * The routes are registered when the application starts, from the configured paths, so the root path and
 * the session-info path are runtime configuration. Each endpoint runs on a worker thread: a login, a
 * callback and a logout call the identity provider and block. The adapter does three things and decides
 * nothing: it reads the request into a {@link BffRequest}, calls the endpoint, and writes the
 * {@link BffResponse} as it is.
 * <p>
 * A failure no endpoint answers — an exception, or a body over the limit — is answered here, with
 * {@code Cache-Control: no-store} like every other response; only the type of an exception is logged.
 * <p>
 * The session module starts no thread of its own and leaves the sweep of expired sessions to its consumer;
 * the extension runs it once per {@link #SWEEP_INTERVAL} on a worker thread, so the tokens of an expired
 * session are cleared even when no request finds it.
 *
 * @since 1.0
 */
final class BffRoutes {

    /** How often expired sessions are swept. */
    static final Duration SWEEP_INTERVAL = Duration.ofMinutes(1);

    /** The largest request body the back-channel logout endpoint reads: a logout token is a small JWT. */
    static final long MAX_BODY_BYTES = 64L * 1024;

    private static final CuiLogger LOGGER = new CuiLogger(BffRoutes.class);

    /**
     * The order of the anti-CSRF check among the router's handlers: before the authentication, which Quarkus
     * orders at the negative of {@code SecurityHandlerPriorities.AUTHENTICATION}, and after its CORS handler.
     */
    static final int CSRF_ORDER = -250;

    private static final String COOKIE = "Cookie";
    private static final String BODY_KEY = "token-sheriff.bff.body";
    private static final int PAYLOAD_TOO_LARGE = 413;
    private static final List<String> FORWARDING_HEADERS = List.of("Forwarded", "X-Forwarded-For");
    private static final int CLIENT_ERROR = 400;
    private static final int SERVER_ERROR = 500;

    private final BffSettings settings;
    private final BffEndpoints endpoints;
    private final AtomicBoolean forwardingWarned = new AtomicBoolean();

    /**
     * @param settings  the extension's checked settings
     * @param endpoints the endpoints to register
     */
    BffRoutes(BffSettings settings, BffEndpoints endpoints) {
        this.settings = Objects.requireNonNull(settings, "settings must not be null");
        this.endpoints = Objects.requireNonNull(endpoints, "endpoints must not be null");
    }

    /**
     * Registers the routes. The step-up routes and the back-channel logout route are registered only when
     * that feature is switched on.
     *
     * @param router the router of the application
     */
    void register(Router router) {
        BffSettings.Paths paths = settings.paths();
        // Before the authentication, so that a request the check refuses is never authenticated.
        router.route().order(CSRF_ORDER).handler(this::checkCrossSite);
        serve(router.get(paths.login()).handler(this::warnAboutForwardingHeader), endpoints::login);
        serve(router.get(paths.callback()), endpoints::callback);
        // Registered whatever SameSite is, so that the path is never free for the session-info path; the
        // endpoint answers 404 unless the session cookie is Strict.
        serve(router.get(paths.loginReturn()), endpoints::loginReturn);
        // Every method reaches the endpoint, which refuses all but POST with 405.
        serve(router.route(paths.logout()), endpoints::logout);
        serve(router.get(paths.sessionInfo()), endpoints::sessionInfo);
        if (settings.limits().stepUpSettings().isPresent()) {
            serve(router.get(paths.stepUp()), endpoints::stepUp);
            serve(router.get(paths.stepUpReturn()), endpoints::stepUpReturn);
        }
        if (settings.logout().backChannelSettings().isPresent()) {
            serve(router.route(paths.backChannelLogout()).handler(BffRoutes::readBody), endpoints::backChannelLogout);
        }
        LOGGER.info(INFO.ENDPOINTS_REGISTERED, paths.root(), paths.sessionInfo(), settings.sessionCookie().sameSite());
    }

    /**
     * The anti-CSRF check of the application's own paths ({@code BFF-4}): every unsafe request that carries
     * the session cookie. A request without it rides on no session. Three of the extension's own paths are
     * left to their endpoints: the logout checks itself, whatever it carries, and the authorization callback
     * and the back-channel receiver are the two exceptions. Its other paths serve {@code GET} only, and an
     * unsafe request to one of them is checked here like any other.
     */
    private void checkCrossSite(RoutingContext context) {
        HttpServerRequest request = context.request();
        String cookieHeader = cookieHeader(request);
        if (CsrfDefence.isSafe(request.method().name()) || settings.paths().checksCrossSiteItself(relativePath(context))
                || !carriesSessionCookie(cookieHeader)) {
            context.next();
            return;
        }
        BffRequest.Proof proof = proof(request);
        CsrfDefence csrf = endpoints.csrf();
        Optional<String> refusal = csrf.originRefusal(proof);
        if (refusal.isPresent() || !csrf.checksToken()) {
            proceed(context, refusal);
            return;
        }
        // The token is the session's, and resolving a session may block. Quarkus hands every request over
        // paused and resumes it for the first reader of its body, so the body waits; a resume here would
        // let it pass before the application's route reads it.
        context.vertx().executeBlocking(() -> csrf.tokenRefusal(proof, cookieHeader), false)
                .onComplete(result -> {
                    if (result.failed()) {
                        context.fail(result.cause());
                    } else {
                        proceed(context, result.result());
                    }
                });
    }

    private static void proceed(RoutingContext context, Optional<String> refusal) {
        if (refusal.isEmpty()) {
            context.next();
            return;
        }
        LOGGER.warn(WARN.CROSS_SITE_REQUEST_REFUSED, refusal.get());
        write(context, BffProblem.CROSS_SITE_REQUEST.response().build());
    }

    /**
     * Whether the header holds a cookie of the session cookie's name, whatever its value. The name is read
     * as the session module reads it, without the blanks around it, and a pair without a value counts too:
     * no header the session module resolves a session from is left unchecked.
     */
    private boolean carriesSessionCookie(@Nullable String cookieHeader) {
        if (cookieHeader == null) {
            return false;
        }
        String name = settings.sessionCookie().name();
        for (String pair : cookieHeader.split(";")) {
            int separator = pair.indexOf('=');
            if (name.equals((separator < 0 ? pair : pair.substring(0, separator)).strip())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Says once that a login start carries a forwarding header this server did not apply, because address
     * forwarding is off or because it does not trust the proxy: the address the pending-login store counts by
     * is then the proxy's. That is read off the request, not off the configuration: a server that applied the
     * header reports another address than the one its connection comes from. The header never becomes the
     * address here — only the server's proxy settings decide whom to trust — and its value is not logged.
     */
    private void warnAboutForwardingHeader(RoutingContext context) {
        if (!forwardingWarned.get()) {
            HttpServerRequest request = context.request();
            String connected = hostAddress(request.connection().remoteAddress());
            FORWARDING_HEADERS.stream().filter(name -> isNotApplied(request, name, connected)).findFirst()
                    .filter(_ -> forwardingWarned.compareAndSet(false, true))
                    .ifPresent(header -> LOGGER.warn(WARN.FORWARDING_HEADER_NOT_HONOURED, header));
        }
        context.next();
    }

    /** A header whose client is the connection's own address cannot be told from one that was applied. */
    private static boolean isNotApplied(HttpServerRequest request, String header, @Nullable String connected) {
        String value = request.getHeader(header);
        return value != null && connected != null && connected.equals(hostAddress(request.remoteAddress()))
                && forwardedClient(value).filter(client -> !connected.equals(client)).isPresent();
    }

    /**
     * The client a forwarding header names: the first address of {@code X-Forwarded-For}, or the first
     * {@code for} of {@code Forwarded} (RFC 7239), without quotes, brackets and port. It is only compared.
     */
    private static Optional<String> forwardedClient(String value) {
        String nearestTheClient = value.split(",", 2)[0];
        boolean pairs = nearestTheClient.indexOf('=') >= 0;
        return Arrays.stream(nearestTheClient.split(";"))
                .map(String::strip)
                .filter(part -> !pairs || part.regionMatches(true, 0, "for=", 0, 4))
                .map(part -> pairs ? part.substring(4) : part)
                .map(BffRoutes::withoutPort)
                .findFirst();
    }

    private static String withoutPort(String node) {
        String address = node.replace("\"", "").strip();
        if (address.startsWith("[")) {
            int end = address.indexOf(']');
            return end < 0 ? address : address.substring(1, end);
        }
        int colon = address.indexOf(':');
        // More than one colon is an IPv6 address without a port.
        return colon < 0 || colon != address.lastIndexOf(':') ? address : address.substring(0, colon);
    }

    private static @Nullable String hostAddress(@Nullable SocketAddress address) {
        return address == null ? null : address.hostAddress();
    }

    /**
     * Reads the body of a back-channel logout itself, up to {@link #MAX_BODY_BYTES}, and keeps it for
     * {@link #read}. The server's form decoder is not used: it bounds one form attribute at
     * {@code quarkus.http.limits.max-form-attribute-size}, 2048 characters by default, and a logout token
     * is a signed JWT that is commonly longer. When a body handler of the application consumed the body
     * first, the bytes it kept are taken, up to the same limit.
     */
    private static void readBody(RoutingContext context) {
        HttpServerRequest request = context.request();
        if (request.isEnded()) {
            readConsumedBody(context);
            return;
        }
        Buffer body = Buffer.buffer();
        AtomicBoolean refused = new AtomicBoolean();
        request.handler(chunk -> {
            if (refused.get()) {
                return;
            }
            if (body.length() + (long) chunk.length() > MAX_BODY_BYTES) {
                refused.set(true);
                context.fail(PAYLOAD_TOO_LARGE);
                return;
            }
            body.appendBuffer(chunk);
        });
        request.endHandler(_ -> {
            if (!refused.get()) {
                context.put(BODY_KEY, body.toString(StandardCharsets.UTF_8));
                context.next();
            }
        });
        request.resume();
    }

    /** Nothing is left to read: a handler before this route consumed the body and may have kept it. */
    private static void readConsumedBody(RoutingContext context) {
        Buffer consumed = context.body().buffer();
        if (consumed != null && consumed.length() > MAX_BODY_BYTES) {
            context.fail(PAYLOAD_TOO_LARGE);
            return;
        }
        if (consumed != null) {
            context.put(BODY_KEY, consumed.toString(StandardCharsets.UTF_8));
        }
        context.next();
    }

    /**
     * Schedules the sweep of expired sessions.
     *
     * @param vertx    the Vert.x instance of the application
     * @param sweep    the sweep; it runs on a worker thread
     * @param interval the time between two sweeps
     * @return the id of the periodic timer
     */
    static long scheduleSweep(Vertx vertx, Runnable sweep, Duration interval) {
        return vertx.setPeriodic(interval.toMillis(), _ -> sweepOnce(vertx, sweep));
    }

    /**
     * Runs one sweep on a worker thread. A sweep that fails is logged and the next one still runs: without
     * the message a sweep that fails every time would go unseen while expired sessions pile up.
     *
     * @param vertx the Vert.x instance of the application
     * @param sweep the sweep
     * @return the outcome of the sweep
     */
    static Future<Void> sweepOnce(Vertx vertx, Runnable sweep) {
        return vertx.<Void>executeBlocking(() -> {
            sweep.run();
            return null;
        }, false).onFailure(failure -> LOGGER.warn(WARN.SWEEP_FAILED, failure.getClass().getSimpleName()));
    }

    private static void serve(Route route, Function<BffRequest, BffResponse> endpoint) {
        route.blockingHandler(context -> write(context, endpoint.apply(read(context))), false)
                .failureHandler(BffRoutes::fail);
    }

    private static BffRequest read(RoutingContext context) {
        HttpServerRequest request = context.request();
        return new BffRequest(request.method().name(), cookieHeader(request),
                request.query(), SourceKeys.of(hostAddress(request.remoteAddress())),
                context.get(BODY_KEY), proof(request), mountPoint(context));
    }

    private static BffRequest.Proof proof(HttpServerRequest request) {
        return new BffRequest.Proof(request.getHeader(BffRequest.ORIGIN), request.getHeader(BffRequest.SEC_FETCH_SITE),
                request.getHeader(BffRequest.CSRF_TOKEN));
    }

    /**
     * @param request the request
     * @return its cookies as one header value, or {@code null} when it carries none
     */
    static @Nullable String cookieHeader(HttpServerRequest request) {
        // HTTP/2 may split the cookies over several header fields (RFC 9113, section 8.2.3).
        List<String> cookies = request.headers().getAll(COOKIE);
        return cookies.isEmpty() ? null : String.join("; ", cookies);
    }

    /**
     * @param context the request's routing context
     * @return the request's normalized path without the path the application's routes are mounted under, so
     *         that it compares with a configured path
     */
    static String relativePath(RoutingContext context) {
        String path = context.normalizedPath();
        String mountPoint = mountPoint(context);
        return !mountPoint.isEmpty() && path.startsWith(mountPoint) ? path.substring(mountPoint.length()) : path;
    }

    /**
     * Quarkus mounts the application's routes under {@code quarkus.http.root-path} when that is not the root.
     *
     * @param context the request's routing context
     * @return the path the application's routes are mounted under, without a trailing slash; empty for the
     *         root
     */
    static String mountPoint(RoutingContext context) {
        String mountPoint = context.mountPoint();
        if (mountPoint == null) {
            return "";
        }
        return mountPoint.endsWith("/") ? mountPoint.substring(0, mountPoint.length() - 1) : mountPoint;
    }

    /**
     * @param context  the request's routing context
     * @param response the answer to write and end
     */
    static void write(RoutingContext context, BffResponse response) {
        HttpServerResponse out = context.response().setStatusCode(response.status());
        response.headers().forEach(header -> out.headers().add(header.name(), header.value()));
        String body = response.body();
        if (body == null) {
            out.end();
        } else {
            out.end(body);
        }
    }

    /** A client error the router raised keeps its status, with a problem body; everything else is a 500 problem. */
    private static void fail(RoutingContext context) {
        int status = context.statusCode();
        if (status >= CLIENT_ERROR && status < SERVER_ERROR) {
            write(context, BffProblem.routerRefusal(status).build());
            return;
        }
        Throwable failure = context.failure();
        // The configured path of the route, not the request's: nothing a client sent reaches the log.
        LOGGER.error(ERROR.UNEXPECTED_FAILURE, context.currentRoute().getPath(),
                failure == null ? "status " + status : failure.getClass().getSimpleName());
        write(context, BffProblem.UNEXPECTED_FAILURE.response().build());
    }
}
