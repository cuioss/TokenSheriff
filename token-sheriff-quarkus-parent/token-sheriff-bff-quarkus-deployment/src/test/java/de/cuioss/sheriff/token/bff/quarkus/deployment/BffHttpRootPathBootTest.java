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
 * An application that serves its routes under {@code quarkus.http.root-path}: the endpoints of {@code BFF-1}
 * are served below it, and a path of the extension that a browser is sent to carries it. With
 * {@code SameSite=Strict} the callback answers the page that navigates to the step-up's return endpoint
 * (ADR-0033 Q4); a page that named that endpoint without the root path would send the browser to a
 * {@code 404}.
 */
@Tag("quarkus-boot")
@DisplayName("An application under a non-root quarkus.http.root-path")
class BffHttpRootPathBootTest {

    @RegisterExtension
    static final QuarkusExtensionTest unitTest = BffBootSupport.enabledApplication()
            .overrideConfigKey("quarkus.http.root-path", "/app")
            .overrideConfigKey(BffRuntimeConfig.SESSION_COOKIE_SAME_SITE, "strict")
            .overrideConfigKey(BffRuntimeConfig.STEP_UP_ENABLED, "true");

    @TestHTTPResource("/")
    URL base;

    private HttpResponse<String> get(HttpClient client, String absolutePath) throws Exception {
        URI uri = new URI(base.getProtocol(), null, base.getHost(), base.getPort(), null, null, null)
                .resolve(absolutePath);
        return client.send(HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(20)).build(),
                HttpResponse.BodyHandlers.ofString());
    }

    @Test
    @DisplayName("serves the endpoints below the root path, and the Strict page names the return endpoint below it")
    void shouldCarryRootPathToNavigationPage() throws Exception {
        try (HttpClient client = HttpClient.newHttpClient()) {
            HttpResponse<String> page = get(client, "/app/auth/callback?code=c2&state=s2");
            HttpResponse<String> named = get(client, "/app/auth/step-up/return?code=c2&state=s2");
            HttpResponse<String> unprefixed = get(client, "/auth/callback?code=c2&state=s2");

            assertAll(
                    () -> assertEquals(200, page.statusCode()),
                    () -> assertTrue(page.body().contains("url=/app/auth/step-up/return?code=c2&amp;state=s2\""),
                            page.body()),
                    () -> assertEquals(401, named.statusCode(),
                            "the endpoint the page names is served: it asks for the session this request lacks"),
                    () -> assertEquals(404, unprefixed.statusCode(), "nothing is served outside the root path"));
        }
    }
}
