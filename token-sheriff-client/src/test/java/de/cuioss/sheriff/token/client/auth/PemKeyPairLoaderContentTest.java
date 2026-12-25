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

import de.cuioss.sheriff.token.client.auth.KeyPairPolicy.KeyType;
import de.cuioss.sheriff.token.client.auth.PemKeyPairRefusedException.Reason;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.Serial;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.security.GeneralSecurityException;
import java.security.InvalidKeyException;
import java.security.Key;
import java.security.KeyFactorySpi;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.Provider;
import java.security.PublicKey;
import java.security.Security;
import java.security.spec.InvalidKeySpecException;
import java.security.spec.KeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Arrays;
import java.util.Base64;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

import static de.cuioss.sheriff.token.client.auth.PemKeyPairLoaderTest.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Tests {@link PemKeyPairLoader#loadContent(byte[], KeyPairPolicy)} and the typed refusals of
 * {@link PemKeyPairRefusedException}: every {@link Reason} on the content path and, where the file path
 * reaches it, on the file path with the same reason and the same fixed text.
 */
@DisplayName("PemKeyPairLoader byte content and typed refusals")
class PemKeyPairLoaderContentTest {

    private static KeyPair rsa2048;
    private static KeyPair ecP256;
    private static KeyPair otherEcP256;
    private static KeyPair ecP384;
    private static KeyPair ed25519;
    private static KeyPair x25519;

    @TempDir
    Path tempDir;

    @BeforeAll
    static void generateKeyPairs() throws GeneralSecurityException {
        rsa2048 = rsaKeyPair(2048);
        ecP256 = ecKeyPair("secp256r1");
        otherEcP256 = ecKeyPair("secp256r1");
        ecP384 = ecKeyPair("secp384r1");
        ed25519 = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        x25519 = KeyPairGenerator.getInstance("X25519").generateKeyPair();
    }

    /**
     * Asserts the refusal carries the expected reason, the fixed text of that reason, no cause and no
     * key material from the given key pair.
     */
    private static void assertRefusal(Reason expected, PemKeyPairRefusedException thrown, KeyPair keyMaterial) {
        String publicBase64 = Base64.getEncoder().encodeToString(keyMaterial.getPublic().getEncoded());
        String privateBase64 = Base64.getEncoder().encodeToString(keyMaterial.getPrivate().getEncoded());
        assertAll(expected.name(),
                () -> assertEquals(expected, thrown.reason(), "the refusal must name the reason"),
                () -> assertEquals(expected.message(), thrown.getMessage(),
                        "the message must be the fixed text of the reason"),
                () -> assertNull(thrown.getCause(), "the refusal must not attach a cause"),
                () -> assertFalse(thrown.getMessage().contains(publicBase64.substring(0, 24)),
                        "the message must not contain public key material"),
                () -> assertFalse(thrown.getMessage().contains(privateBase64.substring(0, 24)),
                        "the message must not contain private key material"));
    }

    @Nested
    @DisplayName("Accepted content")
    class Accepted {

        /**
         * One case per {@link KeyType}: the exhaustive switch fails compilation when a key type is added
         * without a fixture, so no admitted type can drop out of the loading tests unnoticed.
         */
        static Stream<Arguments> keyPairs() {
            return Stream.of(KeyType.values()).map(keyType -> switch (keyType) {
                case RSA -> Arguments.of(keyType, rsa2048);
                case EC_P256 -> Arguments.of(keyType, ecP256);
                case ED25519 -> Arguments.of(keyType, ed25519);
            });
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("keyPairs")
        @DisplayName("Should load each supported key type from byte content")
        void shouldLoadEachKeyTypeFromContent(KeyType keyType, KeyPair source) {
            byte[] content = pemFile(source, LF).getBytes(StandardCharsets.US_ASCII);

            KeyPair loaded = PemKeyPairLoader.loadContent(content, KeyPairPolicy.defaults());

            assertAll(keyType.name(),
                    () -> assertArrayEquals(source.getPublic().getEncoded(), loaded.getPublic().getEncoded(),
                            "the loaded public key must equal the source public key"),
                    () -> assertArrayEquals(source.getPrivate().getEncoded(), loaded.getPrivate().getEncoded(),
                            "the loaded private key must equal the source private key"));
        }

        @Test
        @DisplayName("Should leave the content array unmodified")
        void shouldLeaveContentUnmodified() {
            byte[] content = pemFile(ecP256, LF).getBytes(StandardCharsets.US_ASCII);
            byte[] copy = content.clone();

            PemKeyPairLoader.loadContent(content, KeyPairPolicy.defaults());

            assertArrayEquals(copy, content, "loadContent must not modify the caller's array");
        }

        @Test
        @DisplayName("Should reject null arguments with NullPointerException")
        void shouldRejectNullArguments() {
            byte[] content = pemFile(ecP256, LF).getBytes(StandardCharsets.US_ASCII);
            KeyPairPolicy defaults = KeyPairPolicy.defaults();

            assertAll("null arguments",
                    () -> assertThrows(NullPointerException.class,
                            () -> PemKeyPairLoader.loadContent(null, defaults), "null content"),
                    () -> assertThrows(NullPointerException.class,
                            () -> PemKeyPairLoader.loadContent(content, null), "null policy"));
        }
    }

    @Nested
    @DisplayName("Refused content")
    class Refused {

        static Stream<Arguments> refusals() {
            KeyPairPolicy defaults = KeyPairPolicy.defaults();
            KeyPairPolicy rsa3072 = new KeyPairPolicy(EnumSet.allOf(KeyType.class), 3072);
            String ecFile = pemFile(ecP256, LF);
            String ecPrivate = pem(PRIVATE_KEY, ecP256.getPrivate().getEncoded(), LF);
            String ecPublic = pem(PUBLIC_KEY, ecP256.getPublic().getEncoded(), LF);
            String notAKey = pem(PUBLIC_KEY, new byte[]{0x30, 0x03, 0x02, 0x01, 0x00}, LF);
            return Stream.of(
                    Arguments.of(Reason.NOT_ASCII, ecFile.replaceFirst(LF, "\t" + LF), defaults),
                    Arguments.of(Reason.TEXT_OUTSIDE_BLOCK, "comment" + LF + ecFile, defaults),
                    Arguments.of(Reason.UNKNOWN_LABEL,
                            pem("CERTIFICATE", ecP256.getPublic().getEncoded(), LF) + ecFile, defaults),
                    Arguments.of(Reason.UNSUPPORTED_PRIVATE_KEY_ENCODING,
                            pem("EC PRIVATE KEY", ecP256.getPrivate().getEncoded(), LF) + ecPublic, defaults),
                    Arguments.of(Reason.REPEATED_BLOCK, ecFile + ecPublic, defaults),
                    Arguments.of(Reason.LABEL_MISMATCH,
                            "-----BEGIN PUBLIC KEY-----" + LF + "AAAA" + LF + "-----END PRIVATE KEY-----" + LF,
                            defaults),
                    Arguments.of(Reason.BOUNDARY_INSIDE_BLOCK,
                            "-----BEGIN PUBLIC KEY-----" + LF + "-----BEGIN PRIVATE KEY-----" + LF, defaults),
                    Arguments.of(Reason.UNTERMINATED_BLOCK, ecPrivate + "-----BEGIN PUBLIC KEY-----" + LF + "AAAA",
                            defaults),
                    Arguments.of(Reason.INVALID_BASE64,
                            "-----BEGIN PUBLIC KEY-----" + LF + "!!!!" + LF + "-----END PUBLIC KEY-----" + LF,
                            defaults),
                    Arguments.of(Reason.MISSING_BLOCK, ecPublic, defaults),
                    Arguments.of(Reason.PUBLIC_KEY_NOT_DECODABLE, ecPrivate + notAKey, defaults),
                    Arguments.of(Reason.KEY_TYPE_NOT_ALLOWED,
                            ecPrivate + pem(PUBLIC_KEY, x25519.getPublic().getEncoded(), LF), defaults),
                    Arguments.of(Reason.RSA_MODULUS_TOO_SHORT, pemFile(rsa2048, LF), rsa3072),
                    Arguments.of(Reason.EC_KEY_NOT_P256, pemFile(ecP384, LF), defaults),
                    Arguments.of(Reason.KEY_PAIR_MISMATCH,
                            ecPrivate + pem(PUBLIC_KEY, otherEcP256.getPublic().getEncoded(), LF), defaults));
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("refusals")
        @DisplayName("Should refuse byte content with the typed reason and its fixed text")
        void shouldRefuseContent(Reason reason, String content, KeyPairPolicy policy) {
            byte[] bytes = content.getBytes(StandardCharsets.UTF_8);

            var thrown = assertThrows(PemKeyPairRefusedException.class,
                    () -> PemKeyPairLoader.loadContent(bytes, policy));

            assertRefusal(reason, thrown, ecP256);
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("refusals")
        @DisplayName("Should refuse the same content from a file with the same reason")
        void shouldRefuseFileWithSameReason(Reason reason, String content, KeyPairPolicy policy) throws Exception {
            Path file = write(tempDir, content.getBytes(StandardCharsets.UTF_8));

            var thrown = assertThrows(PemKeyPairRefusedException.class, () -> PemKeyPairLoader.load(file, policy));

            assertRefusal(reason, thrown, ecP256);
        }

        @Test
        @DisplayName("Should not report a P-384 EC key as EC_P256 when the policy refuses EC")
        void shouldNotMislabelOtherCurveAsP256() {
            KeyPairPolicy rsaOnly = new KeyPairPolicy(EnumSet.of(KeyType.RSA), 2048);
            byte[] p384 = pemFile(ecP384, LF).getBytes(StandardCharsets.US_ASCII);
            byte[] p256 = pemFile(ecP256, LF).getBytes(StandardCharsets.US_ASCII);

            var other = assertThrows(PemKeyPairRefusedException.class,
                    () -> PemKeyPairLoader.loadContent(p384, rsaOnly));
            var supported = assertThrows(PemKeyPairRefusedException.class,
                    () -> PemKeyPairLoader.loadContent(p256, rsaOnly));

            assertAll(
                    () -> assertEquals(Reason.KEY_TYPE_NOT_ALLOWED, other.reason()),
                    () -> assertTrue(other.detectedKeyType().isEmpty(),
                            "an EC key on another curve must report no detected key type"),
                    () -> assertEquals(Reason.KEY_TYPE_NOT_ALLOWED, supported.reason()),
                    () -> assertEquals(Optional.of(KeyType.EC_P256), supported.detectedKeyType(),
                            "a P-256 key under the same policy keeps reporting EC_P256"));
        }

        @Test
        @DisplayName("Should cover every content reason and keep each reason's text equal to the loader text")
        void shouldCoverEveryContentReason() {
            Set<Reason> covered = EnumSet.noneOf(Reason.class);
            refusals().forEach(arguments -> covered.add((Reason) arguments.get()[0]));
            covered.add(Reason.TOO_LARGE);

            Set<Reason> fileOnly = EnumSet.of(Reason.NOT_A_REGULAR_FILE, Reason.UNREADABLE);
            assertEquals(EnumSet.complementOf(EnumSet.copyOf(fileOnly)), covered,
                    "every reason except the file-only ones must be reachable from byte content");
        }

        @ParameterizedTest
        @EnumSource(Reason.class)
        @DisplayName("Should keep each reason's message equal to the loader's fixed text")
        void shouldKeepLoaderTexts(Reason reason) {
            Map<Reason, String> loaderTexts = new EnumMap<>(Map.ofEntries(
                    Map.entry(Reason.NOT_A_REGULAR_FILE, PemKeyPairLoader.NOT_A_REGULAR_FILE),
                    Map.entry(Reason.UNREADABLE, PemKeyPairLoader.UNREADABLE),
                    Map.entry(Reason.TOO_LARGE, PemKeyPairLoader.TOO_LARGE),
                    Map.entry(Reason.NOT_ASCII, PemKeyPairLoader.NOT_ASCII),
                    Map.entry(Reason.TEXT_OUTSIDE_BLOCK, PemKeyPairLoader.TEXT_OUTSIDE_BLOCK),
                    Map.entry(Reason.UNKNOWN_LABEL, PemKeyPairLoader.UNKNOWN_LABEL),
                    Map.entry(Reason.UNSUPPORTED_PRIVATE_KEY_ENCODING,
                            PemKeyPairLoader.UNSUPPORTED_PRIVATE_KEY_ENCODING),
                    Map.entry(Reason.REPEATED_BLOCK, PemKeyPairLoader.REPEATED_BLOCK),
                    Map.entry(Reason.LABEL_MISMATCH, PemKeyPairLoader.LABEL_MISMATCH),
                    Map.entry(Reason.BOUNDARY_INSIDE_BLOCK, PemKeyPairLoader.BOUNDARY_INSIDE_BLOCK),
                    Map.entry(Reason.UNTERMINATED_BLOCK, PemKeyPairLoader.UNTERMINATED_BLOCK),
                    Map.entry(Reason.INVALID_BASE64, PemKeyPairLoader.INVALID_BASE64),
                    Map.entry(Reason.MISSING_BLOCK, PemKeyPairLoader.MISSING_BLOCK),
                    Map.entry(Reason.KEY_TYPE_NOT_ALLOWED, PemKeyPairLoader.KEY_TYPE_NOT_ALLOWED),
                    Map.entry(Reason.PUBLIC_KEY_NOT_DECODABLE, PemKeyPairLoader.PUBLIC_KEY_NOT_DECODABLE),
                    Map.entry(Reason.RSA_MODULUS_TOO_SHORT, PemKeyPairLoader.RSA_MODULUS_TOO_SHORT),
                    Map.entry(Reason.EC_KEY_NOT_P256, PemKeyPairLoader.EC_KEY_NOT_P256),
                    Map.entry(Reason.KEY_PAIR_MISMATCH, PemKeyPairLoader.KEY_PAIR_MISMATCH)));

            assertEquals(loaderTexts.get(reason), reason.message(),
                    "the reason must carry the unchanged loader text");
        }

        @Test
        @DisplayName("Should remain catchable as IllegalArgumentException")
        void shouldRemainIllegalArgumentException() {
            byte[] content = "garbage".getBytes(StandardCharsets.US_ASCII);
            KeyPairPolicy defaults = KeyPairPolicy.defaults();

            var thrown = assertThrows(IllegalArgumentException.class,
                    () -> PemKeyPairLoader.loadContent(content, defaults));

            assertInstanceOf(PemKeyPairRefusedException.class, thrown,
                    "an existing IllegalArgumentException handler must still catch the refusal");
        }
    }

    @Nested
    @DisplayName("Size bound")
    class SizeBound {

        /**
         * A valid EC P-256 key file padded with trailing empty lines to exactly the given size.
         */
        private byte[] paddedTo(int size) {
            byte[] pemBytes = pemFile(ecP256, LF).getBytes(StandardCharsets.US_ASCII);
            byte[] padded = Arrays.copyOf(pemBytes, size);
            Arrays.fill(padded, pemBytes.length, size, (byte) '\n');
            return padded;
        }

        @Test
        @DisplayName("Should not refuse content of exactly MAX_FILE_BYTES for its size")
        void shouldAcceptContentAtBound() throws Exception {
            byte[] atBound = paddedTo(PemKeyPairLoader.MAX_FILE_BYTES);
            Path file = write(tempDir, atBound);
            KeyPairPolicy defaults = KeyPairPolicy.defaults();

            assertAll("16 KiB bound",
                    () -> assertDoesNotThrow(() -> PemKeyPairLoader.loadContent(atBound, defaults),
                            "content of exactly 16384 bytes must load"),
                    () -> assertDoesNotThrow(() -> PemKeyPairLoader.load(file, defaults),
                            "a file of exactly 16384 bytes must load"));
        }

        @Test
        @DisplayName("Should refuse content one byte beyond MAX_FILE_BYTES with TOO_LARGE on both paths")
        void shouldRefuseContentBeyondBound() throws Exception {
            byte[] beyond = paddedTo(PemKeyPairLoader.MAX_FILE_BYTES + 1);
            Path file = write(tempDir, beyond);
            KeyPairPolicy defaults = KeyPairPolicy.defaults();

            var fromContent = assertThrows(PemKeyPairRefusedException.class,
                    () -> PemKeyPairLoader.loadContent(beyond, defaults));
            var fromFile = assertThrows(PemKeyPairRefusedException.class,
                    () -> PemKeyPairLoader.load(file, defaults));

            assertRefusal(Reason.TOO_LARGE, fromContent, ecP256);
            assertRefusal(Reason.TOO_LARGE, fromFile, ecP256);
        }
    }

    @Nested
    @DisplayName("File-only refusals")
    class FileOnly {

        @Test
        @DisplayName("Should refuse a missing file and a directory with NOT_A_REGULAR_FILE")
        void shouldRefuseNonRegularFile() {
            Path missing = tempDir.resolve("missing.pem");
            KeyPairPolicy defaults = KeyPairPolicy.defaults();

            var forMissing = assertThrows(PemKeyPairRefusedException.class,
                    () -> PemKeyPairLoader.load(missing, defaults));
            var forDirectory = assertThrows(PemKeyPairRefusedException.class,
                    () -> PemKeyPairLoader.load(tempDir, defaults));

            assertRefusal(Reason.NOT_A_REGULAR_FILE, forMissing, ecP256);
            assertRefusal(Reason.NOT_A_REGULAR_FILE, forDirectory, ecP256);
        }

        @Test
        @DisplayName("Should refuse a file without read permission with UNREADABLE")
        void shouldRefuseUnreadableFile() throws Exception {
            Path file = write(tempDir, pemFile(ecP256, LF));
            assumeTrue(Files.getFileStore(file).supportsFileAttributeView("posix"),
                    "requires POSIX file permissions");
            Files.setPosixFilePermissions(file, Set.<PosixFilePermission>of());
            assumeFalse(Files.isReadable(file), "the process can still read the file, e.g. as root");
            KeyPairPolicy defaults = KeyPairPolicy.defaults();

            var thrown = assertThrows(PemKeyPairRefusedException.class,
                    () -> PemKeyPairLoader.load(file, defaults));

            assertRefusal(Reason.UNREADABLE, thrown, ecP256);
        }
    }

    @Nested
    @DisplayName("Detected key type")
    class DetectedKeyType {

        @Test
        @DisplayName("Should name ED25519 for an Ed25519 key under an RSA and EC only policy")
        void shouldDetectEd25519UnderRsaEcPolicy() {
            byte[] content = pemFile(ed25519, LF).getBytes(StandardCharsets.US_ASCII);
            KeyPairPolicy rsaAndEc = new KeyPairPolicy(EnumSet.of(KeyType.RSA, KeyType.EC_P256),
                    KeyPairPolicy.MINIMUM_RSA_MODULUS_BITS);

            var thrown = assertThrows(PemKeyPairRefusedException.class,
                    () -> PemKeyPairLoader.loadContent(content, rsaAndEc));

            assertAll("detected key type",
                    () -> assertRefusal(Reason.KEY_TYPE_NOT_ALLOWED, thrown, ed25519),
                    () -> assertEquals(KeyType.ED25519, thrown.detectedKeyType().orElseThrow(),
                            "the refusal must name the key type the public key decoded as"));
        }

        @Test
        @DisplayName("Should not report a corrupt public block as a key type the policy forbids")
        void shouldDetectNothingForUndecodableKey() {
            String content = pem(PRIVATE_KEY, ecP256.getPrivate().getEncoded(), LF)
                    + pem(PUBLIC_KEY, new byte[]{0x30, 0x03, 0x02, 0x01, 0x00}, LF);
            byte[] bytes = content.getBytes(StandardCharsets.US_ASCII);
            KeyPairPolicy defaults = KeyPairPolicy.defaults();

            var thrown = assertThrows(PemKeyPairRefusedException.class,
                    () -> PemKeyPairLoader.loadContent(bytes, defaults));

            assertAll("no detected key type",
                    () -> assertEquals(Reason.PUBLIC_KEY_NOT_DECODABLE, thrown.reason(), "reason"),
                    () -> assertTrue(thrown.detectedKeyType().isEmpty(),
                            "a public block that decodes as no key names no key type"));
        }

        @Test
        @DisplayName("Should not call a key corrupt that a registered key factory can read")
        void shouldAskEveryRegisteredKeyFactory() {
            byte[] content = (pem(PRIVATE_KEY, ecP256.getPrivate().getEncoded(), LF)
                    + pem(PUBLIC_KEY, "a key of another provider".getBytes(StandardCharsets.US_ASCII), LF))
                    .getBytes(StandardCharsets.US_ASCII);
            KeyPairPolicy defaults = KeyPairPolicy.defaults();
            Provider provider = new ProviderOfAnotherKeyType();

            var unknown = assertThrows(PemKeyPairRefusedException.class,
                    () -> PemKeyPairLoader.loadContent(content, defaults));
            Security.addProvider(provider);
            try {
                var known = assertThrows(PemKeyPairRefusedException.class,
                        () -> PemKeyPairLoader.loadContent(content, defaults));

                assertAll("the same block without and with a factory that reads it",
                        () -> assertEquals(Reason.PUBLIC_KEY_NOT_DECODABLE, unknown.reason()),
                        () -> assertEquals(Reason.KEY_TYPE_NOT_ALLOWED, known.reason()),
                        () -> assertTrue(known.detectedKeyType().isEmpty(), "it is no key type of this library"));
            } finally {
                Security.removeProvider(provider.getName());
            }
        }

        @Test
        @DisplayName("Should name no key type for refusals other than KEY_TYPE_NOT_ALLOWED")
        void shouldDetectNothingForOtherReasons() {
            byte[] content = pem(PUBLIC_KEY, ecP256.getPublic().getEncoded(), LF)
                    .getBytes(StandardCharsets.US_ASCII);
            KeyPairPolicy defaults = KeyPairPolicy.defaults();

            var thrown = assertThrows(PemKeyPairRefusedException.class,
                    () -> PemKeyPairLoader.loadContent(content, defaults));

            assertAll("missing block",
                    () -> assertEquals(Reason.MISSING_BLOCK, thrown.reason(), "reason"),
                    () -> assertTrue(thrown.detectedKeyType().isEmpty(), "no key type for MISSING_BLOCK"));
        }
    }

    /** Registers one key factory, which takes the bytes of the test for a public key. */
    private static final class ProviderOfAnotherKeyType extends Provider {

        @Serial
        private static final long serialVersionUID = 1L;

        ProviderOfAnotherKeyType() {
            super("TokenSheriffTest", "1.0", "a key type the JDK does not know");
            putService(new Service(this, "KeyFactory", "TokenSheriffTestKey", "none", null, null) {
                @Override
                public Object newInstance(Object constructorParameter) {
                    return new KeyFactoryOfAnotherKeyType();
                }
            });
        }
    }

    private static final class KeyFactoryOfAnotherKeyType extends KeyFactorySpi {

        @Override
        protected PublicKey engineGeneratePublic(KeySpec keySpec) throws InvalidKeySpecException {
            if (keySpec instanceof X509EncodedKeySpec spec && new String(spec.getEncoded(), StandardCharsets.US_ASCII)
                    .startsWith("a key of another provider")) {
                return ed25519.getPublic();
            }
            throw new InvalidKeySpecException("not a key of this type");
        }

        @Override
        protected PrivateKey engineGeneratePrivate(KeySpec keySpec) throws InvalidKeySpecException {
            throw new InvalidKeySpecException("not used");
        }

        @Override
        protected <T extends KeySpec> T engineGetKeySpec(Key key, Class<T> keySpec) throws InvalidKeySpecException {
            throw new InvalidKeySpecException("not used");
        }

        @Override
        protected Key engineTranslateKey(Key key) throws InvalidKeyException {
            throw new InvalidKeyException("not used");
        }
    }
}
