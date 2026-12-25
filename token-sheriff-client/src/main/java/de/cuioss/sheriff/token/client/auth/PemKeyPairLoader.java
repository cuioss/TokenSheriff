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
import de.cuioss.sheriff.token.client.dpop.JwkPublicMembers;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.Key;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.Security;
import java.security.Signature;
import java.security.interfaces.ECPublicKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.util.Objects;

/**
 * Loads a key pair from one bounded, strictly parsed PEM file.
 * <p>
 * The file holds exactly one unencrypted PKCS#8 private-key block
 * ({@code -----BEGIN PRIVATE KEY-----}) and one X.509 {@code SubjectPublicKeyInfo} public-key block
 * ({@code -----BEGIN PUBLIC KEY-----}), in either order, separated by nothing but blank lines. LF and
 * CRLF line endings are both accepted. The loader:
 * <ul>
 *   <li>refuses a missing path, a directory or any other non-regular file before reading;</li>
 *   <li>reads at most {@value #MAX_FILE_BYTES} bytes and refuses the file as soon as one byte beyond
 *       that bound is read — it never buffers more;</li>
 *   <li>requires printable US-ASCII content;</li>
 *   <li>refuses text outside a block, unknown or repeated labels, mismatched {@code BEGIN}/{@code END}
 *       labels, boundary lines inside a body, base64 the JDK decoder rejects (characters outside the
 *       base64 alphabet or invalid padding; the decoder is lenient about omitted padding), and the encrypted PKCS#8
 *       ({@code ENCRYPTED PRIVATE KEY}), PKCS#1 ({@code RSA PRIVATE KEY}) and SEC1
 *       ({@code EC PRIVATE KEY}) encodings;</li>
 *   <li>decodes the blocks with the JDK {@link KeyFactory} for the key types the
 *       {@link KeyPairPolicy} admits only, and applies the policy — RSA modulus minimum, EC keys on
 *       curve P-256 with an on-curve point (checked by {@link JwkPublicMembers#of}), Ed25519 only
 *       when admitted;</li>
 *   <li>proves that both halves belong to one key by signing a fixed challenge with the private key
 *       and verifying it with the public key.</li>
 * </ul>
 * <p>
 * The same checks, minus the file handling, apply to PEM content already in memory through
 * {@link #loadContent(byte[], KeyPairPolicy)}; the {@value #MAX_FILE_BYTES}-byte bound and every content
 * refusal are identical on both paths.
 * <p>
 * Every refusal is a {@link PemKeyPairRefusedException} — an {@link IllegalArgumentException} — whose
 * {@link PemKeyPairRefusedException#reason() reason} names the refusal and whose message is a fixed text:
 * it never contains the file path or any file content, and no {@link IOException} or
 * {@link GeneralSecurityException} is attached as its cause. A public key of a type the policy does not
 * admit is refused with {@link PemKeyPairRefusedException.Reason#KEY_TYPE_NOT_ALLOWED} and, when the key
 * decodes as one of the other supported types, names that type in
 * {@link PemKeyPairRefusedException#detectedKeyType()}; the key is only decoded for that, never used. The
 * returned pair is accepted by
 * {@link de.cuioss.sheriff.token.client.dpop.DpopProofGenerator} ({@code RS256}, {@code ES256},
 * {@code EdDSA}) and, for RSA and EC keys, by {@link PrivateKeyJwtAuth}. The class is stateless and
 * safe for concurrent use; it uses the JDK only.
 * <p>
 * Three properties of the file handling are accepted rather than prevented:
 * <ul>
 *   <li>The regular-file check ({@link Files#isRegularFile(Path, java.nio.file.LinkOption...)}) follows
 *       symbolic links, so a symlink to a regular file is followed and loaded. That is what lets a
 *       mounted secret that is a symlink to a regular file load.</li>
 *   <li>The check and the open are two steps. A FIFO swapped in at the path after the check is not
 *       refused: the open blocks until a writer opens the other end, and the read then blocks until the
 *       writer sends data or closes it. The path is expected to be one only the deployment can write.</li>
 *   <li>The key text is held in a {@link String} and the decoded key material in byte arrays. The loader
 *       does not overwrite the byte arrays and cannot overwrite the immutable String; both stay in
 *       memory until the garbage collector reclaims them.</li>
 * </ul>
 *
 * @since 1.0
 * @author Oliver Wolff
 * @see <a href="https://www.rfc-editor.org/rfc/rfc7468">RFC 7468 - Textual Encodings of PKIX, PKCS, and CMS Structures</a>
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class PemKeyPairLoader {

    /** The hard upper bound on the size of a PEM key file, in bytes (16 KiB). */
    public static final int MAX_FILE_BYTES = 16 * 1024;

    /** Refusal text for a missing path, a directory or another non-regular file. */
    static final String NOT_A_REGULAR_FILE = "PEM key file is missing or not a regular file";

    /** Refusal text for a file that could not be read. */
    static final String UNREADABLE = "PEM key file could not be read";

    /** Refusal text for a file larger than {@link #MAX_FILE_BYTES}. */
    static final String TOO_LARGE = "PEM key file exceeds the 16 KiB size bound";

    /** Refusal text for content that is not printable US-ASCII. */
    static final String NOT_ASCII = "PEM key file must contain printable US-ASCII text only";

    /** Refusal text for text outside a PEM block. */
    static final String TEXT_OUTSIDE_BLOCK = "PEM key file contains text outside a PEM block";

    /** Refusal text for a PEM label other than {@code PRIVATE KEY} or {@code PUBLIC KEY}. */
    static final String UNKNOWN_LABEL = "PEM key file contains an unsupported PEM label";

    /** Refusal text for an encrypted PKCS#8, PKCS#1 or SEC1 private-key block. */
    static final String UNSUPPORTED_PRIVATE_KEY_ENCODING =
            "PEM private key must be an unencrypted PKCS#8 PRIVATE KEY block";

    /** Refusal text for a second block carrying an already-seen label. */
    static final String REPEATED_BLOCK = "PEM key file contains a repeated PEM block";

    /** Refusal text for an {@code END} line whose label differs from its {@code BEGIN} line. */
    static final String LABEL_MISMATCH = "PEM key file contains an END line that does not match its BEGIN line";

    /** Refusal text for a boundary line inside a block body. */
    static final String BOUNDARY_INSIDE_BLOCK = "PEM key file contains a boundary line inside a PEM block";

    /** Refusal text for a block without an {@code END} line. */
    static final String UNTERMINATED_BLOCK = "PEM key file contains an unterminated PEM block";

    /**
     * Refusal text for a block body the JDK base64 decoder rejects (a character outside the base64 alphabet
     * or invalid padding), for an empty body, and for a blank line inside a body.
     */
    static final String INVALID_BASE64 = "PEM key block body is not valid base64";

    /** Refusal text for a file lacking the private-key or the public-key block. */
    static final String MISSING_BLOCK = "PEM key file must contain one PRIVATE KEY and one PUBLIC KEY block";

    /** Refusal text for a public key whose type the policy does not admit. */
    static final String KEY_TYPE_NOT_ALLOWED = "PEM public key is not of a key type the policy admits";

    /** Refusal text for a public-key block that decodes as no public key. */
    static final String PUBLIC_KEY_NOT_DECODABLE = "PEM public key block does not decode as a public key";

    /** Refusal text for an RSA key shorter than the policy minimum. */
    static final String RSA_MODULUS_TOO_SHORT = "PEM RSA key is shorter than the policy minimum";

    /** Refusal text for an EC key that is not on curve P-256. */
    static final String EC_KEY_NOT_P256 = "PEM EC key must be a valid point on curve P-256";

    /** Refusal text for halves that do not form one key pair. */
    static final String KEY_PAIR_MISMATCH = "PEM private and public keys do not form one key pair";

    private static final String PRIVATE_KEY_LABEL = "PRIVATE KEY";
    private static final String PUBLIC_KEY_LABEL = "PUBLIC KEY";
    private static final String BOUNDARY_DASHES = "-----";
    private static final String BEGIN_PREFIX = BOUNDARY_DASHES + "BEGIN ";
    private static final String END_PREFIX = BOUNDARY_DASHES + "END ";

    /** The fixed challenge signed and verified to prove that both halves belong to one key. */
    private static final byte[] CONSISTENCY_CHALLENGE =
            "TokenSheriff PEM key-pair consistency probe".getBytes(StandardCharsets.US_ASCII);

    /**
     * Loads a key pair under the {@link KeyPairPolicy#defaults() TokenSheriff defaults}.
     *
     * @param file the PEM file; must not be {@code null}
     * @return the loaded key pair
     * @throws PemKeyPairRefusedException if the file is refused; the message is a fixed text
     */
    public static KeyPair load(Path file) {
        return load(file, KeyPairPolicy.defaults());
    }

    /**
     * Loads a key pair under a caller-supplied policy.
     *
     * @param file   the PEM file; must not be {@code null}
     * @param policy the key types and minimum strength to admit; must not be {@code null}
     * @return the loaded key pair
     * @throws PemKeyPairRefusedException if the file is refused; the message is a fixed text
     */
    public static KeyPair load(Path file, KeyPairPolicy policy) {
        Objects.requireNonNull(file, "file must not be null");
        Objects.requireNonNull(policy, "policy must not be null");
        return loadChecked(readBounded(file), policy);
    }

    /**
     * Loads a key pair from PEM content already in memory, for example a secret handed over by a
     * configuration source rather than a file. Every refusal of {@link #load(Path, KeyPairPolicy)} that
     * concerns the content applies unchanged, including the {@value #MAX_FILE_BYTES}-byte bound.
     *
     * @param content the PEM content; must not be {@code null}; it is not modified
     * @param policy  the key types and minimum strength to admit; must not be {@code null}
     * @return the loaded key pair
     * @throws PemKeyPairRefusedException if the content is refused; the message is a fixed text
     * @since 1.0
     */
    public static KeyPair loadContent(byte[] content, KeyPairPolicy policy) {
        Objects.requireNonNull(content, "content must not be null");
        Objects.requireNonNull(policy, "policy must not be null");
        return loadChecked(content, policy);
    }

    /**
     * The path shared by both entry points once the bytes are in hand: the size bound, the printable
     * US-ASCII check, the PEM parse and the decode.
     */
    private static KeyPair loadChecked(byte[] bytes, KeyPairPolicy policy) {
        if (bytes.length > MAX_FILE_BYTES) {
            throw new PemKeyPairRefusedException(Reason.TOO_LARGE);
        }
        for (byte b : bytes) {
            boolean printable = b >= 0x20 && b <= 0x7E;
            if (!printable && b != '\n' && b != '\r') {
                throw new PemKeyPairRefusedException(Reason.NOT_ASCII);
            }
        }
        PemBlocks blocks = parse(new String(bytes, StandardCharsets.US_ASCII));
        return decode(blocks, policy);
    }

    /**
     * Reads the file through a stream bounded at one byte beyond {@link #MAX_FILE_BYTES}.
     */
    private static byte[] readBounded(Path file) {
        if (!Files.isRegularFile(file)) {
            throw new PemKeyPairRefusedException(Reason.NOT_A_REGULAR_FILE);
        }
        try (InputStream in = Files.newInputStream(file)) {
            return in.readNBytes(MAX_FILE_BYTES + 1);
        } catch (IOException e) {
            throw new PemKeyPairRefusedException(Reason.UNREADABLE);
        }
    }

    /**
     * Splits the content into its private-key and public-key block bodies.
     */
    private static PemBlocks parse(String content) {
        PemParser parser = new PemParser();
        for (String line : content.split("\r?\n", -1)) {
            parser.accept(line);
        }
        return parser.finish();
    }

    /**
     * Decodes both halves with the key factory of the admitted key type the public half belongs to,
     * applies the policy and probes that the halves form one key pair.
     */
    private static KeyPair decode(PemBlocks blocks, KeyPairPolicy policy) {
        for (KeyType keyType : KeyType.values()) {
            if (!policy.allows(keyType)) {
                continue;
            }
            PublicKey publicKey = decodePublic(keyType, blocks.publicKey());
            if (publicKey != null) {
                requirePolicy(keyType, publicKey, policy);
                PrivateKey privateKey = decodePrivate(keyType, blocks.privateKey());
                requireOneKeyPair(keyType, privateKey, publicKey);
                return new KeyPair(publicKey, privateKey);
            }
        }
        KeyType refused = detectRefusedKeyType(blocks.publicKey(), policy);
        if (refused == null && !isPublicKeyOfAnyType(blocks.publicKey())) {
            throw new PemKeyPairRefusedException(Reason.PUBLIC_KEY_NOT_DECODABLE);
        }
        throw new PemKeyPairRefusedException(Reason.KEY_TYPE_NOT_ALLOWED, refused);
    }

    /**
     * Whether the block decodes as a public key of any type a registered security provider has a factory for, so
     * that a key of a type the policy does not admit is told apart from a corrupt one. The decoded key is discarded.
     */
    private static boolean isPublicKeyOfAnyType(byte[] der) {
        return Security.getAlgorithms("KeyFactory").stream()
                .anyMatch(algorithm -> decodePublic(algorithm, der) != null);
    }

    /**
     * Names the key type of a public key the policy refused, by decoding it with the factory of each
     * non-admitted type. The decoded key is discarded: it is neither returned nor used.
     *
     * An EC key is reported as {@link KeyType#EC_P256} only when its domain parameters are those of
     * P-256, so an EC key on another curve (for example P-384) is not mislabelled as a type this
     * library would otherwise support.
     *
     * @return the first non-admitted key type the public block decodes as, or {@code null} if none does
     */
    private static @Nullable KeyType detectRefusedKeyType(byte[] publicKeyDer, KeyPairPolicy policy) {
        for (KeyType keyType : KeyType.values()) {
            if (!policy.allows(keyType) && isOfKeyType(keyType, decodePublic(keyType, publicKeyDer))) {
                return keyType;
            }
        }
        return null;
    }

    private static boolean isOfKeyType(KeyType keyType, @Nullable PublicKey decoded) {
        if (decoded == null) {
            return false;
        }
        return keyType != KeyType.EC_P256 || hasP256Curve(decoded);
    }

    private static boolean hasP256Curve(PublicKey publicKey) {
        if (!(publicKey instanceof ECPublicKey ecKey)) {
            return false;
        }
        try {
            JwkPublicMembers.requireP256Curve(ecKey.getParams());
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static @Nullable PublicKey decodePublic(KeyType keyType, byte[] der) {
        return decodePublic(factoryAlgorithm(keyType), der);
    }

    private static @Nullable PublicKey decodePublic(String factoryAlgorithm, byte[] der) {
        // Null: not a public key of this type; the next one is tried.
        return decoded(() -> KeyFactory.getInstance(factoryAlgorithm).generatePublic(new X509EncodedKeySpec(der)));
    }

    private static PrivateKey decodePrivate(KeyType keyType, byte[] der) {
        PrivateKey privateKey = decoded(() -> KeyFactory.getInstance(factoryAlgorithm(keyType))
                .generatePrivate(new PKCS8EncodedKeySpec(der)));
        if (privateKey == null) {
            throw new PemKeyPairRefusedException(Reason.KEY_PAIR_MISMATCH);
        }
        return privateKey;
    }

    /** @return the key a key factory reads from a block, or {@code null} when it cannot read it */
    private static <K extends Key> @Nullable K decoded(KeyDecoder<K> decoder) {
        try {
            return decoder.decode();
        }
        // A key factory is code of a security provider, and one outside the JDK, Bouncy Castle for example, answers
        // some unreadable blocks with unchecked exceptions its contract does not name.
        // cui-rewrite:disable InvalidExceptionUsageRecipe
        catch (GeneralSecurityException | RuntimeException _) {
            return null;
        }
    }

    @FunctionalInterface
    private interface KeyDecoder<K extends Key> {

        K decode() throws GeneralSecurityException;
    }

    private static void requirePolicy(KeyType keyType, PublicKey publicKey, KeyPairPolicy policy) {
        switch (keyType) {
            case RSA -> requireRsaModulus((RSAPublicKey) publicKey, policy);
            case EC_P256 -> {
                try {
                    JwkPublicMembers.of(publicKey);
                } catch (IllegalArgumentException e) {
                    throw new PemKeyPairRefusedException(Reason.EC_KEY_NOT_P256);
                }
            }
            case ED25519 -> {
                // The Ed25519 key factory decodes Ed25519 keys only; nothing further to check.
            }
        }
    }

    private static void requireRsaModulus(RSAPublicKey publicKey, KeyPairPolicy policy) {
        if (publicKey.getModulus().bitLength() < policy.minimumRsaModulusBits()) {
            throw new PemKeyPairRefusedException(Reason.RSA_MODULUS_TOO_SHORT);
        }
    }

    /**
     * Signs the fixed challenge with the private key and verifies it with the public key.
     */
    private static void requireOneKeyPair(KeyType keyType, PrivateKey privateKey, PublicKey publicKey) {
        boolean verified;
        try {
            Signature signer = Signature.getInstance(signatureAlgorithm(keyType));
            signer.initSign(privateKey);
            signer.update(CONSISTENCY_CHALLENGE);
            byte[] signature = signer.sign();
            Signature verifier = Signature.getInstance(signatureAlgorithm(keyType));
            verifier.initVerify(publicKey);
            verifier.update(CONSISTENCY_CHALLENGE);
            verified = verifier.verify(signature);
        } catch (GeneralSecurityException e) {
            verified = false;
        }
        if (!verified) {
            throw new PemKeyPairRefusedException(Reason.KEY_PAIR_MISMATCH);
        }
    }

    private static String factoryAlgorithm(KeyType keyType) {
        return switch (keyType) {
            case RSA -> "RSA";
            case EC_P256 -> "EC";
            case ED25519 -> "Ed25519";
        };
    }

    private static String signatureAlgorithm(KeyType keyType) {
        return switch (keyType) {
            case RSA -> "SHA256withRSA";
            case EC_P256 -> "SHA256withECDSA";
            case ED25519 -> "Ed25519";
        };
    }

    /**
     * Line-by-line state of {@link #parse(String)}: the label of the open block, the body collected
     * for it and the decoded halves seen so far. Each line is checked in the order the refusals are
     * documented — outside a block, the {@code END} line, then a body line — so the first refusal a
     * file earns does not depend on how the checks are split.
     */
    private static final class PemParser {

        private byte @Nullable [] privateKeyDer;
        private byte @Nullable [] publicKeyDer;
        private @Nullable String openLabel;
        private final StringBuilder body = new StringBuilder();

        private void accept(String line) {
            String label = openLabel;
            if (label == null) {
                acceptOutsideBlock(line);
            } else if (line.startsWith(END_PREFIX)) {
                acceptEnd(label, line);
            } else {
                acceptBodyLine(line);
            }
        }

        private void acceptOutsideBlock(String line) {
            if (line.isEmpty()) {
                return;
            }
            String label = beginLabel(line);
            boolean repeated = PRIVATE_KEY_LABEL.equals(label) ? privateKeyDer != null : publicKeyDer != null;
            if (repeated) {
                throw new PemKeyPairRefusedException(Reason.REPEATED_BLOCK);
            }
            openLabel = label;
            body.setLength(0);
        }

        private void acceptEnd(String label, String line) {
            if (!line.equals(END_PREFIX + label + BOUNDARY_DASHES)) {
                throw new PemKeyPairRefusedException(Reason.LABEL_MISMATCH);
            }
            byte[] der = decodeBase64(body.toString());
            if (PRIVATE_KEY_LABEL.equals(label)) {
                privateKeyDer = der;
            } else {
                publicKeyDer = der;
            }
            openLabel = null;
        }

        private void acceptBodyLine(String line) {
            if (line.startsWith(BOUNDARY_DASHES)) {
                throw new PemKeyPairRefusedException(Reason.BOUNDARY_INSIDE_BLOCK);
            }
            if (line.isEmpty()) {
                throw new PemKeyPairRefusedException(Reason.INVALID_BASE64);
            }
            body.append(line);
        }

        private PemBlocks finish() {
            if (openLabel != null) {
                throw new PemKeyPairRefusedException(Reason.UNTERMINATED_BLOCK);
            }
            byte[] privateKey = privateKeyDer;
            byte[] publicKey = publicKeyDer;
            if (privateKey == null || publicKey == null) {
                throw new PemKeyPairRefusedException(Reason.MISSING_BLOCK);
            }
            return new PemBlocks(privateKey, publicKey);
        }

        /**
         * Reads the label of a {@code BEGIN} line, admitting only {@code PRIVATE KEY} and
         * {@code PUBLIC KEY}.
         */
        private static String beginLabel(String line) {
            if (!line.startsWith(BEGIN_PREFIX) || !line.endsWith(BOUNDARY_DASHES)
                    || line.length() < BEGIN_PREFIX.length() + BOUNDARY_DASHES.length()) {
                throw new PemKeyPairRefusedException(Reason.TEXT_OUTSIDE_BLOCK);
            }
            String label = line.substring(BEGIN_PREFIX.length(), line.length() - BOUNDARY_DASHES.length());
            return switch (label) {
                case PRIVATE_KEY_LABEL, PUBLIC_KEY_LABEL -> label;
                case "ENCRYPTED PRIVATE KEY", "RSA PRIVATE KEY", "EC PRIVATE KEY" ->
                    throw new PemKeyPairRefusedException(Reason.UNSUPPORTED_PRIVATE_KEY_ENCODING);
                default -> throw new PemKeyPairRefusedException(Reason.UNKNOWN_LABEL);
            };
        }

        private static byte[] decodeBase64(String body) {
            if (body.isEmpty()) {
                throw new PemKeyPairRefusedException(Reason.INVALID_BASE64);
            }
            try {
                return Base64.getDecoder().decode(body);
            } catch (IllegalArgumentException e) {
                // The decoder's message names the offending character; it is not propagated.
                throw new PemKeyPairRefusedException(Reason.INVALID_BASE64);
            }
        }
    }

    /** The decoded DER bodies of the two PEM blocks. */
    private static final class PemBlocks {

        private final byte[] privateKeyDer;
        private final byte[] publicKeyDer;

        private PemBlocks(byte[] privateKeyDer, byte[] publicKeyDer) {
            this.privateKeyDer = privateKeyDer;
            this.publicKeyDer = publicKeyDer;
        }

        private byte[] privateKey() {
            return privateKeyDer;
        }

        private byte[] publicKey() {
            return publicKeyDer;
        }
    }
}
