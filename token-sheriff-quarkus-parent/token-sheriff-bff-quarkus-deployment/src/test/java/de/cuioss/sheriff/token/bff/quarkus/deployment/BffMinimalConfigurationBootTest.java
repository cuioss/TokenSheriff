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

import de.cuioss.sheriff.token.validation.TokenValidator;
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

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * An application starts with exactly the lines the integrator's guide and the configuration reference print as
 * the minimal configuration.
 */
@Tag("quarkus-boot")
@DisplayName("The printed minimal configuration starts an application")
class BffMinimalConfigurationBootTest {

    @RegisterExtension
    static final QuarkusExtensionTest unitTest = PrintedConfiguration.application(_ -> true);

    @TestHTTPResource("/auth/session")
    URL sessionInfo;

    @Inject
    TokenValidator tokenValidator;

    @Test
    @DisplayName("serves the endpoints and has a validator for the issuer")
    void shouldStart() throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create(sessionInfo.toString()))
                .timeout(Duration.ofSeconds(20)).build();
        try (HttpClient client = HttpClient.newHttpClient()) {
            assertEquals(401, client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode());
        }
        assertDoesNotThrow(tokenValidator::getSecurityEventCounter);
    }

    @Test
    @DisplayName("is the same in the guide and in the configuration reference")
    void shouldPrintTheSameTwice() {
        String guide = PrintedConfiguration.printed(PrintedConfiguration.GUIDE);

        assertTrue(guide.contains(PrintedConfiguration.ISSUER_ENTRY), "the listing holds the issuer entry: " + guide);
        assertEquals(guide, PrintedConfiguration.printed(PrintedConfiguration.REFERENCE));
    }
}
