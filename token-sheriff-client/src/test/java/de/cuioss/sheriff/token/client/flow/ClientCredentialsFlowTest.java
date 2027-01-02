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

import de.cuioss.sheriff.token.client.auth.ClientAuthentication;
import de.cuioss.sheriff.token.client.auth.ClientSecretBasicAuth;
import de.cuioss.sheriff.token.client.auth.PrivateKeyJwtAuth;
import de.cuioss.sheriff.token.client.config.ClientAuthMethod;
import de.cuioss.sheriff.token.client.config.ClientConfiguration;
import de.cuioss.sheriff.token.client.discovery.ProviderMetadata;
import de.cuioss.sheriff.token.client.dpop.DpopProofGenerator;
import de.cuioss.sheriff.token.client.dpop.SenderConstraint;
import de.cuioss.sheriff.token.client.token.TokenValidationBridge;
import de.cuioss.sheriff.token.commons.error.TransportException;
import de.cuioss.sheriff.token.validation.TokenValidator;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimName;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimValue;
import de.cuioss.sheriff.token.validation.domain.token.AccessTokenContent;
import de.cuioss.sheriff.token.validation.exception.TokenValidationException;
import de.cuioss.sheriff.token.validation.test.TestTokenHolder;
import de.cuioss.sheriff.token.validation.test.dispatcher.TokenDispatcher;
import de.cuioss.test.generator.Generators;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import de.cuioss.test.mockwebserver.EnableMockWebServer;
import de.cuioss.test.mockwebserver.URIBuilder;
import lombok.Getter;
import mockwebserver3.MockWebServer;
import mockwebserver3.RecordedRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.spec.ECGenParameterSpec;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

@EnableTestLogger
@EnableGeneratorController
@EnableMockWebServer
@DisplayName("ClientCredentialsFlow retrieve-then-validate loop")
class ClientCredentialsFlowTest {

    @Getter
    private final TokenDispatcher moduleDispatcher = new TokenDispatcher();

    private TestTokenHolder holder;
    private TokenValidationBridge bridge;

    @BeforeEach
    void setUp() {
        holder = ClientFixtures.accessToken();
        TokenValidator validator = TokenValidator.builder().issuerConfig(holder.getIssuerConfig()).build();
        bridge = new TokenValidationBridge(validator);
        moduleDispatcher.reset();
    }

    private static ClientConfiguration config() {
        return config(List.of("api"));
    }

    private static ClientConfiguration config(List<String> scopes) {
        return ClientConfiguration.builder()
                .issuer(ClientFixtures.ISSUER)
                .clientId(Generators.nonBlankStrings().next())
                .clientSecret(Generators.nonBlankStrings().next())
                .authMethod(ClientAuthMethod.CLIENT_SECRET_BASIC)
                .scopes(scopes)
                .allowInsecureHttp(true)
                .allowLoopbackEgress(true)
                .build();
    }

    private static ProviderMetadata metadata(URIBuilder uriBuilder) {
        var metadata = new ProviderMetadata();
        metadata.tokenEndpoint = uriBuilder.addPathSegments("oidc", "token").buildAsString();
        return metadata;
    }

    private ClientCredentialsFlow flow(ClientConfiguration config, ClientAuthentication clientAuthentication) {
        return new ClientCredentialsFlow(config, new TokenEndpointClient(config), bridge, clientAuthentication);
    }

    private static ClientSecretBasicAuth basicAuth(ClientConfiguration config) {
        return new ClientSecretBasicAuth(config.getClientId(), config.getClientSecret());
    }

    @Test
    @DisplayName("Should obtain, validate, and return the access token with client_secret_basic auth")
    void shouldObtainAndValidateToken(URIBuilder uriBuilder, MockWebServer server) throws Exception {
        moduleDispatcher.respondWith(TokenDispatcher.tokenResponse(holder.getRawToken(), null, null, 300));
        var config = config();

        AccessTokenContent content = flow(config, basicAuth(config)).obtainToken(metadata(uriBuilder));

        assertNotNull(content, "validated access token content should be returned");
        RecordedRequest request = server.takeRequest();
        String authorization = request.getHeaders().get("Authorization");
        assertNotNull(authorization, "Authorization header present");
        assertTrue(authorization.startsWith("Basic "),
                "client_secret_basic must send an HTTP Basic Authorization header");
    }

