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
package de.cuioss.sheriff.token.client.flow;

import de.cuioss.sheriff.token.client.auth.ClientSecretBasicAuth;
import de.cuioss.sheriff.token.client.config.ClientAuthMethod;
import de.cuioss.sheriff.token.client.config.ClientConfiguration;
import de.cuioss.sheriff.token.client.discovery.ProviderMetadata;
import de.cuioss.sheriff.token.client.lifecycle.RevocationClient;
import de.cuioss.sheriff.token.client.token.IdTokenValidationBridge;
import de.cuioss.sheriff.token.client.token.TokenValidationBridge;
import de.cuioss.sheriff.token.commons.error.ClientProtocolException;
import de.cuioss.sheriff.token.validation.TokenValidator;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimValue;
import de.cuioss.sheriff.token.validation.exception.TokenValidationException;
import de.cuioss.sheriff.token.commons.events.SecurityEventCounter;
import de.cuioss.sheriff.token.validation.test.TestTokenHolder;
import de.cuioss.sheriff.token.validation.test.dispatcher.TokenDispatcher;
import de.cuioss.sheriff.token.validation.test.generator.TestTokenGenerators;
import de.cuioss.test.generator.Generators;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import de.cuioss.test.juli.LogAsserts;
import de.cuioss.test.juli.TestLogLevel;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import de.cuioss.test.mockwebserver.EnableMockWebServer;
import de.cuioss.test.mockwebserver.URIBuilder;
import lombok.Getter;
import mockwebserver3.MockWebServer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A login and its credentials belong to the configured provider ({@code CLIENT-8}, {@code CLIENT-16},
 * {@code T-MIXUP}; OpenID Connect Core 1.0 section 3.1.3.7, RFC 9700 section 4.4.2): with a validator
 * that trusts two issuers, no grant accepts a token of the other one, a login started at one provider is
 * not completed by the flow of another, and no operation sends its credentials to the document of
 * another provider.
 */
@EnableTestLogger
@EnableGeneratorController
@EnableMockWebServer
@DisplayName("A login and its credentials are bound to the configured provider")
class ProviderBindingTest {

    private static final String ISSUER_A = "https://a.example.com/realms/demo";
    private static final String ISSUER_B = "https://b.example.com/realms/demo";
    private static final String REDIRECT_URI = "https://rp.example.com/callback";

    @Getter
    private final TokenDispatcher moduleDispatcher = new TokenDispatcher();

    private TokenValidationBridge accessBridge;
    private IdTokenValidationBridge idBridge;

    @BeforeEach
    void setUp() {
        TokenValidator validator = TokenValidator.builder()
                .issuerConfig(accessToken(ISSUER_A).getIssuerConfig())
                .issuerConfig(accessToken(ISSUER_B).getIssuerConfig())
                .build();
        accessBridge = new TokenValidationBridge(validator);
        idBridge = new IdTokenValidationBridge(validator);
        moduleDispatcher.reset();
    }

    private static TestTokenHolder accessToken(String issuer) {
        return TestTokenGenerators.accessTokens().next().withClaim("iss", ClaimValue.forPlainString(issuer));
    }

    private static TestTokenHolder idToken(String issuer, String nonce) {
        return TestTokenGenerators.idTokens().next().withClaim("iss", ClaimValue.forPlainString(issuer))
                .withClaim("nonce", ClaimValue.forPlainString(nonce));
    }

    private static ClientConfiguration config(String issuer) {
        return ClientConfiguration.builder()
                .issuer(issuer)
                .clientId(Generators.letterStrings(5, 12).next())
                .clientSecret(Generators.letterStrings(8, 20).next())
                .authMethod(ClientAuthMethod.CLIENT_SECRET_BASIC)
                .scope("openid")
                .redirectUri(REDIRECT_URI)
                .allowInsecureHttp(true)
                .allowLoopbackEgress(true)
                .build();
    }

    private static ProviderMetadata metadata(String issuer, URIBuilder uriBuilder) {
        var metadata = new ProviderMetadata();
        metadata.issuer = issuer;
        metadata.authorizationEndpoint = issuer + "/authorize";
        metadata.codeChallengeMethodsSupported = List.of("S256");
        metadata.tokenEndpoint = uriBuilder.setPath("/oidc/token").buildAsString();
        metadata.pushedAuthorizationRequestEndpoint = uriBuilder.setPath("/oidc/par").buildAsString();
        metadata.revocationEndpoint = uriBuilder.setPath("/oidc/revoke").buildAsString();
        return metadata;
    }

