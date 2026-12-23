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
import io.vertx.core.http.HttpServerRequest;
import io.vertx.core.http.HttpServerResponse;
import io.vertx.core.net.SocketAddress;
import io.vertx.ext.web.Route;
import io.vertx.ext.web.Router;
import io.vertx.ext.web.RoutingContext;
import io.vertx.ext.web.handler.BodyHandler;

import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;

/**
 * Registers the endpoints of {@link BffEndpoints} as routes ({@code BFF-1}) and schedules the sweep of
 * expired sessions.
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

    private static final String COOKIE = "Cookie";
    private static final int CLIENT_ERROR = 400;
    private static final int SERVER_ERROR = 500;

    private final BffSettings settings;
    private final BffEndpoints endpoints;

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
        serve(router.get(paths.login()), endpoints::login);
        serve(router.get(paths.callback()), endpoints::callback);
        // Every method reaches the endpoint, which refuses all but POST with 405.
        serve(router.route(paths.logout()), endpoints::logout);
        serve(router.get(paths.sessionInfo()), endpoints::sessionInfo);
        if (settings.limits().stepUpSettings().isPresent()) {
            serve(router.get(paths.stepUp()), endpoints::stepUp);
            serve(router.get(paths.stepUpReturn()), endpoints::stepUpReturn);
        }
        if (settings.logout().backChannelSettings().isPresent()) {
            serve(router.route(paths.backChannelLogout())
                    .handler(BodyHandler.create(false).setBodyLimit(MAX_BODY_BYTES)), endpoints::backChannelLogout);
        }
        LOGGER.info(INFO.ENDPOINTS_REGISTERED, paths.root(), paths.sessionInfo(), settings.sessionCookie().sameSite());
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
        // HTTP/2 may split the cookies over several header fields (RFC 9113, section 8.2.3).
        List<String> cookies = request.headers().getAll(COOKIE);
        SocketAddress remote = request.remoteAddress();
        return new BffRequest(request.method().name(), cookies.isEmpty() ? null : String.join("; ", cookies),
                request.query(), SourceKeys.of(remote == null ? null : remote.hostAddress()),
                context.body().asString(), request.getHeader(BffRequest.SEC_FETCH_SITE), mountPoint(context));
    }

    /** Quarkus mounts the application's routes under {@code quarkus.http.root-path} when that is not the root. */
    private static String mountPoint(RoutingContext context) {
        String mountPoint = context.mountPoint();
        if (mountPoint == null) {
            return "";
        }
        return mountPoint.endsWith("/") ? mountPoint.substring(0, mountPoint.length() - 1) : mountPoint;
    }

    private static void write(RoutingContext context, BffResponse response) {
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
