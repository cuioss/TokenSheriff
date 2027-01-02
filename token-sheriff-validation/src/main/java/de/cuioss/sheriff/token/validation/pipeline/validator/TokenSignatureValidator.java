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
package de.cuioss.sheriff.token.validation.pipeline.validator;

import de.cuioss.sheriff.token.commons.error.ErrorTextSanitizer;
import de.cuioss.sheriff.token.commons.events.SecurityEventCounter;
import de.cuioss.sheriff.token.validation.JWTValidationLogMessages;
import de.cuioss.sheriff.token.validation.exception.TokenValidationException;
import de.cuioss.sheriff.token.validation.jwks.JwksLoader;
import de.cuioss.sheriff.token.validation.jwks.key.KeyInfo;
import de.cuioss.sheriff.token.validation.pipeline.DecodedJwt;
import de.cuioss.sheriff.token.validation.pipeline.SignatureTemplateManager;
import de.cuioss.sheriff.token.validation.pipeline.SignatureVerificationUtil;
import de.cuioss.tools.logging.CuiLogger;
import lombok.Getter;
import org.jspecify.annotations.Nullable;

import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.PublicKey;
import java.security.SignatureException;
import java.security.interfaces.EdECPublicKey;
import java.util.Set;

/**
 * Validator for JWT Token signatures.
 * <p>
 * This class validates the signature of a JWT Token using a public key
 * retrieved from a configured JwksLoader.
 * <p>
 * It assumes that header validation (algorithm, issuer) has already been
 * performed by {@link TokenHeaderValidator}.
 * <p>
 * This class uses standard JDK cryptographic providers for signature verification, supporting
 * all standard JOSE algorithms as defined in RFC 7518 and RFC 8037:
 * <ul>
 *   <li>RSA signatures: RS256, RS384, RS512</li>
 *   <li>ECDSA signatures: ES256, ES384, ES512</li>
 *   <li>RSA-PSS signatures: PS256, PS384, PS512</li>
 *   <li>EdDSA signatures: EdDSA (Ed25519/Ed448)</li>
 * </ul>
 * <p>
 * All algorithms are supported by the standard JDK cryptographic providers in Java 11+,
 * ensuring excellent compatibility with GraalVM native image compilation and optimal performance.
 * <p>
 * For more details on signature validation, see the
 * <a href="https://github.com/cuioss/TokenSheriff/tree/main/doc/validation/architecture.adoc#token-validation-pipeline">Token Validation Pipeline</a>
 * and <a href="https://github.com/cuioss/TokenSheriff/tree/main/doc/validation/security-reference.adoc">Security Specification</a>
 *
 * @apiNote This class is internal to Token-Sheriff and not part of the public API.
 * @since 1.0
 * @author Oliver Wolff
 */
public class TokenSignatureValidator {

    private static final CuiLogger LOGGER = new CuiLogger(TokenSignatureValidator.class);

    /** Upper bound for the length of a token value, or a message quoting one, rendered into a log line. */
    private static final int MAX_LOGGED_VALUE_LENGTH = 64;

    @Getter
    private final JwksLoader jwksLoader;


    private final SecurityEventCounter securityEventCounter;


    private final SignatureTemplateManager signatureTemplateManager;

    /**
     * Constructs a TokenSignatureValidator with the specified JwksLoader, SecurityEventCounter,
     * and shared SignatureTemplateManager.
     *
     * @param jwksLoader               the JWKS loader to use for key retrieval
     * @param securityEventCounter     the counter for security events
     * @param signatureTemplateManager shared signature template manager (reused across validators for the same issuer)
     */
    public TokenSignatureValidator(JwksLoader jwksLoader,
            SecurityEventCounter securityEventCounter,
            SignatureTemplateManager signatureTemplateManager) {
        this.jwksLoader = jwksLoader;
        this.securityEventCounter = securityEventCounter;
        this.signatureTemplateManager = signatureTemplateManager;
    }

