/*
 * Copyright © 2025 CUI-OpenSource-Software (info@cuioss.de)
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
import de.cuioss.sheriff.token.client.discovery.DiscoveryResolver;
import de.cuioss.sheriff.token.client.dpop.DpopProofGenerator;
import de.cuioss.sheriff.token.client.dpop.SenderConstraint;
import de.cuioss.sheriff.token.client.token.TokenResponse;
import de.cuioss.sheriff.token.client.token.UserInfoClient;
import de.cuioss.sheriff.token.commons.error.TransportException;
import de.cuioss.test.generator.Generators;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import de.cuioss.test.juli.LogAsserts;
import de.cuioss.test.juli.TestLogLevel;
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
import org.junit.jupiter.params.provider.CsvSource;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * What the client does with an answer of the provider: how large it may be ({@code CLIENT-41}), that an
 * answer it cannot read is reported with a fixed text and never quoted, and for which answer a token
 * request is sent a second time (RFC 9449 section 8).
 */
@EnableTestLogger(debug = {TokenEndpointClient.class, ParClient.class, UserInfoClient.class,
        DiscoveryResolver.class, OAuthErrorReader.class})
@EnableGeneratorController
@EnableMockWebServer
@DisplayName("The client bounds, never quotes and resends once the answers of the provider")
class ProviderAnswerHandlingTest {

    /** The secret of every fixture that names a shared-secret method; its value plays no part. */
    private static final String FIXTURE_SECRET = Generators.letterStrings(12, 24).next();

    private static final String JSON = "application/json";
    private static final String NOT_JSON = "not valid JSON";
    private static final KeyPair RSA_KEY_PAIR = rsaKeyPair();

    @Getter
    private final AnswerDispatcher moduleDispatcher = new AnswerDispatcher();

    @BeforeEach
    void resetDispatcher() {
        moduleDispatcher.reset();
    }

    @Test
    @DisplayName("Should read a token answer whose access token has 5000 characters")
    void shouldReadALargeAccessToken(URIBuilder uriBuilder) {
        String accessToken = Generators.letterStrings(5000, 5000).next();
        moduleDispatcher.answer(200, tokenBody(accessToken));
        var client = new TokenEndpointClient(config(uriBuilder));
        String endpoint = endpoint(uriBuilder, "token");
        Map<String, String> form = Map.of("grant_type", "refresh_token");
        Map<String, String> headers = Map.of();

        TokenResponse response = client.requestToken(endpoint, form, headers);

        assertEquals(accessToken, response.getAccessToken().orElseThrow());
    }

    @Test
    @DisplayName("Should refuse a token answer above the configured body limit and name the limit")
    void shouldRefuseABodyAboveTheConfiguredLimit(URIBuilder uriBuilder) {
        moduleDispatcher.answer(200, tokenBody(Generators.letterStrings(3000, 3000).next()));
        var client = new TokenEndpointClient(configBuilder(uriBuilder).backChannelResponseMaxSize(2048).build());
        String endpoint = endpoint(uriBuilder, "token");
        Map<String, String> form = Map.of("grant_type", "refresh_token");
        Map<String, String> headers = Map.of();

        TransportException thrown = assertThrows(TransportException.class,
                () -> client.requestToken(endpoint, form, headers));

        assertAll("the limit and its setting",
                () -> assertTrue(thrown.getMessage().contains("2048 bytes"), thrown.getMessage()),
                () -> assertTrue(thrown.getMessage().contains("ClientConfiguration.backChannelResponseMaxSize"),
                        thrown.getMessage()));
    }

    @Test
    @DisplayName("Should refuse a token answer with a string above the configured string limit and name the limit")
    void shouldRefuseAStringAboveTheConfiguredLimit(URIBuilder uriBuilder) {
        moduleDispatcher.answer(200, tokenBody(Generators.letterStrings(3000, 3000).next()));
        var client = new TokenEndpointClient(configBuilder(uriBuilder).backChannelStringMaxLength(2048).build());
        String endpoint = endpoint(uriBuilder, "token");
        Map<String, String> form = Map.of("grant_type", "refresh_token");
        Map<String, String> headers = Map.of();

        RedeemedResponseException thrown = assertThrows(RedeemedResponseException.class,
                () -> client.requestToken(endpoint, form, headers));

        assertAll("the limit and its setting",
                () -> assertTrue(thrown.getMessage().contains("2048 characters"), thrown.getMessage()),
                () -> assertTrue(thrown.getMessage().contains("ClientConfiguration.backChannelStringMaxLength"),
                        thrown.getMessage()));
    }

