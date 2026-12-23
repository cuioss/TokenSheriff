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

import de.cuioss.sheriff.token.bff.quarkus.config.BffRuntimeConfig;
import io.quarkus.test.QuarkusExtensionTest;
import io.quarkus.test.common.http.TestHTTPResource;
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
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The back-channel logout endpoint of a started application under Quarkus's default form limits, whose
 * form-attribute limit is 2048 characters: a logout token is a signed JWT and commonly longer, so the endpoint
 * reads its body itself, up to its own limit.
 */
@Tag("quarkus-boot")
@DisplayName("A started application reads a long logout token")
class BffBackChannelLogoutBootTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(20);

    @RegisterExtension
    static final QuarkusExtensionTest unitTest = BffBootSupport.enabledApplication()
            .overrideConfigKey(BffRuntimeConfig.BACK_CHANNEL_LOGOUT_ENABLED, "true")
            // The validator of the logout token needs an issuer to be built at all; its key set is empty.
            .overrideConfigKey("sheriff.token.issuers.default.enabled", "true")
            .overrideConfigKey("sheriff.token.issuers.default.issuer-identifier", BffBootSupport.UNREACHABLE_ISSUER)
            .overrideConfigKey("sheriff.token.issuers.default.audience-validation-disabled", "true")
            .overrideConfigKey("sheriff.token.issuers.default.jwks.content", "{\"keys\":[]}");

    @TestHTTPResource("/")
    URL base;

    private HttpResponse<String> post(String body) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create(base.toString()).resolve("/auth/backchannel-logout"))
                .timeout(TIMEOUT)
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
        try (HttpClient client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()) {
            return client.send(request, HttpResponse.BodyHandlers.ofString());
        }
    }

    @Test
    @DisplayName("hands a logout token over 2048 characters to the validator, which refuses it as a token")
    void shouldReadTokenBeyondTheFormAttributeLimit() throws Exception {
        String token = "a".repeat(3000) + "." + "b".repeat(3000) + "." + "c".repeat(300);

        HttpResponse<String> response = post("logout_token=" + token);

        assertAll(
                () -> assertEquals(400, response.statusCode()),
                () -> assertTrue(response.body().contains("/problems/logout-token-refused"),
                        "the endpoint read the token and the validator refused it: " + response.body()));
    }

    @Test
    @DisplayName("refuses a body over the endpoint's own limit with 413")
    void shouldRefuseBodyOverOwnLimit() throws Exception {
        HttpResponse<String> response = post("logout_token=" + "a".repeat(70_000));

        assertEquals(413, response.statusCode());
    }
}
