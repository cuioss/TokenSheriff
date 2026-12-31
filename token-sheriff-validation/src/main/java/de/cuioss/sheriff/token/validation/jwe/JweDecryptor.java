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

import de.cuioss.sheriff.token.commons.error.ErrorTextSanitizer;
import de.cuioss.sheriff.token.commons.events.SecurityEventCounter;
import de.cuioss.sheriff.token.commons.transport.JwkKey;
import de.cuioss.sheriff.token.validation.JWTValidationLogMessages;
import de.cuioss.sheriff.token.validation.exception.TokenValidationException;
import de.cuioss.sheriff.token.validation.json.JwtHeader;
import de.cuioss.sheriff.token.validation.jwks.key.JwkKeyHandler;
import de.cuioss.tools.logging.CuiLogger;
import de.cuioss.tools.logging.LogRecord;
import org.jspecify.annotations.Nullable;

import javax.crypto.AEADBadTagException;
import javax.crypto.Cipher;
import javax.crypto.KeyAgreement;
import javax.crypto.Mac;
import javax.crypto.spec.*;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.SecureRandom;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.ECPublicKey;
import java.security.spec.*;
import java.util.Arrays;
import java.util.Base64;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;

/**
 * Core JWE decryption engine using pure JDK crypto (no external libraries).
 * <p>
 * Supports the following algorithm combinations:
 * <ul>
 *   <li>Key Management: RSA-OAEP (SHA-1), RSA-OAEP-256 (SHA-256), ECDH-ES</li>
 *   <li>Content Encryption: A128GCM, A256GCM, A128CBC-HS256, A256CBC-HS512</li>
 * </ul>
 * <p>
 * <strong>Uniform content-authentication failure.</strong> For a given {@code enc}, every
 * failure to authenticate the encrypted content surfaces identically: the same
 * {@link SecurityEventCounter.EventType#JWE_DECRYPTION_FAILED} event, the same
 * {@link TokenValidationException} type and the same log detail. For RSA-OAEP and
 * RSA-OAEP-256, a failed CEK unwrap or an unwrapped CEK of the wrong length does not
 * propagate; a random CEK of the length {@code enc} requires is used instead
 * (RFC 7516 Section 11.5), so the failure surfaces at content authentication and cannot be
 * told apart from an authentication-tag mismatch under the same {@code enc}. An A*CBC-HS* tag
 * mismatch is reported as {@link AEADBadTagException}, the same exception type AES-GCM raises;
 * the log detail differs between the GCM and CBC-HS families, so it is identical only within
 * one {@code enc}.
 * <p>
 * The ECDH-ES ephemeral public key is taken from the {@code epk} header parameter, which is
 * bound to a {@link JwkKey} when the header is decoded (RFC 7518 Section 4.6.1.1). A non-empty
 * JWE Encrypted Key is rejected for ECDH-ES (RFC 7516 Section 5.2 step 10). Every ECDH-ES
 * rejection, like every other failure raised during decryption (including an unsupported or
 * disabled {@code zip} compression), is logged as {@code JWE_DECRYPTION_FAILED} and counted
 * exactly once. Header text that reaches a log line or an exception message (the {@code alg}
 * and {@code enc} values, the {@code kid}, the {@code zip} value, the {@code epk} {@code crv})
 * is sanitized and length-bounded first; a malformed {@code epk} coordinate is rejected by field
 * name only, never by its text.
 * <p>
 * Logging and counting follow the caller's decode mode:
 * {@link #decrypt(String[], JwtHeader, JweDecryptionConfig, SecurityEventCounter, boolean, boolean)}
 * suppresses the WARN, the counter increment, or both, while still throwing the same typed
 * exception.
 * <p>
 * This class is thread-safe and holds no per-request state; its only field is a thread-safe
 * {@link SecureRandom}.
 *
 * @since 1.0
 * @see <a href="https://datatracker.ietf.org/doc/html/rfc7516">RFC 7516 - JSON Web Encryption</a>
 * @see <a href="https://datatracker.ietf.org/doc/html/rfc7518">RFC 7518 - JSON Web Algorithms</a>
 */
public class JweDecryptor {

