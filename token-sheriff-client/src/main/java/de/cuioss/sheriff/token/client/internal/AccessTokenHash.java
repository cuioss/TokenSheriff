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
package de.cuioss.sheriff.token.client.internal;

import de.cuioss.sheriff.token.validation.domain.claim.ClaimValue;
import de.cuioss.sheriff.token.validation.domain.token.IdTokenContent;
import de.cuioss.sheriff.token.validation.security.JwsAlgorithm;
import de.cuioss.tools.logging.CuiLogger;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.Base64;
import java.util.Objects;
import java.util.Optional;

/**
 * The {@code at_hash} check of an ID token against the access token of the same token response
 * (OpenID Connect Core 1.0, section 3.1.3.6), shared by the login and the refresh ({@code CLIENT-21}).
 * <p>
 * {@code at_hash} is the base64url encoding of the left-most half of the hash of the ASCII octets of
 * the access token. The hash is the one of the algorithm the ID token was <em>signed</em> with, which
 * is taken from the validated token ({@link IdTokenContent#getSignatureAlgorithm()}) and never from the
 * token text: for an encrypted ID token the first segment names the key encryption, and {@code EdDSA}
 * does not name the curve.
 * <ul>
 *   <li>{@code RS256}, {@code PS256}, {@code ES256}: SHA-256</li>
 *   <li>{@code RS384}, {@code PS384}, {@code ES384}: SHA-384</li>
 *   <li>{@code RS512}, {@code PS512}, {@code ES512}: SHA-512</li>
 *   <li>{@code Ed25519}: SHA-512</li>
 * </ul>
 * Every other algorithm is refused when the claim is present, by name: {@code Ed448}, whose
 * {@code at_hash} is built on SHAKE256 with 114 octets of output and is not computed here, an algorithm
 * this list does not know, and a token whose content names no verified algorithm. No digest is ever
 * assumed.
 * <p>
 * An absent claim is no refusal: {@code at_hash} is optional in the authorization code flow and on a
 * refresh, so there is nothing to bind.
 * <p>
 * The class is stateless and thread-safe. A refusal is logged here, once, at {@code WARN}, without the
 * hash and without a token.
 *
 * @since 1.0
 * @author Oliver Wolff
 * @see <a href="https://openid.net/specs/openid-connect-core-1_0.html#CodeIDToken">OIDC Core §3.1.3.6</a>
 * @see <a href="https://openid.net/specs/openid-connect-token-hash-algorithms-1_0.html">OpenID Connect
 *      Token Hash Algorithm Implementer's Guide 1.0</a>
 */
public final class AccessTokenHash {

    private static final CuiLogger LOGGER = new CuiLogger(AccessTokenHash.class);

    private static final String AT_HASH_CLAIM = "at_hash";

    /** The fully specified name of EdDSA over curve Ed25519 (RFC 9864), whose hash is SHA-512. */
    private static final String ED25519 = "Ed25519";

    private static final String ED25519_DIGEST = "SHA-512";

    /** Stands in for the algorithm of a content that names none. */
    private static final String UNKNOWN_ALGORITHM = "unknown";

    private static final String MISMATCH_MESSAGE = "ID token 'at_hash' does not bind the access token";

    private AccessTokenHash() {
        // utility class
    }

    /**
     * Checks the {@code at_hash} of a validated ID token against an access token.
     *
     * @param idToken     the validated ID token; must not be {@code null}
     * @param accessToken the access token of the same token response, as it was received; must not be
     *                    {@code null}
     * @return empty when the ID token carries no {@code at_hash} or the claim binds {@code accessToken};
     *         otherwise the reason of the refusal, which names no hash and no token and may be used as
     *         an exception message
     */
    public static Optional<String> refusal(IdTokenContent idToken, String accessToken) {
        ClaimValue claim = idToken.getClaims().get(AT_HASH_CLAIM);
        if (claim == null) {
            return Optional.empty();
        }
        String algorithm = idToken.getSignatureAlgorithm().orElse(UNKNOWN_ALGORITHM);
        Optional<String> digestName = digestName(algorithm);
        if (digestName.isEmpty()) {
            // The pipeline sets the name after it accepted the algorithm, but the content type is public
            // and a caller can build one with any text
            String name = Objects.requireNonNullElse(LogSanitizer.sanitize(algorithm), UNKNOWN_ALGORITHM);
            LOGGER.warn(ClientLogMessages.WARN.ID_TOKEN_AT_HASH_UNCHECKABLE, name);
            return Optional.of(
                    "ID token 'at_hash' cannot be checked: no hash is defined here for the signature algorithm %s"
                            .formatted(name));
        }
        String expected = claim.getOriginalString();
        String computed = compute(digestName.get(), accessToken);
        if (expected == null || !MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),
                computed.getBytes(StandardCharsets.UTF_8))) {
            LOGGER.warn(ClientLogMessages.WARN.ID_TOKEN_AT_HASH_MISMATCH);
            return Optional.of(MISMATCH_MESSAGE);
        }
        return Optional.empty();
    }

    /**
     * @param algorithm the fully specified name of the verified signature algorithm
     * @return the JCA name of the hash {@code at_hash} is built on, empty when none is defined here
     */
    private static Optional<String> digestName(String algorithm) {
        if (ED25519.equals(algorithm)) {
            return Optional.of(ED25519_DIGEST);
        }
        return JwsAlgorithm.fromJwaName(algorithm).flatMap(JwsAlgorithm::getDigest);
    }

    private static String compute(String digestName, String accessToken) {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance(digestName);
        } catch (NoSuchAlgorithmException e) {
            // SHA-256, SHA-384 and SHA-512 are mandatory for every Java platform
            throw new IllegalStateException("unsupported at_hash digest " + digestName, e);
        }
        byte[] hash = digest.digest(accessToken.getBytes(StandardCharsets.US_ASCII));
        return Base64.getUrlEncoder().withoutPadding().encodeToString(Arrays.copyOf(hash, hash.length / 2));
    }
}
