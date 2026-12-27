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

import io.quarkus.arc.BeanCreator;
import io.quarkus.arc.SyntheticCreationalContext;

import java.util.List;

/**
 * Creates the {@link BearerEndpointsWithoutScope} bean from what the build found ({@code BFF-12}).
 * <p>
 * The annotations are read at build time and the settings of an issuer at run time, so neither side can
 * judge alone whether the ID token of a login passes as a bearer token. The deployment processor registers
 * the bean with the places it found as the parameter {@link #ENDPOINTS}, which ArC writes into the
 * application; this creator turns the parameter into the bean. It reads no configuration. A bean without the
 * parameter is not created: no places would read as "every place requires a scope" and pass the check at start.
 *
 * @since 1.0
 */
public class BearerEndpointsWithoutScopeCreator implements BeanCreator<BearerEndpointsWithoutScope> {

    /** The name of the parameter that holds the descriptions of the places, a {@code String[]}. */
    public static final String ENDPOINTS = "endpoints";

    @Override
    public BearerEndpointsWithoutScope create(SyntheticCreationalContext<BearerEndpointsWithoutScope> context) {
        if (context.getParams().get(ENDPOINTS) instanceof String[] endpoints) {
            return new BearerEndpointsWithoutScope(List.of(endpoints));
        }
        throw new IllegalStateException("The bean of the bearer endpoints without a required scope was registered"
                + " without its parameter '" + ENDPOINTS + "', which the build always writes. The application"
                + " cannot check whether the ID token of a login passes as a bearer token.");
    }
}
