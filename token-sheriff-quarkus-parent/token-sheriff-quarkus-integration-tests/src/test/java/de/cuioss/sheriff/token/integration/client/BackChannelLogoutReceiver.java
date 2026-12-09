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
package de.cuioss.sheriff.token.integration.client;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import de.cuioss.tools.logging.CuiLogger;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * Receives the OpenID Connect Back-Channel Logout 1.0 requests Keycloak sends to the test JVM.
 * <p>
 * A JDK {@link HttpServer} bound to all interfaces on an ephemeral port accepts
 * {@code POST /backchannel-logout} with an {@code application/x-www-form-urlencoded} body, captures the
 * {@code logout_token} form value into a bounded queue and answers {@code 200}. Keycloak runs in a container
 * and reaches the receiver through {@code host.docker.internal}, which {@code docker-compose.yml} maps to the
 * host gateway, so {@link #url()} names that host.
 * <p>
 * The receiver is plain HTTP and test scope only (see the module README). It logs no token value.
 */
final class BackChannelLogoutReceiver implements AutoCloseable {

    private static final CuiLogger LOGGER = new CuiLogger(BackChannelLogoutReceiver.class);

    /** The path Keycloak POSTs the logout request to. */
    static final String PATH = "/backchannel-logout";

    /** The host name under which the Keycloak container reaches the Docker host. */
    private static final String DOCKER_HOST = "host.docker.internal";

    private static final String LOGOUT_TOKEN = "logout_token";

    /** Bound on the captured tokens; a spec consumes each token before the next logout. */
    private static final int CAPACITY = 16;

    private final HttpServer server;
    private final BlockingQueue<String> tokens = new ArrayBlockingQueue<>(CAPACITY);

    private BackChannelLogoutReceiver(HttpServer server) {
        this.server = server;
    }

    /**
     * Starts a receiver on an ephemeral port of every interface.
     *
     * @return the running receiver
     * @throws IOException if the port cannot be bound
     */
    static BackChannelLogoutReceiver start() throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress(0), 0);
        BackChannelLogoutReceiver receiver = new BackChannelLogoutReceiver(server);
        server.createContext(PATH, receiver::handle);
        server.start();
        LOGGER.debug("Back-channel logout receiver listening on port %s", server.getAddress().getPort());
        return receiver;
    }

    /**
     * @return the back-channel logout URL Keycloak reaches the receiver on
     */
    String url() {
        return "http://" + DOCKER_HOST + ":" + server.getAddress().getPort() + PATH;
    }

    /**
     * Discards every token captured so far, so the next {@link #awaitToken(Duration)} answers only a token
     * delivered after this call.
     */
    void clear() {
        tokens.clear();
    }

    /**
     * Waits for the next captured logout token.
     *
     * @param timeout how long to wait
     * @return the raw logout token
     * @throws IllegalStateException if Keycloak delivered no logout token within {@code timeout}
     * @throws InterruptedException  if the waiting thread is interrupted
     */
    String awaitToken(Duration timeout) throws InterruptedException {
        String token = tokens.poll(timeout.toMillis(), TimeUnit.MILLISECONDS);
        if (token == null) {
            throw new IllegalStateException("Keycloak delivered no back-channel logout token to " + url()
                    + " within " + timeout + "; check that the keycloak service maps host.docker.internal"
                    + " to the host gateway and that the host accepts connections on the receiver port");
        }
        return token;
    }

    @Override
    public void close() {
        server.stop(0);
    }

    private void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            if (!"POST".equals(exchange.getRequestMethod())) {
                exchange.sendResponseHeaders(405, -1);
                return;
            }
            String token = logoutToken(exchange.getRequestBody());
            if (token == null) {
                LOGGER.debug("Back-channel logout request carried no %s", LOGOUT_TOKEN);
                exchange.sendResponseHeaders(400, -1);
                return;
            }
            if (!tokens.offer(token)) {
                LOGGER.debug("Back-channel logout receiver queue full, dropping a token");
            }
            exchange.sendResponseHeaders(200, -1);
        }
    }

    private static @Nullable String logoutToken(InputStream body) throws IOException {
        String form = new String(body.readAllBytes(), StandardCharsets.UTF_8);
        for (String pair : form.split("&")) {
            int separator = pair.indexOf('=');
            if (separator > 0 && LOGOUT_TOKEN.equals(URLDecoder.decode(pair.substring(0, separator),
                    StandardCharsets.UTF_8))) {
                return URLDecoder.decode(pair.substring(separator + 1), StandardCharsets.UTF_8);
            }
        }
        return null;
    }
}