    @Test
    @DisplayName("Should acquire a service-to-service token with private_key_jwt when the strategy is injected")
    void shouldAcquireWithPrivateKeyJwt(URIBuilder uriBuilder, MockWebServer server) throws Exception {
        moduleDispatcher.respondWith(TokenDispatcher.tokenResponse(holder.getRawToken(), null, null, 300));
        var config = config();
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair keyPair = generator.generateKeyPair();
        // URIBuilder is mutable, so metadata(uriBuilder) must be resolved once: a second call would
        // append another "/token" segment and point the request at the wrong path.
        ProviderMetadata metadata = metadata(uriBuilder);
        var privateKeyJwt = new PrivateKeyJwtAuth(config.getClientId(),
                config.getIssuer(), keyPair.getPrivate(),
                Generators.letterStrings(3, 8).next(), "RS256");

        AccessTokenContent content = flow(config, privateKeyJwt).obtainToken(metadata);

        assertNotNull(content, "key-based client_credentials acquisition must return a validated token");
        RecordedRequest request = server.takeRequest();
        String body = request.getBody() == null ? "" : request.getBody().utf8();
        assertAll("private_key_jwt wire request",
                () -> assertTrue(body.contains("grant_type=client_credentials"),
                        "grant_type must remain client_credentials"),
                () -> assertTrue(body.contains("client_assertion="),
                        "the private_key_jwt assertion must be sent — the flow is no longer capped at a shared secret"),
                () -> assertNull(request.getHeaders().get("Authorization"),
                        "private_key_jwt authenticates via a form assertion, not an Authorization header"));
    }

    static Stream<Arguments> configuredScopes() {
        return Stream.of(
                Arguments.of(List.of(), Map.of("grant_type", List.of("client_credentials"))),
                Arguments.of(List.of("api"),
                        Map.of("grant_type", List.of("client_credentials"), "scope", List.of("api"))),
                Arguments.of(List.of("api", "read:all"),
                        Map.of("grant_type", List.of("client_credentials"), "scope", List.of("api read:all"))));
    }

    @ParameterizedTest(name = "scopes {0}")
    @MethodSource("configuredScopes")
    @DisplayName("Should send the grant type and the configured scopes, and no other parameter")
    void shouldSendExactlyTheExpectedForm(List<String> scopes, Map<String, List<String>> expected,
            URIBuilder uriBuilder, MockWebServer server) throws Exception {
        moduleDispatcher.respondWith(TokenDispatcher.tokenResponse(holder.getRawToken(), null, null, 300));
        var config = config(scopes);

        flow(config, basicAuth(config)).obtainToken(metadata(uriBuilder));

        assertEquals(expected, ClientFixtures.formParameters(server.takeRequest()),
                "client_secret_basic adds nothing to the form, so these are all its parameters");
    }

    @Test
    @DisplayName("Should send a DPoP proof and accept the token bound to its key")
    void shouldSendProofUnderDpopConstraint(URIBuilder uriBuilder, MockWebServer server) throws Exception {
        SenderConstraint constraint = dpopConstraint();
        moduleDispatcher.respondWith(dpopBoundResponse(constraint, "DPoP"));
        var config = config();
        ProviderMetadata metadata = metadata(uriBuilder);

        AccessTokenContent content = constrainedFlow(config, constraint).obtainToken(metadata);

        List<String> proofs = server.takeRequest().getHeaders().values("DPoP");
        assertEquals(1, proofs.size(), "one proof is sent with the request");
        String claims = new String(Base64.getUrlDecoder().decode(proofs.getFirst().split("\\.")[1]),
                StandardCharsets.UTF_8);
        assertAll("the constrained request",
                () -> assertNotNull(content, "the bound token is validated and returned"),
                () -> assertTrue(claims.contains("\"htm\":\"POST\""), "the proof names the method: " + claims),
                () -> assertTrue(claims.contains("\"htu\":\"" + metadata.tokenEndpoint + "\""),
                        "the proof names the token endpoint: " + claims));
    }

