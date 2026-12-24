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

import de.cuioss.sheriff.token.bff.quarkus.BffIdentityProvider;
import de.cuioss.sheriff.token.bff.quarkus.StepUpRequirement;
import de.cuioss.sheriff.token.client.flow.StepUpChallengeParser.StepUpChallenge;
import io.quarkus.runtime.annotations.RegisterForReflection;
import io.quarkus.security.identity.SecurityIdentity;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeSet;

/**
 * The part of the test application that sits behind the BFF extension: the resources of an application
 * whose users log in through {@code token-sheriff-bff-quarkus}.
 * <p>
 * The paths under {@code /bff-app} are protected by configuration, not by an annotation
 * ({@code quarkus.http.auth.permission.*} in {@code application.properties}): a request without a session
 * is then challenged by the extension before it reaches this class. {@code /bff-app/signed-out} is the one
 * public path, the target of the post-logout redirect.
 * <p>
 * The class holds no state of its own; the identity is the request's.
 *
 * @since 1.0
 */
@Path("/bff-app")
@Produces(MediaType.APPLICATION_JSON)
@ApplicationScoped
@RegisterForReflection
public class BffApplicationResource {

    /** The query parameter of {@link #sensitive}: the epoch second the action asks a new authentication after. */
    static final String CONFIRMED_AFTER = "confirmed-after";

    private static final String SENSITIVE_PATH = "/bff-app/sensitive";

    private final SecurityIdentity identity;
    private final StepUpRequirement stepUpRequirement;

    /**
     * @param identity          the identity of the request, built by the extension from the session
     * @param stepUpRequirement names the address that starts a step-up
     */
    public BffApplicationResource(SecurityIdentity identity, StepUpRequirement stepUpRequirement) {
        this.identity = identity;
        this.stepUpRequirement = stepUpRequirement;
    }

    /**
     * @return who the session belongs to: the subject, the groups as roles, the authentication context and
     *         the tenant the application's augmentor added at login
     */
    // tag::read-identity[]
    @GET
    @Path("/me")
    public Map<String, Object> me() {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("sub", identity.getPrincipal().getName());
        view.put("roles", new TreeSet<>(identity.getRoles()));
        view.put("acr", identity.getAttribute(BffIdentityProvider.ACR));
        view.put("auth_time", String.valueOf(identity.<Instant>getAttribute(BffIdentityProvider.AUTH_TIME)));
        view.put("tenant", identity.getAttribute(BffTenantAugmentor.TENANT));
        return view;
    }

    // end::read-identity[]

    /**
     * A state-changing request of the application. The extension's anti-CSRF check has passed when this
     * method runs.
     *
     * @return who the note was accepted from
     */
    @POST
    @Path("/notes")
    public Map<String, Object> addNote() {
        return Map.of("accepted", true, "by", identity.getPrincipal().getName());
    }

    /**
     * A path the configuration opens to the group {@code bff-auditors} only.
     *
     * @return a fixed answer for a member of that group
     */
    @GET
    @Path("/audit")
    public Map<String, Object> audit() {
        return Map.of("audit", "visible");
    }

    /**
     * An action that must be confirmed by a new authentication: it is served only to a session whose
     * authentication is not older than the instant the action names. The application decides that itself;
     * the extension only names the address that starts the step-up.
     *
     * @param confirmedAfter the epoch second the session's authentication must not be older than
     * @return {@code 200} for a session that was authenticated at or after that second; else {@code 403}
     *         with the address that starts the step-up as the member {@code step_up}
     */
    // tag::step-up-requirement[]
    @GET
    @Path("/sensitive")
    public Response sensitive(@QueryParam(CONFIRMED_AFTER) long confirmedAfter) {
        Instant authTime = identity.getAttribute(BffIdentityProvider.AUTH_TIME);
        if (authTime != null && authTime.getEpochSecond() >= confirmedAfter) {
            return Response.ok(Map.of("confirmed", true, "auth_time", authTime.toString())).build();
        }
        // max_age=0 asks the identity provider for a new authentication, whatever the session holds.
        String stepUp = stepUpRequirement.stepUpAddress(new StepUpChallenge(null, 0),
                SENSITIVE_PATH + "?" + CONFIRMED_AFTER + "=" + confirmedAfter);
        return Response.status(Response.Status.FORBIDDEN).entity(Map.of("step_up", stepUp)).build();
    }

    // end::step-up-requirement[]

    /**
     * The public page a browser returns to after the identity provider ended its session.
     *
     * @return a fixed answer
     */
    @GET
    @Path("/signed-out")
    public Map<String, Object> signedOut() {
        return Map.of("signed_out", true);
    }
}
