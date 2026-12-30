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
package de.cuioss.sheriff.token.client.dpop;

import de.cuioss.sheriff.token.validation.security.JwsAlgorithm;
import de.cuioss.sheriff.token.validation.util.JwkThumbprintUtil;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import de.cuioss.test.juli.LogAsserts;
import de.cuioss.test.juli.TestLogLevel;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import jakarta.json.Json;
import jakarta.json.JsonObject;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.Serial;
import java.io.StringReader;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PublicKey;
import java.security.Signature;
import java.security.interfaces.ECPublicKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.ECFieldFp;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.ECParameterSpec;
import java.security.spec.ECPoint;
import java.security.spec.EllipticCurve;
import java.security.spec.MGF1ParameterSpec;
import java.security.spec.PSSParameterSpec;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Mechanics + fail-closed unit tests for {@link DpopProofGenerator} ({@code CLIENT-11}, RFC 9449) —
 * deliverable 8, generalized to the full RSA / EC P-256 / OKP Ed25519 proof-key matrix.
 */
@EnableTestLogger
@EnableGeneratorController
@DisplayName("DpopProofGenerator DPoP proof + replay defence")
class DpopProofGeneratorTest {

    private static final String HTM = "POST";
    private static final String HTU = "https://as.example.com/realms/demo/protocol/openid-connect/token";

    /** Fixed width of a P-256 affine coordinate, and of an Ed25519 raw public key. */
    private static final int COORDINATE_BYTES = 32;

    /** Length of the uncompressed P-256 point (0x04 || X || Y) that ends the X.509 encoding. */
    private static final int UNCOMPRESSED_POINT_BYTES = 65;

    private static final Base64.Encoder BASE64_URL = Base64.getUrlEncoder().withoutPadding();

    /** The proof-key types the generator classifies, over which the mismatch matrix is computed. */
    private static final Set<String> KEY_TYPES = Set.of("RSA", "EC", "OKP");

    // The three proof keys are generated once for the class: no test mutates them. Replay-defence
    // state lives in the DpopProofGenerator, which every test constructs for itself.
    private static KeyPair keyPair;
    private static KeyPair ecKeyPair;
    private static KeyPair okpKeyPair;

