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
import de.cuioss.sheriff.token.validation.TokenType;
import io.quarkus.test.QuarkusExtensionTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.util.List;
import java.util.Set;

import static de.cuioss.sheriff.token.bff.quarkus.deployment.BffClientIdAudienceBootTest.API;
import static de.cuioss.sheriff.token.bff.quarkus.deployment.BffClientIdAudienceBootTest.CLIENT_ID;
import static de.cuioss.sheriff.token.bff.quarkus.deployment.BffClientIdAudienceBootTest.ENTRY;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * An application whose API audience is its client id accepts that with
 * {@code shared-token-audience-allowed=true} ({@code BFF-12}): it starts, and the extension warns once that the
 * ID token of a login passes the audience check of a bearer token (TokenSheriffBff-112).
 */
@Tag("quarkus-boot")
@DisplayName("The client id in the audience list of the login's issuer, accepted with the switch")
class BffClientIdAudienceAcceptedBootTest {

    private static final String WARNING = "TokenSheriffBff-112";

    @RegisterExtension
    static final QuarkusExtensionTest unitTest = BffClientIdAudienceBootTest.clientIdBesideApi()
            .withApplicationRoot(jar -> jar.addClasses(BffBootSupport.class, BffClientIdAudienceBootTest.class))
            .overrideConfigKey(JwtPropertyKeys.ISSUERS.SHARED_TOKEN_AUDIENCE_ALLOWED.formatted(ENTRY), "true")
            .setLogRecordPredicate(logged -> String.valueOf(logged.getMessage()).contains(WARNING))
            .assertLogRecords(records -> assertEquals(1, records.size(), WARNING));

    @Inject
    List<IssuerConfig> issuers;

    @Test
    @DisplayName("starts, with the client id expected of ID tokens and the whole list of access tokens")
    void shouldStart() {
        assertEquals(1, issuers.size());
        IssuerConfig issuer = issuers.getFirst();
        assertAll(
                () -> assertEquals(Set.of(CLIENT_ID), issuer.getEffectiveAudience(TokenType.ID_TOKEN)),
                () -> assertEquals(Set.of(CLIENT_ID, API), issuer.getEffectiveAudience(TokenType.ACCESS_TOKEN)));
    }
}
