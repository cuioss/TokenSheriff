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
package de.cuioss.sheriff.token.quarkus.producer;

import de.cuioss.sheriff.token.commons.events.SecurityEventCounter.EventType;
import de.cuioss.sheriff.token.quarkus.servlet.HttpRequestResolverMock;
import de.cuioss.sheriff.token.validation.IssuerConfig;
import de.cuioss.sheriff.token.validation.TokenValidator;
import de.cuioss.sheriff.token.validation.dpop.DpopConfig;
import de.cuioss.sheriff.token.validation.test.InMemoryKeyMaterialHandler;
import de.cuioss.sheriff.token.validation.util.JwkThumbprintUtil;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import io.jsonwebtoken.Jwts;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.Signature;
import java.security.interfaces.RSAPublicKey;
import java.time.Instant;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * {@link BearerTokenProducer} with a real {@link TokenValidator}, a DPoP issuer and signed proofs: one
 * replay check per request, the {@code DPoP} scheme, and the public origin of the {@code htu} comparison.
 * <p>
 * One {@link BearerTokenRequestState} stands for one request.
 */
@EnableTestLogger
@DisplayName("BearerTokenProducer with DPoP-bound tokens")
class BearerTokenProducerDpopTest {

    private static final String ISSUER = "https://dpop-producer-test.example.com";
    private static final String AUDIENCE = "test-audience";
    private static final String CLIENT_ID = "test-client";
    private static final String SERVER_A = "https://a.example";
    private static final String SERVER_B = "https://b.example";
    private static final String PATH = "/orders";

    private static KeyPair clientKey;
    private static Map<String, Object> clientJwk;
    private static String boundToken;

    private TokenValidator tokenValidator;
    private List<IssuerConfig> issuers;
    private HttpRequestResolverMock request;

    @BeforeAll
    static void createKeyAndToken() throws GeneralSecurityException {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        clientKey = generator.generateKeyPair();
        RSAPublicKey publicKey = (RSAPublicKey) clientKey.getPublic();
        clientJwk = new LinkedHashMap<>();
        clientJwk.put("kty", "RSA");
        clientJwk.put("n", base64Url(unsigned(publicKey.getModulus())));
        clientJwk.put("e", base64Url(unsigned(publicKey.getPublicExponent())));
        boundToken = Jwts.builder()
                .header().keyId(InMemoryKeyMaterialHandler.DEFAULT_KEY_ID).and()
                .issuer(ISSUER)
                .subject("bound-subject")
                .expiration(Date.from(Instant.now().plusSeconds(3600)))
                .issuedAt(Date.from(Instant.now()))
                .audience().add(AUDIENCE).and()
                .claim("azp", CLIENT_ID)
                .claim("scope", "read")
                .claim("cnf", Map.of("jkt", JwkThumbprintUtil.computeThumbprint(clientJwk)))
                .signWith(InMemoryKeyMaterialHandler.getDefaultPrivateKey(), Jwts.SIG.RS256)
                .compact();
    }

    @BeforeEach
    void createValidator() {
        issuers = List.of(IssuerConfig.builder()
                .issuerIdentifier(ISSUER)
                .expectedAudience(AUDIENCE)
                .expectedClientId(CLIENT_ID)
                .dpopConfig(DpopConfig.builder().build())
                .jwksContent(InMemoryKeyMaterialHandler.createDefaultJwks())
                .build());
        tokenValidator = TokenValidator.builder().issuerConfig(issuers.getFirst()).build();
        request = new HttpRequestResolverMock();
    }

    @AfterEach
    void closeValidator() {
        tokenValidator.close();
    }

    private BearerTokenProducer newRequest(Optional<String> publicOrigin) {
        return new BearerTokenProducer(tokenValidator, request, () -> EmptyJsonWebToken.INSTANCE,
                new BearerTokenRequestState(), issuers, new BearerTokenProducer.Settings("Authorization", "Bearer", publicOrigin));
    }

    private void send(String scheme, String proof, String addressTheServerSees) {
        request.setHeader("Authorization", scheme + " " + boundToken);
        request.setHeader("DPoP", proof);
        request.setRequestURI(addressTheServerSees);
        request.setMethod("GET");
    }

    private static String proofFor(String htu) throws GeneralSecurityException {
        StringBuilder jwk = new StringBuilder("{");
        clientJwk.forEach((name, value) -> jwk.append(jwk.length() > 1 ? "," : "")
                .append('"').append(name).append("\":\"").append(value).append('"'));
        jwk.append('}');
        String header = "{\"typ\":\"dpop+jwt\",\"alg\":\"RS256\",\"jwk\":" + jwk + "}";
        String ath = base64Url(MessageDigest.getInstance("SHA-256")
                .digest(boundToken.getBytes(StandardCharsets.US_ASCII)));
        String body = "{\"jti\":\"%s\",\"iat\":%d,\"ath\":\"%s\",\"htm\":\"GET\",\"htu\":\"%s\"}"
                .formatted(UUID.randomUUID(), Instant.now().getEpochSecond(), ath, htu);
        String signed = base64Url(header.getBytes(StandardCharsets.UTF_8)) + "."
                + base64Url(body.getBytes(StandardCharsets.UTF_8));
        Signature signer = Signature.getInstance("SHA256withRSA");
        signer.initSign(clientKey.getPrivate());
        signer.update(signed.getBytes(StandardCharsets.UTF_8));
        return signed + "." + base64Url(signer.sign());
    }

