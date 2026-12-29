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

import de.cuioss.sheriff.token.integration.endpoint.JwtValidationEndpoint.ValidationResponse;
import de.cuioss.sheriff.token.quarkus.annotation.BearerAuth;
import io.quarkus.runtime.annotations.RegisterForReflection;
import io.smallrye.common.annotation.RunOnVirtualThread;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import org.eclipse.microprofile.jwt.JsonWebToken;

import java.util.Map;

/**
 * The pattern of the extension README: a method behind {@code @BearerAuth} that reads the caller from an
 * injected {@link JsonWebToken}, and calls another bean behind {@code @BearerAuth}.
 * <p>
 * The request is validated once, so the pattern also works for a DPoP-bound token, whose proof may be
 * checked once only.
 */
@Path("/jwt/caller")
@Produces(MediaType.APPLICATION_JSON)
@ApplicationScoped
@RegisterForReflection
@RunOnVirtualThread
public class CallerEndpoint {

    private final JsonWebToken caller;
    private final CallerNameService callerNameService;

    @Inject
    public CallerEndpoint(JsonWebToken caller, CallerNameService callerNameService) {
        this.caller = caller;
        this.callerNameService = callerNameService;
    }

    /**
     * @return the subject the method reads from the injected token, and the one the nested bean reads
     */
    @GET
    @BearerAuth(requiredScopes = {"email"})
    public Response caller() {
        return Response.ok(new ValidationResponse(true, String.valueOf(caller.getSubject()),
                Map.of("nestedSubject", String.valueOf(callerNameService.subject())))).build();
    }
}
