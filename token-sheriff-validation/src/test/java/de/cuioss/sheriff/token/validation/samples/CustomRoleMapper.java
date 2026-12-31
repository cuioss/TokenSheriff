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
package de.cuioss.sheriff.token.validation.samples;

import de.cuioss.sheriff.token.validation.domain.claim.ClaimValue;
import de.cuioss.sheriff.token.validation.domain.claim.mapper.ClaimMapper;
import de.cuioss.sheriff.token.validation.json.MapRepresentation;

// tag::custom-role-mapper[]
public class CustomRoleMapper implements ClaimMapper {
    @Override
    public ClaimValue map(MapRepresentation mapRepresentation, String claimName) {
        // Reads the client roles: the array "roles" of "my-api" inside "resource_access"
        return mapRepresentation.getNestedMap("resource_access")
                .flatMap(access -> access.getNestedMap("my-api"))
                .flatMap(client -> client.getStringList("roles"))
                .map(roles -> ClaimValue.forList(roles.toString(), roles))
                .orElse(null);
    }

    @Override
    public String sourceClaim(String claimName) {
        // The token has no "roles" claim. Without this, the mapper is never asked:
        // a mapper is asked only for a claim the token carries
        return "resource_access";
    }
}
// end::custom-role-mapper[]
