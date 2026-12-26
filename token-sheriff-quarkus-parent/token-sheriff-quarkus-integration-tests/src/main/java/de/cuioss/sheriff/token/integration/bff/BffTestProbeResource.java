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
package de.cuioss.sheriff.token.integration.bff;

import de.cuioss.sheriff.token.client.lifecycle.StoredToken;
import de.cuioss.sheriff.token.session.ResolvedSession;
import de.cuioss.sheriff.token.session.ServerSessionCookieBinding;
import de.cuioss.sheriff.token.session.SessionRecord;
import io.quarkus.runtime.annotations.RegisterForReflection;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import org.jspecify.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Probe for the BFF integration tests: shows what the session store holds for a session, which no endpoint
 * of the extension discloses — its reference, its idle deadline and its tokens above all. TEST CONFIGURATION
 * ONLY; an application offers nothing like it.
 * <p>
 * The session is named in the header {@value #COOKIE_HEADER} and not in a {@code Cookie} header: a request
 * that carries the session cookie is an access to the session and moves its idle deadline, and the probe
 * must not change what it reads. The session is only resolved, which records no access.
 *
 * @since 1.0
 */
@Path("/bff-test")
@Produces(MediaType.APPLICATION_JSON)
@ApplicationScoped
@RegisterForReflection
public class BffTestProbeResource {

    /** The header that carries the session cookie as {@code name=value}. */
    static final String COOKIE_HEADER = "X-Bff-Test-Session";

    private final ServerSessionCookieBinding sessions;
    private final BffSessionEndRecorder endedSessions;

    /**
     * @param sessions      the cookie-level seam of the session module
     * @param endedSessions counts the sessions that ended
     */
    public BffTestProbeResource(ServerSessionCookieBinding sessions, BffSessionEndRecorder endedSessions) {
        this.sessions = sessions;
        this.endedSessions = endedSessions;
    }

    /**
     * @param sessionCookie the session cookie as {@code name=value}
     * @return the session's reference, deadlines and identity values; {@code 404} when the cookie names no
     *         live session
     */
    @GET
    @Path("/session")
    public Response session(@HeaderParam(COOKIE_HEADER) @Nullable String sessionCookie) {
        Optional<ResolvedSession> resolved = sessions.resolve(sessionCookie);
        if (resolved.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).entity(Map.of("live", false)).build();
        }
        ResolvedSession session = resolved.get();
        SessionRecord sessionRecord = session.sessionRecord();
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("live", true);
        view.put("reference", session.sessionReference());
        view.put("idle_deadline", session.idleDeadline().toString());
        view.put("absolute_deadline", session.absoluteDeadline().toString());
        view.put("sid", String.valueOf(sessionRecord.sid()));
        view.put("acr", String.valueOf(sessionRecord.acr()));
        view.put("auth_time", String.valueOf(sessionRecord.authTime()));
        return Response.ok(view).build();
    }

    /**
     * The tokens a session holds, as the identity provider issued them at the login or at the last refresh.
     * {@code BffTokenKindSpecIT} sends each of them as a bearer token. An application never hands them out:
     * keeping them from the browser is what the extension is for.
     *
     * @param sessionCookie the session cookie as {@code name=value}
     * @return the access token and the ID token of the session; {@code 404} when the cookie names no live
     *         session
     */
    @GET
    @Path("/tokens")
    public Response tokens(@HeaderParam(COOKIE_HEADER) @Nullable String sessionCookie) {
        Optional<StoredToken> held = sessions.resolve(sessionCookie).flatMap(sessions::tokens);
        if (held.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).entity(Map.of("live", false)).build();
        }
        StoredToken tokens = held.get();
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("access_token", tokens.accessToken());
        view.put("id_token", String.valueOf(tokens.idToken()));
        return Response.ok(view).build();
    }

    /** @return how many sessions ended since the application started, by cause */
    @GET
    @Path("/ended")
    public Map<String, Integer> ended() {
        return endedSessions.counts();
    }
}
