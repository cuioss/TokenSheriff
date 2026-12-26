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

import de.cuioss.sheriff.token.quarkus.config.JwtPropertyKeys;
import de.cuioss.test.juli.LogAsserts;
import de.cuioss.test.juli.TestLogLevel;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import io.quarkus.runtime.StartupEvent;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * What the start does with the client id as an audience of bearer tokens ({@code BFF-12}): it fails, or warns
 * when the integrator accepts it.
 */
@EnableTestLogger
@DisplayName("The start and the client id as an audience of bearer tokens")
class TokenSheriffBffProducerAudienceTest {

    private static final String LOGIN_ENTRY = "main";
    private static final String LOG_ID = "TokenSheriffBff-112";

    /** The issuer entry {@code main} of the login, with {@code audiences} expected of every token. */
    private static Map<String, String> loginIssuerExpecting(String audiences) {
        Map<String, String> properties = new HashMap<>();
        properties.put(JwtPropertyKeys.ISSUERS.ENABLED.formatted(LOGIN_ENTRY), "true");
        properties.put(JwtPropertyKeys.ISSUERS.ISSUER_IDENTIFIER.formatted(LOGIN_ENTRY), BffFixture.ISSUER);
        properties.put(JwtPropertyKeys.ISSUERS.EXPECTED_AUDIENCE.formatted(LOGIN_ENTRY), audiences);
        return properties;
    }

    @Test
    @DisplayName("fails, and produces no settings, when the list holds the client id")
    void shouldFailStartForClientIdAsBearerAudience() {
        TokenSheriffBffProducer producer = new TokenSheriffBffProducer(
                BffFixture.configOf(loginIssuerExpecting(BffFixture.CLIENT_ID + ",https://api")));
        StartupEvent event = new StartupEvent();
        String listKey = JwtPropertyKeys.ISSUERS.EXPECTED_AUDIENCE.formatted(LOGIN_ENTRY);

        IllegalStateException atStart = assertThrows(IllegalStateException.class,
                () -> producer.validateConfigurationOnStartup(event));
        IllegalStateException atRouteSetup = assertThrows(IllegalStateException.class, producer::bffSettings);

        assertAll(
                () -> assertTrue(atStart.getMessage().contains(listKey), atStart.getMessage()),
                () -> assertTrue(atRouteSetup.getMessage().contains(listKey), atRouteSetup.getMessage()));
        LogAsserts.assertNoLogMessagePresent(TestLogLevel.WARN, LOG_ID);
    }

    @Test
    @DisplayName("goes on with the switch set, and warns of the entry that accepts the client id")
    void shouldWarnOfAcceptedClientId() {
        Map<String, String> properties = loginIssuerExpecting(BffFixture.CLIENT_ID + ",https://api");
        String switchKey = JwtPropertyKeys.ISSUERS.SHARED_TOKEN_AUDIENCE_ALLOWED.formatted(LOGIN_ENTRY);
        properties.put(switchKey, "true");
        TokenSheriffBffProducer producer = new TokenSheriffBffProducer(BffFixture.configOf(properties));

        assertDoesNotThrow(() -> producer.validateConfigurationOnStartup(new StartupEvent()));

        LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN,
                LOG_ID + ": Issuer entry '" + LOGIN_ENTRY
                        + "' accepts the client id as an audience of access tokens ('" + switchKey + "' is true)");
    }

    @Test
    @DisplayName("goes on without a warning when the list names the API alone")
    void shouldNotWarnForApiAlone() {
        TokenSheriffBffProducer producer = new TokenSheriffBffProducer(
                BffFixture.configOf(loginIssuerExpecting("https://api")));

        assertDoesNotThrow(() -> producer.validateConfigurationOnStartup(new StartupEvent()));

        LogAsserts.assertNoLogMessagePresent(TestLogLevel.WARN, LOG_ID);
    }
}