    @Test
    @DisplayName("Should refuse a Bearer answer to a DPoP-constrained request")
    void shouldRefuseBearerAnswerUnderDpopConstraint(URIBuilder uriBuilder) {
        SenderConstraint constraint = dpopConstraint();
        moduleDispatcher.respondWith(dpopBoundResponse(constraint, "Bearer"));
        var flow = constrainedFlow(config(), constraint);
        var metadata = metadata(uriBuilder);

        var refusal = assertThrows(RedeemedResponseException.class, () -> flow.obtainToken(metadata));

        assertEquals("Token endpoint issued token_type 'Bearer' in answer to a DPoP-constrained request; "
                + "expected 'DPoP'", refusal.getMessage(), "the downgrade is named");
    }

    @Test
    @DisplayName("Should refuse provider metadata without a token endpoint before any request")
    void shouldRefuseMissingTokenEndpoint() {
        var config = config();
        var flow = flow(config, basicAuth(config));
        var metadata = new ProviderMetadata();

        var refusal = assertThrows(IllegalStateException.class, () -> flow.obtainToken(metadata));

        assertAll("the missing endpoint",
                () -> assertEquals("provider metadata is missing the token endpoint", refusal.getMessage()),
                () -> assertEquals(0, moduleDispatcher.getCallCounter(), "no request is sent"));
    }

    private static SenderConstraint dpopConstraint() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
            generator.initialize(new ECGenParameterSpec("secp256r1"));
            return SenderConstraint.dpop(new DpopProofGenerator(generator.generateKeyPair(), "ES256"));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("EC key pair generation failed", e);
        }
    }

    private ClientCredentialsFlow constrainedFlow(ClientConfiguration config, SenderConstraint constraint) {
        return new ClientCredentialsFlow(config, new TokenEndpointClient(config), bridge, basicAuth(config),
                constraint);
    }

    /** @return a token response whose access token is bound to the key of {@code constraint} */
    private String dpopBoundResponse(SenderConstraint constraint, String tokenType) {
        return "{\"access_token\":\""
                + DpopBoundAccessTokens.boundTo(holder, constraint.binding().confirmation())
                + "\",\"token_type\":\"" + tokenType + "\",\"expires_in\":300}";
    }

    @Test
    @DisplayName("Should delegate Basic encoding to ClientSecretBasicAuth rather than duplicate it")
    void shouldDelegateBasicEncodingToStrategy(URIBuilder uriBuilder, MockWebServer server) throws Exception {
        moduleDispatcher.respondWith(TokenDispatcher.tokenResponse(holder.getRawToken(), null, null, 300));
        var config = config();
        var basicAuth = basicAuth(config);
        Map<String, String> expectedHeaders = new HashMap<>();
        basicAuth.decorate(new HashMap<>(), expectedHeaders);

        flow(config, basicAuth).obtainToken(metadata(uriBuilder));

        RecordedRequest request = server.takeRequest();
        assertEquals(expectedHeaders.get("Authorization"), request.getHeaders().get("Authorization"),
                "the flow must delegate Basic encoding to ClientSecretBasicAuth, not reimplement it");
    }

    @Test
    @DisplayName("Should reject a null client authentication strategy")
    void shouldRejectNullClientAuthentication() {
        var config = config();
        var endpointClient = new TokenEndpointClient(config);

        assertThrows(NullPointerException.class,
                () -> new ClientCredentialsFlow(config, endpointClient, bridge, null),
                "a null client authentication strategy must be rejected");
    }

    @Test
    @DisplayName("Should surface the error answer of the token endpoint by its reason")
    void shouldRejectErrorResponse(URIBuilder uriBuilder) {
        moduleDispatcher.returnOAuthError();
        var config = config();
        var flow = flow(config, basicAuth(config));
        var metadata = metadata(uriBuilder);

        var refusal = assertThrows(TransportException.class, () -> flow.obtainToken(metadata));

        assertEquals("Token endpoint rejected the presented credential with HTTP 400 (RFC 6749 §5.2 'invalid_grant')", refusal.getMessage());
    }

    @Test
    @DisplayName("Should reject a retrieved token that fails pipeline validation")
    void shouldRejectTamperedToken(URIBuilder uriBuilder) {
        holder.withClaim(ClaimName.ISSUER.getName(), ClaimValue.forPlainString("https://attacker.example.com"));
        moduleDispatcher.respondWith(TokenDispatcher.tokenResponse(holder.getRawToken(), null, null, 300));
        var config = config();
        var flow = flow(config, basicAuth(config));
        var metadata = metadata(uriBuilder);

        assertThrows(TokenValidationException.class, () -> flow.obtainToken(metadata));
    }
}