    private static final CuiLogger LOGGER = new CuiLogger(JweDecryptor.class);
    private static final int MAX_DECOMPRESSED_SIZE = 256 * 1024; // 256KB limit for compression bomb protection
    /**
     * Upper bound for the length of untrusted header text (a {@code kid}, a {@code zip} value, a
     * key-parser message carrying an {@code epk} {@code crv}) rendered into logs and messages.
     */
    static final int MAX_LOGGED_KID_LENGTH = 64;

    /**
     * Source of the random CEK substituted after a failed RSA unwrap (RFC 7516 Section 11.5).
     * <p>
     * This is an instance field and must NOT become {@code static}: a static {@link SecureRandom}
     * is created when the class is initialized, which the Quarkus native build does at image build
     * time, and a {@code SecureRandom} in the image heap fails that build
     * ({@code UnsupportedFeatureException}). A {@code JweDecryptor} is only ever constructed at
     * run time, from the {@code NonValidatingJwtParser} that the {@code TokenValidator} builds in
     * the CDI producer's {@code @PostConstruct}, so an instance field never reaches the image
     * heap. Holding it also avoids creating a new generator per call.
     */
    private final SecureRandom secureRandom = new SecureRandom();

    /**
     * Decrypts a JWE token and returns the inner plaintext (typically a JWS string). Every
     * rejection is logged as a WARN and counted.
     *
     * @param jweParts the 5 Base64URL-encoded JWE parts
     * @param jweHeader the decoded JWE header
     * @param config the decryption configuration
     * @param counter the security event counter
     * @return the decrypted plaintext string
     * @throws TokenValidationException if decryption fails
     */
    public String decrypt(String[] jweParts, JwtHeader jweHeader,
            JweDecryptionConfig config, SecurityEventCounter counter) {
        return decrypt(jweParts, jweHeader, config, counter, true, true);
    }

