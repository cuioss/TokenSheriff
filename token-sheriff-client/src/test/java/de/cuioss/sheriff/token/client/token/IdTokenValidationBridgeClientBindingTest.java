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
package de.cuioss.sheriff.token.client.token;

import de.cuioss.sheriff.token.client.config.ClientAuthMethod;
import de.cuioss.sheriff.token.client.config.ClientConfiguration;
import de.cuioss.sheriff.token.commons.events.SecurityEventCounter.EventType;
import de.cuioss.sheriff.token.validation.IssuerConfig;
import de.cuioss.sheriff.token.validation.TokenValidator;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimValue;
import de.cuioss.sheriff.token.validation.exception.TokenValidationException;
import de.cuioss.sheriff.token.validation.test.TestTokenHolder;
import de.cuioss.sheriff.token.validation.test.generator.TestTokenGenerators;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The ID token against the configured client (OIDC Core 1.0, section 3.1.3.7; {@code CLIENT-21}): a bridge built
 * for a client refuses a token of another issuer, for another client or issued to another one, also when the
 * validator checks no audience.
 */
@EnableTestLogger
@EnableGeneratorController
@DisplayName("IdTokenValidationBridge bound to a client")
class IdTokenValidationBridgeClientBindingTest {

    private static final String ISSUER = "https://issuer.example.com";
    private static final String CLIENT_ID = "bff-client";
    private static final String NONCE = "flow-nonce";

    private TestTokenHolder holder;
    private TokenValidator validator;

    @BeforeEach
    void setUp() {
        holder = TestTokenGenerators.idTokens().next();
        holder.withAudience(List.of("an-api", CLIENT_ID)).withAuthorizedParty(CLIENT_ID)
                .withClaim("iss", ClaimValue.forPlainString(ISSUER))
                .withClaim("nonce", ClaimValue.forPlainString(NONCE));
        validator = TokenValidator.builder().issuerConfig(issuer().audienceValidationDisabled(true).build()).build();
    }

    private IssuerConfig.IssuerConfigBuilder issuer() {
        return IssuerConfig.builder().issuerIdentifier(ISSUER).jwksLoader(holder.getPublicKeyAsLoader());
    }

    private IdTokenValidationBridge bridge(String issuer) {
        return new IdTokenValidationBridge(validator, ClientConfiguration.builder().issuer(issuer)
                .clientId(CLIENT_ID).clientSecret("secret").authMethod(ClientAuthMethod.CLIENT_SECRET_BASIC).build());
    }

    private static EventType refusal(IdTokenValidationBridge bridge, String token) {
        TokenValidationException refused = assertThrows(TokenValidationException.class,
                () -> bridge.validateRefreshedIdToken(token));
        assertFalse(refused.getMessage().contains("other-client"), "no claim value in the message");
        return refused.getEventType();
    }

    @Test
    @DisplayName("Should accept a token of the issuer for this client, with and without azp")
    void shouldAcceptATokenForThisClient() {
        IdTokenValidationBridge bridge = bridge(ISSUER);
        String withAzp = holder.getRawToken();
        String withoutAzp = holder.withAuthorizedParty(null).getRawToken();

        assertAll("a token for this client",
                () -> assertNotNull(bridge.validateIdToken(withAzp, NONCE)),
                () -> assertNotNull(bridge.validateRefreshedIdToken(withoutAzp)));
    }

    @ParameterizedTest(name = "aud {0}, azp {1}")
    @DisplayName("Should refuse a token for or issued to another client")
    @CsvSource({"other-client, bff-client, AUDIENCE_MISMATCH", "bff-client, other-client, AZP_MISMATCH"})
    void shouldRefuseATokenForAnotherClient(String audience, String authorizedParty, EventType expected) {
        IdTokenValidationBridge bridge = bridge(ISSUER);
        String token = holder.withAudience(List.of(audience)).withAuthorizedParty(authorizedParty).getRawToken();

        assertAll("at login and at a refresh",
                () -> assertEquals(expected, refusal(bridge, token)),
                () -> assertThrows(TokenValidationException.class, () -> bridge.validateIdToken(token, NONCE)));
    }

    @Test
    @DisplayName("Should need the client id among the audiences of a validator that checks them")
    void shouldNeedTheClientAmongTheExpectedAudiences() {
        String token = holder.withAudience(List.of(CLIENT_ID)).getRawToken();
        validator = TokenValidator.builder().issuerConfig(
                issuer().expectedAudience(CLIENT_ID).expectedAudience("an-api").build()).build();
        IdTokenValidationBridge both = bridge(ISSUER);
        validator = TokenValidator.builder().issuerConfig(issuer().expectedAudience("an-api").build()).build();
        IdTokenValidationBridge apiAlone = bridge(ISSUER);

        assertAll("the audiences the guide tells an application with bearer tokens to set",
                () -> assertNotNull(both.validateIdToken(token, NONCE)),
                () -> assertEquals(EventType.AUDIENCE_MISMATCH, refusal(apiAlone, token)));
    }

    @Test
    @DisplayName("Should refuse a token of another issuer the validator trusts")
    void shouldRefuseATokenOfAnotherIssuer() {
        IdTokenValidationBridge bridge = bridge("https://another-issuer.example.com");

        assertEquals(EventType.ISSUER_MISMATCH, refusal(bridge, holder.getRawToken()));
    }
}
