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
package de.cuioss.sheriff.token.validation.jwks.key;

import de.cuioss.sheriff.token.commons.transport.JwkKey;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.jspecify.annotations.Nullable;

import java.math.BigInteger;
import java.security.*;
import java.security.spec.*;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Utility class for handling JWK (JSON Web Key) operations.
 * <p>
 * This class provides methods for parsing and validating RSA, EC, and OKP keys from JWK format.
 * It isolates the low-level cryptographic operations from the JWKSKeyLoader class.
 * <p>
 * This class uses standard JDK cryptographic providers for key parsing and validation.
 * It supports all standard elliptic curves (P-256, P-384, P-521), RSA keys,
 * and OKP (Octet Key Pair) keys for EdDSA (Ed25519, Ed448)
 * as defined in RFC 7517 (JSON Web Key), RFC 7518 (JSON Web Algorithms),
 * and RFC 8037 (CFRG Elliptic Curve Diffie-Hellman (ECDH) and Signatures in JOSE).
 * <p>
 * All operations use the standard JDK cryptographic providers available in Java 25+,
 * ensuring excellent compatibility with GraalVM native image compilation.
 * EdDSA support leverages JEP 339 (Edwards-Curve Digital Signature Algorithm)
 * available natively in Java 15+.
 * <p>
 * For more details on the security aspects, see the
 * <a href="https://github.com/cuioss/TokenSheriff/tree/main/doc/validation/security-reference.adoc">Security Specification</a>
 *
 * @since 1.0
 * @author Oliver Wolff
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class JwkKeyHandler {

    private static final String MESSAGE = "Invalid Base64 URL encoded value for '%s'";

    /**
     * Minimum accepted RSA key size in bits (M1). RSA moduli shorter than 2048 bits are
     * cryptographically too weak to trust for signature verification and are rejected on every
     * key-parsing path (JWKS and DPoP embedded JWK). Shared with {@code KeyProcessor} and
     * {@code DpopProofValidator} so the threshold is defined exactly once.
     */
    public static final int MIN_RSA_KEY_SIZE_BITS = 2048;

    /**
     * Maximum accepted RSA key size in bits. The cost of a verification grows with the square of the
     * modulus, and the sender of a DPoP proof picks the key it is verified with.
     */
    static final int MAX_RSA_KEY_SIZE_BITS = 8192;

    /**
     * Maximum accepted size of an RSA public exponent in bits. The cost of a verification grows with the
     * length of the exponent; 65537, the usual value, has 17 bits.
     */
    static final int MAX_RSA_EXPONENT_BITS = 32;

    private static final String RSA_KEY_TYPE = "RSA";
    private static final String EC_KEY_TYPE = "EC";
    private static final String OKP_KEY_TYPE = "OKP";
    private static final String EDDSA_ALGORITHM = "EdDSA";
    private static final String CURVE_P_256 = "P-256";
    private static final String CURVE_P_384 = "P-384";
    private static final String CURVE_P_521 = "P-521";
    private static final String CURVE_ED25519 = "Ed25519";
    private static final Set<String> SUPPORTED_EC_CURVES = Set.of(CURVE_P_256, CURVE_P_384, CURVE_P_521);
    private static final Set<String> SUPPORTED_OKP_CURVES = Set.of(CURVE_ED25519, "Ed448");

    /** Octets of an Ed25519 public key (RFC 8032 section 5.1.5). */
    private static final int ED25519_KEY_LENGTH = 32;
    /** Octets of an Ed448 public key (RFC 8032 section 5.2.5). */
    private static final int ED448_KEY_LENGTH = 57;

    // Cache for KeyFactory instances to improve performance
    private static final Map<String, KeyFactory> KEY_FACTORY_CACHE = new ConcurrentHashMap<>();


    /**
     * Parses an RSA public key from a JwkKey record.
     *
     * @param jwk the JwkKey record containing RSA parameters
     * @return the parsed RSA public key
     * @throws InvalidKeySpecException if the key specification is invalid, the modulus has less than 2048
     *                                 or more than 8192 bits, the exponent has more than 32 bits, or one
     *                                 of them is even
     */
    public static PublicKey parseRsaKey(JwkKey jwk) throws InvalidKeySpecException {
        // Use JwkKey's transformation methods with proper validation
        BigInteger exponent = jwk.getExponentAsBigInteger()
                .orElseThrow(() -> new InvalidKeySpecException(MESSAGE.formatted("e")));
        BigInteger modulus = jwk.getModulusAsBigInteger()
                .orElseThrow(() -> new InvalidKeySpecException(MESSAGE.formatted("n")));

        // Reject RSA keys weaker than 2048 bits (M1): sub-2048 moduli are cryptographically too
        // weak to trust for signature verification.
        if (modulus.bitLength() < MIN_RSA_KEY_SIZE_BITS) {
            throw new InvalidKeySpecException(
                    "RSA key modulus is %d bits; minimum accepted is %d bits".formatted(
                            modulus.bitLength(), MIN_RSA_KEY_SIZE_BITS));
        }

        if (modulus.bitLength() > MAX_RSA_KEY_SIZE_BITS) {
            throw new InvalidKeySpecException(
                    "RSA key modulus is %d bits; maximum accepted is %d bits".formatted(
                            modulus.bitLength(), MAX_RSA_KEY_SIZE_BITS));
        }
        if (exponent.bitLength() > MAX_RSA_EXPONENT_BITS) {
            throw new InvalidKeySpecException(
                    "RSA exponent is %d bits; maximum accepted is %d bits".formatted(
                            exponent.bitLength(), MAX_RSA_EXPONENT_BITS));
        }

        // Both are odd in every RSA key; an even one verifies no signature
        if (!modulus.testBit(0) || !exponent.testBit(0)) {
            throw new InvalidKeySpecException("RSA key modulus and exponent must be odd");
        }

        // Create RSA public key
        RSAPublicKeySpec spec = new RSAPublicKeySpec(modulus, exponent);
        return generatePublicKey(getKeyFactory(RSA_KEY_TYPE), spec);
    }


    /**
     * Parse an EC key from a JwkKey record.
     * <p>
     * The point is checked here, and not left to the JCE provider: a coordinate must not be longer than
     * the field and must be smaller than the field prime, and the point must lie on the curve. An
     * off-curve point can verify no signature and would enable the invalid curve attack in an ECDH key
     * agreement. A coordinate shorter than the field is accepted, because some issuers drop leading zero
     * octets although RFC 7518 section 6.2.1.2 asks for the full length.
     *
     * @param jwk the JwkKey record containing EC parameters
     * @return the EC public key
     * @throws InvalidKeySpecException if the curve is not supported, a coordinate does not fit the curve or
     *                                 the point does not lie on it
     */
    public static PublicKey parseEcKey(JwkKey jwk) throws InvalidKeySpecException {
        // Use JwkKey's transformation methods with proper validation
        String curve = jwk.getCrv()
                .orElseThrow(() -> new InvalidKeySpecException(MESSAGE.formatted("crv")));
        byte[] x = jwk.getXCoordinateAsBytes()
                .orElseThrow(() -> new InvalidKeySpecException(MESSAGE.formatted("x")));
        byte[] y = jwk.getYCoordinateAsBytes()
                .orElseThrow(() -> new InvalidKeySpecException(MESSAGE.formatted("y")));

        ECParameterSpec params = getEcParameterSpec(curve);
        if (!(params.getCurve().getField() instanceof ECFieldFp field)) {
            throw new InvalidKeySpecException("EC curve " + curve + " has no prime field");
        }
        ECPoint point = new ECPoint(toFieldElement(x, "x", curve, field.getP()),
                toFieldElement(y, "y", curve, field.getP()));
        requirePointOnCurve(point, curve, params.getCurve(), field.getP());

        return generatePublicKey(getKeyFactory(EC_KEY_TYPE), new ECPublicKeySpec(point, params));
    }

    /**
     * Reads a coordinate as an element of the prime field of its curve.
     *
     * @param octets the decoded coordinate
     * @param name   the JWK member, {@code x} or {@code y}
     * @param curve  the JWK curve name
     * @param prime  the field prime
     * @return the coordinate
     * @throws InvalidKeySpecException if the coordinate is longer than the field or not smaller than the prime
     */
    private static BigInteger toFieldElement(byte[] octets, String name, String curve, BigInteger prime)
            throws InvalidKeySpecException {
        int fieldLength = (prime.bitLength() + 7) / 8;
        if (octets.length > fieldLength) {
            throw new InvalidKeySpecException("EC coordinate '%s' has %s bytes; curve %s allows %s".formatted(
                    name, octets.length, curve, fieldLength));
        }
        BigInteger value = new BigInteger(1, octets);
        if (value.compareTo(prime) >= 0) {
            throw new InvalidKeySpecException("EC coordinate '%s' is not below the field prime of %s".formatted(
                    name, curve));
        }
        return value;
    }

    /**
     * Verifies the curve equation {@code y^2 == x^3 + a*x + b (mod p)}.
     *
     * @param point     the point, with both coordinates in {@code [0, p)}
     * @param curveName the JWK curve name
     * @param curve     the curve
     * @param prime     the field prime {@code p}
     * @throws InvalidKeySpecException if the point does not lie on the curve
     */
    private static void requirePointOnCurve(ECPoint point, String curveName, EllipticCurve curve, BigInteger prime)
            throws InvalidKeySpecException {
        BigInteger x = point.getAffineX();
        BigInteger y = point.getAffineY();
        BigInteger left = y.multiply(y).mod(prime);
        BigInteger right = x.multiply(x).add(curve.getA()).multiply(x).add(curve.getB()).mod(prime);
        if (!left.equals(right)) {
            throw new InvalidKeySpecException("EC point does not lie on curve " + curveName);
        }
    }

    /**
     * Parses an OKP (Octet Key Pair) public key from a JwkKey record.
     * OKP keys are used for EdDSA signatures (Ed25519/Ed448) as defined in
     * <a href="https://datatracker.ietf.org/doc/html/rfc8037">RFC 8037</a>.
     * <p>
     * The key reconstruction follows the EdDSA public key format:
     * the {@code x} field contains the raw public key bytes in little-endian order,
     * with the sign bit encoded in the most significant bit of the last byte. It must hold exactly
     * 32 bytes for Ed25519 and 57 bytes for Ed448 (RFC 8032).
     *
     * @param jwk the JwkKey record containing OKP parameters (crv, x)
     * @return the parsed EdDSA public key
     * @throws InvalidKeySpecException if the key specification is invalid, the curve is unsupported,
     *                                 {@code x} does not have the length of the curve or is no point of it
     */
    public static PublicKey parseOkpKey(JwkKey jwk) throws InvalidKeySpecException {
        // Validate curve
        String curve = jwk.getCrv()
                .orElseThrow(() -> new InvalidKeySpecException(MESSAGE.formatted("crv")));
        if (!SUPPORTED_OKP_CURVES.contains(curve)) {
            throw new InvalidKeySpecException("OKP curve %s is not supported. Supported curves: %s".formatted(
                    curve, SUPPORTED_OKP_CURVES));
        }

        // Get raw public key bytes
        byte[] rawBytes = jwk.getXCoordinateAsBytes()
                .orElseThrow(() -> new InvalidKeySpecException(MESSAGE.formatted("x")));

        int expectedLength = CURVE_ED25519.equals(curve) ? ED25519_KEY_LENGTH : ED448_KEY_LENGTH;
        if (rawBytes.length != expectedLength) {
            throw new InvalidKeySpecException("OKP 'x' has %s bytes; curve %s requires %s".formatted(
                    rawBytes.length, curve, expectedLength));
        }

        // Reconstruct EdECPublicKey from raw bytes (RFC 8032 encoding)
        // The last byte contains the sign bit in its MSB
        boolean xOdd = (rawBytes[rawBytes.length - 1] & 0x80) != 0;

        // Clear the sign bit and reverse byte order (little-endian to big-endian for BigInteger)
        byte[] yBytes = rawBytes.clone();
        yBytes[yBytes.length - 1] &= 0x7F;
        reverseByteArray(yBytes);
        BigInteger y = new BigInteger(1, yBytes);

        EdECPublicKeySpec keySpec = new EdECPublicKeySpec(new NamedParameterSpec(curve), new EdECPoint(xOdd, y));
        PublicKey key = generatePublicKey(getKeyFactory(EDDSA_ALGORITHM), keySpec);
        requireUsableForVerification(key, curve);
        return key;
    }

    /**
     * The key factory takes any {@code x} of the right length. Whether it encodes a point of the curve shows
     * only when a signature object takes the key.
     */
    private static void requireUsableForVerification(PublicKey key, String curve) throws InvalidKeySpecException {
        try {
            Signature.getInstance(EDDSA_ALGORITHM).initVerify(key);
        } catch (InvalidKeyException | NoSuchAlgorithmException e) {
            throw new InvalidKeySpecException("OKP 'x' is no point of curve " + curve, e);
        }
    }

    /**
     * Determines the EdDSA algorithm name for OKP keys.
     * Both Ed25519 and Ed448 use the single JWS algorithm identifier "EdDSA"
     * as defined in RFC 8037. The actual curve is determined by the key.
     *
     * @return always "EdDSA" for supported OKP curves
     */
    public static String determineOkpAlgorithm() {
        return EDDSA_ALGORITHM;
    }

    /**
     * Reverses a byte array in place (for little-endian to big-endian conversion).
     */
    private static void reverseByteArray(byte[] array) {
        for (int i = 0, j = array.length - 1; i < j; i++, j--) {
            byte tmp = array[i];
            array[i] = array[j];
            array[j] = tmp;
        }
    }

    /**
     * Get the EC parameter spec for a given curve using standard JDK providers.
     *
     * @param curve the curve name (e.g., "P-256", "P-384", "P-521")
     * @return the EC parameter spec
     * @throws InvalidKeySpecException if the curve is not supported
     */
    private static ECParameterSpec getEcParameterSpec(String curve) throws InvalidKeySpecException {
        // Map JWK curve name to standard JDK curve name
        String jdkCurveName = switch (curve) {
            case CURVE_P_256 -> "secp256r1";
            case CURVE_P_384 -> "secp384r1";
            case CURVE_P_521 -> "secp521r1";
            default -> null;
        };

        if (jdkCurveName == null) {
            throw new InvalidKeySpecException("EC curve " + curve + " is not supported");
        }

        try {
            // Use standard JDK AlgorithmParameters to get the curve parameters
            AlgorithmParameters params = AlgorithmParameters.getInstance("EC");
            params.init(new ECGenParameterSpec(jdkCurveName));
            return params.getParameterSpec(ECParameterSpec.class);
        } catch (NoSuchAlgorithmException | InvalidParameterSpecException e) {
            throw new InvalidKeySpecException("Failed to get EC parameters for curve: " + curve, e);
        }
    }

    /**
     * Tells whether the parameters of an EC key are those of P-256, P-384 or P-521.
     *
     * @param params the parameters, {@code null} when the key does not expose them
     * @return {@code true} for a supported curve and when {@code params} is {@code null}
     */
    public static boolean isSupportedCurve(@Nullable ECParameterSpec params) {
        return params == null || SUPPORTED_EC_CURVES.stream().anyMatch(curve -> isCurve(curve, params));
    }

    private static boolean isCurve(String name, ECParameterSpec params) {
        try {
            ECParameterSpec expected = getEcParameterSpec(name);
            return expected.getCurve().equals(params.getCurve())
                    && expected.getGenerator().equals(params.getGenerator())
                    && expected.getOrder().equals(params.getOrder());
        } catch (InvalidKeySpecException e) {
            return false;
        }
    }

    /**
     * Get a KeyFactory instance for the specified algorithm.
     * Uses a cache to avoid creating new instances repeatedly.
     *
     * Package-private rather than private so a test can ask for an algorithm the JRE really does not
     * have and exercise the translation below; called only with {@code RSA}, {@code EC} and
     * {@code EdDSA} in production.
     *
     * @param algorithm the algorithm name
     * @return the KeyFactory instance
     * @throws InvalidKeySpecException if the algorithm is not available (broken JRE)
     */
    static KeyFactory getKeyFactory(String algorithm) throws InvalidKeySpecException {
        // Key parsing runs per request (DPoP embedded JWK, JWE ephemeral key) as well as on the
        // loader-init and background-refresh threads. Raising the checked InvalidKeySpecException that
        // every parse method already declares keeps this broken-JRE case inside the contract each
        // caller already handles: the request-path callers narrow it to their declared
        // TokenValidationException, and KeyProcessor skips the individual key as before. An unchecked
        // exception here would escape both. computeIfAbsent cannot propagate a checked exception, so
        // the cache is populated with an explicit get/put instead.
        KeyFactory cached = KEY_FACTORY_CACHE.get(algorithm);
        if (cached != null) {
            return cached;
        }
        try {
            KeyFactory created = KeyFactory.getInstance(algorithm);
            // Return whichever instance won the race, so every caller keeps sharing one KeyFactory
            // per algorithm exactly as computeIfAbsent did.
            KeyFactory published = KEY_FACTORY_CACHE.putIfAbsent(algorithm, created);
            return published != null ? published : created;
        } catch (NoSuchAlgorithmException e) {
            throw new InvalidKeySpecException("Failed to create KeyFactory for " + algorithm, e);
        }
    }

    /**
     * Generates a public key, the one place where this class calls a key factory. Package-private so that a
     * test can pass a factory that fails.
     *
     * @param factory the key factory
     * @param spec    the key specification, built from remote input
     * @return the public key
     * @throws InvalidKeySpecException if the factory refuses the specification, with a checked exception or
     *                                 with an unchecked one
     */
    static PublicKey generatePublicKey(KeyFactory factory, KeySpec spec) throws InvalidKeySpecException {
        try {
            return factory.generatePublic(spec);
        }
        // A key factory of a security provider reports a value it cannot take with an unchecked exception
        // outside its contract (the JDK raised a plain RuntimeException for an over-long EC coordinate).
        // The value comes from a remote key, so it must end in the refusal every caller handles.
        // cui-rewrite:disable InvalidExceptionUsageRecipe
        catch (RuntimeException e) {
            throw new InvalidKeySpecException("The key factory for %s refused the key".formatted(
                    factory.getAlgorithm()), e);
        }
    }

    /**
     * Determine the EC algorithm based on the curve.
     *
     * @param curve the curve name
     * @return the algorithm name
     * @throws IllegalArgumentException if the curve is not supported
     */
    public static String determineEcAlgorithm(String curve) {
        return switch (curve) {
            case CURVE_P_256 -> "ES256";
            case CURVE_P_384 -> "ES384";
            case CURVE_P_521 -> "ES512";
            default -> throw new IllegalArgumentException("Unsupported EC curve: " + curve);
        };
    }
}