    @Test
    @DisplayName("Should not quote a token answer it cannot read")
    void shouldNotQuoteTheTokenAnswer(URIBuilder uriBuilder) {
        String marker = marker();
        // The member walk of the client passes this body; the parser refuses the string where a number is due.
        moduleDispatcher.answer(200, "{\"expires_in\":\"" + marker + "\",\"access_token\":\"a\"}");
        var client = new TokenEndpointClient(config(uriBuilder));
        String endpoint = endpoint(uriBuilder, "token");
        Map<String, String> form = Map.of("grant_type", "refresh_token");
        Map<String, String> headers = Map.of();

        assertNotQuoted(marker, () -> assertThrows(RedeemedResponseException.class,
                () -> client.requestToken(endpoint, form, headers)));
    }

    @Test
    @DisplayName("Should not quote the error answer of the token endpoint it cannot read")
    void shouldNotQuoteTheTokenErrorAnswer(URIBuilder uriBuilder) {
        String marker = marker();
        moduleDispatcher.answer(400, mistypedBody("error", marker));
        var client = new TokenEndpointClient(config(uriBuilder));
        String endpoint = endpoint(uriBuilder, "token");
        Map<String, String> form = Map.of("grant_type", "refresh_token");
        Map<String, String> headers = Map.of();

        TransportException thrown = assertThrows(TransportException.class,
                () -> client.requestToken(endpoint, form, headers));

        assertAll("the error answer is not quoted",
                () -> assertFalse(thrown.getMessage().contains(marker), thrown.getMessage()),
                () -> assertNull(thrown.getCause(), "no parser exception"));
        LogAsserts.assertNoLogMessagePresent(TestLogLevel.DEBUG, marker);
        LogAsserts.assertLogMessagePresentContaining(TestLogLevel.DEBUG, NOT_JSON);
    }

    @Test
    @DisplayName("Should not quote a pushed authorization answer it cannot read")
    void shouldNotQuoteThePushedAuthorizationAnswer(URIBuilder uriBuilder) {
        String marker = marker();
        moduleDispatcher.answer(201, mistypedBody("request_uri", marker));
        var client = new ParClient(config(uriBuilder));
        String endpoint = endpoint(uriBuilder, "par");
        Map<String, String> parameters = Map.of("state", Generators.letterStrings(8, 16).next());
        var authentication = new ClientSecretBasicAuth(Generators.letterStrings(8, 16).next(),
                Generators.letterStrings(8, 16).next());

        assertNotQuoted(marker, () -> assertThrows(TransportException.class,
                () -> client.pushAuthorizationRequest(endpoint, parameters, authentication)));
    }

    @Test
    @DisplayName("Should not quote a userinfo answer it cannot read")
    void shouldNotQuoteTheUserInfoAnswer(URIBuilder uriBuilder) {
        String marker = marker();
        moduleDispatcher.answer(200, mistypedBody("name", marker));
        var client = new UserInfoClient(config(uriBuilder));
        String endpoint = endpoint(uriBuilder, "userinfo");
        String accessToken = Generators.letterStrings(20, 40).next();

        assertNotQuoted(marker, () -> assertThrows(TransportException.class,
                () -> client.fetchUserInfo(endpoint, accessToken)));
    }

    @Test
    @DisplayName("Should not quote a discovery document it cannot read")
    void shouldNotQuoteTheDiscoveryDocument(URIBuilder uriBuilder) {
        String marker = marker();
        moduleDispatcher.answer(200, mistypedBody("issuer", marker));
        var resolver = new DiscoveryResolver(config(uriBuilder));

        assertNotQuoted(marker, () -> assertThrows(TransportException.class, resolver::resolve));
    }

    @ParameterizedTest(name = "{0} {1}")
    @CsvSource({"503, temporarily_unavailable", "400, invalid_grant", "401, invalid_client", "500, use_dpop_nonce"})
    @DisplayName("Should not send a refused token request again for a DPoP-Nonce header alone (RFC 9449 section 8)")
    void shouldNotResendForTheHeaderAlone(int status, String error, URIBuilder uriBuilder) {
        moduleDispatcher.answer(new MockResponse(status,
                Headers.of("Content-Type", JSON, "DPoP-Nonce", Generators.letterStrings(16, 32).next()),
                "{\"error\":\"" + error + "\"}"));

        requestWithProofExpectingFailure(uriBuilder);

        assertEquals(1, moduleDispatcher.requests(),
                "only a 4xx with the error use_dpop_nonce asks for a second request");
    }

