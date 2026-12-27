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
package de.cuioss.sheriff.token.bff.quarkus.deployment;

import io.quarkus.security.Authenticated;
import io.quarkus.security.identity.SecurityIdentity;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

import java.security.Principal;

/** A REST endpoint for a logged-in user that reads the injected {@code Principal} and the identity of Quarkus. */
@Path("/api")
@Produces(MediaType.TEXT_PLAIN)
public class InjectedPrincipalResource {

    @Inject
    Principal principal;

    @Inject
    SecurityIdentity identity;

    /** @return the name of the injected principal and the name of the identity's principal */
    @GET
    @Path("/who")
    @Authenticated
    public String who() {
        return "principal=" + principal.getName() + ";identity=" + identity.getPrincipal().getName();
    }
}
