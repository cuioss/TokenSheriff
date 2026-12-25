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

import org.awaitility.core.ConditionTimeoutException;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import static io.restassured.RestAssured.given;
import static org.awaitility.Awaitility.await;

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
    private static final Duration READ_TIMEOUT = Duration.ofSeconds(5);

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
     * @throws ConditionTimeoutException if the sink cannot be read
     */
    public void clear(String clientId) {
        consumed.put(clientId, captured(clientId, 0, READ_TIMEOUT).size());
    }

    /**
     * Waits for the next logout token captured for {@code clientId}.
     *
     * @param clientId the client the token was delivered for
     * @param timeout  how long to wait
     * @return the raw logout token
     * @throws ConditionTimeoutException if Keycloak delivered no logout token within {@code timeout}, or the sink
     *                                   could not be read
     */
    public String awaitToken(String clientId, Duration timeout) {
        int seen = consumed.getOrDefault(clientId, 0);
        String token = captured(clientId, seen + 1, timeout).get(seen);
        consumed.put(clientId, seen + 1);
        return token;
    }

    /**
     * Reads the tokens the sink stored for {@code clientId}, oldest first, until there are {@code expected}. A read
     * that fails is repeated, and one that hangs ends with the timeout: Awaitility does not wait for it.
     */
    private static List<String> captured(String clientId, int expected, Duration timeout) {
        return await("at least " + expected + " back-channel logout tokens for client '" + clientId + "' at "
                + SINK_URL + clientId)
                .pollInterval(POLL_INTERVAL).atMost(timeout).ignoreExceptions()
                .until(() -> given().get(SINK_PATH, clientId)
                                .then().statusCode(200)
                                .extract().asString().lines().toList(),
                        tokens -> tokens.size() >= expected);
    }
}
