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
package de.cuioss.sheriff.token.validation.jwe;

import de.cuioss.sheriff.token.validation.test.JweTestTokenFactory;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigInteger;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.interfaces.ECPrivateKey;
import java.security.spec.ECFieldFp;
import java.security.spec.ECParameterSpec;
import java.security.spec.ECPoint;
import java.security.spec.EllipticCurve;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("JweDecryptionConfig Tests")
class JweDecryptionConfigTest {

    @Test
    @DisplayName("Should build with default key")
    void shouldBuildWithDefaultKey() {
        KeyPair kp = JweTestTokenFactory.generateRsaKeyPair();
        var config = JweDecryptionConfig.builder()
                .defaultDecryptionKey(kp.getPrivate())
                .build();

        assertTrue(config.resolveKey(null).isPresent());
        assertTrue(config.resolveKey("unknown").isPresent());
        assertEquals(1, config.getKeyCount());
    }

    @Test
    @DisplayName("Should build with named keys")
    void shouldBuildWithNamedKeys() {
        KeyPair kp1 = JweTestTokenFactory.generateRsaKeyPair();
        KeyPair kp2 = JweTestTokenFactory.generateRsaKeyPair();

        var config = JweDecryptionConfig.builder()
                .decryptionKey("key-1", kp1.getPrivate())
                .decryptionKey("key-2", kp2.getPrivate())
                .build();

        assertTrue(config.resolveKey("key-1").isPresent());
        assertTrue(config.resolveKey("key-2").isPresent());
        assertFalse(config.resolveKey("key-3").isPresent());
        assertFalse(config.resolveKey(null).isPresent());
        assertEquals(2, config.getKeyCount());
    }

    @Test
    @DisplayName("Should resolve kid before falling back to default")
    void shouldResolveKidBeforeDefault() {
        KeyPair kp1 = JweTestTokenFactory.generateRsaKeyPair();
        KeyPair kp2 = JweTestTokenFactory.generateRsaKeyPair();

        var config = JweDecryptionConfig.builder()
                .decryptionKey("key-1", kp1.getPrivate())
                .defaultDecryptionKey(kp2.getPrivate())
                .build();

        assertEquals(kp1.getPrivate(), config.resolveKey("key-1").orElseThrow());
        assertEquals(kp2.getPrivate(), config.resolveKey("unknown").orElseThrow());
        assertEquals(kp2.getPrivate(), config.resolveKey(null).orElseThrow());
    }

    @Test
    @DisplayName("Should throw if no keys configured")
    void shouldThrowIfNoKeys() {
        var builder = JweDecryptionConfig.builder();
        assertThrows(IllegalArgumentException.class, builder::build);
    }

    @Test
    @DisplayName("Should have default max encrypted token size")
    void shouldHaveDefaultMaxSize() {
        KeyPair kp = JweTestTokenFactory.generateRsaKeyPair();
        var config = JweDecryptionConfig.builder()
                .defaultDecryptionKey(kp.getPrivate())
                .build();

        assertEquals(32 * 1024, config.getMaxEncryptedTokenSize());
        assertFalse(config.isCompressionEnabled());
    }

    @Test
    @DisplayName("Should accept a max encrypted token size of exactly 32 KiB")
    void shouldAcceptMaxSizeAtUpperBound() {
        KeyPair kp = JweTestTokenFactory.generateRsaKeyPair();
        var config = JweDecryptionConfig.builder()
                .defaultDecryptionKey(kp.getPrivate())
                .maxEncryptedTokenSize(JweDecryptionConfig.DEFAULT_MAX_ENCRYPTED_TOKEN_SIZE)
                .build();

        assertEquals(JweDecryptionConfig.DEFAULT_MAX_ENCRYPTED_TOKEN_SIZE, config.getMaxEncryptedTokenSize());
    }

    @ParameterizedTest
    @ValueSource(ints = {JweDecryptionConfig.DEFAULT_MAX_ENCRYPTED_TOKEN_SIZE + 1, 64 * 1024, 0, -1})
    @DisplayName("Should refuse a max encrypted token size above 32 KiB or not positive")
    void shouldRefuseMaxSizeOutOfBounds(int maxEncryptedTokenSize) {
        KeyPair kp = JweTestTokenFactory.generateRsaKeyPair();
        var builder = JweDecryptionConfig.builder()
                .defaultDecryptionKey(kp.getPrivate())
                .maxEncryptedTokenSize(maxEncryptedTokenSize);

        var exception = assertThrows(IllegalArgumentException.class, builder::build);

        assertTrue(exception.getMessage().contains(String.valueOf(maxEncryptedTokenSize)),
                "The refusal must name the rejected value: " + exception.getMessage());
    }

    @Test
    @DisplayName("toString should not expose private key material")
    void toStringShouldNotExposeKeyMaterial() {
        KeyPair kp = JweTestTokenFactory.generateRsaKeyPair();
        var config = JweDecryptionConfig.builder()
                .defaultDecryptionKey(kp.getPrivate())
                .build();

        String str = config.toString();
        // Should not contain the actual key class representation (e.g., SunRsaSign RSA private key)
        assertFalse(str.contains("SunRsaSign"), "toString should not contain key implementation details");
        assertFalse(str.contains("private exponent"), "toString should not contain private key exponent");
        // The excluded fields should not appear at all
        assertFalse(str.contains("decryptionKeys="), "toString should not contain decryptionKeys field");
        assertFalse(str.contains("defaultDecryptionKey="), "toString should not contain defaultDecryptionKey field");
    }

