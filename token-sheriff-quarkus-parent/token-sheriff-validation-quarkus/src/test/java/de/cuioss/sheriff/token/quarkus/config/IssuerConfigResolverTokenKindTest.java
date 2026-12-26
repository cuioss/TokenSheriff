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
package de.cuioss.sheriff.token.quarkus.config;

import de.cuioss.http.client.adapter.RetryConfig;
import de.cuioss.sheriff.token.quarkus.test.TestConfig;
import de.cuioss.sheriff.token.validation.IssuerConfig;
import de.cuioss.sheriff.token.validation.TokenType;
import de.cuioss.test.juli.LogAsserts;
import de.cuioss.test.juli.TestLogLevel;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The issuer properties that tell the kinds of token apart, as {@link IssuerConfigResolver} maps them to
 * {@link IssuerConfig}: {@code expected-access-token-audience}, {@code expected-id-token-audience},
 * {@code shared-token-audience-allowed} and {@code access-token-required-claims}.
 */
@DisplayName("IssuerConfigResolver: audience per kind of token and claims required of an access token")
@EnableTestLogger
class IssuerConfigResolverTokenKindTest {

    private static final String ISSUER_NAME = "kinds";
    private static final String ISSUER_IDENTIFIER = "https://kinds.example.com";
    private static final String API_AUDIENCE = "https://api.kinds.example.com";
    private static final String CLIENT_ID = "kinds-client";

    private static Map<String, String> issuerProperties() {
        Map<String, String> properties = new HashMap<>();
        properties.put(JwtPropertyKeys.ISSUERS.ENABLED.formatted(ISSUER_NAME), "true");
        properties.put(JwtPropertyKeys.ISSUERS.ISSUER_IDENTIFIER.formatted(ISSUER_NAME), ISSUER_IDENTIFIER);
        properties.put(JwtPropertyKeys.ISSUERS.JWKS_URL.formatted(ISSUER_NAME), ISSUER_IDENTIFIER + "/jwks");
        return properties;
    }

    private static IssuerConfig resolve(Map<String, String> properties) {
        return new IssuerConfigResolver(new TestConfig(properties), RetryConfig.defaults(), null, null)
                .resolveIssuerConfigs().getFirst();
    }

    @Test
    @DisplayName("The property names are the documented ones")
    void shouldNameProperties() {
        assertAll(
                () -> assertEquals("sheriff.token.issuers.kinds.expected-access-token-audience",
                        JwtPropertyKeys.ISSUERS.EXPECTED_ACCESS_TOKEN_AUDIENCE.formatted(ISSUER_NAME)),
                () -> assertEquals("sheriff.token.issuers.kinds.expected-id-token-audience",
                        JwtPropertyKeys.ISSUERS.EXPECTED_ID_TOKEN_AUDIENCE.formatted(ISSUER_NAME)),
                () -> assertEquals("sheriff.token.issuers.kinds.shared-token-audience-allowed",
                        JwtPropertyKeys.ISSUERS.SHARED_TOKEN_AUDIENCE_ALLOWED.formatted(ISSUER_NAME)),
                () -> assertEquals("sheriff.token.issuers.kinds.access-token-required-claims",
                        JwtPropertyKeys.ISSUERS.ACCESS_TOKEN_REQUIRED_CLAIMS.formatted(ISSUER_NAME)));
    }

    @Test
    @DisplayName("An issuer that sets none of the properties keeps the defaults")
    void shouldKeepDefaults() {
        Map<String, String> properties = issuerProperties();
        properties.put(JwtPropertyKeys.ISSUERS.EXPECTED_AUDIENCE.formatted(ISSUER_NAME), CLIENT_ID);

        IssuerConfig config = resolve(properties);

        assertAll(
                () -> assertEquals(Set.of(CLIENT_ID), config.getExpectedAudience()),
                () -> assertEquals(Set.of(), config.getExpectedAccessTokenAudience()),
                () -> assertEquals(Set.of(), config.getExpectedIdTokenAudience()),
                () -> assertFalse(config.isSharedTokenAudienceAllowed()),
                () -> assertEquals(Set.of(), config.getAccessTokenRequiredClaims()));
    }

    @Test
    @DisplayName("The audiences per kind are read as comma-separated lists")
    void shouldMapAudiencePerKind() {
        Map<String, String> properties = issuerProperties();
        properties.put(JwtPropertyKeys.ISSUERS.EXPECTED_ACCESS_TOKEN_AUDIENCE.formatted(ISSUER_NAME),
                API_AUDIENCE + ", " + API_AUDIENCE + "/v2");
        properties.put(JwtPropertyKeys.ISSUERS.EXPECTED_ID_TOKEN_AUDIENCE.formatted(ISSUER_NAME),
                CLIENT_ID + "," + CLIENT_ID + "-2");

        IssuerConfig config = resolve(properties);

        assertAll(
                () -> assertEquals(Set.of(API_AUDIENCE, API_AUDIENCE + "/v2"),
                        config.getEffectiveAudience(TokenType.ACCESS_TOKEN)),
                () -> assertEquals(Set.of(CLIENT_ID, CLIENT_ID + "-2"), config.getEffectiveAudience(TokenType.ID_TOKEN)),
                () -> assertEquals(Set.of(), config.getExpectedAudience()));
    }

