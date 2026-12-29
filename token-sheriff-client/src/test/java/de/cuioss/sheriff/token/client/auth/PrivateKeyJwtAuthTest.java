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
package de.cuioss.sheriff.token.client.auth;

import de.cuioss.sheriff.token.client.config.ClientAuthMethod;
import de.cuioss.sheriff.token.validation.security.JwsAlgorithm;
import de.cuioss.test.generator.Generators;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import jakarta.json.Json;
import jakarta.json.JsonObject;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.MGF1ParameterSpec;
import java.security.spec.PSSParameterSpec;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests for {@link PrivateKeyJwtAuth} ({@code private_key_jwt}, RFC 7523) — deliverable 3.
 * <p>
 * The strategy signs a short-lived JWT client assertion with the client's RSA private key. These
 * tests reconstruct and cryptographically verify the emitted assertion, parse its header and payload and
 * compare the claims by value (issue time, lifetime, {@code jti}, escaping), confirm no shared secret is
 * present, and reject unsupported signing algorithms. The audience is the issuer identifier, as RFC 10070,
 * section 4, asks.
 */
@EnableTestLogger
@EnableGeneratorController
@DisplayName("private_key_jwt client authentication")
class PrivateKeyJwtAuthTest {

    private static final String ASSERTION_TYPE_JWT_BEARER =
            "urn:ietf:params:oauth:client-assertion-type:jwt-bearer";
    private static final Base64.Decoder BASE64_URL = Base64.getUrlDecoder();

    /** The issuer identifier of the authorization server: the audience of the assertion. */
    private static final String ISSUER = "https://as.example.com/realms/demo";

    /** A value with the two characters a JSON string must escape, shaped to add a claim if written raw. */
    private static final String QUOTE_AND_BACKSLASH = "a\\b\",\"exp\":9999999999,\"x\":\"";

    /** The lifetime the class gives an assertion, in seconds. */
    private static final long ASSERTION_LIFETIME_SECONDS = 60;

    /**
     * The client's RSA key pair, generated once for the class: no test mutates it, and the tests that
     * need a different key (the ECDSA suite) generate their own.
     */
    private static KeyPair keyPair;