    /**
     * Validates the signature of a decoded JWT Token.
     * <p>
     * <strong>Preconditions:</strong> This validator assumes that the following have already been validated:
     * <ul>
     *   <li>Token format (3 parts: header.payload.signature)</li>
     *   <li>Algorithm (alg) claim presence and support  </li>
     *   <li>Header structure and basic JWT format</li>
     * </ul>
     * <p>
     * This validator is responsible for:
     * <ul>
     *   <li>Key ID (kid) claim presence validation</li>
     *   <li>Key retrieval from JWKS</li>
     *   <li>Algorithm compatibility between token and key</li>
     *   <li>Cryptographic signature verification</li>
     * </ul>
     *
     * @param decodedJwt the decoded JWT Token to validate
     * @return the algorithm and the key the signature was verified with
     * @throws TokenValidationException if the signature is invalid
     */
    public VerifiedSignature validateSignature(DecodedJwt decodedJwt) {
        LOGGER.debug("Validating validation signature");

        // Get the kid from the validation header - precondition: already validated by TokenHeaderValidator.
        // The event type matches the one TokenHeaderValidator raises for a missing 'kid', so bypassing or
        // reordering header validation cannot turn this into an undeclared unchecked failure.
        var kid = decodedJwt.getKid().orElseThrow(() -> new TokenValidationException(
                SecurityEventCounter.EventType.MISSING_CLAIM,
                "Key ID (kid) should have been validated by TokenHeaderValidator"));

        // Get the algorithm from the validation header - precondition: already validated by TokenHeaderValidator
        var algorithm = decodedJwt.getAlg().orElseThrow(() -> new TokenValidationException(
                SecurityEventCounter.EventType.MISSING_CLAIM,
                "Algorithm (alg) should have been validated by TokenHeaderValidator"));

        // Signature validation is performed in verifySignature method

        // Get the key from the JwksLoader
        KeyInfo keyInfo = jwksLoader.getKeyInfo(kid).orElseThrow(() -> keyNotFound(kid));

        // Verify that the key's algorithm matches the validation's algorithm
        if (!isAlgorithmCompatible(algorithm, keyInfo)) {
            LOGGER.warn(JWTValidationLogMessages.WARN.UNSUPPORTED_ALGORITHM, sanitize(algorithm));
            securityEventCounter.increment(SecurityEventCounter.EventType.UNSUPPORTED_ALGORITHM);
            throw new TokenValidationException(
                    SecurityEventCounter.EventType.UNSUPPORTED_ALGORITHM,
                    "Algorithm not compatible with key: %s is not compatible with %s"
                            .formatted(sanitize(algorithm), sanitize(keyInfo.algorithm()))
            );
        }

        // Verify the signature. No IllegalArgumentException translation is needed around this call:
        // its only two sources were DecodedJwt's Base64URL signature decode and
        // SignatureTemplateManager.getSignatureInstance, both of which now raise the declared
        // TokenValidationException themselves. Everything else it can fail with is a checked
        // exception translated inside verifySignature.
        LOGGER.debug("All checks passed, verifying signature");
        verifySignature(decodedJwt, keyInfo.key(), algorithm);
        return new VerifiedSignature(fullySpecifiedAlgorithm(algorithm, keyInfo.key()), keyInfo);
    }

    /**
     * Tells whether the key that verified a token earlier is still the key its id names: active, or retired
     * within the grace period. Never starts a fetch.
     *
     * @param signingKey the key that verified the signature
     * @return {@code true} for the same key, {@code false} when the id names another key now
     * @throws TokenValidationException with {@code KEY_NOT_FOUND} when the id names no key any more
     */
    public boolean isSigningKeyActive(KeyInfo signingKey) {
        return jwksLoader.getLoadedKeyInfo(signingKey.keyId())
                .orElseThrow(() -> keyNotFound(signingKey.keyId()))
                .equals(signingKey);
    }

