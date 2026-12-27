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
package de.cuioss.sheriff.token.quarkus.deployment;

import io.quarkus.builder.item.SimpleBuildItem;

import java.util.List;

/**
 * The places of the application that take a bearer token without requiring a scope of it, as
 * {@link TokenSheriffProcessor#findBearerEndpointsWithoutScope} reads them from the index.
 * <p>
 * An extension that knows of tokens of another kind signed by the same issuer consumes this item: where no
 * scope is required, nothing but the issuer's audience, required claims or token type tells such a token
 * from an access token. The BFF extension reads it for the ID token of a login ({@code BFF-12}). The item
 * is produced only when a build step consumes it.
 *
 * @since 1.0
 */
public final class BearerEndpointsWithoutScopeBuildItem extends SimpleBuildItem {

    private final List<String> endpoints;

    /**
     * @param endpoints one description per place, each naming the annotation or the injected type, the declaring
     *                  class and the member
     */
    public BearerEndpointsWithoutScopeBuildItem(List<String> endpoints) {
        this.endpoints = List.copyOf(endpoints);
    }

    /**
     * @return the descriptions, sorted; empty when every place requires a scope or the application takes
     *         no bearer token through the annotations or an injected {@code JsonWebToken} or {@code Principal}
     */
    public List<String> getEndpoints() {
        return endpoints;
    }
}
