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

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import static io.restassured.RestAssured.given;

/**
 * Reads the OpenID Connect Back-Channel Logout 1.0 requests Keycloak delivers for the clients of a test.
 * <p>
 * Keycloak cannot reliably reach a listener in the test JVM: on WSL2 with Rancher Desktop,
 * {@code host.docker.internal} resolves to the VM bridge and the connection is refused. The application
 * under test therefore receives them, at its endpoint {@code LogoutTokenSinkEndpoint}. {@link #url(String)}
 * names that endpoint as Keycloak reaches it, over HTTPS and by the service name of the compose network,
 * and this class reads the stored tokens back through the application's published port, the REST Assured
 * base address {@code BaseIntegrationTest} sets.
 * <p>
 * Tokens are kept per {@code clientId}, and the client ids are run-unique, so runs that share the stack do
 * not see each other's tokens. This class logs no token value.
 */
public final class BackChannelLogoutReceiver {

    private static final String SINK_PATH = "/logout-token-sink/{client}";

    /** The application under test as Keycloak reaches it inside the compose network. */
    private static final String SINK_URL = "https://token-sheriff-integration-tests:8443/logout-token-sink/";

    private static final Duration POLL_INTERVAL = Duration.ofMillis(200);

    /** Per client, how many stored tokens were already consumed or discarded. */
    private final Map<String, Integer> consumed = new ConcurrentHashMap<>();

    /**
     * @param clientId the run-unique {@code clientId} the logout URL is registered for
     * @return the back-channel logout URL Keycloak reaches the sink on for that client
     */
    public String url(String clientId) {
        return SINK_URL + clientId;
    }

    /**
     * Discards every token captured for {@code clientId} so far, so the next
     * {@link #awaitToken(String, Duration)} answers only a token delivered after this call.
     *
     * @param clientId the client whose captured tokens are discarded
     */
    public void clear(String clientId) {
        consumed.put(clientId, captured(clientId).size());
    }

    /**
     * Waits for the next logout token captured for {@code clientId}.
     *
     * @param clientId the client the token was delivered for
     * @param timeout  how long to wait
     * @return the raw logout token
     * @throws IllegalStateException if Keycloak delivered no logout token within {@code timeout}
     * @throws InterruptedException  if the waiting thread is interrupted
     */
    public String awaitToken(String clientId, Duration timeout) throws InterruptedException {
        int seen = consumed.getOrDefault(clientId, 0);
        Instant deadline = Instant.now().plus(timeout);
        while (Instant.now().isBefore(deadline)) {
            List<String> tokens = captured(clientId);
            if (tokens.size() > seen) {
                consumed.put(clientId, seen + 1);
                return tokens.get(seen);
            }
            Thread.sleep(POLL_INTERVAL.toMillis());
        }
        throw new IllegalStateException("Keycloak delivered no back-channel logout token for client '" + clientId
                + "' to " + url(clientId) + " within " + timeout);
    }

    /** Reads every token the sink stored for {@code clientId}, oldest first. */
    private static List<String> captured(String clientId) {
        return given().get(SINK_PATH, clientId)
                .then().statusCode(200)
                .extract().asString().lines().toList();
    }
}