    private AuthorizationCodeFlow codeFlow(ClientConfiguration config) {
        return new AuthorizationCodeFlow(config, new TokenEndpointClient(config), accessBridge, idBridge);
    }

    private static ClientSecretBasicAuth auth(ClientConfiguration config) {
        return new ClientSecretBasicAuth(config.getClientId(), config.getClientSecret());
    }

    private static CallbackParameters codeCallback(FlowContext context) {
        return new CallbackParameters(Generators.letterStrings(20, 40).next(), context.state(), null, null, null);
    }


    @ParameterizedTest(name = "access token of {0}, ID token of {1}")
    @CsvSource({
            ISSUER_B + "," + ISSUER_B,
            ISSUER_B + "," + ISSUER_A,
            ISSUER_A + "," + ISSUER_B})
    @DisplayName("Should refuse the code exchange")
    void shouldRefuseTheCodeExchange(String accessIssuer, String idIssuer, URIBuilder uriBuilder) {
        var config = config(ISSUER_A);
        var context = FlowContext.create(REDIRECT_URI);
        moduleDispatcher.respondWith(TokenDispatcher.tokenResponse(accessToken(accessIssuer).getRawToken(),
                null, idToken(idIssuer, context.nonce()).getRawToken(), 300));
        var flow = codeFlow(config);
        var metadata = metadata(ISSUER_A, uriBuilder);
        var callback = codeCallback(context);
        var clientAuth = auth(config);

        TokenValidationException refused = assertThrows(TokenValidationException.class,
                () -> flow.exchange(metadata, context, callback, clientAuth));

        assertEquals(SecurityEventCounter.EventType.ISSUER_MISMATCH, refused.getEventType());
    }

    @Test
    @DisplayName("Should accept the code exchange with both tokens of the configured issuer")
    void shouldAcceptTheConfiguredIssuer(URIBuilder uriBuilder) {
        var config = config(ISSUER_A);
        var context = FlowContext.create(REDIRECT_URI);
        moduleDispatcher.respondWith(TokenDispatcher.tokenResponse(accessToken(ISSUER_A).getRawToken(),
                null, idToken(ISSUER_A, context.nonce()).getRawToken(), 300));

        var result = codeFlow(config).exchange(metadata(ISSUER_A, uriBuilder), context, codeCallback(context),
                auth(config));

        assertAll("both tokens name the configured issuer",
                () -> assertEquals(ISSUER_A, result.accessToken().getIssuer()),
                () -> assertEquals(ISSUER_A, result.idToken().getIssuer()));
    }

    @Test
    @DisplayName("Should refuse the refresh as a redeemed validation refusal")
    void shouldRefuseTheRefresh(URIBuilder uriBuilder) {
        var config = config(ISSUER_A);
        String successor = Generators.letterStrings(20, 40).next();
        moduleDispatcher.respondWith(TokenDispatcher.tokenResponse(accessToken(ISSUER_B).getRawToken(),
                successor, null, 300));
        var flow = new RefreshFlow(config, new TokenEndpointClient(config), accessBridge, auth(config));
        var metadata = metadata(ISSUER_A, uriBuilder);
        String presented = Generators.letterStrings(20, 40).next();

        RedeemedValidationRefusalException refused = assertThrows(RedeemedValidationRefusalException.class,
                () -> flow.refresh(metadata, presented));

        RefreshFailureClassification classification = RefreshFlow.classify(refused);
        assertAll("the refusal comes after the redemption",
                () -> assertEquals(SecurityEventCounter.EventType.ISSUER_MISMATCH, refused.getEventType()),
                () -> assertEquals(RefreshFailureClassification.Kind.REDEEMED, classification.kind()),
                () -> assertEquals(successor, refused.redemption().rotatedRefreshToken(),
                        "the successor is named so that the caller can revoke it"));
    }

