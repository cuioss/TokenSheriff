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

import de.cuioss.sheriff.token.client.lifecycle.StoredToken;
import de.cuioss.sheriff.token.session.ServerSessionCookieBinding;
import de.cuioss.sheriff.token.session.SessionRecord;
import io.quarkus.builder.Version;
import io.quarkus.maven.dependency.Dependency;
import io.quarkus.test.QuarkusExtensionTest;
import io.quarkus.test.common.http.TestHTTPResource;
import jakarta.inject.Inject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.net.URI;
import java.net.URL;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * In an application with the BFF extension an injected {@code Principal} is the one of the bearer token and
 * not the logged-in user: the validation extension produces it from the bearer token of the request, so for a
 * user who is logged in by the session and sends no bearer token it has no name, while the
 * {@code SecurityIdentity} of Quarkus names the user ({@code BFF-12}). This is why the refusal of an injected
 * {@code Principal} points an application that only logs users in to the {@code SecurityIdentity}
 * ({@link BffInjectedPrincipalBootTest}).
 */
@Tag("quarkus-boot")
@DisplayName("The injected Principal of a user who is logged in by the session")
class BffInjectedPrincipalOfSessionBootTest {

    private static final String SUBJECT = "sub-alice";

    @RegisterExtension
    static final QuarkusExtensionTest unitTest = BffBootSupport.enabledApplication()
            .withApplicationRoot(jar -> jar.addClasses(BffBootSupport.class, InjectedPrincipalResource.class))
            .setForcedDependencies(List.of(Dependency.of("io.quarkus", "quarkus-rest", Version.getVersion())));

    @TestHTTPResource("/")
    URL base;

    @Inject
    ServerSessionCookieBinding sessions;

    @Test
    @DisplayName("has no name, while the SecurityIdentity names the user")
    void shouldBeTheBearerTokensAndNotTheUsers() throws Exception {
        SessionRecord sessionRecord = SessionRecord.builder().iss(BffBootSupport.UNREACHABLE_ISSUER).sub(SUBJECT)
                .acr("acr-1").amr(List.of("pwd")).groups(List.of()).build();
        String setCookie = sessions.bind(null, sessionRecord,
                new StoredToken("at-1", null, null, null, null, SUBJECT)).orElseThrow().setCookieHeaders().getFirst();
        HttpRequest request = HttpRequest.newBuilder(URI.create(base.toString()).resolve("/api/who"))
                .timeout(Duration.ofSeconds(20)).header("Cookie", setCookie.substring(0, setCookie.indexOf(';')))
                .build();

        HttpResponse<String> response;
        try (HttpClient client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()) {
            response = client.send(request, HttpResponse.BodyHandlers.ofString());
        }

        assertEquals(200, response.statusCode());
        assertEquals("principal=null;identity=" + SUBJECT, response.body());
    }
}