    @Test
    @DisplayName("Should not change a built configuration when the builder is used again")
    void shouldBeIndependentOfTheBuilder() {
        KeyPair kp = JweTestTokenFactory.generateRsaKeyPair();
        var builder = JweDecryptionConfig.builder().decryptionKey("key-1", kp.getPrivate());
        var config = builder.build();

        builder.decryptionKey("key-2", kp.getPrivate());

        assertAll(
                () -> assertEquals(Set.of("key-1"), config.getDecryptionKeys().keySet()),
                () -> assertTrue(config.resolveKey("key-2").isEmpty()));
    }

    @ParameterizedTest(name = "RSA {0} bits, kid {1}")
    @CsvSource({"1024, weak-key, 'weak-key'", "1024, , default"})
    @DisplayName("Should refuse an RSA key below the minimum")
    void shouldRefuseWeakRsaKey(int bits, String kid, String expectedName) throws Exception {
        PrivateKey weak = rsaKey(bits);
        var builder = builderWith(kid, weak);

        var refusal = assertThrows(IllegalArgumentException.class, builder::build);

        assertAll(
                () -> assertTrue(refusal.getMessage().contains(expectedName), refusal.getMessage()),
                () -> assertTrue(refusal.getMessage().contains("2048"), refusal.getMessage()));
    }

    @Test
    @DisplayName("Should build with an RSA key at the minimum and with a key that exposes no size")
    void shouldAcceptKeyAtTheMinimum() throws Exception {
        PrivateKey atMinimum = rsaKey(2048);
        PrivateKey withoutSize = opaqueRsaKey();

        assertAll(
                () -> assertDoesNotThrow(() -> builderWith("strong-key", atMinimum).build()),
                () -> assertDoesNotThrow(() -> builderWith("token-key", withoutSize).build()));
    }

    @ParameterizedTest
    @ValueSource(strings = {"secp256r1", "secp384r1", "secp521r1"})
    @DisplayName("Should build with an EC key on a supported curve")
    void shouldAcceptSupportedCurve(String curve) {
        PrivateKey key = JweTestTokenFactory.generateEcKeyPair(curve).getPrivate();

        assertDoesNotThrow(() -> builderWith("ec-key", key).build());
    }

    @Test
    @DisplayName("Should refuse an EC key on another curve")
    void shouldRefuseUnsupportedCurve() {
        var builder = builderWith("ec-key", secp256k1Key());

        var refusal = assertThrows(IllegalArgumentException.class, builder::build);

        assertAll(
                () -> assertTrue(refusal.getMessage().contains("'ec-key'"), refusal.getMessage()),
                () -> assertTrue(refusal.getMessage().contains("P-256, P-384 or P-521"), refusal.getMessage()));
    }

    private static JweDecryptionConfig.JweDecryptionConfigBuilder builderWith(String kid, PrivateKey key) {
        var builder = JweDecryptionConfig.builder();
        return kid == null ? builder.defaultDecryptionKey(key) : builder.decryptionKey(kid, key);
    }

    private static PrivateKey rsaKey(int bits) throws Exception {
        var generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(bits);
        return generator.generateKeyPair().getPrivate();
    }

    /** As a key of a hardware token: the JDK learns its algorithm only. */
    private static PrivateKey opaqueRsaKey() {
        return new PrivateKey() {
            @Override
            public String getAlgorithm() {
                return "RSA";
            }

            @Override
            public String getFormat() {
                return null;
            }

            @Override
            public byte[] getEncoded() {
                return null;
            }
        };
    }

    /** The JDK has no secp256k1 any more, so the key states the parameters of SEC 2 section 2.4.1 itself. */
    private static ECPrivateKey secp256k1Key() {
        var field = new ECFieldFp(new BigInteger("FFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFEFFFFFC2F", 16));
        var generator = new ECPoint(
                new BigInteger("79BE667EF9DCBBAC55A06295CE870B07029BFCDB2DCE28D959F2815B16F81798", 16),
                new BigInteger("483ADA7726A3C4655DA4FBFC0E1108A8FD17B448A68554199C47D08FFB10D4B8", 16));
        var order = new BigInteger("FFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFEBAAEDCE6AF48A03BBFD25E8CD0364141", 16);
        var params = new ECParameterSpec(new EllipticCurve(field, BigInteger.ZERO, BigInteger.valueOf(7)),
                generator, order, 1);
        return new ECPrivateKey() {
            @Override
            public BigInteger getS() {
                return BigInteger.TEN;
            }

            @Override
            public ECParameterSpec getParams() {
                return params;
            }

            @Override
            public String getAlgorithm() {
                return "EC";
            }

            @Override
            public String getFormat() {
                return null;
            }

            @Override
            public byte[] getEncoded() {
                return null;
            }
        };
    }
}
