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

import io.quarkus.security.identity.IdentityProviderManager;
import io.quarkus.security.identity.SecurityIdentity;
import io.quarkus.security.identity.request.AuthenticationRequest;
import io.quarkus.security.identity.request.UsernamePasswordAuthenticationRequest;
import io.quarkus.vertx.http.runtime.security.ChallengeData;
import io.quarkus.vertx.http.runtime.security.HttpAuthenticationMechanism;
import io.quarkus.vertx.http.runtime.security.HttpCredentialTransport;
import io.quarkus.vertx.http.runtime.security.HttpSecurityConfiguration;
import io.smallrye.mutiny.Uni;
import io.vertx.ext.web.RoutingContext;
import org.jspecify.annotations.Nullable;

import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Quarkus's own Basic authentication, with the realm and the priority the application configured. It is handed
 * back to Quarkus by {@link BffHttpSecurity} while the extension is switched off.
 * <p>
 * The mechanism is looked up at the first use: Quarkus builds it from the HTTP security configuration, which
 * is not complete while this class is registered. That is also why it is not the Quarkus class itself, which
 * the registration refuses for an application that sets {@code quarkus.http.auth.realm}.
 *
 * @since 1.0
 */
final class ImplicitBasicMechanism implements HttpAuthenticationMechanism {

    private final AtomicReference<@Nullable HttpAuthenticationMechanism> built = new AtomicReference<>();

    private HttpAuthenticationMechanism basic() {
        HttpAuthenticationMechanism known = built.get();
        if (known == null) {
            // Two threads may both build one: it holds no state of its own.
            known = HttpSecurityConfiguration.get().getBasicAuthenticationMechanism();
            built.set(known);
        }
        return known;
    }

    @Override
    public Uni<SecurityIdentity> authenticate(RoutingContext context, IdentityProviderManager identityProviderManager) {
        return basic().authenticate(context, identityProviderManager);
    }

    @Override
    public Uni<ChallengeData> getChallenge(RoutingContext context) {
        return basic().getChallenge(context);
    }

    @Override
    public Set<Class<? extends AuthenticationRequest>> getCredentialTypes() {
        return Set.of(UsernamePasswordAuthenticationRequest.class);
    }

    @Override
    public Uni<HttpCredentialTransport> getCredentialTransport(RoutingContext context) {
        return basic().getCredentialTransport(context);
    }

    @Override
    public int getPriority() {
        return basic().getPriority();
    }
}
