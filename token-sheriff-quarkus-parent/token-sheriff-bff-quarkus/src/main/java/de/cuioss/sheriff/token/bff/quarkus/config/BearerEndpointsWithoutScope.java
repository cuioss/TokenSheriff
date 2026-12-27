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
package de.cuioss.sheriff.token.bff.quarkus.config;

import java.util.List;

/**
 * The places of the application that take a bearer token without requiring a scope of it ({@code BFF-12}).
 * <p>
 * The build reads them from the {@code @BearerAuth} and {@code @BearerToken} annotations of the application and
 * from the injection points that receive the {@code JsonWebToken} or {@code Principal} of the bearer token, and records them as the one bean of this type; the check of the configuration reads them when the
 * application starts, because the settings that decide on the kind of a token are known only then.
 *
 * @param endpoints one description per place, each naming the annotation or the injected type, the class and the
 *                  member; empty when every place requires a scope or the application takes no bearer token
 *                  this way
 * @since 1.0
 */
public record BearerEndpointsWithoutScope(List<String> endpoints) {

    /** Keeps a copy of the list. */
    public BearerEndpointsWithoutScope {
        endpoints = List.copyOf(endpoints);
    }

    /** @return the answer of an application without such a place */
    public static BearerEndpointsWithoutScope none() {
        return new BearerEndpointsWithoutScope(List.of());
    }
}
