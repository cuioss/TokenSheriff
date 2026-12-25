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
package de.cuioss.sheriff.token.integration.endpoint;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.FormParam;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Sink for the OpenID Connect Back-Channel Logout 1.0 requests of the integration tests: Keycloak posts the
 * logout tokens of a test client here, and the test reads them back. TEST CONFIGURATION ONLY; an
 * application offers nothing like it.
 * <p>
 * Keycloak cannot reliably reach a listener in the test JVM, and it trusts the certificate of this
 * application already. The sink checks nothing: judging the token is the subject of the test. The tokens
 * are kept in memory, per client, and are not logged.
 *
 * @since 1.0
 */
@Path("/logout-token-sink/{client}")
@ApplicationScoped
public class LogoutTokenSinkEndpoint {

    /** No test run comes near it; it keeps a caller from filling the memory. */
    private static final int MAX_TOKENS = 1_000;

    private final Map<String, List<String>> tokensByClient = new HashMap<>();
    private int stored;

    /**
     * Stores a logout token.
     *
     * @param client      the {@code clientId} the logout URL was registered for
     * @param logoutToken the logout token
     * @return {@code 200}, {@code 400} for a request without a logout token, {@code 503} when the sink is
     *         full
     */
    @POST
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    public synchronized Response receive(@PathParam("client") String client,
            @FormParam("logout_token") @Nullable String logoutToken) {
        if (logoutToken == null || logoutToken.isBlank()) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }
        if (stored >= MAX_TOKENS) {
            return Response.status(Response.Status.SERVICE_UNAVAILABLE).build();
        }
        stored++;
        tokensByClient.computeIfAbsent(client, key -> new ArrayList<>()).add(logoutToken);
        return Response.ok().build();
    }

    /**
     * @param client the {@code clientId} the logout URL was registered for
     * @return the logout tokens stored for that client, one per line, oldest first
     */
    @GET
    @Produces(MediaType.TEXT_PLAIN)
    public synchronized String received(@PathParam("client") String client) {
        return String.join("\n", tokensByClient.getOrDefault(client, List.of()));
    }
}