    private TokenValidationException keyNotFound(String kid) {
        LOGGER.warn(JWTValidationLogMessages.WARN.KEY_NOT_FOUND, sanitize(kid));
        securityEventCounter.increment(SecurityEventCounter.EventType.KEY_NOT_FOUND);
        return new TokenValidationException(
                SecurityEventCounter.EventType.KEY_NOT_FOUND,
                "Key not found for key ID: %s. Please verify the key exists in the JWKS endpoint or configuration."
                        .formatted(sanitize(kid))
        );
    }

    /**
     * A signature that passed.
     *
     * @param algorithm the fully specified name of the algorithm the signature was verified with: the
     *                  {@code alg} of the token header, except for {@code EdDSA}, which names two algorithms
     *                  (RFC 8037) and is given as the curve of the verifying key, {@code Ed25519} or
     *                  {@code Ed448} (the names of RFC 9864)
     * @param key       the key that verified the signature
     * @since 1.0
     */
    public record VerifiedSignature(String algorithm, KeyInfo key) {
    }

    /**
     * Names the verified algorithm without ambiguity. {@code EdDSA} is the one accepted {@code alg} that
     * does not fix the algorithm: the curve of the key does, so the curve name stands in for it.
     *
     * @param algorithm the {@code alg} of the token header the signature was verified under
     * @param publicKey the key that verified the signature
     * @return the curve name for a signature verified by an Edwards-curve key, otherwise {@code algorithm}
     */
    private static String fullySpecifiedAlgorithm(String algorithm, PublicKey publicKey) {
        if (publicKey instanceof EdECPublicKey edwardsKey) {
            return edwardsKey.getParams().getName();
        }
        return algorithm;
    }

    /**
     * Verifies the signature of a JWT Token using the provided public key and algorithm.
     *
     * @param decodedJwt the decoded JWT Token
     * @param publicKey  the public key to use for verification
     * @param algorithm  the algorithm to use for verification
     * @throws TokenValidationException if the signature is invalid
     */
    private void verifySignature(DecodedJwt decodedJwt, PublicKey publicKey, String algorithm) {
        // The decoded token is not rendered: its header and payload are unverified remote text at this
        // point and could carry line breaks that forge trace-log lines (CWE-117)
        LOGGER.trace("Verifying signature, algorithm: %s", sanitize(algorithm));

        // Get the data to verify and signature bytes from DecodedJwt
        String dataToVerify;
        byte[] signatureBytes;
        try {
            dataToVerify = decodedJwt.getDataToVerify();
            signatureBytes = decodedJwt.getSignatureAsDecodedBytes();
        } catch (TokenValidationException e) {
            // DecodedJwt carries no SecurityEventCounter, so the counter increment for an
            // undecodable signature stays here, at the pipeline boundary that owns the counter.
            // The exception itself already names SIGNATURE_VALIDATION_FAILED and is rethrown as-is.
            // Its message can quote the token input, so it is sanitised and the exception object, whose
            // stack trace would print it raw, is not attached to the log record (CWE-117).
            LOGGER.warn(JWTValidationLogMessages.WARN.SIGNATURE_VALIDATION_FAILED, sanitize(e.getMessage()));
            securityEventCounter.increment(SecurityEventCounter.EventType.SIGNATURE_VALIDATION_FAILED);
            throw e;
        }

        byte[] dataBytes = dataToVerify.getBytes(StandardCharsets.UTF_8);

        // Verify signature using shared utility (handles the ECDSA component-range check (H3)
        // and the ECDSA format conversion; a range-check rejection surfaces as SignatureException)
        try {
            boolean isValid = SignatureVerificationUtil.verifySignature(
                    signatureTemplateManager, publicKey, algorithm, dataBytes, signatureBytes);
            if (isValid) {
                LOGGER.debug("Signature is valid");
            } else {
                LOGGER.warn(JWTValidationLogMessages.WARN.SIGNATURE_VALIDATION_FAILED, "Invalid signature");
                securityEventCounter.increment(SecurityEventCounter.EventType.SIGNATURE_VALIDATION_FAILED);
                throw new TokenValidationException(
                        SecurityEventCounter.EventType.SIGNATURE_VALIDATION_FAILED,
                        "Invalid signature"
                );
            }
        } catch (InvalidKeyException | SignatureException e) {
            // Sanitised message, no exception object: see the decode failure above. The exception stays
            // the cause of the thrown TokenValidationException.
            LOGGER.warn(JWTValidationLogMessages.WARN.SIGNATURE_VALIDATION_FAILED, sanitize(e.getMessage()));
            securityEventCounter.increment(SecurityEventCounter.EventType.SIGNATURE_VALIDATION_FAILED);
            throw new TokenValidationException(
                    SecurityEventCounter.EventType.SIGNATURE_VALIDATION_FAILED,
                    "Signature validation failed: %s".formatted(sanitize(e.getMessage())),
                    e
            );
        } catch (SignatureTemplateManager.UnsupportedAlgorithmException e) {
            // The message names the token's alg: sanitised, no exception object (CWE-117)
            LOGGER.warn(JWTValidationLogMessages.WARN.SIGNATURE_VALIDATION_FAILED, sanitize(e.getMessage()));
            securityEventCounter.increment(SecurityEventCounter.EventType.UNSUPPORTED_ALGORITHM);
            throw new TokenValidationException(
                    SecurityEventCounter.EventType.UNSUPPORTED_ALGORITHM,
                    "Algorithm not supported: %s".formatted(sanitize(e.getMessage())),
                    e
            );
        }
    }