    private static String base64Url(byte[] bytes) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static byte[] unsigned(BigInteger value) {
        byte[] bytes = value.toByteArray();
        return bytes[0] == 0 ? Arrays.copyOfRange(bytes, 1, bytes.length) : bytes;
    }

    @Test
    @DisplayName("One request counts one replay check: @BearerAuth, a nested call and JsonWebToken all pass")
    void shouldCheckTheProofOncePerRequest() throws Exception {
        send("DPoP", proofFor(SERVER_A + PATH), SERVER_A + PATH);
        BearerTokenProducer producer = newRequest(Optional.empty());

        BearerTokenResult interceptorCheck = producer.getBearerTokenResult(Set.of("read"), Set.of(), Set.of());
        BearerTokenResult nestedCheck = producer.getBearerTokenResult(Set.of(), Set.of(), Set.of());
        var jsonWebToken = producer.produceJsonWebToken();

        assertAll(
                () -> assertEquals(BearerTokenStatus.FULLY_VERIFIED, interceptorCheck.getStatus()),
                () -> assertEquals(BearerTokenStatus.FULLY_VERIFIED, nestedCheck.getStatus()),
                () -> assertEquals("bound-subject", jsonWebToken.getSubject()),
                () -> assertEquals(0,
                        tokenValidator.getSecurityEventCounter().getCount(EventType.DPOP_REPLAY_DETECTED)));
    }

    @Test
    @DisplayName("Two requests with one proof still refuse the second as a replay (RFC 9449 §11.1)")
    void shouldRefuseTheProofInASecondRequest() throws Exception {
        send("DPoP", proofFor(SERVER_A + PATH), SERVER_A + PATH);

        BearerTokenResult first = newRequest(Optional.empty()).getBearerTokenResult(Set.of(), Set.of(), Set.of());
        BearerTokenResult second = newRequest(Optional.empty()).getBearerTokenResult(Set.of(), Set.of(), Set.of());

        assertAll(
                () -> assertEquals(BearerTokenStatus.FULLY_VERIFIED, first.getStatus()),
                () -> assertEquals(Optional.of(EventType.DPOP_REPLAY_DETECTED), second.getErrorEventType()),
                () -> assertEquals(1,
                        tokenValidator.getSecurityEventCounter().getCount(EventType.DPOP_REPLAY_DETECTED)));
    }

    @Test
    @DisplayName("The bound token sent as Bearer is refused (RFC 9449 §7.2), and the answer names the DPoP scheme")
    void shouldRefuseBoundTokenAsBearer() throws Exception {
        send("Bearer", proofFor(SERVER_A + PATH), SERVER_A + PATH);

        BearerTokenResult result = newRequest(Optional.empty()).getBearerTokenResult(Set.of(), Set.of(), Set.of());

        assertAll(
                () -> assertEquals(Optional.of(EventType.DPOP_SCHEME_MISMATCH), result.getErrorEventType()),
                () -> assertTrue(result.createErrorResponse().getStringHeaders().get("WWW-Authenticate").stream()
                                .anyMatch(value -> value.startsWith("DPoP realm=\"protected-resource\", "
                                        + "error=\"invalid_token\", algs=\"") && value.contains("RS256")),
                        () -> String.valueOf(result.createErrorResponse().getStringHeaders())));
    }

    @Test
    @DisplayName("Without a public origin, a proof for server A passes at server B when the Host header names A")
    void shouldAcceptForgedHostWithoutPublicOrigin() throws Exception {
        // Fail-open as documented (threat model DP5): the host of the address comes from the client
        send("DPoP", proofFor(SERVER_A + PATH), SERVER_A + PATH);

        BearerTokenResult result = newRequest(Optional.empty()).getBearerTokenResult(Set.of(), Set.of(), Set.of());

        assertEquals(BearerTokenStatus.FULLY_VERIFIED, result.getStatus());
    }

    @Test
    @DisplayName("With the public origin of server B, the same request is refused for its htu")
    void shouldRefuseForgedHostWithPublicOrigin() throws Exception {
        send("DPoP", proofFor(SERVER_A + PATH), SERVER_A + PATH);

        BearerTokenResult result = newRequest(Optional.of(SERVER_B)).getBearerTokenResult(Set.of(), Set.of(), Set.of());

        assertEquals(Optional.of(EventType.DPOP_HTU_MISMATCH), result.getErrorEventType());
    }

