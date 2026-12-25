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
import java.security.GeneralSecurityException;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.spec.ECGenParameterSpec;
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
        for (String curve : new String[]{"secp256r1", "secp384r1", "secp521r1"}) {
            KeyPairGenerator ec = KeyPairGenerator.getInstance("EC");
            ec.initialize(new ECGenParameterSpec(curve));
            KEYS.put(curve, ec.generateKeyPair().getPrivate());
        }
        KEYS.put("Ed25519", KeyPairGenerator.getInstance("Ed25519").generateKeyPair().getPrivate());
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
            "RSA1024, PS512, the algorithm PS512 needs an RSA key of at least 2048 bits"
    })
    void shouldRefuseAKeyThatDoesNotFit(String key, String algorithm, String message) {
        PrivateKey privateKey = KEYS.get(key);

        IllegalArgumentException refusal = assertThrows(IllegalArgumentException.class,
                () -> auth(privateKey, algorithm));

        assertTrue(refusal.getMessage().startsWith(message), refusal.getMessage());
    }

    @ParameterizedTest(name = "{0} with {1}")
    @DisplayName("Should sign with a key that fits")
    @CsvSource({"RSA2048, RS256", "RSA2048, PS512", "PSS2048, PS256", "secp256r1, ES256", "secp384r1, ES384",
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
