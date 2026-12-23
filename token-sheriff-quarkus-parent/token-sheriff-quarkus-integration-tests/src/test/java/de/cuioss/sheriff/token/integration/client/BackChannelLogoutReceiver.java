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

import de.cuioss.tools.logging.CuiLogger;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Reads the OpenID Connect Back-Channel Logout 1.0 requests Keycloak delivers to the compose service
 * {@code backchannel-sink}.
 * <p>
 * Keycloak cannot reliably reach a listener in the test JVM: on WSL2 with Rancher Desktop,
 * {@code host.docker.internal} resolves to the VM bridge and the connection is refused. The receiver
 * therefore lives inside the compose network: {@code docker-compose.yml} runs BusyBox httpd with the CGI
 * script {@code src/main/docker/backchannel-sink/cgi-bin/logout}, which stores each POSTed form body as
 * one line per client. {@link #url(String)} names the sink as Keycloak reaches it, by service name, and
 * this class reads the stored lines back through the port the service publishes on the loopback
 * interface only, then extracts the {@code logout_token} form value.
 * <p>
 * Lines are kept per {@code clientId}, and the client ids are run-unique, so runs that share the stack
 * do not see each other's tokens. The sink is plain HTTP and test scope only (see the module README).
 * This class logs no token value.
 */
public final class BackChannelLogoutReceiver implements AutoCloseable {

    private static final CuiLogger LOGGER = new CuiLogger(BackChannelLogoutReceiver.class);

    /** The sink endpoint as Keycloak reaches it inside the compose network. */
    private static final String SINK_URL = "http://backchannel-sink:8080/cgi-bin/logout";

    /** The same endpoint as the test JVM reaches it, through the loopback-only port mapping. */
    private static final String READ_BACK_URL = "http://127.0.0.1:1081/cgi-bin/logout";

    private static final String LOGOUT_TOKEN = "logout_token";

    private static final Duration POLL_INTERVAL = Duration.ofMillis(200);

    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    /** Per client, how many stored lines were already consumed or discarded. */
    private final Map<String, Integer> consumed = new ConcurrentHashMap<>();

    /**
     * @param clientId the run-unique {@code clientId} the logout URL is registered for
     * @return the back-channel logout URL Keycloak reaches the sink on for that client
     */
    public String url(String clientId) {
        return SINK_URL + "?" + clientQuery(clientId);
    }

    /**
     * Discards every token captured for {@code clientId} so far, so the next
     * {@link #awaitToken(String, Duration)} answers only a token delivered after this call.
     *
     * @param clientId the client whose captured tokens are discarded
     * @throws IOException          if the sink cannot be read
     * @throws InterruptedException if the reading thread is interrupted
     */
    public void clear(String clientId) throws IOException, InterruptedException {
        consumed.put(clientId, captured(clientId).size());
    }

    /**
     * Waits for the next logout token captured for {@code clientId}.
     *
     * @param clientId the client the token was delivered for
     * @param timeout  how long to wait
     * @return the raw logout token
     * @throws IllegalStateException if Keycloak delivered no logout token within {@code timeout}, or the
     *                               delivered request carried none
     * @throws InterruptedException  if the waiting thread is interrupted
     */
    public String awaitToken(String clientId, Duration timeout) throws InterruptedException {
        int seen = consumed.getOrDefault(clientId, 0);
        Instant deadline = Instant.now().plus(timeout);
        @Nullable IOException lastFailure = null;
        while (true) {
            try {
                List<String> lines = captured(clientId);
                if (lines.size() > seen) {
                    consumed.put(clientId, seen + 1);
                    return logoutToken(lines.get(seen));
                }
                lastFailure = null;
            } catch (IOException e) {
                lastFailure = e;
            }
            if (!Instant.now().isBefore(deadline)) {
                break;
            }
            Thread.sleep(POLL_INTERVAL.toMillis());
        }
        throw new IllegalStateException("Keycloak delivered no back-channel logout token for client '" + clientId
                + "' to " + url(clientId) + " within " + timeout
                + "; check that the compose service backchannel-sink is running and publishes " + READ_BACK_URL
                + (lastFailure == null ? "" : " (last read-back failed: " + lastFailure + ")"));
    }

    @Override
    public void close() {
        httpClient.close();
    }

    /** Reads every line the sink stored for {@code clientId}, oldest first. */
    private List<String> captured(String clientId) throws IOException, InterruptedException {
        HttpResponse<String> response = httpClient.send(HttpRequest.newBuilder()
                        .uri(URI.create(READ_BACK_URL + "?" + clientQuery(clientId)))
                        .timeout(Duration.ofSeconds(5))
                        .GET().build(),
                HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) {
            throw new IOException("Back-channel logout sink answered status " + response.statusCode());
        }
        return response.body().lines().filter(line -> !line.isBlank()).toList();
    }

    private static String clientQuery(String clientId) {
        return "client=" + URLEncoder.encode(clientId, StandardCharsets.UTF_8);
    }

    /** Extracts the {@code logout_token} value from one stored form body. */
    private static String logoutToken(String form) {
        for (String pair : form.split("&")) {
            int separator = pair.indexOf('=');
            if (separator > 0 && LOGOUT_TOKEN.equals(URLDecoder.decode(pair.substring(0, separator),
                    StandardCharsets.UTF_8))) {
                return URLDecoder.decode(pair.substring(separator + 1), StandardCharsets.UTF_8);
            }
        }
        LOGGER.debug("Back-channel logout request carried no %s", LOGOUT_TOKEN);
        throw new IllegalStateException("The back-channel logout request Keycloak delivered carried no "
                + LOGOUT_TOKEN);
    }
}
