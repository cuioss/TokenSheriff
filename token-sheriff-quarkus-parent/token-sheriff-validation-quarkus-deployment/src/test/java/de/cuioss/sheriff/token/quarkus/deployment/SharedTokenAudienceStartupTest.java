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

import io.quarkus.test.QuarkusExtensionTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies that an issuer whose access tokens and ID tokens are to accept one audience value fails the
 * application start, with the message {@code IssuerConfig} gives when the configuration is built.
 * <p>
 * The configuration is supplied through config overrides only: one enabled issuer with a JWKS source that
 * sets the same value as {@code expected-access-token-audience} and as {@code expected-id-token-audience},
 * and no {@code shared-token-audience-allowed}.
 * </p>
 */
@Tag("quarkus-boot")
@DisplayName("Startup fails when one audience value is expected of access tokens and of ID tokens")
class SharedTokenAudienceStartupTest {

    private static final String EXPECTED_MESSAGE = "The audience [shared-client] of issuer 'https://shared.example.com' is expected of access tokens (expectedAccessTokenAudience) and of ID tokens (expectedIdTokenAudience) alike, so a token of one kind passes the audience check of the other. Give each kind an audience of its own, or set sharedTokenAudienceAllowed(true) if the audience of the API is the client id.";

    @RegisterExtension
    static final QuarkusExtensionTest unitTest = new QuarkusExtensionTest()
            .withEmptyApplication()
            .overrideConfigKey("sheriff.token.issuers.shared.issuer-identifier", "https://shared.example.com")
            .overrideConfigKey("sheriff.token.issuers.shared.enabled", "true")
            .overrideConfigKey("sheriff.token.issuers.shared.jwks.http.url", "https://shared.example.com/jwks")
            .overrideConfigKey("sheriff.token.issuers.shared.expected-access-token-audience", "shared-client")
            .overrideConfigKey("sheriff.token.issuers.shared.expected-id-token-audience", "shared-client")
            .assertException(SharedTokenAudienceStartupTest::assertConfigurationFailure);

    private static void assertConfigurationFailure(Throwable thrown) {
        assertNotNull(thrown, "application startup must fail for an audience value both kinds accept");
        Throwable configurationFailure = findConfigurationFailure(thrown);
        assertNotNull(configurationFailure,
                "startup must fail with the message of IssuerConfig, but the cause chain was: " + thrown);
        assertInstanceOf(IllegalArgumentException.class, configurationFailure,
                "the configuration failure must be an IllegalArgumentException, was: " + configurationFailure);
    }

    private static Throwable findConfigurationFailure(Throwable thrown) {
        Throwable current = thrown;
        while (current != null) {
            if (EXPECTED_MESSAGE.equals(current.getMessage())) {
                return current;
            }
            current = current.getCause();
        }
        return null;
    }

    @Test
    @DisplayName("Should not start the application")
    void shouldFailStartup() {
        // Never invoked: QuarkusExtensionTest skips test methods once assertException is set, and the
        // startup failure itself is asserted in assertConfigurationFailure.
        fail("Application startup should have failed for an audience value both kinds accept");
    }
}
