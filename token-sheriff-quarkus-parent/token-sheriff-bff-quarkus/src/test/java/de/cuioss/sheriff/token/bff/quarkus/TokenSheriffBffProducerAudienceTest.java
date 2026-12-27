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

import de.cuioss.sheriff.token.bff.quarkus.config.BearerEndpointsWithoutScope;
import de.cuioss.sheriff.token.quarkus.config.JwtPropertyKeys;
import de.cuioss.test.juli.LogAsserts;
import de.cuioss.test.juli.TestLogLevel;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import io.quarkus.runtime.StartupEvent;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * What the start does with an issuer entry of the login that lets the ID token of a login pass as a bearer
 * token ({@code BFF-12}), by the client id as an audience of bearer tokens or by no check that separates the
 * kinds: it fails, or warns when the integrator accepts it.
 */
@EnableTestLogger
@DisplayName("The start and the ID token of a login as a bearer token")
class TokenSheriffBffProducerAudienceTest {

    private static final String LOGIN_ENTRY = "main";
    private static final String LOG_ID = "TokenSheriffBff-112";
    private static final String UNSEPARATED_LOG_ID = "TokenSheriffBff-113";
    private static final String ENDPOINT = "@BearerAuth on method org.example.Orders#list";
    private static final BearerEndpointsWithoutScope TWO_ENDPOINTS = new BearerEndpointsWithoutScope(
            List.of(ENDPOINT, "@BearerToken on field org.example.Orders#token"));

    /** The issuer entry {@code main} of the login, which checks no audience and separates the kinds by nothing. */
    private static Map<String, String> loginIssuerWithoutSeparation() {
        Map<String, String> properties = new HashMap<>();
        properties.put(JwtPropertyKeys.ISSUERS.ENABLED.formatted(LOGIN_ENTRY), "true");
        properties.put(JwtPropertyKeys.ISSUERS.ISSUER_IDENTIFIER.formatted(LOGIN_ENTRY), BffFixture.ISSUER);
        properties.put(JwtPropertyKeys.ISSUERS.AUDIENCE_VALIDATION_DISABLED.formatted(LOGIN_ENTRY), "true");
        return properties;
    }

    @Test
    @DisplayName("fails when a bearer endpoint requires no scope and the entry separates the kinds by nothing")
    void shouldFailStartWithoutSeparation() {
        TokenSheriffBffProducer producer = new TokenSheriffBffProducer(
                BffFixture.configOf(loginIssuerWithoutSeparation()));
        StartupEvent event = new StartupEvent();

        IllegalStateException atStart = assertThrows(IllegalStateException.class,
                () -> producer.validateConfigurationOnStartup(event, TWO_ENDPOINTS));

        assertAll(
                () -> assertTrue(atStart.getMessage().contains("Issuer entry '" + LOGIN_ENTRY + "'"),
                        atStart.getMessage()),
                () -> assertTrue(atStart.getMessage().contains(ENDPOINT), atStart.getMessage()));
        LogAsserts.assertNoLogMessagePresent(TestLogLevel.WARN, UNSEPARATED_LOG_ID);
    }

    @Test
    @DisplayName("names the ways out of an injected JsonWebToken and Principal in the warning")
    void shouldWarnOfInjectedTokensWithTheirWaysOut() {
        Map<String, String> properties = loginIssuerWithoutSeparation();
        String switchKey = JwtPropertyKeys.ISSUERS.SHARED_TOKEN_AUDIENCE_ALLOWED.formatted(LOGIN_ENTRY);
        properties.put(switchKey, "true");
        TokenSheriffBffProducer producer = new TokenSheriffBffProducer(BffFixture.configOf(properties));
        String injected = "an injected JsonWebToken at field org.example.Orders#token";
        BearerEndpointsWithoutScope endpoints = new BearerEndpointsWithoutScope(
                List.of(injected, "an injected Principal at field org.example.Orders#principal"));

        assertDoesNotThrow(() -> producer.validateConfigurationOnStartup(new StartupEvent(), endpoints));

        LogAsserts.assertSingleLogMessagePresent(TestLogLevel.WARN, UNSEPARATED_LOG_ID + ": Issuer entry '"
                + LOGIN_ENTRY + "' separates an access token from the ID token of a login by nothing (no audience"
                + " of access tokens, no required claim beyond those every ID token carries, no type of access"
                + " tokens), and accepts that ('" + switchKey + "' is true): the ID token of a login"
                + " passes as a bearer token at 2 place(s) that require no scope, such as " + injected
                + ". Name the audience of the API, or require a scope at each of these places. Where a"
                + " JsonWebToken or a Principal is injected, inject @BearerToken(requiredScopes = ...) instead,"
                + " which requires a scope. An injected Principal is the one of the bearer token and not the"
                + " logged-in user: an application that only logs users in injects the SecurityIdentity of"
                + " Quarkus");
    }

