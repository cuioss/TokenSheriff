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
import de.cuioss.sheriff.token.client.dpop.DpopProofGenerator;
import de.cuioss.sheriff.token.client.dpop.SenderConstraint;
import de.cuioss.sheriff.token.client.internal.DpopNonceStore;
import de.cuioss.sheriff.token.commons.error.TransportException;
import de.cuioss.test.generator.Generators;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import de.cuioss.test.mockwebserver.EnableMockWebServer;
import de.cuioss.test.mockwebserver.URIBuilder;
import de.cuioss.test.mockwebserver.dispatcher.HttpMethodMapper;
import de.cuioss.test.mockwebserver.dispatcher.ModuleDispatcherElement;
import lombok.Getter;
import mockwebserver3.MockResponse;
import mockwebserver3.RecordedRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.spec.ECGenParameterSpec;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The userinfo request for a DPoP-bound access token (RFC 9449 sections 7.1, 4.3, 8 and 9,
 * {@code CLIENT-11}): the scheme of the {@code Authorization} header, the {@code ath} claim of the
 * proof, the one retry that answers a {@code use_dpop_nonce} challenge and the nonce kept for the next
 * request.
 */
@EnableGeneratorController
@EnableMockWebServer
@DisplayName("UserInfoClient with a DPoP-bound access token")
class UserInfoClientDpopTest {

    private static final String NONCE_CHALLENGE =
            "DPoP error=\"use_dpop_nonce\", error_description=\"Resource server requires nonce in DPoP proof\"";
    private static final String STATUS_401 = "userinfo endpoint returned unexpected HTTP status 401";
    private static final String SUBJECT = "user-subject";

    @Getter
    private final ScriptedUserInfo moduleDispatcher = new ScriptedUserInfo();

    private UserInfoClient client;
    private SenderConstraint constraint;
    private String accessToken;

    @BeforeEach
    void setUp() throws GeneralSecurityException {
        client = new UserInfoClient(ClientConfiguration.builder()
                .issuer("https://idp.example.com/realms/demo")
                .clientId(Generators.letterStrings(8, 16).next())
                .clientSecret(Generators.letterStrings(16, 32).next())
                .authMethod(ClientAuthMethod.CLIENT_SECRET_BASIC)
                .allowInsecureHttp(true)
                .allowLoopbackEgress(true)
                .build());
        var keyPairGenerator = KeyPairGenerator.getInstance("EC");
        keyPairGenerator.initialize(new ECGenParameterSpec("secp256r1"));
        constraint = SenderConstraint.dpop(new DpopProofGenerator(keyPairGenerator.generateKeyPair(), "ES256"));
        accessToken = Generators.letterStrings(20, 40).next();
    }

    private static String endpoint(URIBuilder uriBuilder) {
        return uriBuilder.addPathSegments("oidc", "userinfo").buildAsString();
    }

    private static MockResponse document() {
        return new MockResponse.Builder().code(200)
                .addHeader("Content-Type", "application/json")
                .body("{\"sub\":\"" + SUBJECT + "\"}")
                .build();
    }

    private static MockResponse.Builder refusal(int status, String challenge) {
        return new MockResponse.Builder().code(status)
                .addHeader("Content-Type", "application/json")
                .addHeader("WWW-Authenticate", challenge)
                .body("{\"sub\":\"" + SUBJECT + "\"}");
    }

    private static MockResponse nonceChallenge(String nonce) {
        return refusal(401, NONCE_CHALLENGE).addHeader("DPoP-Nonce", nonce).build();
    }

    /** @return the decoded JSON payload of the DPoP proof the request carried */
    private static String proofPayload(RecordedRequest request) {
        String proof = request.getHeaders().get("DPoP");
        assertNotNull(proof, "the DPoP proof must be sent with the request");
        return new String(Base64.getUrlDecoder().decode(proof.split("\\.")[1]), StandardCharsets.UTF_8);
    }

