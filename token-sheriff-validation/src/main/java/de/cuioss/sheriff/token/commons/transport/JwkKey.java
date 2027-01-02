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
package de.cuioss.sheriff.token.commons.transport;

import com.dslplatform.json.CompiledJson;
import com.dslplatform.json.JsonAttribute;
import de.cuioss.sheriff.token.commons.error.ErrorTextSanitizer;
import de.cuioss.tools.logging.CuiLogger;
import org.jspecify.annotations.Nullable;

import java.math.BigInteger;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;


/**
 * Represents a JSON Web Key (JWK) for DSL-JSON mapping.
 * <p>
 * This class uses DSL-JSON's compile-time code generation for high-performance
 * JSON parsing without reflection. The record holds the members of RSA, EC and OKP keys; it does
 * not check {@code kty}, so a key of any other type is mapped as well.
 * <p>
 * RSA keys have: kty, kid, alg, n (modulus), e (exponent)
 * EC keys have: kty, kid, alg, crv (curve), x, y (coordinates)
 * OKP keys have: kty, kid, alg, crv (curve), x (the public key bytes, read with
 * {@link #getXCoordinateAsBytes()})
 * <p>
 * {@code use} and {@code key_ops} say what a key is published for, see {@link #isForSignatureVerification()}.
 * One of them with the wrong JSON type makes its own key unusable and leaves the other keys of a set alone.
 * Private members are not read: {@link #hasPrivateMember()} tells that one was there.
 * <p>
 * The kty field is nullable to support permissive JSON parsing - business rule
 * validation should happen later in the validation chain.
 * 
 * @since 1.0
 * @author Generated
 */
