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

import de.cuioss.sheriff.token.commons.events.SecurityEventCounter;
import de.cuioss.sheriff.token.commons.events.SecurityEventCounter.EventType;
import de.cuioss.sheriff.token.commons.transport.ParserConfig;
import de.cuioss.sheriff.token.validation.exception.TokenValidationException;
import de.cuioss.sheriff.token.validation.json.JwtHeader;
import de.cuioss.sheriff.token.validation.test.InMemoryKeyMaterialHandler;
import de.cuioss.sheriff.token.validation.test.JweTestTokenFactory;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.interfaces.ECPublicKey;
import java.util.Arrays;
import java.util.Base64;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * {@link JweDecryptor} tests of the tokens it must refuse with a typed error: an ephemeral key that does not fit
 * its curve, a second spelling of a valid token, and compressed content beyond the limit or not raw DEFLATE.
 */
@EnableTestLogger
@DisplayName("JweDecryptor: refused tokens")
class JweDecryptorRefusalTest {

    private static final KeyPair RSA_KEY_PAIR = JweTestTokenFactory.generateRsaKeyPair();
    private static final String ISSUER = "https://test-issuer.example.com";
    private static final int DECOMPRESSED_LIMIT = 256 * 1024;

    private final JweDecryptor decryptor = new JweDecryptor();
    private final SecurityEventCounter counter = new SecurityEventCounter();
    private final JweDecryptionConfig config = JweDecryptionConfig.builder()
            .defaultDecryptionKey(RSA_KEY_PAIR.getPrivate())
            .compressionEnabled(true)
            .build();

    @ParameterizedTest(name = "over-long {0}")
    @ValueSource(strings = {"x", "y"})
    @DisplayName("Should refuse an epk whose coordinate is longer than the field")
    void shouldRefuseOverLongEpkCoordinate(String coordinate) {
        KeyPair recipient = JweTestTokenFactory.generateEcKeyPair("secp256r1");
        String[] parts = JweTestTokenFactory.createEcdhEsJweWrappedAccessToken(
                InMemoryKeyMaterialHandler.getDefaultPrivateKey(),
                JweTestTokenFactory.generateEcKeyPair("secp256r1"),
                (ECPublicKey) recipient.getPublic(), "A128GCM", ISSUER).split("\\.");
        byte[] overLong = new byte[33];
        overLong[0] = 1;
        String header = new String(Base64.getUrlDecoder().decode(parts[0]), StandardCharsets.UTF_8)
                .replaceFirst("\"" + coordinate + "\":\\s*\"[^\"]*\"", "\"" + coordinate + "\":\"" + encode(overLong) + "\"");
        parts[0] = encode(header.getBytes(StandardCharsets.UTF_8));
        JweDecryptionConfig ecConfig = JweDecryptionConfig.builder()
                .defaultDecryptionKey(recipient.getPrivate()).build();

        var refusal = refusalOf(parts, ecConfig);

        assertTrue(refusal.getMessage().contains("EC coordinate '%s'".formatted(coordinate)), refusal.getMessage());
    }

    @Nested
    @DisplayName("One token, one spelling")
    class OneSpelling {

        @ParameterizedTest(name = "{0}: part {1}")
        @CsvSource({"A256GCM, 1", "A256GCM, 3", "A256GCM, 4", "A128CBC-HS256, 2", "A128CBC-HS256, 4"})
        @DisplayName("Should refuse padding in a part")
        void shouldRefusePaddedPart(String enc, int part) {
            String[] parts = jweWithPaddablePart(enc, part);
            assertDoesNotThrow(() -> decryptor.decrypt(parts, header(parts[0]), config, counter),
                    "the unpadded twin must be accepted");
            String[] padded = parts.clone();
            padded[part] = parts[part] + "=".repeat(4 - parts[part].length() % 4);

            var refusal = refusalOf(padded, config);

            assertInstanceOf(IllegalArgumentException.class, refusal.getCause());
            assertTrue(refusal.getCause().getMessage().contains("padding"), refusal.getCause().getMessage());
        }

