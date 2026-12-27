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

import de.cuioss.sheriff.token.quarkus.annotation.BearerAuth;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.eclipse.microprofile.jwt.JsonWebToken;

import java.security.Principal;

/**
 * A bean with an injected {@code JsonWebToken} and {@code Principal} whose every method requires a scope: the
 * interceptor refuses a token without it before a method reads the injected one.
 */
@ApplicationScoped
public class ScopedInjectedTokenBean {

    @Inject
    JsonWebToken token;

    @Inject
    Principal principal;

    /** @return the subject of a bearer token with the scope */
    @BearerAuth(requiredScopes = "read")
    public String subject() {
        return token.getSubject();
    }

    /** @return the name of a bearer token with the scope */
    @BearerAuth(requiredScopes = "read")
    public String name() {
        return principal.getName();
    }
}