    @BeforeAll
    static void generateKeyPair() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        keyPair = generator.generateKeyPair();
    }

    private static PrivateKeyJwtAuth auth(String clientId, String audience, String keyId, String algorithm) {
        return new PrivateKeyJwtAuth(clientId, audience, keyPair.getPrivate(), keyId, algorithm);
    }

    private static String decode(String segment) {
        return new String(BASE64_URL.decode(segment), StandardCharsets.UTF_8);
    }

    private static JsonObject json(String segment) {
        try (var reader = Json.createReader(new StringReader(decode(segment)))) {
            return reader.readObject();
        }
    }

    private static String[] assertionOf(PrivateKeyJwtAuth auth) {
        Map<String, String> form = new HashMap<>();
        auth.decorate(form, new HashMap<>());
        return form.get("client_assertion").split("\\.");
    }

    @Test
    @DisplayName("Should report the private_key_jwt method")
    void shouldReportMethod() {
        var auth = auth(Generators.letterStrings(5, 12).next(), ISSUER,
                Generators.letterStrings(3, 8).next(), "RS256");

        assertEquals(ClientAuthMethod.PRIVATE_KEY_JWT, auth.method(), "strategy must report private_key_jwt");
    }

    @Test
    @DisplayName("Should emit an RFC 7523 client assertion in the form body and carry no shared secret")
    void shouldEmitClientAssertion() {
        String clientId = Generators.letterStrings(5, 12).next();
        String audience = ISSUER;
        var auth = auth(clientId, audience, Generators.letterStrings(3, 8).next(), "RS256");
        Map<String, String> form = new HashMap<>();
        Map<String, String> headers = new HashMap<>();

        auth.decorate(form, headers);

        assertAll("assertion form parameters",
                () -> assertEquals(ASSERTION_TYPE_JWT_BEARER, form.get("client_assertion_type"),
                        "assertion type must be the RFC 7523 jwt-bearer urn"),
                () -> assertTrue(form.containsKey("client_assertion"), "a client_assertion must be present"),
                () -> assertTrue(headers.isEmpty(), "no Authorization header for private_key_jwt"),
                () -> assertEquals(3, form.get("client_assertion").split("\\.").length, "the assertion must be a three-part JWS compact serialization"));
    }

    @Test
    @DisplayName("Should build a header and payload carrying the mandatory RFC 7523 claims by value")
    void shouldBuildAssertionClaims() {
        String clientId = Generators.letterStrings(5, 12).next();
        String keyId = Generators.letterStrings(3, 8).next();
        var auth = auth(clientId, ISSUER, keyId, "RS256");
        long before = Instant.now().getEpochSecond();

        String[] parts = assertionOf(auth);

        long after = Instant.now().getEpochSecond();
        JsonObject header = json(parts[0]);
        JsonObject payload = json(parts[1]);
        long iat = payload.getJsonNumber("iat").longValueExact();
        long exp = payload.getJsonNumber("exp").longValueExact();
        assertAll("assertion claims",
                () -> assertEquals("RS256", header.getString("alg"), "header must declare the signing algorithm"),
                () -> assertEquals("JWT", header.getString("typ"), "header must declare the JWT type"),
                () -> assertEquals(keyId, header.getString("kid"), "header must carry the key id"),
                () -> assertEquals(clientId, payload.getString("iss"), "iss must be the client id"),
                () -> assertEquals(clientId, payload.getString("sub"), "sub must be the client id"),
                () -> assertEquals(ISSUER, payload.getString("aud"), "aud must be the issuer identifier"),
                () -> assertFalse(payload.getString("jti").isBlank(), "a jti must be present"),
                () -> assertTrue(before <= iat && iat <= after,
                        "iat %s is the time of issue, between %s and %s".formatted(iat, before, after)),
                () -> assertEquals(ASSERTION_LIFETIME_SECONDS, exp - iat,
                        "the assertion is short-lived: it expires 60 seconds after it was issued"));
    }

    @Test
    @DisplayName("Should give every assertion a jti of its own")
    void shouldMintDistinctJtiPerAssertion() {
        var auth = auth(Generators.letterStrings(5, 12).next(), ISSUER, Generators.letterStrings(3, 8).next(),
                "RS256");

        String first = json(assertionOf(auth)[1]).getString("jti");
        String second = json(assertionOf(auth)[1]).getString("jti");

        assertNotEquals(first, second,
                "a server that records each jti refuses the second assertion when both carry the same one");
    }

    @Test
    @DisplayName("Should write a client id, key id and audience with a quotation mark and a backslash as one value")
    void shouldEscapeQuoteAndBackslash() {
        String clientId = "client-" + QUOTE_AND_BACKSLASH;
        String keyId = "kid-" + QUOTE_AND_BACKSLASH;
        String audience = ISSUER + "/" + QUOTE_AND_BACKSLASH;
        var auth = auth(clientId, audience, keyId, "RS256");

        String[] parts = assertionOf(auth);

        JsonObject header = json(parts[0]);
        JsonObject payload = json(parts[1]);
        long lifetime = payload.getJsonNumber("exp").longValueExact() - payload.getJsonNumber("iat").longValueExact();
        assertAll("escaped values",
                () -> assertEquals(keyId, header.getString("kid"), "the key id is one header value"),
                () -> assertEquals(Set.of("alg", "typ", "kid"), header.keySet(), "the key id adds no header"),
                () -> assertEquals(clientId, payload.getString("iss"), "the client id is the whole iss"),
                () -> assertEquals(clientId, payload.getString("sub"), "the client id is the whole sub"),
                () -> assertEquals(audience, payload.getString("aud"), "the audience is one value"),
                () -> assertEquals(Set.of("iss", "sub", "aud", "jti", "iat", "exp"), payload.keySet(),
                        "no value adds a claim"),
                () -> assertEquals(ASSERTION_LIFETIME_SECONDS, lifetime, "no value replaces the expiry"));
    }

    @ParameterizedTest
    @MethodSource("rsaPkcs1Algorithms")
    @DisplayName("Should produce a signature that verifies against the client public key for each RSA algorithm")
    void shouldProduceVerifiableSignature(String algorithm) throws Exception {
        var auth = auth(Generators.letterStrings(5, 12).next(), ISSUER,
                Generators.letterStrings(3, 8).next(), algorithm);
        Map<String, String> form = new HashMap<>();
        auth.decorate(form, new HashMap<>());

        String[] parts = form.get("client_assertion").split("\\.");
        String signingInput = parts[0] + "." + parts[1];
        byte[] signature = BASE64_URL.decode(parts[2]);

        assertTrue(verify(algorithm, keyPair.getPublic(), signingInput, signature),
                "the assertion signature must verify against the client public key");
    }

    @ParameterizedTest
    @MethodSource("pssAlgorithms")
    @DisplayName("Should produce a verifiable RSASSA-PSS signature for each PS algorithm (L9)")
    void shouldProduceVerifiablePssSignature(String algorithm) {
        var auth = auth(Generators.letterStrings(5, 12).next(), ISSUER,
                Generators.letterStrings(3, 8).next(), algorithm);
        Map<String, String> form = new HashMap<>();
        auth.decorate(form, new HashMap<>());

        String[] parts = form.get("client_assertion").split("\\.");
        String signingInput = parts[0] + "." + parts[1];
        byte[] signature = BASE64_URL.decode(parts[2]);

        assertAll("PS assertion",
                () -> assertTrue(decode(parts[0]).contains("\"alg\":\"" + algorithm + "\""),
                        "header must declare the PS algorithm"),
                () -> assertTrue(verifyPss(algorithm, keyPair.getPublic(), signingInput, signature),
                        "the RSASSA-PSS assertion signature must verify against the client public key"));
    }

    @ParameterizedTest
    @MethodSource("ecdsaAlgorithms")
    @DisplayName("Should produce a verifiable ECDSA (P1363) signature for each ES algorithm (L9)")
    void shouldProduceVerifiableEcdsaSignature(String algorithm) throws Exception {
        KeyPair ecKeyPair = ecKeyPair(algorithm);
        var auth = new PrivateKeyJwtAuth(Generators.letterStrings(5, 12).next(),
                ISSUER, ecKeyPair.getPrivate(),
                Generators.letterStrings(3, 8).next(), algorithm);
        Map<String, String> form = new HashMap<>();
        auth.decorate(form, new HashMap<>());

        String[] parts = form.get("client_assertion").split("\\.");
        String signingInput = parts[0] + "." + parts[1];
        byte[] signature = BASE64_URL.decode(parts[2]);

        assertAll("ES assertion",
                () -> assertTrue(decode(parts[0]).contains("\"alg\":\"" + algorithm + "\""),
                        "header must declare the ES algorithm"),
                () -> assertTrue(verifyEcdsa(algorithm, ecKeyPair.getPublic(), signingInput, signature),
                        "the ECDSA (P1363) assertion signature must verify against the client public key"));
    }

    @Test
    @DisplayName("Should cover every supported algorithm across the three derived family suites")
    void shouldDeriveFamiliesCoveringEverySupportedAlgorithm() {
        Set<String> derived = Stream.concat(Stream.concat(rsaPkcs1Algorithms(), pssAlgorithms()), ecdsaAlgorithms())
                .collect(Collectors.toSet());

        assertEquals(
                PrivateKeyJwtAuth.SUPPORTED_ALGORITHMS.stream()
                        .map(JwsAlgorithm::getJwaName)
                        .collect(Collectors.toSet()),
                derived,
                "the three family suites are derived from the catalog, so they must cover exactly the "
                        + "algorithms this class accepts — a smaller derived set silently shrinks coverage");
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("unsupportedAlgorithms")
    @DisplayName("Should reject a signing algorithm the class does not offer, with the key that would fit it")
    void shouldRejectUnsupportedAlgorithm(String algorithm, PrivateKey key) {
        String clientId = Generators.letterStrings(5, 12).next();
        String keyId = Generators.letterStrings(3, 8).next();

        var refusal = assertThrows(IllegalArgumentException.class,
                () -> new PrivateKeyJwtAuth(clientId, ISSUER, key, keyId, algorithm),
                algorithm + " is not offered for private_key_jwt and must be rejected at construction");

        assertEquals("unsupported private_key_jwt signing algorithm: " + algorithm, refusal.getMessage(),
                "the algorithm is refused as unsupported, before any key is looked at");
    }

    /**
     * {@code HS256} is unknown to the algorithm catalog. {@code EdDSA} is in the catalog, and only the subset of
     * this class keeps it out; it comes with an Ed25519 key and with an RSA key, which passes the key check.
     */
    static Stream<Arguments> unsupportedAlgorithms() throws Exception {
        PrivateKey ed25519 = KeyPairGenerator.getInstance("Ed25519").generateKeyPair().getPrivate();
        return Stream.of(
                Arguments.of("HS256", keyPair.getPrivate()),
                Arguments.of("EdDSA", ed25519),
                Arguments.of("EdDSA", keyPair.getPrivate()));
    }

    @Test
    @DisplayName("Should reject null constructor arguments")
    void shouldRejectNullArguments() {
        String clientId = Generators.letterStrings(5, 12).next();
        String audience = ISSUER;
        String keyId = Generators.letterStrings(3, 8).next();
        PrivateKey key = keyPair.getPrivate();
        assertAll("null rejection",
                () -> assertThrows(NullPointerException.class,
                        () -> new PrivateKeyJwtAuth(null, audience, key, keyId, "RS256")),
                () -> assertThrows(NullPointerException.class,
                        () -> new PrivateKeyJwtAuth(clientId, null, key, keyId, "RS256")),
                () -> assertThrows(NullPointerException.class,
                        () -> new PrivateKeyJwtAuth(clientId, audience, null, keyId, "RS256")),
                () -> assertThrows(NullPointerException.class,
                        () -> new PrivateKeyJwtAuth(clientId, audience, key, null, "RS256")),
                () -> assertThrows(NullPointerException.class,
                        () -> new PrivateKeyJwtAuth(clientId, audience, key, keyId, null)));
    }

    /** The RSASSA-PKCS1-v1_5 family, read off the catalog: an RSA algorithm carrying no PSS parameters. */
    static Stream<String> rsaPkcs1Algorithms() {
        return catalogFamily(algorithm -> "RSA".equals(algorithm.getKeyType())
                && algorithm.getPssParameters().isEmpty());
    }

    /** The RSASSA-PSS family, read off the catalog: exactly the algorithms that carry PSS parameters. */
    static Stream<String> pssAlgorithms() {
        return catalogFamily(algorithm -> algorithm.getPssParameters().isPresent());
    }

    /** The ECDSA family, read off the catalog by its required key type. */
    static Stream<String> ecdsaAlgorithms() {
        return catalogFamily(algorithm -> "EC".equals(algorithm.getKeyType()));
    }

    private static Stream<String> catalogFamily(Predicate<JwsAlgorithm> member) {
        return Arrays.stream(JwsAlgorithm.values()).filter(member).map(JwsAlgorithm::getJwaName);
    }

    // The verify / verifyPss / verifyEcdsa / pssSpec helpers below are DELIBERATELY hand-written and
    // independent of the shared JwsAlgorithm catalog: they are this suite's verification oracle, and
    // deriving them from the same catalog the production code reads would make every signature
    // assertion tautological. Do not "deduplicate" them against the catalog.

    private static boolean verify(String jwtAlgorithm, PublicKey publicKey, String signingInput, byte[] signature)
            throws Exception {
        String jca = switch (jwtAlgorithm) {
            case "RS256" -> "SHA256withRSA";
            case "RS384" -> "SHA384withRSA";
            case "RS512" -> "SHA512withRSA";
            default -> throw new IllegalArgumentException("unexpected algorithm: " + jwtAlgorithm);
        };
        Signature verifier = Signature.getInstance(jca);
        verifier.initVerify(publicKey);
        verifier.update(signingInput.getBytes(StandardCharsets.UTF_8));
        return verifier.verify(signature);
    }

    private static boolean verifyPss(String jwtAlgorithm, PublicKey publicKey, String signingInput, byte[] signature)
            throws Exception {
        Signature verifier = Signature.getInstance("RSASSA-PSS");
        verifier.setParameter(pssSpec(jwtAlgorithm));
        verifier.initVerify(publicKey);
        verifier.update(signingInput.getBytes(StandardCharsets.UTF_8));
        return verifier.verify(signature);
    }

    private static boolean verifyEcdsa(String jwtAlgorithm, PublicKey publicKey, String signingInput, byte[] signature)
            throws Exception {
        String jca = switch (jwtAlgorithm) {
            case "ES256" -> "SHA256withECDSAinP1363Format";
            case "ES384" -> "SHA384withECDSAinP1363Format";
            case "ES512" -> "SHA512withECDSAinP1363Format";
            default -> throw new IllegalArgumentException("unexpected algorithm: " + jwtAlgorithm);
        };
        Signature verifier = Signature.getInstance(jca);
        verifier.initVerify(publicKey);
        verifier.update(signingInput.getBytes(StandardCharsets.UTF_8));
        return verifier.verify(signature);
    }

    private static PSSParameterSpec pssSpec(String jwtAlgorithm) {
        return switch (jwtAlgorithm) {
            case "PS256" -> new PSSParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA256, 32, 1);
            case "PS384" -> new PSSParameterSpec("SHA-384", "MGF1", MGF1ParameterSpec.SHA384, 48, 1);
            case "PS512" -> new PSSParameterSpec("SHA-512", "MGF1", MGF1ParameterSpec.SHA512, 64, 1);
            default -> throw new IllegalArgumentException("unexpected algorithm: " + jwtAlgorithm);
        };
    }

    private static KeyPair ecKeyPair(String jwtAlgorithm) throws Exception {
        String curve = switch (jwtAlgorithm) {
            case "ES256" -> "secp256r1";
            case "ES384" -> "secp384r1";
            case "ES512" -> "secp521r1";
            default -> throw new IllegalArgumentException("unexpected algorithm: " + jwtAlgorithm);
        };
        KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
        generator.initialize(new ECGenParameterSpec(curve));
        return generator.generateKeyPair();
    }
}
