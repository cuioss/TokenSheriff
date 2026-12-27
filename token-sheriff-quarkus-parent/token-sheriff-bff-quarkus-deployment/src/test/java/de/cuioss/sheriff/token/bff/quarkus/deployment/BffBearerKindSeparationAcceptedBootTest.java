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

import de.cuioss.sheriff.token.quarkus.config.JwtPropertyKeys;
import de.cuioss.sheriff.token.validation.IssuerConfig;
import io.quarkus.test.QuarkusExtensionTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.util.List;
import java.util.logging.Level;
import java.util.logging.LogRecord;

import static de.cuioss.sheriff.token.bff.quarkus.deployment.BffBootSupport.ID_TOKEN_ACCEPTED_WARNING;
import static de.cuioss.sheriff.token.bff.quarkus.deployment.BffBootSupport.LOGIN_ENTRY;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The application {@link BffBearerKindSeparationBootTest} refuses starts with
 * {@code shared-token-audience-allowed=true} ({@code BFF-12}), and the extension warns once of the entry that
 * accepts the ID token of a login as a bearer token (TokenSheriffBff-113).
 */
@Tag("quarkus-boot")
@DisplayName("Bearer endpoints without a check that separates the kinds, accepted with the switch")
class BffBearerKindSeparationAcceptedBootTest {

    @RegisterExtension
    static final QuarkusExtensionTest unitTest = BffBootSupport
            .loginEntryWithoutSeparation(UnscopedBearerBean.class)
            .overrideConfigKey(JwtPropertyKeys.ISSUERS.SHARED_TOKEN_AUDIENCE_ALLOWED.formatted(LOGIN_ENTRY), "true")
            .setLogRecordPredicate(logged -> String.valueOf(logged.getMessage()).contains(ID_TOKEN_ACCEPTED_WARNING))
            .assertLogRecords(records -> assertEquals(List.of(Level.WARNING),
                    records.stream().map(LogRecord::getLevel).toList(), ID_TOKEN_ACCEPTED_WARNING));

    @Inject
    List<IssuerConfig> issuers;

    @Test
    @DisplayName("starts, and warns of the entry once")
    void shouldStart() {
        assertEquals(1, issuers.size(), "the application started with the entry of the login");
    }
}
