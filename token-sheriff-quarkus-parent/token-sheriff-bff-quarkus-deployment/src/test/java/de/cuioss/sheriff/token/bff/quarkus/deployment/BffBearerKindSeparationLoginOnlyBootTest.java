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

import de.cuioss.sheriff.token.validation.IssuerConfig;
import io.quarkus.test.QuarkusExtensionTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.util.List;

import static de.cuioss.sheriff.token.bff.quarkus.deployment.BffBootSupport.ID_TOKEN_ACCEPTED_WARNING;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * An application without a place that takes a bearer token starts with the entry
 * {@link BffBearerKindSeparationBootTest} refuses, as it did before ({@code BFF-12}): where no bearer token is
 * taken, no ID token passes as one: the application has no {@code @BearerAuth}, no {@code @BearerToken} and
 * injects neither a {@code JsonWebToken} nor a {@code Principal}. The extension warns of nothing.
 */
@Tag("quarkus-boot")
@DisplayName("An application that only logs users in, without a check that separates the kinds")
class BffBearerKindSeparationLoginOnlyBootTest {

    @RegisterExtension
    static final QuarkusExtensionTest unitTest = BffBootSupport
            .loginEntryWithoutSeparation()
            .setLogRecordPredicate(logged -> String.valueOf(logged.getMessage()).contains(ID_TOKEN_ACCEPTED_WARNING))
            .assertLogRecords(records -> assertEquals(0, records.size(), ID_TOKEN_ACCEPTED_WARNING));

    @Inject
    List<IssuerConfig> issuers;

    @Test
    @DisplayName("starts without a warning")
    void shouldStart() {
        assertEquals(1, issuers.size(), "the application started with the entry of the login");
    }
}