    /**
     * Decrypts a JWE token, with control over whether rejections are logged and counted.
     * <p>
     * Every rejection throws the same typed {@link TokenValidationException} regardless of the
     * flags; the flags only decide whether the rejection is additionally written as a WARN log
     * and whether it increments the {@link SecurityEventCounter}. This lets a caller that decodes
     * tokens whose failure is expected (for example an opaque refresh token) keep the decryption
     * as silent as its own decode mode.
     *
     * @param jweParts the 5 Base64URL-encoded JWE parts
     * @param jweHeader the decoded JWE header
     * @param config the decryption configuration
     * @param counter the security event counter
     * @param logWarnings whether a rejection is logged as a WARN
     * @param trackSecurityEvents whether a rejection increments the security event counter
     * @return the decrypted plaintext string
     * @throws TokenValidationException if decryption fails
     */
    public String decrypt(String[] jweParts, JwtHeader jweHeader,
            JweDecryptionConfig config, SecurityEventCounter counter,
            boolean logWarnings, boolean trackSecurityEvents) {
        var reporter = new RejectionReporter(counter, logWarnings, trackSecurityEvents);
        String alg = jweHeader.alg();
        String enc = jweHeader.enc();

        // Validate algorithms. alg and enc come from the unauthenticated header: sanitize them
        // before they reach the log or the exception message (CWE-117).
        if (!config.getAlgorithmPreferences().isKeyManagementSupported(alg)) {
            reporter.report(JWTValidationLogMessages.WARN.JWE_UNSUPPORTED_ALGORITHM,
                    SecurityEventCounter.EventType.JWE_UNSUPPORTED_ALGORITHM,
                    sanitizeHeaderValue(alg), sanitizeHeaderValue(enc));
            throw new TokenValidationException(
                    SecurityEventCounter.EventType.JWE_UNSUPPORTED_ALGORITHM,
                    "Unsupported JWE key management algorithm: %s".formatted(sanitizeHeaderValue(alg)));
        }
        if (!config.getAlgorithmPreferences().isContentEncryptionSupported(enc)) {
            reporter.report(JWTValidationLogMessages.WARN.JWE_UNSUPPORTED_ALGORITHM,
                    SecurityEventCounter.EventType.JWE_UNSUPPORTED_ALGORITHM,
                    sanitizeHeaderValue(alg), sanitizeHeaderValue(enc));
            throw new TokenValidationException(
                    SecurityEventCounter.EventType.JWE_UNSUPPORTED_ALGORITHM,
                    "Unsupported JWE content encryption algorithm: %s".formatted(sanitizeHeaderValue(enc)));
        }

        // Resolve decryption key
        String kid = jweHeader.kid();
        PrivateKey decryptionKey = config.resolveKey(kid)
                .orElseThrow(() -> {
                    // The kid comes from the unauthenticated header: sanitize before logging (CWE-117)
                    String safeKid = sanitizeKid(kid);
                    reporter.report(JWTValidationLogMessages.WARN.JWE_DECRYPTION_KEY_NOT_FOUND,
                            SecurityEventCounter.EventType.JWE_DECRYPTION_KEY_NOT_FOUND, safeKid);
                    return new TokenValidationException(
                            SecurityEventCounter.EventType.JWE_DECRYPTION_KEY_NOT_FOUND,
                            "No decryption key found for kid: %s".formatted(safeKid));
                });

        var zipOptional = jweHeader.getZip();
        try {
            // Validate compression before crypto operations. The rejections are raised inside the
            // try so they share the single JWE_DECRYPTION_FAILED log/count path below.
            validateCompression(zipOptional.orElse(null), config);

            // Decode JWE parts
            byte[] encryptedKey = Base64.getUrlDecoder().decode(jweParts[1]);
            byte[] iv = Base64.getUrlDecoder().decode(jweParts[2]);
            byte[] ciphertext = Base64.getUrlDecoder().decode(jweParts[3]);
            byte[] authTag = Base64.getUrlDecoder().decode(jweParts[4]);

            // AAD is the ASCII bytes of the protected header (first part, before Base64URL decoding)
            byte[] aad = jweParts[0].getBytes(StandardCharsets.US_ASCII);

            // Decrypt Content Encryption Key (CEK)
            byte[] cek = decryptCek(alg, encryptedKey, decryptionKey, jweHeader, enc);

            try {
                // Decrypt content
                byte[] plaintext = decryptContent(enc, cek, iv, ciphertext, authTag, aad);

                // Decompress if zip header was present (already validated above)
                if (zipOptional.isPresent()) {
                    plaintext = decompress(plaintext);
                }

                return new String(plaintext, StandardCharsets.UTF_8);
            } finally {
                // Clear CEK from memory
                Arrays.fill(cek, (byte) 0);
            }
        } catch (TokenValidationException e) {
            // Structural rejections raised inside decryption (compression, ECDH-ES epk / key checks,
            // a non-empty ECDH-ES Encrypted Key, key / IV length, decompression) are logged and
            // counted here, exactly once, and rethrown unchanged. Every message that embeds header
            // text is sanitized where it is built.
            reporter.report(JWTValidationLogMessages.WARN.JWE_DECRYPTION_FAILED, e.getEventType(),
                    sanitizeMessage(e.getMessage()));
            throw e;
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            reporter.report(JWTValidationLogMessages.WARN.JWE_DECRYPTION_FAILED,
                    SecurityEventCounter.EventType.JWE_DECRYPTION_FAILED, sanitizeMessage(e.getMessage()));
            throw new TokenValidationException(
                    SecurityEventCounter.EventType.JWE_DECRYPTION_FAILED,
                    "JWE decryption failed",
                    e);
        }
    }

    /**
     * Rejects a {@code zip} header value this decryptor will not honour: anything other than
     * {@code DEF}, or {@code DEF} while compression is disabled. The attacker-controlled value is
     * sanitized before it enters the message (CWE-117).
     *
     * @param zipAlg the {@code zip} header value, or {@code null} when absent
     * @param config the decryption configuration
     */
    private static void validateCompression(String zipAlg, JweDecryptionConfig config) {
        if (zipAlg == null) {
            return;
        }
        if (!"DEF".equals(zipAlg)) {
            throw new TokenValidationException(
                    SecurityEventCounter.EventType.JWE_DECRYPTION_FAILED,
                    "Unsupported compression algorithm: %s".formatted(sanitizeHeaderValue(zipAlg)));
        }
        if (!config.isCompressionEnabled()) {
            throw new TokenValidationException(
                    SecurityEventCounter.EventType.JWE_DECRYPTION_FAILED,
                    "JWE compression is disabled");
        }
    }

    /**
     * Neutralises an exception message before it reaches a log line (CWE-117, ADR-0022). The
     * messages built in this class sanitise the header text they embed; a message of the JCA or of
     * a called method is not known to, so every message passes here. Unsafe characters become
     * {@code '?'}, which leaves a message that is already sanitised unchanged.
     *
     * @param message the exception message, may be {@code null}
     * @return the sanitised message, or {@code "<none>"} for {@code null}
     */
    static String sanitizeMessage(@Nullable String message) {
        if (message == null) {
            return "<none>";
        }
        return ErrorTextSanitizer.sanitize(message, '?', ErrorTextSanitizer.MAX_LENGTH,
                ErrorTextSanitizer.TRUNCATION_MARKER);
    }

