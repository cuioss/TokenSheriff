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

import de.cuioss.sheriff.token.quarkus.annotation.BearerAuth;
import io.quarkus.test.QuarkusExtensionTest;
import io.quarkus.test.common.http.TestHTTPResource;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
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

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The rejection of {@code @BearerAuth} is sent as a finished string. This application has RESTEasy and no
 * JSON provider for it, as the test classpath of this module has none: a body that needs one could not be
 * written, and the caller would get a 500 or a 401 without its body.
 */
@Tag("quarkus-boot")
@DisplayName("@BearerAuth answers with status, challenge and problem document in an application without a JSON provider")
class BearerAuthRejectionWithoutJsonProviderBootTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(20);
    private static final String TYPE_BASE = "https://cuioss.github.io/TokenSheriff/problems/";

    @RegisterExtension
    static final QuarkusExtensionTest unitTest = new QuarkusExtensionTest()
            .withApplicationRoot(jar -> jar.addClasses(SecuredResource.class))
            .withConfigurationResource("application-integration.properties")
            .overrideConfigKey("quarkus.http.test-port", "0");

    @TestHTTPResource("/secured")
    URL secured;

    @Test
    @DisplayName("without a token: 401, the Bearer challenge and the token-missing document")
    void shouldAnswerMissingToken() throws Exception {
        HttpResponse<String> response = send(HttpRequest.newBuilder(URI.create(secured.toString())));

        assertAll(
                () -> assertEquals(401, response.statusCode()),
                () -> assertEquals("Bearer realm=\"protected-resource\"",
                        response.headers().firstValue("WWW-Authenticate").orElse(null)),
                () -> assertEquals("application/problem+json",
                        response.headers().firstValue("Content-Type").orElse(null)),
                () -> assertEquals("{\"type\":\"" + TYPE_BASE + "token-missing\",\"title\":\"Bearer token required\","
                        + "\"status\":401,\"detail\":\"The request carries no bearer token.\"}", response.body()));
    }

    @Test
    @DisplayName("with a token that is none: 401, the invalid_token challenge and the token-invalid document")
    void shouldAnswerInvalidToken() throws Exception {
        HttpResponse<String> response = send(HttpRequest.newBuilder(URI.create(secured.toString()))
                .header("Authorization", "Bearer not.a.token"));

        assertAll(
                () -> assertEquals(401, response.statusCode()),
                () -> assertEquals("Bearer realm=\"protected-resource\", error=\"invalid_token\","
                        + " error_description=\"The access token is invalid\"",
                        response.headers().firstValue("WWW-Authenticate").orElse(null)),
                () -> assertEquals("application/problem+json",
                        response.headers().firstValue("Content-Type").orElse(null)),
                () -> assertEquals("{\"type\":\"" + TYPE_BASE + "token-invalid\",\"title\":\"Token validation failed\","
                        + "\"status\":401,\"detail\":\"The presented token could not be validated.\"}",
                        response.body()));
    }

    private static HttpResponse<String> send(HttpRequest.Builder request) throws Exception {
        try (HttpClient client = HttpClient.newHttpClient()) {
            return client.send(request.timeout(TIMEOUT).build(), HttpResponse.BodyHandlers.ofString());
        }
    }

    @Path("/secured")
    public static class SecuredResource {

        @GET
        @BearerAuth
        public String get() {
            return "protected";
        }
    }
}
