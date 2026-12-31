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
package de.cuioss.sheriff.token.validation;

import de.cuioss.sheriff.token.commons.transport.HttpJwksLoaderConfig;
import de.cuioss.sheriff.token.validation.test.InMemoryJWKSFactory;
import de.cuioss.test.juli.LogAsserts;
import de.cuioss.test.juli.TestLogLevel;
import de.cuioss.test.juli.TestLoggerFactory;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A setting that switches a security check off leaves one WARN when the issuer is built: the record
 * names the issuer and the setting, so the relaxation shows at start and not only in the
 * configuration.
 */
@EnableTestLogger
@DisplayName("IssuerConfig builder: one WARN per relaxed security check")
class IssuerConfigRelaxedCheckWarnTest {

    private static final String ISSUER = "https://issuer.example.com";
    private static final String RECORD = JWTValidationLogMessages.WARN.SECURITY_CHECK_RELAXED.resolveIdentifierString();
    private static final String PREFIX = RECORD + ": IssuerConfig for issuer '" + ISSUER + "' relaxes a security check with ";

    private static HttpJwksLoaderConfig.HttpJwksLoaderConfigBuilder keyServer() {
        return HttpJwksLoaderConfig.builder().jwksUrl("https://keys.example.com/jwks").issuerIdentifier(ISSUER);
    }

    @Test
    @DisplayName("Audience check off and an allow-list naming a metadata address: one record for each")
    void shouldWarnOfEachRelaxedSetting() {
        IssuerConfig config = IssuerConfig.builder()
                .issuerIdentifier(ISSUER)
                .audienceValidationDisabled(true)
                .httpJwksLoaderConfig(keyServer()
                        .allowLoopbackEgress(true)
                        .allowedEgressHost("169.254.169.254")
                        .allowedEgressHost("Metadata.Internal")
                        .build())
                .build();

        assertTrue(config.isAudienceValidationDisabled());
        LogAsserts.assertSingleLogMessagePresent(TestLogLevel.WARN, PREFIX
                + "audienceValidationDisabled=true: the audience of a token is not checked without an expected audience");
        LogAsserts.assertSingleLogMessagePresent(TestLogLevel.WARN, PREFIX
                + "allowLoopbackEgress=true: key and discovery endpoints on a loopback address are fetched");
        LogAsserts.assertSingleLogMessagePresent(TestLogLevel.WARN, PREFIX
                + "allowedEgressHost=[169.254.169.254, metadata.internal]: the addresses of these hosts are not checked before a fetch");
    }

    @Test
    @DisplayName("The settings of a discovery configuration are reported as well")
    void shouldWarnOfTheSettingsOfADiscoveryConfiguration() {
        IssuerConfig.builder()
                .issuerIdentifier(ISSUER)
                .expectedAudience("api")
                .httpJwksLoaderConfig(HttpJwksLoaderConfig.builder()
                        .wellKnownUrl("https://issuer.example.com/.well-known/openid-configuration")
                        .allowLoopbackEgress(true)
                        .build())
                .build();

        LogAsserts.assertSingleLogMessagePresent(TestLogLevel.WARN, PREFIX
                + "allowLoopbackEgress=true: key and discovery endpoints on a loopback address are fetched");
    }

    @Test
    @DisplayName("An issuer identifier with a line break is escaped in the record")
    void shouldEscapeTheIssuerIdentifier() {
        IssuerConfig.builder()
                .issuerIdentifier("https://issuer.example.com\nFORGED line")
                .audienceValidationDisabled(true)
                .clockSkewSeconds(301)
                .jwksContent(InMemoryJWKSFactory.createDefaultJwks())
                .build();

        assertTrue(TestLoggerFactory.getTestHandler().resolveLogMessagesContaining(TestLogLevel.WARN, "\nFORGED")
                .isEmpty(), "no WARN carries the line break");
        LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN,
                RECORD + ": IssuerConfig for issuer 'https://issuer.example.com\\nFORGED line' relaxes");
        LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN,
                "has a clock skew of 301 seconds");
    }

    @Test
    @DisplayName("An issuer with every check on logs no such record, and a disabled issuer none either")
    void shouldNotWarnWithoutARelaxedSetting() {
        IssuerConfig.builder()
                .issuerIdentifier(ISSUER)
                .expectedAudience("api")
                .httpJwksLoaderConfig(keyServer().build())
                .build();
        IssuerConfig.builder()
                .issuerIdentifier(ISSUER)
                .enabled(false)
                .audienceValidationDisabled(true)
                .jwksContent(InMemoryJWKSFactory.createDefaultJwks())
                .build();

        LogAsserts.assertNoLogMessagePresent(TestLogLevel.WARN, RECORD);
    }
}
