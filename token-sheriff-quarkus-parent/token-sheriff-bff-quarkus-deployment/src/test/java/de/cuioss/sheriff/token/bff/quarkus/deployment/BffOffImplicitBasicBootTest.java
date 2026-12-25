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

import io.quarkus.security.AuthenticationFailedException;
import io.quarkus.security.identity.AuthenticationRequestContext;
import io.quarkus.security.identity.IdentityProvider;
import io.quarkus.security.identity.SecurityIdentity;
import io.quarkus.security.identity.request.UsernamePasswordAuthenticationRequest;
import io.quarkus.security.runtime.QuarkusPrincipal;
import io.quarkus.security.runtime.QuarkusSecurityIdentity;
import io.quarkus.test.QuarkusExtensionTest;
import io.quarkus.test.common.http.TestHTTPResource;
import io.smallrye.mutiny.Uni;
import io.vertx.ext.web.Router;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.io.IOException;
import java.net.URI;
import java.net.URL;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The extension on the classpath and not switched on takes no authentication from the application: Quarkus
 * enables Basic authentication by itself only while the application has no other mechanism, so a mechanism
 * that is present and idle would switch it off.
 */
@Tag("quarkus-boot")
@DisplayName("An application on implicit Basic authentication, with the BFF extension switched off")
class BffOffImplicitBasicBootTest {

    private static final String USER = "alice";

    @RegisterExtension
    static final QuarkusExtensionTest unitTest = new QuarkusExtensionTest()
            .withApplicationRoot(jar -> jar.addClasses(Users.class, ApiRoutes.class))
            .overrideConfigKey("quarkus.http.test-port", "0")
            .overrideConfigKey("quarkus.http.auth.realm", "Users of the application")
            .overrideConfigKey("quarkus.http.auth.permission.api.paths", "/api/*")
            .overrideConfigKey("quarkus.http.auth.permission.api.policy", "authenticated");

    @TestHTTPResource("/api/me")
    URL protectedPath;

    private HttpResponse<String> get(String... headers) throws IOException, InterruptedException {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(protectedPath.toString()))
                .timeout(Duration.ofSeconds(20));
        if (headers.length > 0) {
            request.headers(headers);
        }
        try (HttpClient client = HttpClient.newHttpClient()) {
            return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
        }
    }

    @Test
    @DisplayName("authenticates a request by its Basic credentials")
    void shouldAuthenticateByBasic() throws Exception {
        String credentials = Base64.getEncoder().encodeToString((USER + ":" + USER).getBytes(StandardCharsets.UTF_8));

        HttpResponse<String> response = get("Authorization", "Basic " + credentials);

        assertEquals(200, response.statusCode());
        assertEquals("me", response.body());
    }

    @Test
    @DisplayName("challenges a request without credentials for Basic")
    void shouldChallengeForBasic() throws Exception {
        HttpResponse<String> response = get();

        assertEquals(401, response.statusCode());
        assertEquals("basic realm=\"Users of the application\"",
                response.headers().firstValue("WWW-Authenticate").orElse(""));
    }

    /** Knows one user, whose password is the user name. */
    @ApplicationScoped
    static class Users implements IdentityProvider<UsernamePasswordAuthenticationRequest> {

        @Override
        public Class<UsernamePasswordAuthenticationRequest> getRequestType() {
            return UsernamePasswordAuthenticationRequest.class;
        }

        @Override
        public Uni<SecurityIdentity> authenticate(UsernamePasswordAuthenticationRequest request,
                AuthenticationRequestContext context) {
            String password = new String(request.getPassword().getPassword());
            if (!USER.equals(request.getUsername()) || !USER.equals(password)) {
                return Uni.createFrom().failure(new AuthenticationFailedException());
            }
            return Uni.createFrom().item(QuarkusSecurityIdentity.builder()
                    .setPrincipal(new QuarkusPrincipal(USER)).build());
        }
    }

    /** The application's own route. */
    @ApplicationScoped
    static class ApiRoutes {

        void register(@Observes Router router) {
            router.get("/api/me").handler(context -> context.response().end("me"));
        }
    }
}
