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

import io.quarkus.builder.Version;
import io.quarkus.maven.dependency.Dependency;
import io.quarkus.test.QuarkusExtensionTest;
import io.quarkus.test.common.http.TestHTTPResource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.net.URI;
import java.net.URL;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * What a REST endpoint protected by annotation answers without a session ({@code BFF-5}). A REST stack asks
 * for the challenge as a status and headers and builds the answer itself, so this is another way than the
 * one of a path-based permission, with the same answer. Each REST stack has a boot test of its own: Quarkus
 * refuses an application with both.
 */
abstract class JaxRsChallengeContract {

    private static final Duration TIMEOUT = Duration.ofSeconds(20);

    @TestHTTPResource("/")
    URL base;

    /** An application with the extension switched on, one REST stack and the protected resource. */
    static QuarkusExtensionTest applicationOn(String restStack) {
        return BffBootSupport.enabledApplication()
                .withApplicationRoot(jar -> jar.addClasses(BffBootSupport.class, JaxRsChallengeContract.class,
                        ProtectedResource.class))
                .setForcedDependencies(List.of(Dependency.of("io.quarkus", restStack, Version.getVersion())));
    }

    private HttpResponse<String> get(String path, String... headers) throws IOException, InterruptedException {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(base.toString()).resolve(path))
                .timeout(TIMEOUT).headers(headers);
        try (HttpClient client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()) {
            return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/me", "/api/admin"})
    @DisplayName("answers a script 401 with the problem document that names the login address")
    void shouldChallengeScript(String path) throws Exception {
        HttpResponse<String> response = get(path, "Accept", "application/json");

        assertAll(
                () -> assertEquals(401, response.statusCode()),
                () -> assertTrue(response.body().contains("\"login\":\"/auth/login\""), response.body()),
                () -> assertTrue(response.body().contains("/problems/"), response.body()),
                () -> assertEquals(List.of("application/problem+json"), response.headers().allValues("Content-Type")),
                () -> assertEquals(List.of("no-store"), response.headers().allValues("Cache-Control")),
                () -> assertEquals(List.of("no-referrer"), response.headers().allValues("Referrer-Policy")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/me", "/api/admin"})
    @DisplayName("redirects a navigation to the login start, not stored and without a referrer")
    void shouldRedirectNavigation(String path) throws Exception {
        HttpResponse<String> response = get(path, "Sec-Fetch-Mode", "navigate");

        assertAll(
                () -> assertEquals(302, response.statusCode()),
                () -> assertEquals(List.of("/auth/login?return=" + path.replace("/", "%2F")),
                        response.headers().allValues("Location")),
                () -> assertEquals(List.of("no-store"), response.headers().allValues("Cache-Control")),
                () -> assertEquals(List.of("no-referrer"), response.headers().allValues("Referrer-Policy")));
    }

    @Test
    @DisplayName("leaves a 401 the application answers itself as it is")
    void shouldLeaveOwnRefusalAlone() throws Exception {
        HttpResponse<String> response = get("/api/own-refusal", "Accept", "application/json");

        assertAll(
                () -> assertEquals(401, response.statusCode()),
                () -> assertEquals("", response.body()));
    }
}
