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
package de.cuioss.sheriff.token.bff.quarkus;

import de.cuioss.sheriff.token.client.lifecycle.StoredToken;
import de.cuioss.sheriff.token.commons.error.TransportException;
import de.cuioss.sheriff.token.session.StepUpCompletion.ReplacedGrant;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Which tokens of the grant a step-up replaced the engine revokes at the provider ({@code BFF-11}).
 */
@EnableTestLogger
@DisplayName("The revocation of the grant a step-up replaced")
class ReplacedGrantRevocationTest {

    private final ProviderStub provider = new ProviderStub(false);
    private final BffEngine engine = new ProducedBff(provider.issuer(), Map.of()).engine;

    @AfterEach
    void stopProvider() {
        provider.close();
    }

    private static ReplacedGrant replaced(@Nullable String refreshToken, boolean sameProviderSession) {
        return new ReplacedGrant(new StoredToken("at-old", refreshToken, null, null, null, null),
                sameProviderSession);
    }

    @ParameterizedTest(name = "refresh token {0}, same provider session: {1}")
    @CsvSource(nullValues = "none", value = {"rt-old, true, at-old", "rt-old, false, rt-old+at-old",
            "none, false, at-old"})
    @DisplayName("the refresh token is revoked only when that cannot end the step-up's own grant")
    void shouldSpareTheRefreshTokenOfTheSameProviderSession(@Nullable String refreshToken,
            boolean sameProviderSession, String expected) {
        engine.revokeReplaced(replaced(refreshToken, sameProviderSession));

        assertEquals(List.of(expected.split("\\+")), provider.revokedTokens);
    }

    @Test
    @DisplayName("a refused revocation of the refresh token is reported, and the access token is still revoked")
    void shouldTryBothTokens() {
        provider.refreshTokenRevocationStatus = 503;
        ReplacedGrant replaced = replaced("rt-old", false);

        assertThrows(TransportException.class, () -> engine.revokeReplaced(replaced));

        assertEquals("at-old", provider.revokedTokens.getLast());
    }
}
