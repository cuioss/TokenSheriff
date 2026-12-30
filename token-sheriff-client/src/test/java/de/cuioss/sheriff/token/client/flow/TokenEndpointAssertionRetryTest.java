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

import de.cuioss.sheriff.token.client.auth.PrivateKeyJwtAuth;
import de.cuioss.sheriff.token.client.config.ClientAuthMethod;
import de.cuioss.sheriff.token.client.config.ClientConfiguration;
import de.cuioss.sheriff.token.client.discovery.ProviderMetadata;
import de.cuioss.sheriff.token.client.dpop.DpopProofGenerator;
import de.cuioss.sheriff.token.client.dpop.SenderConstraint;
import de.cuioss.sheriff.token.client.token.IdTokenValidationBridge;
import de.cuioss.sheriff.token.client.token.TokenValidationBridge;
import de.cuioss.sheriff.token.commons.error.TransportException;
import de.cuioss.sheriff.token.validation.TokenValidator;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimValue;
import de.cuioss.sheriff.token.validation.test.TestTokenHolder;
import de.cuioss.sheriff.token.validation.test.dispatcher.TokenDispatcher;
import de.cuioss.test.generator.Generators;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import de.cuioss.test.mockwebserver.EnableMockWebServer;
import de.cuioss.test.mockwebserver.URIBuilder;
import de.cuioss.test.mockwebserver.dispatcher.HttpMethodMapper;
import de.cuioss.test.mockwebserver.dispatcher.ModuleDispatcherElement;
import lombok.Getter;
import mockwebserver3.MockResponse;
import mockwebserver3.RecordedRequest;
import okhttp3.Headers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Pins that a DPoP nonce retry carries a client assertion of its own (CL-1): with {@code private_key_jwt}
 * the request that answers a {@code use_dpop_nonce} challenge must not present the {@code jti} of the
 * refused one.
 * <p>
 * The token endpoint of this test records the {@code jti} of every assertion before it looks at the DPoP
 * proof, refuses a repeated one with {@code invalid_client}, and asks once for a nonce. A client that
 * sends the encoded form of the first attempt again is refused; one that authenticates again is served.
 * <p>
 * It also pins that the nonce a success answer supplies is sent with the next request (CL-26, RFC 9449
 * section 8.2): the same endpoint, told to supply a nonce with each {@code 200}, sees the second request
 * carry the first nonce and the third the second, and refuses none.
 */
@EnableTestLogger
@EnableGeneratorController
@EnableMockWebServer
@DisplayName("A DPoP nonce retry carries a fresh private_key_jwt assertion")
class TokenEndpointAssertionRetryTest {

    private static final KeyPair RSA_KEY_PAIR;

