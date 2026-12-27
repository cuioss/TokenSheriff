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

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.Serial;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.interfaces.ECKey;
import java.security.interfaces.ECPrivateKey;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.ECParameterSpec;
import java.security.spec.MGF1ParameterSpec;
import java.security.spec.PSSParameterSpec;
import java.security.spec.RSAKeyGenParameterSpec;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The key of {@link PrivateKeyJwtAuth} against its algorithm: a key the algorithm cannot sign a valid assertion
 * with is refused at construction, not at the first token request ({@code CLIENT-4}).
 */
@DisplayName("private_key_jwt key and algorithm")
class PrivateKeyJwtAuthKeyFitTest {

    private static final Map<String, PrivateKey> KEYS = new HashMap<>();

    @BeforeAll
    static void generateKeys() throws GeneralSecurityException {
        for (int bits : new int[]{1024, 2048}) {
            KeyPairGenerator rsa = KeyPairGenerator.getInstance("RSA");
            rsa.initialize(bits);
            KEYS.put("RSA" + bits, rsa.generateKeyPair().getPrivate());
        }
        KeyPairGenerator pss = KeyPairGenerator.getInstance("RSASSA-PSS");
        pss.initialize(2048);
        KEYS.put("PSS2048", pss.generateKeyPair().getPrivate());
        KEYS.put("PSS-SHA512", restrictedPssKey("SHA-512", MGF1ParameterSpec.SHA512, 64));
        KEYS.put("PSS-SHA256", restrictedPssKey("SHA-256", MGF1ParameterSpec.SHA256, 32));
        KEYS.put("PSS-SHORT-SALT", restrictedPssKey("SHA-256", MGF1ParameterSpec.SHA256, 20));
        KEYS.put("PSS-LONG-SALT", restrictedPssKey("SHA-256", MGF1ParameterSpec.SHA256, 64));
        KEYS.put("PSS-OTHER-MGF", restrictedPssKey("SHA-256", MGF1ParameterSpec.SHA512, 32));
        KEYS.put("PSS-OTHER-DIGEST", restrictedPssKey("SHA-512", MGF1ParameterSpec.SHA256, 32));
        KEYS.put("PSS-OTHER-NAME", restrictedPssKey("SHA256", new MGF1ParameterSpec("SHA256"), 32));
        KEYS.put("PSS-OTHER-TRAILER", restrictedPssKey(
                new PSSParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA256, 32, 2)));
        for (String curve : new String[]{"secp256r1", "secp384r1", "secp521r1"}) {
            KeyPairGenerator ec = KeyPairGenerator.getInstance("EC");
            ec.initialize(new ECGenParameterSpec(curve));
            KEYS.put(curve, ec.generateKeyPair().getPrivate());
        }
        KEYS.put("Ed25519", KeyPairGenerator.getInstance("Ed25519").generateKeyPair().getPrivate());
    }

    /** An RSASSA-PSS key that may be used with this digest, this mask generation and at least this salt length only. */
    private static PrivateKey restrictedPssKey(String digest, MGF1ParameterSpec mask, int minimumSaltLength)
            throws GeneralSecurityException {
        return restrictedPssKey(new PSSParameterSpec(digest, "MGF1", mask, minimumSaltLength, 1));
    }

    private static PrivateKey restrictedPssKey(PSSParameterSpec restriction) throws GeneralSecurityException {
        KeyPairGenerator pss = KeyPairGenerator.getInstance("RSASSA-PSS");
        pss.initialize(new RSAKeyGenParameterSpec(2048, RSAKeyGenParameterSpec.F4, restriction));
        return pss.generateKeyPair().getPrivate();
    }

    private static PrivateKeyJwtAuth auth(PrivateKey key, String algorithm) {
        return new PrivateKeyJwtAuth("client", "https://as.example.com/token", key, "kid", algorithm);
    }

    @ParameterizedTest(name = "{0} with {1}")
    @DisplayName("Should refuse a key the algorithm cannot sign with")
    @CsvSource({
            "RSA2048, ES256, the algorithm ES256 needs an EC key",
            "secp256r1, RS256, the algorithm RS256 needs an RSA key",
            "Ed25519, RS256, the algorithm RS256 needs an RSA key",
            "Ed25519, ES256, the algorithm ES256 needs an EC key",
            "secp384r1, ES256, the algorithm ES256 needs an EC key on curve P-256",
            "secp256r1, ES384, the algorithm ES384 needs an EC key on curve P-384",
            "secp256r1, ES512, the algorithm ES512 needs an EC key on curve P-521",
            "PSS2048, RS256, the algorithm RS256 needs an RSA key",
            "RSA1024, RS256, the algorithm RS256 needs an RSA key of at least 2048 bits",
            "RSA1024, PS512, the algorithm PS512 needs an RSA key of at least 2048 bits",
            "PSS-SHA512, PS256, the algorithm PS256 needs an RSA key that admits the PSS parameters of PS256",
            "PSS-SHA256, PS384, the algorithm PS384 needs an RSA key that admits the PSS parameters of PS384",
            "PSS-LONG-SALT, PS256, the algorithm PS256 needs an RSA key that admits the PSS parameters of PS256",
            "PSS-OTHER-MGF, PS256, the algorithm PS256 needs an RSA key that admits the PSS parameters of PS256",
            "PSS-OTHER-DIGEST, PS256, the algorithm PS256 needs an RSA key that admits the PSS parameters of PS256",
            "PSS-OTHER-TRAILER, PS256, the algorithm PS256 needs an RSA key that admits the PSS parameters of PS256"
    })
    void shouldRefuseAKeyThatDoesNotFit(String key, String algorithm, String message) {
        PrivateKey privateKey = KEYS.get(key);

        IllegalArgumentException refusal = assertThrows(IllegalArgumentException.class,
                () -> auth(privateKey, algorithm));

        assertTrue(refusal.getMessage().startsWith(message), refusal.getMessage());
    }

    @ParameterizedTest(name = "{0} with {1}")
    @DisplayName("Should sign with a key that fits")
    @CsvSource({"RSA2048, RS256", "RSA2048, PS512", "PSS2048, PS256", "PSS-SHA512, PS512",
            "PSS-SHA256, PS256", "PSS-SHORT-SALT, PS256", "PSS-OTHER-NAME, PS256",
            "secp256r1, ES256", "secp384r1, ES384",
            "secp521r1, ES512"})
    void shouldSignWithAKeyThatFits(String key, String algorithm) {
        Map<String, String> form = new HashMap<>();

        auth(KEYS.get(key), algorithm).decorate(form, new HashMap<>());

        assertEquals(3, form.get("client_assertion").split("\\.").length);
    }

    @Test
    @DisplayName("Should judge a key that exposes no parameters by its algorithm name")
    void shouldJudgeAnOpaqueKeyByItsName() {
        PrivateKey opaque = new OpaqueKey("RSA");

        assertAll("a key held in a hardware module",
                () -> assertDoesNotThrow(() -> auth(opaque, "RS256")),
                () -> assertThrows(IllegalArgumentException.class, () -> auth(opaque, "ES256")));
    }

    @Test
    @DisplayName("Should judge an EC key without curve parameters by its algorithm name")
    void shouldJudgeAnEcKeyWithoutParametersByItsName() {
        PrivateKey implicitCurve = new ImplicitCurveKey("EC");

        assertAll("a key whose provider holds the curve",
                () -> assertDoesNotThrow(() -> auth(implicitCurve, "ES256")),
                () -> assertThrows(IllegalArgumentException.class, () -> auth(implicitCurve, "RS256")));
    }

    @Test
    @DisplayName("Should judge an EC key its provider names ECDSA by its curve")
    void shouldAcceptAnEcKeyItsProviderNamesEcdsa() {
        PrivateKey onP256 = new RenamedEcKey("ECDSA", (ECPrivateKey) KEYS.get("secp256r1"));
        PrivateKey onP384 = new RenamedEcKey("ECDSA", (ECPrivateKey) KEYS.get("secp384r1"));
        PrivateKey rsa = KEYS.get("RSA2048");

        IllegalArgumentException otherCurve = assertThrows(IllegalArgumentException.class,
                () -> auth(onP384, "ES256"));
        IllegalArgumentException otherFamily = assertThrows(IllegalArgumentException.class,
                () -> auth(rsa, "ES256"));

        assertAll("a key named ECDSA, as Bouncy Castle names the keys of its ECDSA key factory",
                () -> assertDoesNotThrow(() -> auth(onP256, "ES256"),
                        "ECDSA is a second JCA name of an EC key, so the curve decides"),
                () -> assertEquals("the algorithm ES256 needs an EC key on curve P-256", otherCurve.getMessage()),
                () -> assertEquals("the algorithm ES256 needs an EC key", otherFamily.getMessage()),
                () -> assertThrows(IllegalArgumentException.class, () -> auth(onP256, "RS256"),
                        "a key named ECDSA is no RSA key"));
    }

    @Test
    @DisplayName("Should sign with an EC key its provider names ECDSA, which the JDK refuses under that name")
    void shouldSignWithAnEcKeyItsProviderNamesEcdsa() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
        generator.initialize(new ECGenParameterSpec("secp256r1"));
        KeyPair pair = generator.generateKeyPair();
        Map<String, String> form = new HashMap<>();

        auth(new RenamedEcKey("ECDSA", (ECPrivateKey) pair.getPrivate()), "ES256").decorate(form, new HashMap<>());

        String[] assertion = form.get("client_assertion").split("\\.");
        Signature verifier = Signature.getInstance("SHA256withECDSAinP1363Format");
        verifier.initVerify(pair.getPublic());
        verifier.update((assertion[0] + "." + assertion[1]).getBytes(StandardCharsets.US_ASCII));
        assertTrue(verifier.verify(Base64.getUrlDecoder().decode(assertion[2])),
                "the assertion is signed with the key, in the R||S format of RFC 7518 section 3.4");
    }

    @Test
    @DisplayName("Should leave an EC key named ECDSA that withholds its value to its provider")
    void shouldKeepAnEcdsaKeyThatWithholdsItsValue() {
        PrivateKey withheld = new WithheldValueKey(((ECPrivateKey) KEYS.get("secp256r1")).getParams());
        PrivateKey otherCurve = new WithheldValueKey(((ECPrivateKey) KEYS.get("secp384r1")).getParams());

        assertAll("a key of a hardware module names its curve and refuses to give out its value",
                () -> assertDoesNotThrow(() -> auth(withheld, "ES256"),
                        "a key without an encoding is not asked for its value: its provider signs with it"),
                () -> assertThrows(IllegalArgumentException.class, () -> auth(otherCurve, "ES256"),
                        "the curve is still judged"));
    }

    @Test
    @DisplayName("Should judge an EC key named ECDSA without curve parameters by its algorithm name")
    void shouldJudgeAnEcdsaKeyWithoutParametersByItsName() {
        PrivateKey implicitCurve = new ImplicitCurveKey("ECDSA");

        assertAll("a key named ECDSA whose provider holds the curve",
                () -> assertDoesNotThrow(() -> auth(implicitCurve, "ES256")),
                () -> assertThrows(IllegalArgumentException.class, () -> auth(implicitCurve, "RS256")));
    }

    /**
     * An EC key under another algorithm name. No provider in reach of this module names an EC key
     * {@code ECDSA}, so the key of the JDK is handed on under that name.
     */
    private record RenamedEcKey(String getAlgorithm, ECPrivateKey key) implements ECPrivateKey {

        @Serial
        private static final long serialVersionUID = 1L;

        @Override
        public String getFormat() {
            return key.getFormat();
        }

        @Override
        public byte[] getEncoded() {
            return key.getEncoded();
        }

        @Override
        public ECParameterSpec getParams() {
            return key.getParams();
        }

        @Override
        public BigInteger getS() {
            return key.getS();
        }
    }

    /** An EC key named {@code ECDSA} that names its curve, has no encoding and refuses to give out its value. */
    private record WithheldValueKey(ECParameterSpec getParams) implements ECPrivateKey {

        @Serial
        private static final long serialVersionUID = 1L;

        @Override
        public String getAlgorithm() {
            return "ECDSA";
        }

        @Override
        public String getFormat() {
            return null;
        }

        @Override
        public byte[] getEncoded() {
            return null;
        }

        @Override
        public BigInteger getS() {
            throw new UnsupportedOperationException("the value stays in the module");
        }
    }

    /** An EC key that names no curve, as Bouncy Castle has for implicitly configured parameters. */
    private record ImplicitCurveKey(String getAlgorithm) implements PrivateKey, ECKey {

        @Serial
        private static final long serialVersionUID = 1L;

        @Override
        public String getFormat() {
            return null;
        }

        @Override
        public byte[] getEncoded() {
            return null;
        }

        @Override
        public ECParameterSpec getParams() {
            return null;
        }
    }

    /** A key whose material stays in its provider: it names its algorithm and nothing else. */
    private record OpaqueKey(String getAlgorithm) implements PrivateKey {

        @Serial
        private static final long serialVersionUID = 1L;

        @Override
        public String getFormat() {
            return null;
        }

        @Override
        public byte[] getEncoded() {
            return null;
        }
    }
}
