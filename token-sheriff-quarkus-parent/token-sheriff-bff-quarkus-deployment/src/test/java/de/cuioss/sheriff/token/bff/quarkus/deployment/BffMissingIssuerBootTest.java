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
import jakarta.inject.Inject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * The printed minimal configuration without its issuer entry: the application starts, and the message the
 * integrator's guide names appears at the first use of the validator.
 */
@Tag("quarkus-boot")
@DisplayName("An application without an issuer entry starts and accepts no token")
class BffMissingIssuerBootTest {

    @RegisterExtension
    static final QuarkusExtensionTest unitTest = PrintedConfiguration
            .application(key -> !key.startsWith(PrintedConfiguration.ISSUER_ENTRY));

    @Inject
    TokenValidator tokenValidator;

    @Test
    @DisplayName("fails at the first use of the validator, with the message the guide names")
    void shouldFailAtTheFirstUse() {
        RuntimeException failure = assertThrows(RuntimeException.class, tokenValidator::getSecurityEventCounter);

        PrintedConfiguration.assertCause(failure, IllegalStateException.class,
                "No issuer configurations found in properties");
    }
}