    @Test
    @DisplayName("Should refuse the client credentials grant")
    void shouldRefuseTheClientCredentialsGrant(URIBuilder uriBuilder) {
        var config = config(ISSUER_A);
        moduleDispatcher.respondWith(TokenDispatcher.tokenResponse(accessToken(ISSUER_B).getRawToken(),
                null, null, 300));
        var flow = new ClientCredentialsFlow(config, new TokenEndpointClient(config), accessBridge, auth(config));
        var metadata = metadata(ISSUER_A, uriBuilder);

        TokenValidationException refused = assertThrows(TokenValidationException.class,
                () -> flow.obtainToken(metadata));

        assertEquals(SecurityEventCounter.EventType.ISSUER_MISMATCH, refused.getEventType());
    }


    @Test
    @DisplayName("Should not be completed by the flow of the second provider: two flows, one store")
    void shouldNotCompleteWithTheFlowOfAnotherProvider(URIBuilder uriBuilder, MockWebServer server) {
        var configA = config(ISSUER_A);
        var configB = config(ISSUER_B);
        FlowContext started = codeFlow(configA).authorize(metadata(ISSUER_A, uriBuilder)).context();
        var flowB = codeFlow(configB);
        var metadataB = metadata(ISSUER_B, uriBuilder);
        var callback = codeCallback(started);
        var authB = auth(configB);

        ClientProtocolException refused = assertThrows(ClientProtocolException.class,
                () -> flowB.exchange(metadataB, started, callback, authB));

        assertAll("refused before code, verifier and client credential leave",
                () -> assertEquals(0, server.getRequestCount(), "no request reaches the second provider"),
                () -> assertFalse(refused.getMessage().contains(started.state()), "no state in the message"));
    }

    @Test
    @DisplayName("Should report an error callback with a foreign iss as a mix-up, not as the provider's error")
    void shouldCheckTheIssuerBeforeTheError(URIBuilder uriBuilder, MockWebServer server) {
        var config = config(ISSUER_A);
        var flow = codeFlow(config);
        var metadata = metadata(ISSUER_A, uriBuilder);
        FlowContext context = flow.authorize(metadata).context();
        var callback = new CallbackParameters(null, context.state(), "access_denied", null, ISSUER_B);
        var clientAuth = auth(config);

        ClientProtocolException refused = assertThrows(ClientProtocolException.class,
                () -> flow.exchange(metadata, context, callback, clientAuth));

        assertAll("RFC 9207 section 2.4: the error is not attributed to the intended server",
                () -> assertFalse(refused.getMessage().contains("access_denied"),
                        "the error of the foreign server is not reported: " + refused.getMessage()),
                () -> assertTrue(refused.getMessage().contains("'iss'"), refused.getMessage()),
                () -> assertEquals(0, server.getRequestCount()));
        LogAsserts.assertLogMessagePresentContaining(TestLogLevel.WARN, "TokenSheriffClient-105");
    }


    @Test
    @DisplayName("Should refuse the code exchange before the token request")
    void shouldRefuseAForeignDocumentAtTheCodeExchange(URIBuilder uriBuilder, MockWebServer server) {
        var config = config(ISSUER_A);
        var context = FlowContext.create(REDIRECT_URI);
        var flow = codeFlow(config);
        var foreign = metadata(ISSUER_B, uriBuilder);
        var callback = codeCallback(context);
        var clientAuth = auth(config);

        assertThrows(ClientProtocolException.class, () -> flow.exchange(foreign, context, callback, clientAuth));

        assertEquals(0, server.getRequestCount(), "code, verifier and credential stay with the client");

        // The refusal came before the callback was looked at, so the login can still be completed.
        moduleDispatcher.respondWith(TokenDispatcher.tokenResponse(accessToken(ISSUER_A).getRawToken(),
                null, idToken(ISSUER_A, context.nonce()).getRawToken(), 300));
        var completed = flow.exchange(metadata(ISSUER_A, uriBuilder), context, callback, clientAuth);

        assertEquals(ISSUER_A, completed.accessToken().getIssuer(), "the context was not used up");
    }