    private static String nonceClaim(String nonce) {
        return "\"nonce\":\"" + nonce + "\"";
    }

    @Test
    @DisplayName("Should present the token under the DPoP scheme with a proof whose ath is the hash of the token")
    void shouldPresentDpopSchemeAndTokenHash(URIBuilder uriBuilder) throws GeneralSecurityException {
        String endpoint = endpoint(uriBuilder);
        String expectedAth = Base64.getUrlEncoder().withoutPadding().encodeToString(
                MessageDigest.getInstance("SHA-256").digest(accessToken.getBytes(StandardCharsets.US_ASCII)));

        client.fetchUserInfo(endpoint, accessToken, constraint);

        RecordedRequest request = moduleDispatcher.requests().getFirst();
        String payload = proofPayload(request);
        assertAll("DPoP form of the request (RFC 9449 sections 7.1 and 4.3)",
                () -> assertEquals("DPoP " + accessToken, request.getHeaders().get("Authorization"),
                        "a DPoP-bound token is presented under the DPoP scheme"),
                () -> assertTrue(payload.contains("\"ath\":\"" + expectedAth + "\""),
                        "ath must be the SHA-256 hash of the access token, but the payload was: " + payload),
                () -> assertTrue(payload.contains("\"htm\":\"GET\""), payload),
                () -> assertTrue(payload.contains("\"htu\":\"" + endpoint + "\""), payload),
                () -> assertFalse(payload.contains("\"nonce\""),
                        "no nonce was supplied yet, but the payload was: " + payload));
    }

    @Test
    @DisplayName("Should answer one use_dpop_nonce challenge with a second request whose new proof names the nonce")
    void shouldRetryOnceWithTheNonce(URIBuilder uriBuilder) {
        String nonce = Generators.letterStrings(16, 32).next();
        moduleDispatcher.enqueue(nonceChallenge(nonce));

        UserInfoResponse userInfo = client.fetchUserInfo(endpoint(uriBuilder), accessToken, constraint);

        List<RecordedRequest> requests = moduleDispatcher.requests();
        assertEquals(2, requests.size(), "the challenge is answered with exactly one more request");
        String first = proofPayload(requests.getFirst());
        String second = proofPayload(requests.get(1));
        assertAll("the retried request",
                () -> assertEquals(Optional.of(SUBJECT), userInfo.getSub(), "the second answer is the result"),
                () -> assertFalse(first.contains("\"nonce\""), first),
                () -> assertTrue(second.contains(nonceClaim(nonce)), second),
                () -> assertTrue(second.contains("\"ath\":\""), second),
                () -> assertNotEquals(requests.getFirst().getHeaders().get("DPoP"),
                        requests.get(1).getHeaders().get("DPoP"), "the retry carries a new proof"),
                () -> assertEquals("DPoP " + accessToken, requests.get(1).getHeaders().get("Authorization")));
    }

    @Test
    @DisplayName("Should find the nonce challenge beside a challenge of another scheme in another field value")
    void shouldFindTheChallengeInALaterFieldValue(URIBuilder uriBuilder) {
        String nonce = Generators.letterStrings(16, 32).next();
        moduleDispatcher.enqueue(new MockResponse.Builder().code(401)
                .addHeader("WWW-Authenticate", "Bearer realm=\"userinfo\"")
                .addHeader("WWW-Authenticate", "dpop algs=\"ES256\", error=\"use_dpop_nonce\"")
                .addHeader("DPoP-Nonce", nonce)
                .build());

        UserInfoResponse userInfo = client.fetchUserInfo(endpoint(uriBuilder), accessToken, constraint);

        List<RecordedRequest> requests = moduleDispatcher.requests();
        assertAll("challenge in the second field value",
                () -> assertEquals(Optional.of(SUBJECT), userInfo.getSub()),
                () -> assertEquals(2, requests.size()),
                () -> assertTrue(proofPayload(requests.get(1)).contains(nonceClaim(nonce))));
    }