    @Test
    @DisplayName("The claims required of an access token are read as a comma-separated list")
    void shouldMapRequiredClaims() {
        Map<String, String> properties = issuerProperties();
        properties.put(JwtPropertyKeys.ISSUERS.EXPECTED_AUDIENCE.formatted(ISSUER_NAME), API_AUDIENCE);
        properties.put(JwtPropertyKeys.ISSUERS.ACCESS_TOKEN_REQUIRED_CLAIMS.formatted(ISSUER_NAME), "scope, client_id");

        IssuerConfig config = resolve(properties);

        assertEquals(Set.of("scope", "client_id"), config.getAccessTokenRequiredClaims());
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            expected-access-token-audience | ', ,'
            expected-access-token-audience | ','
            expected-access-token-audience | '  '
            expected-id-token-audience     | ', ,'
            expected-id-token-audience     | ','
            expected-id-token-audience     | '  '
            access-token-required-claims   | ', ,'
            access-token-required-claims   | ','
            access-token-required-claims   | '  '
            """)
    @DisplayName("A list property that is set and names no value fails the resolution, with the property named")
    void shouldRefuseListPropertyWithoutValue(String property, String value) {
        String key = "sheriff.token.issuers.%s.%s".formatted(ISSUER_NAME, property);
        Map<String, String> properties = issuerProperties();
        properties.put(JwtPropertyKeys.ISSUERS.EXPECTED_AUDIENCE.formatted(ISSUER_NAME), API_AUDIENCE);
        properties.put(key, value);

        var refused = assertThrows(IllegalStateException.class, () -> resolve(properties));

        assertEquals("Property '%s' is set and names no value. Name at least one value, or remove the property."
                .formatted(key), refused.getMessage());
    }

    @Test
    @DisplayName("A value expected of both kinds fails the resolution with the message of the builder")
    void shouldRefuseSharedAudience() {
        Map<String, String> properties = issuerProperties();
        properties.put(JwtPropertyKeys.ISSUERS.EXPECTED_ACCESS_TOKEN_AUDIENCE.formatted(ISSUER_NAME), CLIENT_ID);
        properties.put(JwtPropertyKeys.ISSUERS.EXPECTED_ID_TOKEN_AUDIENCE.formatted(ISSUER_NAME), CLIENT_ID);

        var refused = assertThrows(IllegalArgumentException.class, () -> resolve(properties));

        assertEquals("The audience [kinds-client] of issuer 'https://kinds.example.com' is expected of access tokens (expectedAccessTokenAudience) and of ID tokens (expectedIdTokenAudience) alike, so a token of one kind passes the audience check of the other. Give each kind an audience of its own, or set sharedTokenAudienceAllowed(true) if the audience of the API is the client id.",
                refused.getMessage());
    }

    @Test
    @DisplayName("shared-token-audience-allowed accepts the shared value and is logged at WARN")
    void shouldMapSharedAudienceSwitch() {
        Map<String, String> properties = issuerProperties();
        properties.put(JwtPropertyKeys.ISSUERS.EXPECTED_ACCESS_TOKEN_AUDIENCE.formatted(ISSUER_NAME), CLIENT_ID);
        properties.put(JwtPropertyKeys.ISSUERS.EXPECTED_ID_TOKEN_AUDIENCE.formatted(ISSUER_NAME), CLIENT_ID);
        properties.put(JwtPropertyKeys.ISSUERS.SHARED_TOKEN_AUDIENCE_ALLOWED.formatted(ISSUER_NAME), "true");

        IssuerConfig config = resolve(properties);

        assertTrue(config.isSharedTokenAudienceAllowed());
        LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN,
                "TokenSheriff-174: IssuerConfig for issuer 'https://kinds.example.com' has sharedTokenAudienceAllowed=true");
    }

    @Test
    @DisplayName("One list alone, without expected-audience, fails the resolution")
    void shouldRefuseKindWithoutAudience() {
        Map<String, String> properties = issuerProperties();
        properties.put(JwtPropertyKeys.ISSUERS.EXPECTED_ACCESS_TOKEN_AUDIENCE.formatted(ISSUER_NAME), API_AUDIENCE);

        var refused = assertThrows(IllegalArgumentException.class, () -> resolve(properties));

        assertTrue(refused.getMessage().startsWith("No audience is expected of the ID tokens of issuer"),
                refused.getMessage());
    }
}
