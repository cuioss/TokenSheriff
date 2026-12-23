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

import de.cuioss.sheriff.token.bff.quarkus.config.BffConfigMapper;
import de.cuioss.sheriff.token.bff.quarkus.config.BffRuntimeConfig;
import de.cuioss.sheriff.token.bff.quarkus.config.BffSettings;
import de.cuioss.sheriff.token.client.quarkus.config.ClientRuntimeConfig;
import io.quarkus.test.QuarkusExtensionTest;
import io.quarkus.test.common.http.TestHTTPResource;
import io.smallrye.config.SmallRyeConfigBuilder;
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
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The extension is opt-in: on the classpath but not switched on, it lets the application start and serves
 * nothing.
 */
@Tag("quarkus-boot")
@DisplayName("An application that does not switch the BFF extension on")
class BffExtensionOffBootTest {

    @RegisterExtension
    static final QuarkusExtensionTest unitTest = new QuarkusExtensionTest()
            .withApplicationRoot(jar -> jar.addClasses(BffBootSupport.class))
            .overrideConfigKey("quarkus.http.test-port", "0");

    @TestHTTPResource("/")
    URL base;

    /** Every path a switched-on extension with its defaults could serve, as its own mapper lays them out. */
    private static List<String> defaultPaths() {
        BffSettings.Paths defaults = BffConfigMapper.map(new SmallRyeConfigBuilder().withDefaultValues(Map.of(
                BffRuntimeConfig.ENABLED, "true",
                ClientRuntimeConfig.ISSUER, BffBootSupport.UNREACHABLE_ISSUER,
                ClientRuntimeConfig.CLIENT_ID, "bff-boot-client",
                ClientRuntimeConfig.CLIENT_SECRET, "bff-boot-client-secret",
                ClientRuntimeConfig.REDIRECT_URI, "https://app.example.com/auth/callback",
                ClientRuntimeConfig.SCOPES, "openid",
                ClientRuntimeConfig.ALLOW_INSECURE_HTTP, "true",
                ClientRuntimeConfig.ALLOW_LOOPBACK_EGRESS, "true")).build()).paths();
        List<String> paths = new ArrayList<>(defaults.flowEndpoints());
        paths.add(defaults.sessionInfo());
        return paths;
    }

    @Test
    @DisplayName("starts and serves none of the extension's endpoints")
    void shouldServeNothing() throws Exception {
        try (HttpClient client = HttpClient.newHttpClient()) {
            for (String path : defaultPaths()) {
                HttpResponse<String> response = client.send(HttpRequest.newBuilder(
                                URI.create(base.toString()).resolve(path)).timeout(Duration.ofSeconds(20)).build(),
                        HttpResponse.BodyHandlers.ofString());

                assertEquals(404, response.statusCode(), path);
            }
        }
    }
}