    @BeforeAll
    static void generateProofKeys() throws Exception {
        KeyPairGenerator rsa = KeyPairGenerator.getInstance("RSA");
        rsa.initialize(2048);
        keyPair = rsa.generateKeyPair();

        KeyPairGenerator ec = KeyPairGenerator.getInstance("EC");
        ec.initialize(new ECGenParameterSpec("secp256r1"));
        ecKeyPair = ec.generateKeyPair();

        okpKeyPair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("supportedAlgorithms")
    @DisplayName("Should build a signed dpop+jwt proof carrying the htm/htu/jti/iat claims and embedded JWK")
    void shouldBuildSignedProof(String algorithm) {
        KeyPair proofKey = proofKeyFor(algorithm);
        var proofGenerator = new DpopProofGenerator(proofKey, algorithm, () -> "proof-id");
        long before = Instant.now().getEpochSecond();

        String proof = proofGenerator.generateProof(HTM, HTU);

        long after = Instant.now().getEpochSecond();
        String[] segments = proof.split("\\.");
        assertEquals(3, segments.length, "a DPoP proof is a three-segment compact JWT");
        String header = decode(segments[0]);
        JsonObject payload = claims(proof);
        long iat = payload.getJsonNumber("iat").longValueExact();
        String expectedJwk = JwkThumbprintUtil.canonicalJson(expectedJwkMembers(proofKey.getPublic()));
        assertAll("proof structure",
                () -> assertTrue(header.contains("\"typ\":\"dpop+jwt\""), "header carries the dpop+jwt typ"),
                () -> assertTrue(header.contains("\"alg\":\"" + algorithm + "\""),
                        "header carries the signing algorithm"),
                () -> assertTrue(header.contains("\"jwk\":" + expectedJwk),
                        "header embeds the canonical proof public JWK"),
                () -> assertEquals(HTM, payload.getString("htm"), "payload binds the HTTP method"),
                () -> assertEquals(HTU, payload.getString("htu"), "payload binds the target URI"),
                () -> assertEquals("proof-id", payload.getString("jti"), "payload carries the proof identifier"),
                () -> assertTrue(before <= iat && iat <= after,
                        "iat %s is the time of issue, between %s and %s".formatted(iat, before, after)),
                () -> assertTrue(signatureVerifies(segments, proofKey.getPublic(), algorithm),
                        "the proof is signed by the proof key"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("supportedAlgorithms")
    @DisplayName("Should expose a stable jkt computed over the key type's canonical JWK members")
    void shouldExposeJktOverCanonicalMembers(String algorithm) {
        KeyPair proofKey = proofKeyFor(algorithm);
        var first = new DpopProofGenerator(proofKey, algorithm);
        var second = new DpopProofGenerator(proofKey, algorithm);
        String expectedJkt = JwkThumbprintUtil.computeThumbprint(expectedJwkMembers(proofKey.getPublic()));

        assertAll("jkt",
                () -> assertTrue(first.jkt() != null && !first.jkt().isBlank(), "jkt is present"),
                () -> assertEquals(first.jkt(), second.jkt(),
                        "the same proof key yields the same RFC 7638 thumbprint"),
                () -> assertTrue(first.jkt().matches("[A-Za-z0-9_-]+"), "jkt is base64url without padding"),
                () -> assertEquals(expectedJkt, first.jkt(),
                        "jkt must be the thumbprint over this key type's canonical member set"));
    }

    @Test
    @DisplayName("Should derive a different jkt per key type so a thumbprint cannot be reused across keys")
    void shouldDeriveDistinctJktPerKeyType() {
        String rsaJkt = new DpopProofGenerator(keyPair, "RS256").jkt();
        String ecJkt = new DpopProofGenerator(ecKeyPair, "ES256").jkt();
        String okpJkt = new DpopProofGenerator(okpKeyPair, "EdDSA").jkt();

        assertAll("per-key-type thumbprints",
                () -> assertNotEquals(rsaJkt, ecJkt, "an EC jkt must differ from the RSA jkt"),
                () -> assertNotEquals(rsaJkt, okpJkt, "an OKP jkt must differ from the RSA jkt"),
                () -> assertNotEquals(ecJkt, okpJkt, "an OKP jkt must differ from the EC jkt"));
    }

    @Test
    @DisplayName("Should keep the RSA jkt stable across the RS256 and PS256 algorithms")
    void shouldKeepRsaJktStableAcrossRsaAlgorithms() {
        var rs256 = new DpopProofGenerator(keyPair, "RS256");
        var ps256 = new DpopProofGenerator(keyPair, "PS256");

        assertEquals(rs256.jkt(), ps256.jkt(),
                "the thumbprint binds the key, not the signing algorithm");
    }

    @Test
    @DisplayName("Should mint a distinct jti on every proof so no two proofs are replayable copies")
    void shouldMintDistinctJtiPerProof() {
        var proofGenerator = new DpopProofGenerator(keyPair, "RS256");
        Set<String> seenJtis = new HashSet<>();

        for (int i = 0; i < 25; i++) {
            String jti = claims(proofGenerator.generateProof(HTM, HTU)).getString("jti");
            assertTrue(seenJtis.add(jti), "each proof must carry a fresh, previously-unseen jti");
        }
    }

    @Test
    @DisplayName("Should fail closed and log when the jti source repeats an identifier (replay defence)")
    void shouldRejectJtiReuse() {
        String fixedJti = "static-jti-value";
        var proofGenerator = new DpopProofGenerator(keyPair, "RS256", () -> fixedJti);

        String first = proofGenerator.generateProof(HTM, HTU);
        assertNotEquals(null, first, "the first proof with a given jti is emitted");
        assertThrows(IllegalStateException.class, () -> proofGenerator.generateProof(HTM, HTU),
                "re-emitting a proof with the same jti would be replayable and must fail closed");
        LogAsserts.assertLogMessagePresentContaining(TestLogLevel.WARN, "DPoP proof 'jti' reuse detected");
    }

    @Test
    @DisplayName("Should detect jti reuse after many distinct proofs have been tracked")
    void shouldDetectReuseWithinBoundedWindow() {
        String[] state = {"first-jti"};
        var proofGenerator = new DpopProofGenerator(keyPair, "RS256", () -> state[0]);
        proofGenerator.generateProof(HTM, HTU);
        for (int i = 0; i < 50; i++) {
            state[0] = "distinct-jti-" + i;
            proofGenerator.generateProof(HTM, HTU);
        }

        state[0] = "distinct-jti-49";
        assertThrows(IllegalStateException.class, () -> proofGenerator.generateProof(HTM, HTU),
                "a jti still tracked in the bounded LRU window is detected as reuse and fails closed");
    }

    @Test
    @DisplayName("Should evict the least-recently-used jti, not the first-inserted one, refusing a tracked one")
    void shouldEvictLeastRecentlyUsedJtiBeyondConfiguredWindow() {
        String[] state = {"j1"};
        var proofGenerator = new DpopProofGenerator(keyPair, "RS256", () -> state[0], 2);
        proofGenerator.generateProof(HTM, HTU);
        state[0] = "j2";
        proofGenerator.generateProof(HTM, HTU);
        // The rejected repeat touches j1, so under access order j2 becomes the least recently used entry.
        state[0] = "j1";
        assertThrows(IllegalStateException.class, () -> proofGenerator.generateProof(HTM, HTU),
                "j1 is inside the window, so repeating it fails closed as reuse");
        state[0] = "j3";
        proofGenerator.generateProof(HTM, HTU);

        state[0] = "j2";
        String reissued = proofGenerator.generateProof(HTM, HTU);

        assertEquals("j2", claims(reissued).getString("jti"),
                "j2 was the least recently used entry when j3 was issued, so it fell out of the two-entry "
                        + "window and a proof carrying it is emitted again; under insertion order j1 would "
                        + "have been evicted instead and j2 would still be refused");
        state[0] = "j3";
        assertThrows(IllegalStateException.class, () -> proofGenerator.generateProof(HTM, HTU),
                "j3 is still inside the window, so presenting it again fails closed as reuse");
    }

    @Test
    @DisplayName("Should track a default window wider than two jtis through the public jti-source constructor")
    void shouldTrackDefaultWindowWiderThanTwo() {
        String[] state = {"early-jti"};
        var proofGenerator = new DpopProofGenerator(keyPair, "RS256", () -> state[0]);
        proofGenerator.generateProof(HTM, HTU);
        for (int i = 0; i < 5; i++) {
            state[0] = "later-jti-" + i;
            proofGenerator.generateProof(HTM, HTU);
        }

        state[0] = "early-jti";
        assertThrows(IllegalStateException.class, () -> proofGenerator.generateProof(HTM, HTU),
                "the default window still tracks a jti issued five proofs earlier, so replaying it fails closed");
    }

    @ParameterizedTest(name = "maxTrackedJtis = {0}")
    @ValueSource(ints = {0, -1})
    @DisplayName("Should reject a non-positive bound on the tracked jti window")
    void shouldRejectNonPositiveMaxTrackedJtis(int maxTrackedJtis) {
        Supplier<String> jtiSource = () -> "jti";

        assertThrows(IllegalArgumentException.class,
                () -> new DpopProofGenerator(keyPair, "RS256", jtiSource, maxTrackedJtis),
                "a window that tracks no jti could not detect any reuse, so it is refused at construction");
    }

    @ParameterizedTest(name = "{0} with a {1} key")
    @MethodSource("algorithmKeyTypeMismatches")
    @DisplayName("Should reject an algorithm that does not match the proof-key type")
    void shouldRejectAlgorithmKeyTypeMismatch(String algorithm, String keyType) {
        KeyPair mismatchedKey = keyPairOfType(keyType);

        assertThrows(IllegalArgumentException.class, () -> new DpopProofGenerator(mismatchedKey, algorithm),
                "%s must not be accepted with a %s proof key".formatted(algorithm, keyType));
    }

    @Test
    @DisplayName("Should support exactly the six DPoP algorithms the derived suites are computed from")
    void shouldSupportExactlyTheSixDpopAlgorithms() {
        assertEquals(
                DpopProofGenerator.SUPPORTED_ALGORITHMS,
                Set.of(JwsAlgorithm.RS256, JwsAlgorithm.RS384, JwsAlgorithm.RS512,
                        JwsAlgorithm.PS256, JwsAlgorithm.ES256, JwsAlgorithm.EDDSA),
                "the DPoP-supported subset must stay exactly these six members — the suites above are "
                        + "derived from it, so an emptied or widened subset would silently change their coverage");
    }

    @Test
    @DisplayName("Should reject an unsupported signing algorithm and an unsupported proof-key type")
    void shouldRejectInvalidConfiguration() throws Exception {
        KeyPairGenerator dsa = KeyPairGenerator.getInstance("DSA");
        dsa.initialize(2048);
        KeyPair dsaKeyPair = dsa.generateKeyPair();

        assertAll("configuration guards",
                () -> assertThrows(IllegalArgumentException.class, () -> new DpopProofGenerator(keyPair, "HS256"),
                        "an unsupported signing algorithm is rejected"),
                () -> assertThrows(IllegalArgumentException.class, () -> new DpopProofGenerator(dsaKeyPair, "RS256"),
                        "a proof key that is neither RSA, EC P-256 nor OKP Ed25519 is rejected"));
    }

    @Test
    @DisplayName("Should reject an EC proof key on a curve other than P-256")
    void shouldRejectUnsupportedEcCurve() throws Exception {
        KeyPairGenerator ec = KeyPairGenerator.getInstance("EC");
        ec.initialize(new ECGenParameterSpec("secp384r1"));
        KeyPair p384KeyPair = ec.generateKeyPair();

        assertThrows(IllegalArgumentException.class, () -> new DpopProofGenerator(p384KeyPair, "ES256"),
                "ES256 is defined over P-256 only");
    }

    @Test
    @DisplayName("Should reject an EC proof key on a different curve that shares the P-256 field size")
    void shouldRejectSameFieldSizeCurveOtherThanP256() {
        KeyPair secp256k1KeyPair = new KeyPair(new Secp256k1PublicKey(), ecKeyPair.getPrivate());

        assertThrows(IllegalArgumentException.class, () -> new DpopProofGenerator(secp256k1KeyPair, "ES256"),
                "secp256k1 shares P-256's 256-bit field size but is a different curve, so publishing it "
                        + "as crv:P-256 would be curve confusion");
    }

    @Test
    @DisplayName("Should reject a blank htm or htu")
    void shouldRejectBlankParameters() {
        var proofGenerator = new DpopProofGenerator(keyPair, "RS256");

        assertAll("parameter guards",
                () -> assertThrows(IllegalArgumentException.class, () -> proofGenerator.generateProof("  ", HTU)),
                () -> assertThrows(IllegalArgumentException.class, () -> proofGenerator.generateProof(HTM, "  ")));
    }

    /**
     * The algorithms the generator accepts, read from its declared subset so a subset change extends
     * or narrows the derived suites rather than leaving them asserting a stale hand-written list.
     */
    static Stream<String> supportedAlgorithms() {
        return DpopProofGenerator.SUPPORTED_ALGORITHMS.stream().map(JwsAlgorithm::getJwaName);
    }

    /**
     * The full algorithm/key-type mismatch matrix: every supported algorithm paired with each proof-key
     * type that is <em>not</em> the one it requires — the complement of the supported subset over
     * {@link #KEY_TYPES}, which is 12 pairs for the six-member subset.
     */
    static Stream<Arguments> algorithmKeyTypeMismatches() {
        return DpopProofGenerator.SUPPORTED_ALGORITHMS.stream()
                .flatMap(algorithm -> KEY_TYPES.stream()
                        .filter(keyType -> !keyType.equals(algorithm.getKeyType()))
                        .map(keyType -> Arguments.of(algorithm.getJwaName(), keyType)));
    }

    private static KeyPair proofKeyFor(String algorithm) {
        return switch (algorithm) {
            case "RS256", "RS384", "RS512", "PS256" -> keyPair;
            case "ES256" -> ecKeyPair;
            case "EdDSA" -> okpKeyPair;
            default -> throw new IllegalStateException("no fixture for algorithm " + algorithm);
        };
    }

    private static KeyPair keyPairOfType(String keyType) {
        return switch (keyType) {
            case "RSA" -> keyPair;
            case "EC" -> ecKeyPair;
            case "OKP" -> okpKeyPair;
            default -> throw new IllegalStateException("no fixture for key type " + keyType);
        };
    }

    /**
     * Verifies the proof signature against the proof public key, decoding each algorithm's JOSE
     * signature form. ES256 arrives as the IEEE P1363 concatenation, so it is verified with the
     * JDK-native P1363 signature variant rather than the DER-expecting one.
     */
    private boolean signatureVerifies(String[] segments, PublicKey publicKey, String algorithm) {
        try {
            Signature verifier = Signature.getInstance(switch (algorithm) {
                case "RS256" -> "SHA256withRSA";
                case "RS384" -> "SHA384withRSA";
                case "RS512" -> "SHA512withRSA";
                case "PS256" -> "RSASSA-PSS";
                case "ES256" -> "SHA256withECDSAinP1363Format";
                case "EdDSA" -> "Ed25519";
                default -> throw new IllegalStateException("no verifier for algorithm " + algorithm);
            });
            if ("PS256".equals(algorithm)) {
                verifier.setParameter(new PSSParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA256, 32, 1));
            }
            verifier.initVerify(publicKey);
            verifier.update((segments[0] + "." + segments[1]).getBytes(StandardCharsets.UTF_8));
            return verifier.verify(Base64.getUrlDecoder().decode(segments[2]));
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            return false;
        }
    }

    /**
     * Independently derives the JWK members the generator is expected to publish for a proof key.
     * The EC and OKP members are read out of the key's X.509 encoding rather than re-implementing the
     * production encoding, so the assertion is a genuine cross-check and not a copy of the code
     * under test.
     */
    private static Map<String, Object> expectedJwkMembers(PublicKey publicKey) {
        if (publicKey instanceof RSAPublicKey rsaKey) {
            return Map.of(
                    "kty", "RSA",
                    "e", BASE64_URL.encodeToString(unsignedBytes(rsaKey.getPublicExponent())),
                    "n", BASE64_URL.encodeToString(unsignedBytes(rsaKey.getModulus())));
        }
        byte[] encoded = publicKey.getEncoded();
        if ("EC".equals(publicKey.getAlgorithm())) {
            // A P-256 SubjectPublicKeyInfo ends with the uncompressed point 0x04 || X(32) || Y(32). // NOSONAR java:S125 - explanatory prose describing byte layout, not commented-out code
            byte[] point = Arrays.copyOfRange(encoded, encoded.length - UNCOMPRESSED_POINT_BYTES, encoded.length);
            assertEquals(0x04, point[0] & 0xFF, "expected an uncompressed P-256 point in the X.509 encoding");
            return Map.of(
                    "kty", "EC",
                    "crv", "P-256",
                    "x", BASE64_URL.encodeToString(Arrays.copyOfRange(point, 1, 1 + COORDINATE_BYTES)),
                    "y", BASE64_URL.encodeToString(
                            Arrays.copyOfRange(point, 1 + COORDINATE_BYTES, UNCOMPRESSED_POINT_BYTES)));
        }
        // An Ed25519 SubjectPublicKeyInfo ends with the raw RFC 8032 32-byte public key.
        return Map.of(
                "kty", "OKP",
                "crv", "Ed25519",
                "x", BASE64_URL.encodeToString(
                        Arrays.copyOfRange(encoded, encoded.length - COORDINATE_BYTES, encoded.length)));
    }

    private static byte[] unsignedBytes(BigInteger value) {
        byte[] bytes = value.toByteArray();
        return bytes.length > 1 && bytes[0] == 0 ? Arrays.copyOfRange(bytes, 1, bytes.length) : bytes;
    }

    private static JsonObject claims(String proof) {
        try (var reader = Json.createReader(new StringReader(decode(proof.split("\\.")[1])))) {
            return reader.readObject();
        }
    }

    private static String decode(String segment) {
        return new String(Base64.getUrlDecoder().decode(segment), StandardCharsets.UTF_8);
    }

    /**
     * A public key on curve secp256k1 — a 256-bit curve that is <em>not</em> P-256, and therefore the
     * case a field-size-only guard wrongly admits. SunEC dropped secp256k1 after JDK 15, so no
     * {@code KeyPairGenerator} can produce one; the key is assembled from the curve's published
     * domain parameters (SEC 2 §2.4.1) instead. The guard under test reads nothing but those
     * parameters, so the missing key material is immaterial to what is asserted.
     */
    private static final class Secp256k1PublicKey implements ECPublicKey {

        @Serial
        private static final long serialVersionUID = 1L;

        private static final BigInteger PRIME =
                new BigInteger("FFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFEFFFFFC2F", 16);
        private static final BigInteger ORDER =
                new BigInteger("FFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFEBAAEDCE6AF48A03BBFD25E8CD0364141", 16);
        private static final ECPoint GENERATOR = new ECPoint(
                new BigInteger("79BE667EF9DCBBAC55A06295CE870B07029BFCDB2DCE28D959F2815B16F81798", 16),
                new BigInteger("483ADA7726A3C4655DA4FBFC0E1108A8FD17B448A68554199C47D08FFB10D4B8", 16));
        private static final ECParameterSpec PARAMS = new ECParameterSpec(
                new EllipticCurve(new ECFieldFp(PRIME), BigInteger.ZERO, BigInteger.valueOf(7)),
                GENERATOR, ORDER, 1);

        @Override
        public ECPoint getW() {
            return GENERATOR;
        }

        @Override
        public ECParameterSpec getParams() {
            return PARAMS;
        }

        @Override
        public String getAlgorithm() {
            return "EC";
        }

        @Override
        public String getFormat() {
            return "X.509";
        }

        @Override
        public byte[] getEncoded() {
            return new byte[0];
        }
    }
}