        @Test
        @DisplayName("Should refuse a GCM tag of 12 bytes whose other 4 bytes were moved to the ciphertext")
        void shouldRefuseShortGcmTag() {
            String[] parts = jwe("token content", "A256GCM");
            byte[] tag = Base64.getUrlDecoder().decode(parts[4]);
            assertEquals(16, tag.length);
            byte[] ciphertext = Base64.getUrlDecoder().decode(parts[3]);
            byte[] longer = Arrays.copyOf(ciphertext, ciphertext.length + 4);
            System.arraycopy(tag, 0, longer, ciphertext.length, 4);
            parts[3] = encode(longer);
            parts[4] = encode(Arrays.copyOfRange(tag, 4, 16));

            var refusal = refusalOf(parts, config);

            assertTrue(refusal.getMessage().contains("authentication tag"), refusal.getMessage());
        }

        /** A token whose given part has a length that Base64 would pad. */
        private String[] jweWithPaddablePart(String enc, int part) {
            StringBuilder content = new StringBuilder("token content");
            String[] parts = jwe(content.toString(), enc);
            while (parts[part].length() % 4 == 0) {
                content.append('x');
                parts = jwe(content.toString(), enc);
            }
            return parts;
        }
    }

    @Nested
    @DisplayName("Compressed content")
    class CompressedContent {

        @Test
        @DisplayName("Should decrypt content of exactly the limit")
        void shouldAcceptContentAtTheLimit() {
            String[] parts = compressed(rawDeflate(content(DECOMPRESSED_LIMIT)));

            String plaintext = decryptor.decrypt(parts, header(parts[0]), config, counter);

            assertEquals(DECOMPRESSED_LIMIT, plaintext.length());
        }

        @Test
        @DisplayName("Should refuse content one byte beyond the limit")
        void shouldRefuseContentBeyondTheLimit() {
            var refusal = refusalOf(compressed(rawDeflate(content(DECOMPRESSED_LIMIT + 1))), config);

            assertEquals("Decompressed JWE payload exceeds maximum size limit", refusal.getMessage());
        }

        @Test
        @DisplayName("Should refuse a stream with a zlib wrapper")
        void shouldRefuseZlibWrappedStream() {
            var refusal = refusalOf(compressed(deflate(content(512), false)), config);

            assertTrue(refusal.getMessage().contains("Failed to decompress JWE payload"), refusal.getMessage());
        }

        @Test
        @DisplayName("Should refuse a stream that is cut off")
        void shouldRefuseCutOffStream() {
            byte[] complete = rawDeflate(content(512));

            var refusal = refusalOf(compressed(Arrays.copyOf(complete, complete.length - 2)), config);

            assertEquals("Failed to decompress JWE payload: not valid raw DEFLATE (RFC 1951)", refusal.getMessage());
        }

        private String[] compressed(byte[] stream) {
            return JweTestTokenFactory.createJweFromCompressedContent(stream, RSA_KEY_PAIR.getPublic(),
                    "RSA-OAEP-256", "A256GCM").split("\\.");
        }

        private static byte[] content(int length) {
            byte[] content = new byte[length];
            Arrays.fill(content, (byte) 'A');
            return content;
        }

        private static byte[] rawDeflate(byte[] content) {
            return deflate(content, true);
        }

        private static byte[] deflate(byte[] content, boolean withoutWrapper) {
            Deflater deflater = new Deflater(Deflater.DEFAULT_COMPRESSION, withoutWrapper);
            var out = new ByteArrayOutputStream();
            try (var stream = new DeflaterOutputStream(out, deflater)) {
                stream.write(content);
            } catch (IOException e) {
                throw new IllegalStateException("Failed to compress", e);
            } finally {
                deflater.end();
            }
            return out.toByteArray();
        }
    }

    private TokenValidationException refusalOf(String[] parts, JweDecryptionConfig decryptionConfig) {
        JwtHeader header = header(parts[0]);
        var refusal = assertThrows(TokenValidationException.class,
                () -> decryptor.decrypt(parts, header, decryptionConfig, counter));
        assertAll(
                () -> assertEquals(EventType.JWE_DECRYPTION_FAILED, refusal.getEventType()),
                () -> assertEquals(1, counter.getCount(EventType.JWE_DECRYPTION_FAILED)));
        return refusal;
    }

    private static String[] jwe(String content, String enc) {
        return JweTestTokenFactory.encryptAsJwe(content, RSA_KEY_PAIR.getPublic(), "RSA-OAEP-256", enc, null)
                .split("\\.");
    }

    private static JwtHeader header(String encodedHeader) {
        byte[] json = Base64.getUrlDecoder().decode(encodedHeader);
        return assertDoesNotThrow(() -> ParserConfig.builder().build().getDslJson()
                .deserialize(JwtHeader.class, json, json.length));
    }

    private static String encode(byte[] octets) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(octets);
    }
}
