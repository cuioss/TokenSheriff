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
import jakarta.annotation.security.PermitAll;
import jakarta.annotation.security.RolesAllowed;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

/** The REST endpoints of an application whose access is declared by annotation, not by path. */
@Path("/api")
@Produces(MediaType.APPLICATION_JSON)
public class ProtectedResource {

    /** @return a JSON string only an authenticated request gets */
    @GET
    @Path("/me")
    @Authenticated
    public String me() {
        return "\"me\"";
    }

    /** @return a JSON string only a request with the group gets */
    @GET
    @Path("/admin")
    @RolesAllowed("g-admins")
    public String admin() {
        return "\"admin\"";
    }

    /** @return a {@code 401} of the application's own, which is no challenge of the extension */
    @GET
    @Path("/own-refusal")
    @PermitAll
    public Response ownRefusal() {
        return Response.status(Response.Status.UNAUTHORIZED).build();
    }
}
