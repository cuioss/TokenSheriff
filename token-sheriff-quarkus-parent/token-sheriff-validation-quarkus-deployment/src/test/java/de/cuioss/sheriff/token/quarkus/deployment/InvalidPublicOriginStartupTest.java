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
 * Verifies that a public origin with a path stops the start, before the first request reads it. The message
 * names the property and not the value.
 * <p>
 * The application has no enabled issuer: the check of the configuration runs at every start, not only when
 * a validator is built.
 * </p>
 */
@Tag("quarkus-boot")
@DisplayName("Startup fails for a sheriff.token.dpop.public-origin that is no origin")
class InvalidPublicOriginStartupTest {

    private static final String EXPECTED_MESSAGE = "Invalid value for property 'sheriff.token.dpop.public-origin'. Expected an origin such as 'https://api.example.com' or 'https://api.example.com:8443', without user information, path, query or fragment.";

    @RegisterExtension
    static final QuarkusExtensionTest unitTest = new QuarkusExtensionTest()
            .withEmptyApplication()
            .overrideConfigKey("sheriff.token.dpop.public-origin", "https://api.example.com/app")
            .assertException(InvalidPublicOriginStartupTest::assertRefusal);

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
