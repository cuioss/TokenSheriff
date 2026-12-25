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
import de.cuioss.sheriff.token.bff.quarkus.config.BffRuntimeConfig;
import de.cuioss.sheriff.token.bff.quarkus.config.BffSettings;
import io.quarkus.security.identity.AuthenticationRequestContext;
import io.quarkus.security.identity.IdentityProvider;
import io.quarkus.security.identity.SecurityIdentity;
import io.quarkus.security.identity.request.AuthenticationRequest;
import io.quarkus.security.identity.request.TokenAuthenticationRequest;
import io.quarkus.security.identity.request.UsernamePasswordAuthenticationRequest;
import io.quarkus.vertx.http.runtime.security.HttpAuthenticationMechanism;
import io.quarkus.vertx.http.runtime.security.HttpSecurityPolicy;
import io.quarkus.vertx.http.security.HttpSecurity;
import io.smallrye.mutiny.Uni;
import org.eclipse.microprofile.config.Config;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * What the extension asks of the HTTP security of the application. That Quarkus applies it is shown by the boot
 * tests of the deployment module.
 */
@DisplayName("BffHttpSecurity")
class BffHttpSecurityTest {

    private static final String BASIC_HANDED_BACK = "mechanism ImplicitBasicMechanism";

    /** Every call on the HTTP security and its permissions, with the arguments. */
    private final List<String> calls = new ArrayList<>();

    @SuppressWarnings("unchecked")
    private <T> T recording(Class<T> type) {
        InvocationHandler recorder = (_, method, arguments) -> {
            Object argument = arguments == null ? "" : arguments[0];
            calls.add((method.getName() + " " + (argument instanceof String[] values
                    ? String.join(",", values)
                    : argument instanceof HttpAuthenticationMechanism || argument instanceof HttpSecurityPolicy
                    ? argument.getClass().getSimpleName() : argument)).strip());
            return method.getReturnType().isInterface() ? recording(method.getReturnType()) : null;
        };
        return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, recorder);
    }

    private List<String> callsOf(Map<String, String> properties, List<HttpAuthenticationMechanism> mechanisms,
            List<IdentityProvider<?>> providers) {
        Config config = BffFixture.configOf(properties);
        FixedInstance<BffSettings> settings = BffConfigMapper.isEnabled(config)
                ? new FixedInstance<>(BffConfigMapper.map(config))
                : new FixedInstance<>();
        calls.clear();
        new BffHttpSecurity(config, settings,
                new FixedInstance<>(mechanisms.toArray(HttpAuthenticationMechanism[]::new)),
                new FixedInstance<>(providers.toArray(IdentityProvider<?>[]::new)))
                .configure(recording(HttpSecurity.class));
        return List.copyOf(calls);
    }

    private List<String> callsWhenOff(Map<String, String> properties, List<HttpAuthenticationMechanism> mechanisms,
            List<IdentityProvider<?>> providers) {
        Map<String, String> off = new HashMap<>(properties);
        off.put(BffRuntimeConfig.ENABLED, "false");
        return callsOf(off, mechanisms, providers);
    }

    @Test
    @DisplayName("opens each path for the methods its endpoint answers")
    void shouldOpenThePathsForTheirMethods() {
        Map<String, String> bothFeatures = Map.of(BffRuntimeConfig.BACK_CHANNEL_LOGOUT_ENABLED, "true",
                BffRuntimeConfig.STEP_UP_ENABLED, "true");
        Map<String, String> neither = Map.of(BffRuntimeConfig.BACK_CHANNEL_LOGOUT_ENABLED, "false",
                BffRuntimeConfig.STEP_UP_ENABLED, "false");

        List<String> all = callsOf(bothFeatures, List.of(), List.of());
        List<String> core = callsOf(neither, List.of(), List.of());

        assertAll(
                () -> assertEquals(List.of(
                        "path auth/login,auth/login/return,auth/callback,auth/session,auth/step-up,auth/step-up/return",
                        "policy GetOnlyPolicy", "path auth/logout,auth/backchannel-logout", "permit"), all),
                () -> assertEquals(List.of("path auth/login,auth/login/return,auth/callback,auth/session",
                                "policy GetOnlyPolicy", "path auth/logout", "permit"), core,
                        "the path of a switched-off feature is the application's"));
    }

    @Test
    @DisplayName("hands Basic back while off, under the conditions Quarkus has")
    void shouldHandBasicBack() {
        IdentityProvider<?> users = new Provider<>(UsernamePasswordAuthenticationRequest.class);
        IdentityProvider<?> tokens = new Provider<>(TokenAuthenticationRequest.class);
        // Any mechanism does: only whether there is one counts.
        HttpAuthenticationMechanism own = new ImplicitBasicMechanism();

        List<String> handedBack = callsWhenOff(Map.of(), List.of(), List.of(tokens, users));
        List<String> withoutUsers = callsWhenOff(Map.of(), List.of(), List.of(tokens));
        List<String> withOwnMechanism = callsWhenOff(Map.of(), List.of(own), List.of(users));
        List<String> decidedByTheApplication = callsWhenOff(Map.of(BffHttpSecurity.BASIC_ENABLED, "false"),
                List.of(), List.of(users));

        assertAll(
                () -> assertEquals(List.of(BASIC_HANDED_BACK), handedBack),
                () -> assertEquals(List.of(), withoutUsers, "nothing could check a user name and a password"),
                () -> assertEquals(List.of(), withOwnMechanism, "the application has a mechanism of its own"),
                () -> assertEquals(List.of(), decidedByTheApplication, "quarkus.http.auth.basic is set"));
    }

    /** An identity provider that is only asked for the type of request it takes. */
    private record Provider<T extends AuthenticationRequest>(Class<T> requestType) implements IdentityProvider<T> {

        @Override
        public Class<T> getRequestType() {
            return requestType;
        }

        @Override
        public Uni<SecurityIdentity> authenticate(T request, AuthenticationRequestContext context) {
            throw new UnsupportedOperationException();
        }
    }
}
