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

import de.cuioss.sheriff.token.bff.quarkus.config.BffConfigMapper;
import de.cuioss.sheriff.token.bff.quarkus.config.BffSettings;
import io.quarkus.security.identity.IdentityProvider;
import io.quarkus.security.identity.SecurityIdentity;
import io.quarkus.security.identity.request.UsernamePasswordAuthenticationRequest;
import io.quarkus.vertx.http.runtime.security.HttpAuthenticationMechanism;
import io.quarkus.vertx.http.runtime.security.HttpSecurityPolicy;
import io.quarkus.vertx.http.security.HttpSecurity;
import io.smallrye.mutiny.Uni;
import io.vertx.core.http.HttpMethod;
import io.vertx.ext.web.RoutingContext;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.enterprise.inject.Any;
import jakarta.enterprise.inject.Instance;
import org.eclipse.microprofile.config.Config;

import java.util.List;

/**
 * What the extension contributes to the HTTP security of the application besides its authentication mechanism.
 *
 * <h2>Switched on: its own paths are open</h2>
 * A request without a session reaches the extension's own paths, whatever the application asks for on a wider
 * path: with an {@code authenticated} permission on every path, the login start would otherwise redirect to
 * itself. Quarkus applies the permission of the most specific path, so these exact paths take precedence over
 * a wildcard, and a permission the application sets on the same exact path is applied as well. Each endpoint
 * decides about its request itself. A path is opened for the methods its endpoint answers: a request for another
 * method there needs an identity, so nothing the application serves at that path escapes its own wildcard.
 * Nothing is opened for a feature that is switched off: its path is the
 * application's.
 *
 * <h2>Switched off: Basic authentication stays as Quarkus has it</h2>
 * Quarkus enables Basic authentication by itself when the application has no other mechanism. It decides that
 * when the application is built, where the extension's mechanism is present whatever the run-time switch says.
 * So when the extension is off, this class hands Quarkus its own Basic mechanism back, under the conditions
 * Quarkus has: {@code quarkus.http.auth.basic} is not set, there is no other mechanism, and there is an
 * identity provider for a user name and a password.
 *
 * @since 1.0
 */
@ApplicationScoped
public class BffHttpSecurity {

    /** Set by an application that decides about Basic authentication itself; fixed when it is built. */
    static final String BASIC_ENABLED = "quarkus.http.auth.basic";

    private final Config config;
    private final Instance<BffSettings> settings;
    private final Instance<HttpAuthenticationMechanism> mechanisms;
    private final Instance<IdentityProvider<?>> identityProviders;

    /**
     * @param config            the application's configuration
     * @param settings          the extension's settings; resolved only when the extension is switched on
     * @param mechanisms        the authentication mechanisms of the application; the extension's own is among
     *                          them only when the extension is switched on
     * @param identityProviders the identity providers of the application
     */
    BffHttpSecurity(Config config, Instance<BffSettings> settings,
            @Any Instance<HttpAuthenticationMechanism> mechanisms, @Any Instance<IdentityProvider<?>> identityProviders) {
        this.config = config;
        this.settings = settings;
        this.mechanisms = mechanisms;
        this.identityProviders = identityProviders;
    }

    /**
     * @param security the HTTP security of the application, fired while the HTTP server is set up
     * @throws IllegalStateException if the extension is switched on and its configuration is invalid
     */
    void configure(@Observes HttpSecurity security) {
        if (BffConfigMapper.isEnabled(config)) {
            BffSettings.Paths paths = settings.get().paths();
            // Not methods("GET").permit(): a permission with a method displaces one without on the same path, so
            // the application's own deny on it would no longer apply.
            security.path(relativeToRootPath(paths.servedForGet())).policy(new GetOnlyPolicy());
            security.path(relativeToRootPath(paths.servedForEveryMethod())).permit();
        } else if (quarkusWouldEnableBasic()) {
            security.mechanism(new ImplicitBasicMechanism());
        }
    }

    /** Without the leading slash, a path is read relative to quarkus.http.root-path, as the routes are. */
    private static String[] relativeToRootPath(List<String> paths) {
        return paths.stream().map(path -> path.substring(1)).toArray(String[]::new);
    }

    private boolean quarkusWouldEnableBasic() {
        return config.getOptionalValue(BASIC_ENABLED, Boolean.class).isEmpty()
                && mechanisms.stream().findAny().isEmpty()
                && identityProviders.stream()
                .anyMatch(provider -> UsernamePasswordAuthenticationRequest.class.equals(provider.getRequestType()));
    }

    /** Permits a {@code GET}, and a request for another method only with an identity. */
    static final class GetOnlyPolicy implements HttpSecurityPolicy {

        @Override
        public Uni<CheckResult> checkPermission(RoutingContext request, Uni<SecurityIdentity> identity,
                AuthorizationRequestContext requestContext) {
            return HttpMethod.GET.equals(request.request().method())
                    ? CheckResult.permit()
                    : identity.map(known -> new CheckResult(!known.isAnonymous()));
        }
    }
}
