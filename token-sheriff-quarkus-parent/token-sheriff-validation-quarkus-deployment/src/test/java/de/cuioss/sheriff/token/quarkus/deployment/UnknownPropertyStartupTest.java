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
 * Verifies that a misspelt key, {@code dpop.requird} for {@code dpop.required}, stops the start instead of being read by nobody.
 * <p>
 * The application has no enabled issuer: the check of the configuration runs at every start, not only when
 * a validator is built.
 * </p>
 */
@Tag("quarkus-boot")
@DisplayName("Startup fails for a property below sheriff.token. that the extension does not know")
class UnknownPropertyStartupTest {

    private static final String EXPECTED_MESSAGE = "Unknown Token-Sheriff property [sheriff.token.issuers.keycloak.dpop.requird]. The extension knows no such key, so the value would be ignored. Correct the spelling or remove it.";

    @RegisterExtension
    static final QuarkusExtensionTest unitTest = new QuarkusExtensionTest()
            .withEmptyApplication()
            .overrideConfigKey("sheriff.token.issuers.keycloak.dpop.requird", "true")
            .assertException(UnknownPropertyStartupTest::assertRefusal);

    private static void assertRefusal(Throwable thrown) {
        assertNotNull(thrown, "the start must fail");
        Throwable current = thrown;
        while (current != null && !EXPECTED_MESSAGE.equals(current.getMessage())) {
            current = current.getCause();
        }
        assertInstanceOf(IllegalStateException.class, current,
                "the start must fail with the refusal of the configuration, but the cause chain was: " + thrown);
    }

    @Test
    @DisplayName("Should not start the application")
    void shouldFailStartup() {
        // Never invoked: QuarkusExtensionTest skips test methods once assertException is set
        fail("The start should have failed");
    }
}