    static {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            RSA_KEY_PAIR = generator.generateKeyPair();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("RSA key pair generation failed", e);
        }
    }

    @Getter
    private final JtiRecordingDispatcher moduleDispatcher = new JtiRecordingDispatcher();

    private TestTokenHolder accessHolder;
    private TestTokenHolder idHolder;
    private TokenValidationBridge accessBridge;
    private IdTokenValidationBridge idBridge;
    private ClientConfiguration config;
    private DpopProofGenerator proofGenerator;

    @BeforeEach
    void setUp() {
        accessHolder = ClientFixtures.accessToken();
        idHolder = ClientFixtures.idToken();
        TokenValidator validator = TokenValidator.builder().issuerConfig(accessHolder.getIssuerConfig()).build();
        accessBridge = new TokenValidationBridge(validator);
        idBridge = new IdTokenValidationBridge(validator);
        config = ClientFixtures.confidentialClient()
                .authMethod(ClientAuthMethod.PRIVATE_KEY_JWT)
                .allowInsecureHttp(true)
                .allowLoopbackEgress(true)
                .build();
        proofGenerator = new DpopProofGenerator(RSA_KEY_PAIR, "RS256");
        moduleDispatcher.reset();
    }

    private static ProviderMetadata metadata(URIBuilder uriBuilder) {
        var metadata = new ProviderMetadata();
        metadata.issuer = ClientFixtures.ISSUER;
        metadata.tokenEndpoint = uriBuilder.addPathSegment("token").buildAsString();
        return metadata;
    }

    private PrivateKeyJwtAuth privateKeyJwt() {
        return new PrivateKeyJwtAuth(config.getClientId(), ClientFixtures.ISSUER, RSA_KEY_PAIR.getPrivate(),
                Generators.letterStrings(3, 8).next(), "RS256");
    }

    private String dpopTokenResponse(String refreshToken, String idToken) {
        String accessToken = DpopBoundAccessTokens.boundTo(accessHolder, proofGenerator.jkt());
        return TokenDispatcher.tokenResponse(accessToken, refreshToken, idToken, 300)
                .replace("\"token_type\":\"Bearer\"", "\"token_type\":\"DPoP\"");
    }

    private void assertServedAfterOneNonceChallenge() {
        List<String> assertionIds = moduleDispatcher.assertionIds();
        assertAll("exchange after one nonce challenge",
                () -> assertEquals(2, assertionIds.size(), "one refused and one served request"),
                () -> assertNotEquals(assertionIds.get(0), assertionIds.get(1),
                        "the retry must carry an assertion with a jti of its own"),
                () -> assertEquals(0, moduleDispatcher.repeatedAssertions(),
                        "the server must not see a repeated jti"));
    }

    @Test
    @DisplayName("client_credentials is served after the nonce challenge")
    void shouldAuthenticateAgainForClientCredentials(URIBuilder uriBuilder) {
        moduleDispatcher.succeedWith(dpopTokenResponse(null, null));
        var flow = new ClientCredentialsFlow(config, new TokenEndpointClient(config), accessBridge,
                privateKeyJwt(), SenderConstraint.dpop(proofGenerator));
        ProviderMetadata metadata = metadata(uriBuilder);

        assertDoesNotThrow(() -> flow.obtainToken(metadata),
                "a server that records every jti must accept the request that answers its nonce challenge");

        assertServedAfterOneNonceChallenge();
    }

    @Test
    @DisplayName("refresh is served after the nonce challenge")
    void shouldAuthenticateAgainForRefresh(URIBuilder uriBuilder) {
        moduleDispatcher.succeedWith(dpopTokenResponse(Generators.letterStrings(20, 30).next(), null));
        var flow = new RefreshFlow(config, new TokenEndpointClient(config), accessBridge, privateKeyJwt(),
                SenderConstraint.dpop(proofGenerator));
        ProviderMetadata metadata = metadata(uriBuilder);
        String refreshToken = Generators.letterStrings(20, 30).next();

        assertDoesNotThrow(() -> flow.refresh(metadata, refreshToken),
                "a server that records every jti must accept the request that answers its nonce challenge");

        assertServedAfterOneNonceChallenge();
    }

    @Test
    @DisplayName("the code exchange is served after the nonce challenge")
    void shouldAuthenticateAgainForCodeExchange(URIBuilder uriBuilder) {
        var context = FlowContext.create(ClientFixtures.REDIRECT_URI);
        idHolder.withClaim("nonce", ClaimValue.forPlainString(context.nonce()));
        moduleDispatcher.succeedWith(dpopTokenResponse(null, idHolder.getRawToken()));
        var flow = new AuthorizationCodeFlow(config, new TokenEndpointClient(config), accessBridge, idBridge,
                new IssValidator(), SenderConstraint.dpop(proofGenerator));
        ProviderMetadata metadata = metadata(uriBuilder);
        var callback = new CallbackParameters(Generators.letterStrings(20, 40).next(), context.state(), null,
                null, null);
        var clientAuth = privateKeyJwt();

        assertDoesNotThrow(() -> flow.exchange(metadata, context, callback, clientAuth),
                "a server that records every jti must accept the request that answers its nonce challenge");

        assertServedAfterOneNonceChallenge();
    }

    @Test
    @DisplayName("the nonce of a success answer is sent with the next request, and a later nonce replaces it")
    void shouldSendTheLastSuppliedNonceOnTheNextRequest(URIBuilder uriBuilder) {
        moduleDispatcher.succeedWith(dpopTokenResponse(null, null));
        moduleDispatcher.supplyWithEachSuccess("nonce-a", "nonce-b", "nonce-c");
        var flow = new ClientCredentialsFlow(config, new TokenEndpointClient(config), accessBridge,
                privateKeyJwt(), SenderConstraint.dpop(proofGenerator));
        ProviderMetadata metadata = metadata(uriBuilder);

        flow.obtainToken(metadata);
        flow.obtainToken(metadata);
        flow.obtainToken(metadata);

        assertEquals(List.of("", "nonce-a", "nonce-b"), moduleDispatcher.proofNonces(),
                "each request must carry the nonce the answer before it supplied, and none is sent twice");
    }

    @Test
    @DisplayName("the nonce of a challenge is sent first on the next request, and a new challenge replaces it")
    void shouldSendTheNonceOfAnErrorAnswerFirstAndReplaceItThroughAChallenge(URIBuilder uriBuilder) {
        moduleDispatcher.succeedWith(dpopTokenResponse(null, null));
        var flow = new ClientCredentialsFlow(config, new TokenEndpointClient(config), accessBridge,
                privateKeyJwt(), SenderConstraint.dpop(proofGenerator));
        ProviderMetadata metadata = metadata(uriBuilder);

        flow.obtainToken(metadata);
        flow.obtainToken(metadata);
        moduleDispatcher.expectNonce("server-nonce-2");
        flow.obtainToken(metadata);
        flow.obtainToken(metadata);

        assertEquals(List.of("", "server-nonce-1", "server-nonce-1", "server-nonce-1", "server-nonce-2",
                        "server-nonce-2"), moduleDispatcher.proofNonces(),
                "the nonce of the challenge serves the next request, and a stale one costs one challenge");
    }

    @ParameterizedTest(name = "refusal body of {0} more characters")
    @ValueSource(ints = {0, 2 * ClientConfiguration.DEFAULT_BACK_CHANNEL_RESPONSE_MAX_SIZE})
    @DisplayName("a kept nonce that is refused without a new one is forgotten, also when the refusal cannot be read")
    void shouldForgetAKeptNonceThatIsRefusedWithoutANewOne(int padding, URIBuilder uriBuilder) {
        moduleDispatcher.succeedWith(dpopTokenResponse(null, null));
        moduleDispatcher.supplyWithEachSuccess("stale-nonce");
        moduleDispatcher.refuseNonce("stale-nonce", padding);
        var flow = new ClientCredentialsFlow(config, new TokenEndpointClient(config), accessBridge,
                privateKeyJwt(), SenderConstraint.dpop(proofGenerator));
        ProviderMetadata metadata = metadata(uriBuilder);

        flow.obtainToken(metadata);
        assertThrows(TransportException.class, () -> flow.obtainToken(metadata),
                "the request that carries the refused nonce fails");
        assertDoesNotThrow(() -> flow.obtainToken(metadata),
                "the request after the refusal must not carry the refused nonce again");

        assertEquals(List.of("", "stale-nonce", ""), moduleDispatcher.proofNonces(),
                "a nonce the server refused without naming a new one is sent once only");
    }

    /**
     * A token endpoint that records the {@code jti} of each client assertion first, refuses a repeated one
     * with {@code invalid_client}, then asks once for a DPoP nonce and serves the request that carries it.
     */
    static final class JtiRecordingDispatcher implements ModuleDispatcherElement {

        private static final Pattern JTI = Pattern.compile("\"jti\":\"([^\"]+)\"");
        private static final Pattern NONCE = Pattern.compile("\"nonce\":\"([^\"]+)\"");
        private static final Headers JSON = Headers.of("Content-Type", "application/json");

        private final List<String> assertionIds = new CopyOnWriteArrayList<>();
        private final Set<String> seen = ConcurrentHashMap.newKeySet();
        private final AtomicInteger repeated = new AtomicInteger();
        private final AtomicInteger challenges = new AtomicInteger();
        private final List<String> proofNonces = new CopyOnWriteArrayList<>();
        private final Queue<String> successNonces = new ConcurrentLinkedQueue<>();
        private volatile String successBody = "";
        private volatile boolean challenging = true;
        private volatile String expectedNonce = "server-nonce-1";
        private volatile String refusedNonce = "";
        private volatile int refusalPadding;

        void succeedWith(String body) {
            this.successBody = body;
        }

        /** Asks for no nonce and supplies the given ones, one with each success answer. */
        void supplyWithEachSuccess(String... nonces) {
            challenging = false;
            successNonces.addAll(List.of(nonces));
        }

        /** Asks from now on for {@code nonce}, with one new challenge. */
        void expectNonce(String nonce) {
            expectedNonce = nonce;
            challenges.set(0);
        }

        /**
         * Refuses a proof with {@code nonce} with {@code invalid_dpop_proof} and names no new nonce; the
         * body of the refusal is {@code padding} characters longer.
         */
        void refuseNonce(String nonce, int padding) {
            refusedNonce = nonce;
            refusalPadding = padding;
        }

        /** @return the nonce of the proof of each request, the empty string for a proof without one */
        List<String> proofNonces() {
            return List.copyOf(proofNonces);
        }

        List<String> assertionIds() {
            return List.copyOf(assertionIds);
        }

        int repeatedAssertions() {
            return repeated.get();
        }

        void reset() {
            assertionIds.clear();
            seen.clear();
            repeated.set(0);
            challenges.set(0);
            proofNonces.clear();
            successNonces.clear();
            successBody = "";
            challenging = true;
            expectedNonce = "server-nonce-1";
            refusedNonce = "";
            refusalPadding = 0;
        }

        @Override
        public String getBaseUrl() {
            return "/token";
        }

        @Override
        public Set<HttpMethodMapper> supportedMethods() {
            return Set.of(HttpMethodMapper.POST);
        }

        @Override
        public Optional<MockResponse> handlePost(RecordedRequest request) {
            String body = request.getBody() == null ? "" : request.getBody().utf8();
            String jti = claim(JTI, formParameter(body, "client_assertion"));
            assertionIds.add(jti);
            if (!seen.add(jti)) {
                repeated.incrementAndGet();
                return Optional.of(new MockResponse(401, JSON, "{\"error\":\"invalid_client\"}"));
            }
            String proof = request.getHeaders().get("DPoP");
            String proofNonce = proof == null ? "" : claim(NONCE, proof);
            proofNonces.add(proofNonce);
            if (!refusedNonce.isEmpty() && refusedNonce.equals(proofNonce)) {
                return Optional.of(new MockResponse(400, JSON,
                        "{\"error\":\"invalid_dpop_proof\",\"padding\":\"" + "p".repeat(refusalPadding) + "\"}"));
            }
            if (!challenging) {
                String supplied = successNonces.poll();
                return Optional.of(new MockResponse(200, supplied == null ? JSON
                        : Headers.of("Content-Type", "application/json", "DPoP-Nonce", supplied), successBody));
            }
            if (!expectedNonce.equals(proofNonce)) {
                if (challenges.incrementAndGet() > 1) {
                    return Optional.of(new MockResponse(400, JSON, "{\"error\":\"invalid_dpop_proof\"}"));
                }
                return Optional.of(new MockResponse(400,
                        Headers.of("Content-Type", "application/json", "DPoP-Nonce", expectedNonce),
                        "{\"error\":\"use_dpop_nonce\"}"));
            }
            return Optional.of(new MockResponse(200, JSON, successBody));
        }

        private static String formParameter(String body, String name) {
            for (String pair : body.split("&")) {
                int separator = pair.indexOf('=');
                if (separator > 0 && name.equals(pair.substring(0, separator))) {
                    return URLDecoder.decode(pair.substring(separator + 1), StandardCharsets.UTF_8);
                }
            }
            return "";
        }

        /** Reads one string claim from the payload of a compact JWS, or the empty string. */
        private static String claim(Pattern claim, String jws) {
            String[] parts = jws.split("\\.");
            if (parts.length != 3) {
                return "";
            }
            Matcher matcher = claim.matcher(new String(Base64.getUrlDecoder().decode(parts[1]),
                    StandardCharsets.UTF_8));
            return matcher.find() ? matcher.group(1) : "";
        }
    }
}