    @Test
    @DisplayName("goes on with the switch set, and warns of the entry that separates the kinds by nothing")
    void shouldWarnOfAcceptedIdToken() {
        Map<String, String> properties = loginIssuerWithoutSeparation();
        String switchKey = JwtPropertyKeys.ISSUERS.SHARED_TOKEN_AUDIENCE_ALLOWED.formatted(LOGIN_ENTRY);
        properties.put(switchKey, "true");
        TokenSheriffBffProducer producer = new TokenSheriffBffProducer(BffFixture.configOf(properties));

        assertDoesNotThrow(() -> producer.validateConfigurationOnStartup(new StartupEvent(), TWO_ENDPOINTS));

        LogAsserts.assertSingleLogMessagePresent(TestLogLevel.WARN, UNSEPARATED_LOG_ID + ": Issuer entry '"
                + LOGIN_ENTRY + "' separates an access token from the ID token of a login by nothing (no audience"
                + " of access tokens, no required claim beyond those every ID token carries, no type of access"
                + " tokens), and accepts"
                + " that ('" + switchKey + "' is true): the ID token of a login"
                + " passes as a bearer token at 2 place(s) that require no scope, such as " + ENDPOINT
                + ". Name the audience of the API, or require a scope at each of these places");
        LogAsserts.assertNoLogMessagePresent(TestLogLevel.WARN, LOG_ID);
    }

    @Test
    @DisplayName("goes on without a warning when every bearer endpoint requires a scope")
    void shouldNotWarnWithoutUnscopedEndpoint() {
        TokenSheriffBffProducer producer = new TokenSheriffBffProducer(
                BffFixture.configOf(loginIssuerWithoutSeparation()));

        assertDoesNotThrow(() -> producer.validateConfigurationOnStartup(new StartupEvent(),
                BearerEndpointsWithoutScope.none()));

        LogAsserts.assertNoLogMessagePresent(TestLogLevel.WARN, UNSEPARATED_LOG_ID);
    }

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
        BearerEndpointsWithoutScope noEndpoints = BearerEndpointsWithoutScope.none();

        IllegalStateException atStart = assertThrows(IllegalStateException.class,
                () -> producer.validateConfigurationOnStartup(event, noEndpoints));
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

        assertDoesNotThrow(() -> producer.validateConfigurationOnStartup(new StartupEvent(), BearerEndpointsWithoutScope.none()));

        LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN,
                LOG_ID + ": Issuer entry '" + LOGIN_ENTRY
                        + "' accepts the client id as an audience of access tokens ('" + switchKey + "' is true)");
    }

    @Test
    @DisplayName("goes on without a warning when the list names the API alone")
    void shouldNotWarnForApiAlone() {
        TokenSheriffBffProducer producer = new TokenSheriffBffProducer(
                BffFixture.configOf(loginIssuerExpecting("https://api")));

        assertDoesNotThrow(() -> producer.validateConfigurationOnStartup(new StartupEvent(), BearerEndpointsWithoutScope.none()));

        LogAsserts.assertNoLogMessagePresent(TestLogLevel.WARN, LOG_ID);
    }
}