    @Test
    @DisplayName("Should send two requests, not more, to an endpoint that answers every request with a challenge")
    void shouldStopAfterTheSecondChallenge(URIBuilder uriBuilder) {
        moduleDispatcher.otherwise(() -> nonceChallenge(Generators.letterStrings(16, 32).next()));
        String endpoint = endpoint(uriBuilder);

        // The call returns only after the answer to its last request: a third request would have been
        // sent before the exception.
        TransportException thrown = assertThrows(TransportException.class,
                () -> client.fetchUserInfo(endpoint, accessToken, constraint));

        assertAll("one retry only",
                () -> assertEquals(STATUS_401, thrown.getMessage()),
                () -> assertEquals(2, moduleDispatcher.requests().size(),
                        "an endpoint that keeps asking gets the first request and one retry"));
    }

    private static MockResponse.Builder tooManyFieldValues(String nonce) {
        MockResponse.Builder answer = refusal(401, NONCE_CHALLENGE).addHeader("DPoP-Nonce", nonce);
        for (int i = 0; i < 16; i++) {
            answer.addHeader("WWW-Authenticate", "Basic realm=\"realm-" + i + "\"");
        }
        return answer;
    }

    static Stream<Arguments> answersThatAreNoChallenge() {
        String nonce = "server-nonce";
        return Stream.of(
                Arguments.of("another status", refusal(400, NONCE_CHALLENGE).addHeader("DPoP-Nonce", nonce), 400),
                Arguments.of("the Bearer scheme",
                        refusal(401, "Bearer error=\"use_dpop_nonce\"").addHeader("DPoP-Nonce", nonce), 401),
                Arguments.of("another error",
                        refusal(401, "DPoP error=\"invalid_token\"").addHeader("DPoP-Nonce", nonce), 401),
                Arguments.of("no error", refusal(401, "DPoP algs=\"ES256\"").addHeader("DPoP-Nonce", nonce), 401),
                Arguments.of("a challenge that is refused as a whole",
                        refusal(401, "DPoP error=\"use_dpop_nonce\", error=\"use_dpop_nonce\"")
                                .addHeader("DPoP-Nonce", nonce), 401),
                Arguments.of("more field values than are read", tooManyFieldValues(nonce), 401),
                Arguments.of("no DPoP-Nonce header", refusal(401, NONCE_CHALLENGE), 401),
                Arguments.of("an empty nonce", refusal(401, NONCE_CHALLENGE).addHeader("DPoP-Nonce", ""), 401),
                Arguments.of("a nonce above the length that is echoed", refusal(401, NONCE_CHALLENGE)
                        .addHeader("DPoP-Nonce", "n".repeat(DpopNonceStore.MAX_NONCE_LENGTH + 1)), 401));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("answersThatAreNoChallenge")
    @DisplayName("Should not send a second request for an answer that is no usable nonce challenge")
    void shouldNotRetryWithoutUsableChallenge(String description, MockResponse.Builder answer, int status,
            URIBuilder uriBuilder) {
        moduleDispatcher.enqueue(answer.build());
        String endpoint = endpoint(uriBuilder);

        TransportException thrown = assertThrows(TransportException.class,
                () -> client.fetchUserInfo(endpoint, accessToken, constraint));

        assertAll(description,
                () -> assertEquals("userinfo endpoint returned unexpected HTTP status " + status,
                        thrown.getMessage()),
                () -> assertEquals(1, moduleDispatcher.requests().size(), "no second request is sent"));
    }

    @Test
    @DisplayName("Should not answer a nonce challenge for a token that is not DPoP-bound")
    void shouldNotRetryForBearerToken(URIBuilder uriBuilder) {
        moduleDispatcher.enqueue(nonceChallenge(Generators.letterStrings(16, 32).next()));
        String endpoint = endpoint(uriBuilder);

        TransportException thrown = assertThrows(TransportException.class,
                () -> client.fetchUserInfo(endpoint, accessToken));

        assertAll("a Bearer request has no proof a nonce could go into",
                () -> assertEquals(STATUS_401, thrown.getMessage()),
                () -> assertEquals(1, moduleDispatcher.requests().size()),
                () -> assertNull(moduleDispatcher.requests().getFirst().getHeaders().get("DPoP")));
    }

    @Test
    @DisplayName("Should send the nonce the endpoint supplied last with the first request of the next call")
    void shouldKeepTheLastNonceForTheNextCall(URIBuilder uriBuilder) {
        String challenged = Generators.letterStrings(16, 32).next();
        String renewed = Generators.letterStrings(33, 48).next();
        moduleDispatcher.enqueue(nonceChallenge(challenged));
        moduleDispatcher.enqueue(document().newBuilder().addHeader("DPoP-Nonce", renewed).build());
        String endpoint = endpoint(uriBuilder);
        client.fetchUserInfo(endpoint, accessToken, constraint);

        client.fetchUserInfo(endpoint, accessToken, constraint);

        List<RecordedRequest> requests = moduleDispatcher.requests();
        assertEquals(3, requests.size(), "the second call needs no challenge");
        String payload = proofPayload(requests.get(2));
        assertTrue(payload.contains(nonceClaim(renewed)),
                "the nonce of the last answer (RFC 9449 section 8.2) is sent, but the payload was: " + payload);
    }

    @Test
    @DisplayName("Should forget a nonce after a refusal that names no new one")
    void shouldForgetTheNonceAfterRefusalWithoutNewOne(URIBuilder uriBuilder) {
        String nonce = Generators.letterStrings(16, 32).next();
        moduleDispatcher.enqueue(document().newBuilder().addHeader("DPoP-Nonce", nonce).build());
        moduleDispatcher.enqueue(refusal(401, "DPoP error=\"invalid_token\"").build());
        String endpoint = endpoint(uriBuilder);
        client.fetchUserInfo(endpoint, accessToken, constraint);
        assertThrows(TransportException.class, () -> client.fetchUserInfo(endpoint, accessToken, constraint));

        client.fetchUserInfo(endpoint, accessToken, constraint);

        List<RecordedRequest> requests = moduleDispatcher.requests();
        assertEquals(3, requests.size());
        String refused = proofPayload(requests.get(1));
        String next = proofPayload(requests.get(2));
        assertAll("the refused nonce is not sent again",
                () -> assertTrue(refused.contains(nonceClaim(nonce)), refused),
                () -> assertFalse(next.contains("\"nonce\""), next));
    }

    /**
     * Answers the userinfo endpoint from a queue, then from {@link #otherwise(Supplier)}, and records
     * every request.
     */
    static final class ScriptedUserInfo implements ModuleDispatcherElement {

        private final Queue<MockResponse> answers = new ConcurrentLinkedQueue<>();
        private final List<RecordedRequest> recorded = new CopyOnWriteArrayList<>();
        private final AtomicReference<Supplier<MockResponse>> fallback =
                new AtomicReference<>(UserInfoClientDpopTest::document);

        void enqueue(MockResponse answer) {
            answers.add(answer);
        }

        void otherwise(Supplier<MockResponse> answer) {
            fallback.set(answer);
        }

        List<RecordedRequest> requests() {
            return List.copyOf(recorded);
        }

        @Override
        public String getBaseUrl() {
            return "/oidc/userinfo";
        }

        @Override
        public Set<HttpMethodMapper> supportedMethods() {
            return Set.of(HttpMethodMapper.GET);
        }

        @Override
        public Optional<MockResponse> handleGet(RecordedRequest request) {
            recorded.add(request);
            MockResponse next = answers.poll();
            return Optional.of(next != null ? next : fallback.get().get());
        }
    }
}