    @ParameterizedTest(name = "the server sees {0}")
    @ValueSource(strings = {SERVER_B + PATH, "http://internal-node:8080" + PATH, SERVER_A + PATH + "?page=2"})
    @DisplayName("With the public origin, a proof for that origin passes whatever host the request names")
    void shouldCompareWithPublicOriginAndRequestPath(String addressTheServerSees) throws Exception {
        send("DPoP", proofFor(SERVER_B + PATH), addressTheServerSees);

        BearerTokenResult result =
                newRequest(Optional.of(SERVER_B + "/")).getBearerTokenResult(Set.of(), Set.of(), Set.of());

        assertEquals(BearerTokenStatus.FULLY_VERIFIED, result.getStatus());
    }

    @ParameterizedTest(name = "proof for {0}, request to {1}")
    @CsvSource({"/api/a%2Fb, /api/a/b", "/api/a/b, /api/a%2Fb"})
    @DisplayName("An encoded slash names another resource: the proof for one path is refused at the other")
    void shouldCompareHtuPathAsWritten(String proofPath, String requestPath) throws Exception {
        send("DPoP", proofFor(SERVER_B + proofPath), SERVER_B + requestPath);

        BearerTokenResult result = newRequest(Optional.of(SERVER_B)).getBearerTokenResult(Set.of(), Set.of(), Set.of());

        assertEquals(Optional.of(EventType.DPOP_HTU_MISMATCH), result.getErrorEventType());
    }

    @ParameterizedTest(name = "proof for {0}, request to {1}")
    @CsvSource({"/api/a%2fb, /api/a%2Fb", "/api/%7Euser, /api/~user", "/api/caf%c3%a9, /api/caf%C3%A9",
            "/api/%41, /api/A"})
    @DisplayName("Two spellings of one path are one address (RFC 3986 section 6.2.2)")
    void shouldTreatEquivalentEscapesAsOnePath(String proofPath, String requestPath) throws Exception {
        send("DPoP", proofFor(SERVER_B + proofPath), SERVER_B + requestPath);

        BearerTokenResult result = newRequest(Optional.of(SERVER_B)).getBearerTokenResult(Set.of(), Set.of(), Set.of());

        assertEquals(BearerTokenStatus.FULLY_VERIFIED, result.getStatus());
    }

    @Test
    @DisplayName("With the public origin, a proof for another path is refused")
    void shouldRefuseOtherPathWithPublicOrigin() throws Exception {
        send("DPoP", proofFor(SERVER_B + "/other"), SERVER_B + PATH);

        BearerTokenResult result = newRequest(Optional.of(SERVER_B)).getBearerTokenResult(Set.of(), Set.of(), Set.of());

        assertEquals(Optional.of(EventType.DPOP_HTU_MISMATCH), result.getErrorEventType());
    }

    @Test
    @DisplayName("With the public origin, a request address that is no URI leaves no address, and the proof is refused")
    void shouldRefuseWhenTheRequestAddressCannotBeRead() throws Exception {
        send("DPoP", proofFor(SERVER_B + PATH), "https://b.example/or ders");

        BearerTokenResult result = newRequest(Optional.of(SERVER_B)).getBearerTokenResult(Set.of(), Set.of(), Set.of());

        assertEquals(Optional.of(EventType.DPOP_PROOF_INVALID), result.getErrorEventType());
    }

    @ParameterizedTest(name = "\"{0}\"")
    @ValueSource(strings = {"api.example.com", "https://api.example.com/app", "https://api.example.com?x=1",
            "https://api.example.com#top", "ftp://api.example.com", "https://user@api.example.com", "https://",
            "https://api example.com"})
    @DisplayName("A public origin that is no origin is refused; the message names the property and not the value")
    void shouldRefuseInvalidPublicOrigin(String configured) {
        Optional<String> origin = Optional.of(configured);

        IllegalStateException refusal = assertThrows(IllegalStateException.class, () -> newRequest(origin));

        assertAll(
                () -> assertTrue(refusal.getMessage().contains("sheriff.token.dpop.public-origin"),
                        refusal.getMessage()),
                () -> assertFalse(refusal.getMessage().contains("'" + configured + "'"), refusal.getMessage()));
    }

    @ParameterizedTest(name = "\"{0}\"")
    @ValueSource(strings = {"https://api.example.com", " https://api.example.com:8443/ ", "http://localhost:8080", ""})
    @DisplayName("An origin with or without port, a trailing slash and surrounding blanks are accepted; empty is unset")
    void shouldAcceptPublicOrigin(String configured) {
        assertDoesNotThrow(() -> newRequest(Optional.of(configured)));
    }
}