    /**
     * Writes a rejection to the WARN log and to the security event counter, each only when the
     * caller's decode mode asks for it.
     *
     * @param counter             the security event counter
     * @param logWarnings         whether the rejection is logged
     * @param trackSecurityEvents whether the rejection is counted
     */
    private record RejectionReporter(SecurityEventCounter counter, boolean logWarnings,
    boolean trackSecurityEvents) {

        void report(LogRecord logRecord, SecurityEventCounter.EventType eventType, Object... logArgs) {
            if (logWarnings) {
                LOGGER.warn(logRecord, logArgs);
            }
            if (trackSecurityEvents) {
                counter.increment(eventType);
            }
        }
    }

    private byte[] decryptCek(String alg, byte[] encryptedKey, PrivateKey key,
            JwtHeader header, String enc) throws GeneralSecurityException {
        return switch (alg) {
            case "RSA-OAEP", "RSA-OAEP-256" -> unwrapRsaCek(alg, encryptedKey, key, enc);
            case "ECDH-ES" -> {
                // RFC 7516 Section 5.2 step 10: with Direct Key Agreement the JWE Encrypted Key
                // MUST be the empty octet sequence.
                if (encryptedKey.length != 0) {
                    throw new TokenValidationException(
                            SecurityEventCounter.EventType.JWE_DECRYPTION_FAILED,
                            "ECDH-ES requires an empty JWE Encrypted Key");
                }
                yield deriveCekEcdhEs(header, key, enc);
            }
            default -> throw new IllegalArgumentException("Unsupported key management algorithm: " + alg);
        };
    }

    /**
     * Renders an unauthenticated JWE header {@code kid} safe for logging and exception messages
     * (CWE-117), with the rules of {@link #sanitizeHeaderValue(String)}.
     *
     * @param kid the raw kid from the JWE header, may be {@code null}
     * @return the sanitized kid
     */
    static String sanitizeKid(String kid) {
        return sanitizeHeaderValue(kid);
    }

    /**
     * Renders unauthenticated JWE header text (the {@code kid}, the {@code zip} value, or a key
     * parser message that embeds the {@code epk} {@code crv}) safe for logging and exception
     * messages (CWE-117): control characters, the Unicode line and paragraph separators
     * (U+2028, U+2029), the bidirectional controls, every other format character of general
     * category {@code Cf} and every unpaired surrogate are replaced by {@code '?'} (one per UTF-16
     * unit, as {@link ErrorTextSanitizer#sanitize(String, char, int, String)} defines), and a value
     * longer than
     * {@value #MAX_LOGGED_KID_LENGTH} characters keeps its first {@value #MAX_LOGGED_KID_LENGTH}
     * characters followed by an {@code "..."} marker, through
     * {@link ErrorTextSanitizer#sanitize(String, char, int, String)}. A {@code null} value renders as
     * {@code <none>}.
     *
     * @param value the raw header-derived text, may be {@code null}
     * @return the sanitized text
     */
    static String sanitizeHeaderValue(String value) {
        if (value == null) {
            return "<none>";
        }
        return ErrorTextSanitizer.sanitize(value, '?', MAX_LOGGED_KID_LENGTH, "...");
    }

    /**
     * Unwraps an RSA-OAEP / RSA-OAEP-256 encrypted CEK without revealing whether the unwrap
     * succeeded.
     * <p>
     * Per RFC 7516 Section 11.5, a failed unwrap or an unwrapped CEK whose length differs from
     * the length {@code enc} requires is replaced by a randomly generated CEK of the required
     * length. Decryption then proceeds and fails at content authentication, so the failure is
     * indistinguishable from an authentication-tag mismatch.
     *
     * @param alg          the RSA key management algorithm ({@code RSA-OAEP} or {@code RSA-OAEP-256})
     * @param encryptedKey the JWE Encrypted Key
     * @param key          the private decryption key
     * @param enc          the content encryption algorithm, which determines the required CEK length
     * @return the unwrapped CEK, or a random CEK of the required length when the unwrap failed
     */
    private byte[] unwrapRsaCek(String alg, byte[] encryptedKey, PrivateKey key, String enc) {
        int requiredLength = getContentEncryptionKeyLength(enc) / 8;
        byte[] cek;
        try {
            cek = "RSA-OAEP".equals(alg)
                    ? decryptCekRsaOaep(encryptedKey, key)
                    : decryptCekRsaOaep256(encryptedKey, key);
        } catch (GeneralSecurityException e) {
            LOGGER.debug(e, "JWE CEK unwrap failed, substituting a random CEK (RFC 7516 Section 11.5)");
            return randomCek(requiredLength);
        }
        if (cek.length != requiredLength) {
            Arrays.fill(cek, (byte) 0);
            return randomCek(requiredLength);
        }
        return cek;
    }