    @Test
    @DisplayName("Should send a token request once more for a 400 with the error use_dpop_nonce (RFC 9449 section 8)")
    void shouldResendForTheNonceChallenge(URIBuilder uriBuilder) {
        moduleDispatcher.answer(new MockResponse(400,
                Headers.of("Content-Type", JSON, "DPoP-Nonce", Generators.letterStrings(16, 32).next()),
                "{\"error\":\"use_dpop_nonce\"}"));

        requestWithProofExpectingFailure(uriBuilder);

        assertEquals(2, moduleDispatcher.requests(), "the challenge is answered once");
    }

    private void requestWithProofExpectingFailure(URIBuilder uriBuilder) {
        var client = new TokenEndpointClient(config(uriBuilder));
        String endpoint = endpoint(uriBuilder, "token");
        Map<String, String> form = Map.of("grant_type", "refresh_token");
        Map<String, String> headers = Map.of();
        SenderConstraint constraint = SenderConstraint.dpop(new DpopProofGenerator(RSA_KEY_PAIR, "RS256"));

        assertThrows(TransportException.class, () -> client.requestToken(endpoint, form, headers, constraint));
    }

    /**
     * Asserts that the marker is in no message of the failure, that no parser exception is attached, and
     * that no log line holds it.
     */
    private static void assertNotQuoted(String marker, Supplier<TransportException> call) {
        TransportException thrown = call.get();

        assertAll("the answer is not quoted",
                () -> assertTrue(thrown.getMessage().contains(NOT_JSON), thrown.getMessage()),
                () -> assertFalse(thrown.getMessage().contains(marker), thrown.getMessage()),
                () -> assertNull(thrown.getCause(), "the parser's exception quotes the answer and is not attached"));
        LogAsserts.assertNoLogMessagePresent(TestLogLevel.DEBUG, marker);
    }

    /**
     * Well-formed JSON the parser refuses: a number where the member takes a string, with the marker right
     * behind it, where the parser's message quotes the text. A body that is not well-formed never reaches
     * the parser.
     */
    private static String mistypedBody(String member, String marker) {
        return "{\"" + member + "\":5,\"" + marker + "\":1}";
    }

    private static String tokenBody(String accessToken) {
        return "{\"access_token\":\"" + accessToken + "\",\"token_type\":\"Bearer\"}";
    }

    private static String marker() {
        return "MARK" + Generators.letterStrings(6, 6).next();
    }

    private static String endpoint(URIBuilder uriBuilder, String segment) {
        return uriBuilder.addPathSegment(segment).buildAsString();
    }

    private static ClientConfiguration config(URIBuilder uriBuilder) {
        return configBuilder(uriBuilder).build();
    }

    private static ClientConfiguration.ClientConfigurationBuilder configBuilder(URIBuilder uriBuilder) {
        String issuer = uriBuilder.buildAsString();
        return ClientConfiguration.builder().clientSecret(FIXTURE_SECRET)
                .issuer(issuer.endsWith("/") ? issuer.substring(0, issuer.length() - 1) : issuer)
                .clientId(Generators.letterStrings(5, 12).next())
                .authMethod(ClientAuthMethod.CLIENT_SECRET_BASIC)
                .allowInsecureHttp(true)
                .allowLoopbackEgress(true);
    }

    private static KeyPair rsaKeyPair() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            return generator.generateKeyPair();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Answers every request, of any path, with the one answer of the case, and counts the requests. */
    static final class AnswerDispatcher implements ModuleDispatcherElement {

        private final AtomicInteger requests = new AtomicInteger();
        private volatile MockResponse answer = new MockResponse(500, Headers.of(), "");

        void reset() {
            requests.set(0);
        }

        void answer(int status, String body) {
            answer(new MockResponse(status, Headers.of("Content-Type", JSON), body));
        }

        void answer(MockResponse response) {
            this.answer = response;
        }

        int requests() {
            return requests.get();
        }

        @Override
        public String getBaseUrl() {
            return "/";
        }

        @Override
        public Set<HttpMethodMapper> supportedMethods() {
            return Set.of(HttpMethodMapper.GET, HttpMethodMapper.POST);
        }

        @Override
        public Optional<MockResponse> handleGet(RecordedRequest request) {
            requests.incrementAndGet();
            return Optional.of(answer);
        }

        @Override
        public Optional<MockResponse> handlePost(RecordedRequest request) {
            return handleGet(request);
        }
    }
}
