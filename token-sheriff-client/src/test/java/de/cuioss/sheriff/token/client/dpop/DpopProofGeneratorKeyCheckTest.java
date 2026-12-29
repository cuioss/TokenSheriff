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

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.spec.ECGenParameterSpec;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * The checks {@link DpopProofGenerator} makes on its proof key when it is built ({@code CLIENT-11}): an RSA key
 * has the least size of RFC 7518 section 3.3, and the private key signs what the public key verifies.
 */
@DisplayName("DpopProofGenerator proof key checks")
class DpopProofGeneratorKeyCheckTest {

    private static final String RSA_KEY_TOO_SHORT = "DPoP RSA proof key must have at least 2048 bits";
    private static final String NOT_ONE_KEY_PAIR =
            "DPoP proof key is refused: its private key gave no signature that its public key verifies";

    private static KeyPair rsa;
    private static KeyPair otherRsa;
    private static KeyPair weakRsa;
    private static KeyPair ec;
    private static KeyPair otherEc;
    private static KeyPair okp;
    private static KeyPair otherOkp;

    @BeforeAll
    static void generateKeys() throws Exception {
        rsa = rsaPair(2048);
        otherRsa = rsaPair(2048);
        weakRsa = rsaPair(1024);
        ec = ecPair();
        otherEc = ecPair();
        okp = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        otherOkp = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"RS256", "RS384", "RS512", "PS256"})
    @DisplayName("Should refuse an RSA proof key of 1024 bits with a fixed text")
    void shouldRefuseWeakRsaKey(String algorithm) {
        var refusal = assertThrows(IllegalArgumentException.class, () -> new DpopProofGenerator(weakRsa, algorithm),
                "RFC 7518 section 3.3 asks for 2048 bits or more, so a 1024-bit proof key gives no protection");

        assertEquals(RSA_KEY_TOO_SHORT, refusal.getMessage(), "the refusal text is fixed and names nothing of the key");
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("mixedPairs")
    @DisplayName("Should refuse a private and a public key of two pairs with a fixed text")
    void shouldRefuseMixedPair(String description, KeyPair mixed, String algorithm) {
        var refusal = assertThrows(IllegalArgumentException.class, () -> new DpopProofGenerator(mixed, algorithm),
                description + ": every proof would carry a public key that does not verify its signature");

        assertEquals(NOT_ONE_KEY_PAIR, refusal.getMessage(), "the refusal text is fixed and names nothing of the key");
    }

    @Test
    @DisplayName("Should refuse a key pair without a private key")
    void shouldRefuseMissingPrivateKey() {
        KeyPair publicOnly = new KeyPair(rsa.getPublic(), null);

        var refusal = assertThrows(NullPointerException.class, () -> new DpopProofGenerator(publicOnly, "RS256"),
                "a generator without a private key could sign no proof");

        assertEquals("the private key of keyPair must not be null", refusal.getMessage());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("matchingPairs")
    @DisplayName("Should accept a key pair whose halves belong together")
    void shouldAcceptMatchingPair(String algorithm, KeyPair pair) {
        assertDoesNotThrow(() -> new DpopProofGenerator(pair, algorithm),
                "a pair of one key generation passes the size check and the signature check");
    }

    static Stream<Arguments> mixedPairs() {
        return Stream.of(
                Arguments.of("RS256, two RSA pairs", mixed(rsa, otherRsa), "RS256"),
                Arguments.of("PS256, two RSA pairs", mixed(rsa, otherRsa), "PS256"),
                Arguments.of("ES256, two EC pairs", mixed(ec, otherEc), "ES256"),
                Arguments.of("EdDSA, two Ed25519 pairs", mixed(okp, otherOkp), "EdDSA"),
                Arguments.of("RS256, RSA public and EC private key", mixed(rsa, ec), "RS256"),
                Arguments.of("ES256, EC public and RSA private key", mixed(ec, rsa), "ES256"));
    }

    static Stream<Arguments> matchingPairs() {
        return Stream.of(
                Arguments.of("RS256", rsa),
                Arguments.of("PS256", rsa),
                Arguments.of("ES256", ec),
                Arguments.of("EdDSA", okp));
    }

    private static KeyPair mixed(KeyPair publicHalf, KeyPair privateHalf) {
        return new KeyPair(publicHalf.getPublic(), privateHalf.getPrivate());
    }

    private static KeyPair rsaPair(int bits) throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(bits);
        return generator.generateKeyPair();
    }

    private static KeyPair ecPair() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
        generator.initialize(new ECGenParameterSpec("secp256r1"));
        return generator.generateKeyPair();
    }
}