    /**
     * Neutralises a token-header value, or an exception message quoting one, before it is rendered
     * into a log line (CWE-117, ADR-0022): every control character, Unicode line separator,
     * bidirectional control, other format character of general category {@code Cf} and unpaired
     * surrogate becomes {@code '?'} (one per UTF-16 unit, see
     * {@link ErrorTextSanitizer#sanitize(String, char, int, String)}) and the value is cut to {@value #MAX_LOGGED_VALUE_LENGTH} characters.
     *
     * @param value the untrusted value, may be {@code null}
     * @return the sanitised value, or {@code "<none>"} for {@code null}
     */
    private static String sanitize(@Nullable String value) {
        if (value == null) {
            return "<none>";
        }
        return ErrorTextSanitizer.sanitize(value, '?', MAX_LOGGED_VALUE_LENGTH, "...");
    }

    /**
     * The JWA signature algorithms of the RSA family (RSASSA-PKCS1-v1_5 and RSASSA-PSS).
     * An RSA public key can verify signatures of any of these algorithms.
     */
    private static final Set<String> RSA_FAMILY_ALGORITHMS =
            Set.of("RS256", "RS384", "RS512", "PS256", "PS384", "PS512");

    /**
     * Checks if the token's signature algorithm is compatible with the key's algorithm.
     * <p>
     * Both parameters are JWA algorithm identifiers (e.g. "RS256", "ES384", "EdDSA") —
     * {@code KeyProcessor} always assigns a JWA identifier to loaded keys (defaulting to
     * "RS256" for RSA keys without an {@code alg} field and deriving ES* from the curve
     * for EC keys).
     * <p>
     * Compatibility rules:
     * <ul>
     *   <li><strong>RSA key whose JWK names no {@code alg}:</strong> RS256 is an assumption of
     *       {@code KeyProcessor}; the key accepts any RS* or PS* algorithm.</li>
     *   <li><strong>Every other key:</strong> Exact match. A JWK that names its {@code alg} says what the key
     *       is for (RFC 7517, Section 4.4), and a key is used with one algorithm (RFC 8725, Section 3.1). The
     *       curve binds an EC key without {@code alg} to one ES variant.</li>
     * </ul>
     *
     * @param tokenAlgorithm the JWA algorithm from the validation header
     * @param key            the key and the JWA algorithm associated with it
     * @return true if the algorithms are compatible, false otherwise
     */
    private static boolean isAlgorithmCompatible(String tokenAlgorithm, KeyInfo key) {
        return key.algorithmDefaulted()
                ? RSA_FAMILY_ALGORITHMS.contains(tokenAlgorithm)
                : tokenAlgorithm.equals(key.algorithm());
    }
}
