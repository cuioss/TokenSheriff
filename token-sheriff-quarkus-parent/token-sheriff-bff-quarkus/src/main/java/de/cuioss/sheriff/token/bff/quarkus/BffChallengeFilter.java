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

import io.quarkus.vertx.http.runtime.CurrentVertxRequest;
import io.vertx.ext.web.RoutingContext;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerResponseContext;
import jakarta.ws.rs.container.ContainerResponseFilter;
import jakarta.ws.rs.core.MediaType;

/**
 * Completes the challenge of a REST endpoint that is protected by annotation ({@code BFF-5}). A REST stack
 * asks {@link BffAuthenticationMechanism#getChallenge} for a status and headers and builds the answer from
 * them, so the problem document, which names the address a login starts at, is added here.
 * <p>
 * Only an answer without a body is completed, and only for a request the mechanism was asked to challenge: a
 * {@code 401} the application answers itself stays as it is, and so does the body of an exception mapper of
 * the application.
 * <p>
 * The class is registered by the deployment module when the application has a REST stack, RESTEasy Classic or
 * Quarkus REST. It is loaded in no other application.
 *
 * @since 1.0
 */
@ApplicationScoped
public class BffChallengeFilter implements ContainerResponseFilter {

    /** {@link BffProblem#PROBLEM_JSON} as a REST stack takes it. */
    private static final MediaType PROBLEM_JSON = new MediaType("application", "problem+json");

    private final CurrentVertxRequest currentRequest;

    /**
     * @param currentRequest the request that is being answered
     */
    public BffChallengeFilter(CurrentVertxRequest currentRequest) {
        this.currentRequest = currentRequest;
    }

    @Override
    public void filter(ContainerRequestContext request, ContainerResponseContext response) {
        if (response.hasEntity()) {
            return;
        }
        RoutingContext context = currentRequest.getCurrent();
        BffResponse challenge = context == null ? null : BffAuthenticationMechanism.requestedChallenge(context);
        if (challenge == null || challenge.body() == null || challenge.status() != response.getStatus()) {
            return;
        }
        response.setEntity(challenge.body(), null, PROBLEM_JSON);
    }
}