@CompiledJson
public record JwkKey(
String kty,    // Key type: "RSA", "EC", "OKP"
String kid,   // Key ID (optional)
String alg,   // Algorithm: "RS256", "ES256", etc. (optional)
String n,     // RSA modulus (Base64url-encoded, RSA only)
String e,     // RSA exponent (Base64url-encoded, RSA only)
String crv,   // Curve: "P-256", "P-384", "P-521" for EC, "Ed25519", "Ed448" for OKP
String x,     // EC x coordinate or OKP public key (Base64url-encoded)
String y,     // EC y coordinate (Base64url-encoded, EC only)
@JsonAttribute(converter = JwkUseConverter.class)
@Nullable String use,  // Intended use: "sig" or "enc" (RFC 7517 section 4.2, optional)
@JsonAttribute(name = "key_ops", converter = JwkKeyOpsConverter.class)
@Nullable List<String> keyOps,  // Permitted operations, such as "verify" (RFC 7517 section 4.3, optional)
@JsonAttribute(name = "d", alternativeNames = {"p", "q", "dp", "dq", "qi", "oth", "k"}, converter = JwkPrivateMemberConverter.class)
@Nullable Boolean privateMember  // TRUE when one of PRIVATE_MEMBERS was there; the value is not kept
) {

    /**
     * The members of a JWK that hold private or symmetric key material (RFC 7518 sections 6.2.2, 6.3.2 and
     * 6.4.1, RFC 8037 section 2). None of them belongs into a published key. The names of the component
     * {@code privateMember} have to be the same; {@code KeyUseTest} compares the two.
     */
    public static final Set<String> PRIVATE_MEMBERS = Set.of("d", "p", "q", "dp", "dq", "qi", "oth", "k");

    private static final String USE_SIGNATURE = "sig";
    private static final String OPERATION_VERIFY = "verify";

    private static final Pattern BASE64_URL_PATTERN = Pattern.compile("^[A-Za-z0-9\\-_]*=*$");
    private static final CuiLogger LOGGER = new CuiLogger(JwkKey.class);
    /**
     * Upper bound for the length of an untrusted JWK field value rendered into a log line.
     */
    static final int MAX_LOGGED_VALUE_LENGTH = 64;


    /**
     * Creates a key that says nothing about its use and was read without a private member.
     *
     * @param kty the key type
     * @param kid the key ID, may be {@code null}
     * @param alg the algorithm, may be {@code null}
     * @param n   the RSA modulus, Base64url-encoded
     * @param e   the RSA exponent, Base64url-encoded
     * @param crv the curve of an EC or OKP key
     * @param x   the EC x coordinate or the OKP public key, Base64url-encoded
     * @param y   the EC y coordinate, Base64url-encoded
     */
    @SuppressWarnings("java:S107") // the members of a JWK
    public JwkKey(String kty, String kid, String alg, String n, String e, String crv, String x, String y) {
        this(kty, kid, alg, n, e, crv, x, y, null, null, null);
    }

    /**
     * Tells whether the key may verify signatures as far as it says itself: {@code use} is absent or
     * {@code sig}, and {@code key_ops} is absent or holds {@code verify}.
     *
     * @return {@code false} when the key is published for another purpose
     */
    public boolean isForSignatureVerification() {
        return (use == null || USE_SIGNATURE.equals(use))
                && (keyOps == null || keyOps.contains(OPERATION_VERIFY));
    }

    /**
     * Tells whether the JSON this key was read from held one of {@link #PRIVATE_MEMBERS}.
     *
     * @return {@code true} when private or symmetric key material was published with the key
     */
    public boolean hasPrivateMember() {
        return Boolean.TRUE.equals(privateMember);
    }

    /**
     * Gets the key ID as Optional.
     * 
     * @return Optional containing the key ID, empty if null
     */
    public Optional<String> getKid() {
        return Optional.ofNullable(kid);
    }

    /**
     * Gets the algorithm as Optional.
     * 
     * @return Optional containing the algorithm, empty if null
     */
    public Optional<String> getAlg() {
        return Optional.ofNullable(alg);
    }


    /**
     * Gets the curve of an EC or OKP key as Optional.
     *
     * @return Optional containing the curve, empty if null
     */
    public Optional<String> getCrv() {
        return Optional.ofNullable(crv);
    }


    /**
     * Gets the RSA modulus as BigInteger with Base64 URL decoding and validation.
     * 
     * @return Optional containing the decoded modulus as BigInteger, empty if null or invalid
     */
    public Optional<BigInteger> getModulusAsBigInteger() {
        return decodeBase64UrlToBigInteger(n);
    }

    /**
     * Gets the RSA exponent as BigInteger with Base64 URL decoding and validation.
     * 
     * @return Optional containing the decoded exponent as BigInteger, empty if null or invalid
     */
    public Optional<BigInteger> getExponentAsBigInteger() {
        return decodeBase64UrlToBigInteger(e);
    }

    /**
     * Gets the x coordinate as raw bytes with Base64 URL decoding and validation.
     * This is needed for OKP (Octet Key Pair) keys, where the x coordinate
     * represents the raw public key bytes rather than a BigInteger coordinate, and to
     * compare the length of an EC coordinate with the field of its curve.
     *
     * @return Optional containing the decoded x coordinate as byte array, empty if null or invalid
     */
    public Optional<byte[]> getXCoordinateAsBytes() {
        return decodeBase64UrlToBytes(x);
    }

    /**
     * Gets the y coordinate as raw bytes with Base64 URL decoding and validation, to compare the
     * length of an EC coordinate with the field of its curve.
     *
     * @return Optional containing the decoded y coordinate as byte array, empty if null or invalid
     */
    public Optional<byte[]> getYCoordinateAsBytes() {
        return decodeBase64UrlToBytes(y);
    }

    /**
     * Helper method to decode Base64 URL encoded string to byte array with validation.
     *
     * @param base64String the Base64 URL encoded string
     * @return Optional containing the decoded byte array, empty if null, blank, or invalid
     */
    private Optional<byte[]> decodeBase64UrlToBytes(String base64String) {
        if (base64String == null || base64String.isBlank()) {
            return Optional.empty();
        }

        if (!BASE64_URL_PATTERN.matcher(base64String).matches()) {
            LOGGER.warn(TransportLogMessages.WARN.INVALID_BASE64_URL_ENCODING, sanitizeForLog(base64String));
            return Optional.empty();
        }

        try {
            return Optional.of(Base64.getUrlDecoder().decode(base64String));
        } catch (IllegalArgumentException e) {
            LOGGER.warn(TransportLogMessages.WARN.INVALID_BASE64_URL_ENCODING, sanitizeForLog(base64String));
            return Optional.empty();
        }
    }

    /**
     * Renders an untrusted JWK field value safe for a log line (CWE-117): control characters, the
     * Unicode line and paragraph separators (U+2028, U+2029), the bidirectional controls, every other
     * format character of general category {@code Cf} and every unpaired surrogate are replaced by
     * {@code '?'} (one per UTF-16 unit, as
     * {@link ErrorTextSanitizer#sanitize(String, char, int, String)} defines), and
     * a value longer than {@value #MAX_LOGGED_VALUE_LENGTH} characters keeps its first
     * {@value #MAX_LOGGED_VALUE_LENGTH} characters followed by an {@code "..."} marker, through
     * {@link ErrorTextSanitizer#sanitize(String, char, int, String)}.
     *
     * @param value the raw field value, never {@code null} here
     * @return the sanitized, length-bounded value
     */
    static String sanitizeForLog(String value) {
        return ErrorTextSanitizer.sanitize(value, '?', MAX_LOGGED_VALUE_LENGTH, "...");
    }

    /**
     * Helper method to decode Base64 URL encoded string to BigInteger with validation.
     *
     * @param base64String the Base64 URL encoded string
     * @return Optional containing the decoded BigInteger, empty if null, blank, or invalid
     */
    private Optional<BigInteger> decodeBase64UrlToBigInteger(String base64String) {
        return decodeBase64UrlToBytes(base64String)
                .map(decoded -> new BigInteger(1, decoded));
    }
}