    /**
     * Generates a random CEK of the given length (RFC 7516 Section 11.5 substitution).
     * <p>
     * Uses the instance's {@link #secureRandom}, which is deliberately not static: see the field
     * documentation for the native-image constraint.
     *
     * @param length the required CEK length in bytes
     * @return a freshly generated random CEK
     */
    private byte[] randomCek(int length) {
        byte[] cek = new byte[length];
        secureRandom.nextBytes(cek);
        return cek;
    }

    private byte[] decryptCekRsaOaep(byte[] encryptedKey, PrivateKey key)
            throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance("RSA/ECB/OAEPWithSHA-1AndMGF1Padding");
        cipher.init(Cipher.DECRYPT_MODE, key);
        return cipher.doFinal(encryptedKey);
    }

    private byte[] decryptCekRsaOaep256(byte[] encryptedKey, PrivateKey key)
            throws GeneralSecurityException {
        OAEPParameterSpec oaepSpec = new OAEPParameterSpec(
                "SHA-256",
                "MGF1",
                MGF1ParameterSpec.SHA256,
                PSource.PSpecified.DEFAULT);
        Cipher cipher = Cipher.getInstance("RSA/ECB/OAEPPadding");
        cipher.init(Cipher.DECRYPT_MODE, key, oaepSpec);
        return cipher.doFinal(encryptedKey);
    }

    @SuppressWarnings("java:S3776") // Complexity justified: key agreement requires multiple steps
    private byte[] deriveCekEcdhEs(JwtHeader header, PrivateKey key, String enc)
            throws GeneralSecurityException {
        // Ephemeral public key from header, bound as a JWK object at header decoding
        JwkKey epk = header.getEpk().orElseThrow(() ->
                new TokenValidationException(
                        SecurityEventCounter.EventType.JWE_DECRYPTION_FAILED,
                        "ECDH-ES requires epk (ephemeral public key) in JWE header"));

        ECPublicKey ephemeralKey = parseEcPublicKeyFromJwk(epk);

        // Validate the private key is EC
        if (!(key instanceof ECPrivateKey ecPrivateKey)) {
            throw new TokenValidationException(
                    SecurityEventCounter.EventType.JWE_DECRYPTION_FAILED,
                    "ECDH-ES requires an EC private key");
        }

        // Validate ephemeral key curve matches private key curve (Invalid Curve Attack prevention)
        ECParameterSpec privateParams = ecPrivateKey.getParams();
        ECParameterSpec ephemeralParams = ephemeralKey.getParams();
        if (!privateParams.getCurve().equals(ephemeralParams.getCurve())
                || !privateParams.getGenerator().equals(ephemeralParams.getGenerator())
                || !privateParams.getOrder().equals(ephemeralParams.getOrder())
                || privateParams.getCofactor() != ephemeralParams.getCofactor()) {
            throw new TokenValidationException(
                    SecurityEventCounter.EventType.JWE_DECRYPTION_FAILED,
                    "Ephemeral key curve does not match private key curve");
        }

        // Independently verify the ephemeral point lies on the curve BEFORE key agreement.
        // Matching curve parameters alone does not prove the supplied point is valid; an
        // off-curve point enables the Invalid Curve Attack. We do not rely on the JCE provider
        // to perform this check (L6).
        validatePointOnCurve(ephemeralKey.getW(), privateParams);

        // Perform ECDH key agreement
        KeyAgreement keyAgreement = KeyAgreement.getInstance("ECDH");
        keyAgreement.init(ecPrivateKey);
        keyAgreement.doPhase(ephemeralKey, true);
        byte[] sharedSecret = keyAgreement.generateSecret();

        try {
            // Derive CEK using Concat KDF
            int keyLengthBits = getContentEncryptionKeyLength(enc);
            byte[] apu = header.getApu().map(s -> Base64.getUrlDecoder().decode(s)).orElse(new byte[0]);
            byte[] apv = header.getApv().map(s -> Base64.getUrlDecoder().decode(s)).orElse(new byte[0]);

            return ConcatKdf.derive(sharedSecret, keyLengthBits, enc, apu, apv);
        } finally {
            Arrays.fill(sharedSecret, (byte) 0);
        }
    }

    /**
     * Independently verifies that an EC point satisfies the curve equation
     * {@code y^2 == x^3 + a*x + b (mod p)} over the prime field of the given parameters,
     * rejecting the point at infinity and coordinates outside {@code [0, p)}.
     * <p>
     * This is a provider-independent Invalid Curve Attack guard: it does not trust the JCE
     * provider to reject an off-curve ephemeral point before ECDH key agreement.
     *
     * @param point  the ephemeral public point to validate
     * @param params the EC domain parameters (curve and prime field)
     */
    private static void validatePointOnCurve(ECPoint point, ECParameterSpec params) {
        if (ECPoint.POINT_INFINITY.equals(point)) {
            throw new TokenValidationException(
                    SecurityEventCounter.EventType.JWE_DECRYPTION_FAILED,
                    "Ephemeral EC point is the point at infinity");
        }
        EllipticCurve curve = params.getCurve();
        if (!(curve.getField() instanceof ECFieldFp fieldFp)) {
            throw new TokenValidationException(
                    SecurityEventCounter.EventType.JWE_DECRYPTION_FAILED,
                    "Ephemeral EC point uses an unsupported (non-prime) field");
        }
        BigInteger p = fieldFp.getP();
        BigInteger x = point.getAffineX();
        BigInteger y = point.getAffineY();
        if (x.signum() < 0 || x.compareTo(p) >= 0 || y.signum() < 0 || y.compareTo(p) >= 0) {
            throw new TokenValidationException(
                    SecurityEventCounter.EventType.JWE_DECRYPTION_FAILED,
                    "Ephemeral EC point coordinates are outside the field range [0, p)");
        }
        BigInteger lhs = y.multiply(y).mod(p);
        BigInteger rhs = x.multiply(x).multiply(x)
                .add(curve.getA().multiply(x))
                .add(curve.getB())
                .mod(p);
        if (!lhs.equals(rhs)) {
            throw new TokenValidationException(
                    SecurityEventCounter.EventType.JWE_DECRYPTION_FAILED,
                    "Ephemeral EC point does not lie on the expected curve");
        }
    }

    private byte[] decryptContent(String enc, byte[] cek, byte[] iv, byte[] ciphertext,
            byte[] authTag, byte[] aad) throws GeneralSecurityException {
        return switch (enc) {
            case "A128GCM" -> decryptAesGcm(cek, iv, ciphertext, authTag, aad, 128);
            case "A256GCM" -> decryptAesGcm(cek, iv, ciphertext, authTag, aad, 256);
            case "A128CBC-HS256" -> decryptAesCbcHs(cek, iv, ciphertext, authTag, aad, 16, "HmacSHA256");
            case "A256CBC-HS512" -> decryptAesCbcHs(cek, iv, ciphertext, authTag, aad, 32, "HmacSHA512");
            default -> throw new IllegalArgumentException("Unsupported content encryption: " + enc);
        };
    }

    private byte[] decryptAesGcm(byte[] cek, byte[] iv, byte[] ciphertext, byte[] authTag,
            byte[] aad, int keyBits) throws GeneralSecurityException {
        validateKeyLength(cek, keyBits / 8, "AES-GCM");
        validateIvLength(iv, 12, "AES-GCM");

        // GCM expects ciphertext + authTag concatenated
        byte[] ciphertextWithTag = new byte[ciphertext.length + authTag.length];
        System.arraycopy(ciphertext, 0, ciphertextWithTag, 0, ciphertext.length);
        System.arraycopy(authTag, 0, ciphertextWithTag, ciphertext.length, authTag.length);

        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        GCMParameterSpec gcmSpec = new GCMParameterSpec(128, iv);
        cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(cek, "AES"), gcmSpec);
        cipher.updateAAD(aad);
        return cipher.doFinal(ciphertextWithTag);
    }

    @SuppressWarnings("java:S5542") // CBC+PKCS5Padding required by RFC 7518 Section 5.2.6; padding oracle mitigated by MAC-then-decrypt
    private byte[] decryptAesCbcHs(byte[] cek, byte[] iv, byte[] ciphertext, byte[] authTag,
            byte[] aad, int macKeyLen, String macAlg) throws GeneralSecurityException {
        // Split CEK into MAC key and encryption key per RFC 7518 Section 5.2
        int totalKeyLen = macKeyLen * 2;
        validateKeyLength(cek, totalKeyLen, "AES-CBC-HS");
        validateIvLength(iv, 16, "AES-CBC");

        byte[] macKey = Arrays.copyOfRange(cek, 0, macKeyLen);
        byte[] encKey = Arrays.copyOfRange(cek, macKeyLen, totalKeyLen);

        try {
            // Verify authentication tag (constant-time comparison)
            byte[] computedTag = computeAesCbcHsTag(macKey, macAlg, aad, iv, ciphertext, macKeyLen);
            if (!MessageDigest.isEqual(computedTag, authTag)) {
                throw new AEADBadTagException("Authentication tag verification failed");
            }

            // Decrypt — CBC with PKCS5Padding is required by RFC 7518 Section 5.2.6 for A*CBC-HS*.
            // Padding oracle is mitigated: MAC is verified above before decryption (verify-then-decrypt).
            Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding");
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(encKey, "AES"), new IvParameterSpec(iv));
            return cipher.doFinal(ciphertext);
        } finally {
            Arrays.fill(macKey, (byte) 0);
            Arrays.fill(encKey, (byte) 0);
        }
    }

    private byte[] computeAesCbcHsTag(byte[] macKey, String macAlg, byte[] aad, byte[] iv,
            byte[] ciphertext, int macKeyLen) throws GeneralSecurityException {
        // HMAC input per RFC 7518 Section 5.2.2.1: AAD, IV, Ciphertext, AAD-length-in-bits (8 bytes big-endian)
        Mac mac = Mac.getInstance(macAlg);
        mac.init(new SecretKeySpec(macKey, macAlg));
        mac.update(aad);
        mac.update(iv);
        mac.update(ciphertext);
        // AAD length in bits as 64-bit big-endian
        long aadBitLength = (long) aad.length * 8;
        byte[] al = new byte[8];
        for (int i = 7; i >= 0; i--) {
            al[i] = (byte) (aadBitLength & 0xFF);
            aadBitLength >>= 8;
        }
        mac.update(al);
        byte[] fullTag = mac.doFinal();
        // Truncate to first macKeyLen bytes
        return Arrays.copyOf(fullTag, macKeyLen);
    }

    private byte[] decompress(byte[] data) {
        // RFC 7516 §4.1.3 mandates raw DEFLATE (RFC 1951) without zlib wrapper.
        // No fallback to zlib-wrapped format.
        Inflater inflater = new Inflater(true); // nowrap=true for raw DEFLATE
        inflater.setInput(data);
        try (ByteArrayOutputStream out = new ByteArrayOutputStream(data.length * 2)) {
            byte[] buffer = new byte[4096];
            int totalWritten = 0;
            while (!inflater.finished()) {
                int count = inflater.inflate(buffer);
                if (count == 0 && !inflater.finished()) {
                    throw new TokenValidationException(
                            SecurityEventCounter.EventType.JWE_DECRYPTION_FAILED,
                            "Failed to decompress JWE payload: not valid raw DEFLATE (RFC 1951)");
                }
                totalWritten += count;
                if (totalWritten > MAX_DECOMPRESSED_SIZE) {
                    throw new TokenValidationException(
                            SecurityEventCounter.EventType.JWE_DECRYPTION_FAILED,
                            "Decompressed JWE payload exceeds maximum size limit");
                }
                out.write(buffer, 0, count);
            }
            return out.toByteArray();
        } catch (DataFormatException e) {
            throw new TokenValidationException(
                    SecurityEventCounter.EventType.JWE_DECRYPTION_FAILED,
                    "Failed to decompress JWE payload: %s".formatted(e.getMessage()), e);
        } catch (IOException e) {
            throw new TokenValidationException(
                    SecurityEventCounter.EventType.JWE_DECRYPTION_FAILED,
                    "IO error during decompression: %s".formatted(e.getMessage()), e);
        } finally {
            inflater.end();
        }
    }

    private static int getContentEncryptionKeyLength(String enc) {
        return switch (enc) {
            case "A128GCM" -> 128;
            case "A256GCM" -> 256;
            case "A128CBC-HS256" -> 256; // 128-bit MAC key + 128-bit enc key
            case "A256CBC-HS512" -> 512; // 256-bit MAC key + 256-bit enc key
            default -> throw new IllegalArgumentException("Unknown enc algorithm: " + enc);
        };
    }

    private static void validateKeyLength(byte[] key, int expectedLen, String context) {
        if (key.length != expectedLen) {
            throw new TokenValidationException(
                    SecurityEventCounter.EventType.JWE_DECRYPTION_FAILED,
                    "%s: expected key length %d bytes but got %d".formatted(context, expectedLen, key.length));
        }
    }

    private static void validateIvLength(byte[] iv, int expectedLen, String context) {
        if (iv.length != expectedLen) {
            throw new TokenValidationException(
                    SecurityEventCounter.EventType.JWE_DECRYPTION_FAILED,
                    "%s: expected IV length %d bytes but got %d".formatted(context, expectedLen, iv.length));
        }
    }

    /**
     * Parses an EC public key from the {@code epk} JWK by delegating to
     * {@link JwkKeyHandler#parseEcKey(JwkKey)}.
     * <p>
     * The key parser's message can embed the attacker-controlled {@code crv} (for an unsupported
     * curve), so it is sanitized and length-bounded before it enters the exception message that
     * {@link #decrypt} logs (CWE-117).
     * <p>
     * The {@code x} and {@code y} coordinates are checked for valid Base64URL here, without
     * logging, before the key parser sees them. A malformed coordinate is rejected with a
     * message that names only the field, so the attacker-controlled coordinate text never
     * reaches a log line and the rejection is reported exactly once by {@link #decrypt},
     * honouring the caller's decode mode. The key parser's own WARN for a malformed field is
     * therefore not reached on this path.
     * <p>
     * RFC 7518 section 4.6.1.1 requires the {@code epk} to be an EC key, so an {@code epk} whose
     * {@code kty} is absent or not exactly {@code EC} is rejected first. The message names only
     * the field, never the attacker-controlled {@code kty} value.
     *
     * @param epk the ephemeral public key JWK from the JWE header
     * @return the parsed EC public key
     * @throws TokenValidationException if parsing fails
     */
    private static ECPublicKey parseEcPublicKeyFromJwk(JwkKey epk) {
        if (!"EC".equals(epk.kty())) {
            throw new TokenValidationException(
                    SecurityEventCounter.EventType.JWE_DECRYPTION_FAILED,
                    "Failed to parse ephemeral EC public key: epk 'kty' must be 'EC'");
        }
        requireBase64UrlCoordinate(epk.x(), "x");
        requireBase64UrlCoordinate(epk.y(), "y");
        try {
            return (ECPublicKey) JwkKeyHandler.parseEcKey(epk);
        } catch (InvalidKeySpecException | ClassCastException e) {
            throw new TokenValidationException(
                    SecurityEventCounter.EventType.JWE_DECRYPTION_FAILED,
                    "Failed to parse ephemeral EC public key: %s".formatted(sanitizeHeaderValue(e.getMessage())), e);
        }
    }

    /**
     * Rejects an {@code epk} coordinate that is present but not valid Base64URL, without logging
     * it. An absent or blank coordinate is left to the key parser, which rejects it without
     * logging.
     *
     * @param coordinate the raw coordinate text from the {@code epk} header, may be {@code null}
     * @param field      the JWK field name ({@code x} or {@code y}), used in the message
     * @throws TokenValidationException if the coordinate is not valid Base64URL
     */
    private static void requireBase64UrlCoordinate(String coordinate, String field) {
        if (coordinate == null || coordinate.isBlank()) {
            return;
        }
        try {
            Base64.getUrlDecoder().decode(coordinate);
        } catch (IllegalArgumentException ignored) {
            throw new TokenValidationException(
                    SecurityEventCounter.EventType.JWE_DECRYPTION_FAILED,
                    "Failed to parse ephemeral EC public key: invalid Base64 URL encoded value for '%s'".formatted(field));
        }
    }
}