    @Test
    @DisplayName("Should refuse the refresh before the token request, as pre-redemption")
    void shouldRefuseAForeignDocumentAtTheRefresh(URIBuilder uriBuilder, MockWebServer server) {
        var config = config(ISSUER_A);
        var flow = new RefreshFlow(config, new TokenEndpointClient(config), accessBridge, auth(config));
        var foreign = metadata(ISSUER_B, uriBuilder);
        String presented = Generators.letterStrings(20, 40).next();

        ClientProtocolException refused = assertThrows(ClientProtocolException.class,
                () -> flow.refresh(foreign, presented));

        assertAll("the refresh token never left, so the session keeps it",
                () -> assertEquals(0, server.getRequestCount()),
                () -> assertEquals(RefreshFailureClassification.Kind.PRE_REDEMPTION,
                        RefreshFlow.classify(refused).kind()));
    }

    @Test
    @DisplayName("Should refuse the client credentials grant before the token request")
    void shouldRefuseAForeignDocumentAtTheClientCredentialsGrant(URIBuilder uriBuilder, MockWebServer server) {
        var config = config(ISSUER_A);
        var flow = new ClientCredentialsFlow(config, new TokenEndpointClient(config), accessBridge, auth(config));
        var foreign = metadata(ISSUER_B, uriBuilder);

        assertThrows(ClientProtocolException.class, () -> flow.obtainToken(foreign));

        assertEquals(0, server.getRequestCount());
    }

    @Test
    @DisplayName("Should refuse a pushed authorization request of the flow and of the step-up before the push")
    void shouldRefuseThePushedRequests(URIBuilder uriBuilder, MockWebServer server) {
        var config = config(ISSUER_A);
        var flow = codeFlow(config);
        var foreign = metadata(ISSUER_B, uriBuilder);
        var clientAuth = auth(config);
        var parClient = new ParClient(config);
        var stepUp = new StepUpHandler();
        var challenge = new StepUpChallengeParser.StepUpChallenge("mfa", null);

        assertAll("both pushed forms",
                () -> assertThrows(ClientProtocolException.class,
                        () -> flow.authorizePushed(foreign, clientAuth, AuthorizationRequestOptions.DEFAULTS)),
                () -> assertThrows(ClientProtocolException.class,
                        () -> stepUp.initiatePushed(config, foreign, challenge, parClient, clientAuth,
                                AuthorizationRequestOptions.DEFAULTS)));

        assertEquals(0, server.getRequestCount(), "no authenticated request reaches the foreign provider");
    }

    @Test
    @DisplayName("Should refuse the revocation before the token is sent")
    void shouldRefuseTheRevocation(URIBuilder uriBuilder, MockWebServer server) {
        var config = config(ISSUER_A);
        var client = new RevocationClient(config);
        var foreign = metadata(ISSUER_B, uriBuilder);
        var clientAuth = auth(config);
        String token = Generators.letterStrings(20, 40).next();

        assertThrows(ClientProtocolException.class,
                () -> client.revokeIfSupported(foreign, token, "refresh_token", clientAuth));

        assertEquals(0, server.getRequestCount(), "the token and the credential stay with the client");
    }

    @Test
    @DisplayName("Should name a trailing slash as the only difference, and no value of the document")
    void shouldNameTheSlash(URIBuilder uriBuilder) {
        var config = config(ISSUER_A);
        var flow = new ClientCredentialsFlow(config, new TokenEndpointClient(config), accessBridge, auth(config));
        var slashed = metadata(ISSUER_A + "/", uriBuilder);

        ClientProtocolException refused = assertThrows(ClientProtocolException.class,
                () -> flow.obtainToken(slashed));

        assertTrue(refused.getMessage().contains("trailing slash"), refused.getMessage());
    }

    @Test
    @DisplayName("Should accept a hand-built document without an issuer")
    void shouldAcceptADocumentWithoutIssuer(URIBuilder uriBuilder) {
        var config = config(ISSUER_A);
        moduleDispatcher.respondWith(TokenDispatcher.tokenResponse(accessToken(ISSUER_A).getRawToken(),
                null, null, 300));
        var flow = new ClientCredentialsFlow(config, new TokenEndpointClient(config), accessBridge, auth(config));
        var handBuilt = metadata(ISSUER_A, uriBuilder);
        handBuilt.issuer = null;

        assertEquals(ISSUER_A, flow.obtainToken(handBuilt).getIssuer(),
                "accepted on purpose: a document that names no issuer cannot be compared (SB-3)");
    }
}
