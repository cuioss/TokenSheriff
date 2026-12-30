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
package de.cuioss.sheriff.token.validation.domain.token;

import de.cuioss.sheriff.token.validation.TokenType;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimName;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimValue;
import lombok.EqualsAndHashCode;
import lombok.ToString;
import org.jspecify.annotations.Nullable;

import java.io.Serial;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Represents the content of an OpenID Connect ID Token.
 * <p>
 * This class provides access to ID Token specific claims and functionality, focusing on
 * user identity information as defined in the OpenID Connect Core specification.
 * <p>
 * ID Tokens typically contain:
 * <ul>
 *   <li>Standard JWT claims (iss, sub, exp, iat)</li>
 *   <li>Authentication information (auth_time, nonce, acr)</li>
 *   <li>User identity information (name, email, etc.)</li>
 *   <li>Audience (aud) and authorized party (azp) claims</li>
 * </ul>
 * <p>
 * The ID Token is used for authentication purposes and contains claims about the authentication
 * event and the authenticated user. It is not intended for authorization purposes - that's
 * what the access token is for.
 * <p>
 * This implementation follows the standards defined in:
 * <ul>
 *   <li><a href="https://openid.net/specs/openid-connect-core-1_0.html">OpenID Connect Core 1.0</a></li>
 *   <li><a href="https://datatracker.ietf.org/doc/html/rfc7519">RFC 7519 - JWT</a></li>
 * </ul>
 * <p>
 * For more details on token structure and usage, see the
 * <a href="https://github.com/cuioss/TokenSheriff/tree/main/doc/validation/architecture.adoc#token-types">Token Types</a>
 * specification.
 *
 * @since 1.0
 * @author Oliver Wolff
 */
@ToString(callSuper = true)
@EqualsAndHashCode(callSuper = true)
public final class IdTokenContent extends BaseTokenContent {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * The fully specified name of the algorithm the signature was verified with, {@code null} when the
     * content was built without a verification.
     */
    private final @Nullable String signatureAlgorithm;

    /**
     * Constructs a new IdTokenContent with the given claims and raw token, naming no signature algorithm:
     * {@link #getSignatureAlgorithm()} is empty.
     *
     * @param claims   the token claims
     * @param rawToken the raw token string
     */
    public IdTokenContent(Map<String, ClaimValue> claims, String rawToken) {
        this(claims, rawToken, null);
    }

    /**
     * Constructs a new IdTokenContent with the given claims, raw token and verified signature algorithm.
     *
     * @param claims             the token claims
     * @param rawToken           the raw token string
     * @param signatureAlgorithm the fully specified name of the algorithm the signature was verified with,
     *                           see {@link #getSignatureAlgorithm()}; {@code null} when the signature was
     *                           not verified
     */
    public IdTokenContent(Map<String, ClaimValue> claims, String rawToken, @Nullable String signatureAlgorithm) {
        super(claims, rawToken, TokenType.ID_TOKEN);
        this.signatureAlgorithm = signatureAlgorithm;
    }

    /**
     * Returns the algorithm the signature of this ID token was verified with.
     * <p>
     * The name is fully specified: it is the {@code alg} of the header of the signed token — for an
     * encrypted ID token the header of the inner, signed token, not the key-encryption algorithm of the
     * outer one — for example {@code RS256} or {@code ES384}. {@code EdDSA} names two algorithms
     * (RFC 8037), so it is reported as the curve of the key that verified the signature, {@code Ed25519}
     * or {@code Ed448}, the names RFC 9864 registers. A caller needs the distinction to choose the hash
     * of {@code at_hash} and {@code c_hash} (OpenID Connect Core 1.0, section 3.1.3.6).
     * <p>
     * The value is no token text: it is set by the validation pipeline after the signature check passed.
     *
     * @return the verified algorithm; empty for a content that was not built by
     *         {@code TokenValidator#createIdToken}, for example one a test constructs
     * @see <a href="https://www.rfc-editor.org/rfc/rfc9864">RFC 9864 - Fully-Specified Algorithms for JOSE and COSE</a>
     */
    public Optional<String> getSignatureAlgorithm() {
        return Optional.ofNullable(signatureAlgorithm);
    }

    /**
     * Gets the audience claim value.
     * <p>
     * 'aud' is mandatory for {@link TokenType#ID_TOKEN}.
     *
     * @return the audience as a set of strings
     * @throws IllegalStateException if the audience claim is not present
     */
    public Set<String> getAudience() {
        return getClaimOption(ClaimName.AUDIENCE)
                .map(ClaimValue::getAsList)
                .<Set<String>>map(list -> new LinkedHashSet<>(list))
                .orElseThrow(() -> new IllegalStateException("Audience claim not present in token"));
    }

    /**
     * Gets the display name from the OIDC "name" claim.
     * <p>
     * Note: This is the OIDC "name" claim (full display name), not a principal name.
     * Use {@link #getDisplayName()} for clarity.
     *
     * @return an Optional containing the display name if present, or empty otherwise
     */
    public Optional<String> getDisplayName() {
        return getClaimOption(ClaimName.NAME)
                .map(ClaimValue::getOriginalString);
    }

    /**
     * Gets the email from the token claims.
     *
     * @return an Optional containing the email if present, or empty otherwise
     */
    public Optional<String> getEmail() {
        return getClaimOption(ClaimName.EMAIL)
                .map(ClaimValue::getOriginalString);
    }

    /**
     * Gets the groups from the token claims.
     * <p>
     * The "groups" claim is a common but not standardized claim used for group-based access control.
     * The value comes from the default {@link ClaimName#GROUPS} mapping
     * ({@link de.cuioss.sheriff.token.validation.domain.claim.mapper.JsonCollectionMapper}): each element
     * of a JSON array is kept whole, so an element containing a space or a comma is not split. A custom
     * claim mapper configured on the issuer for {@code groups} replaces that default mapping.
     * <p>
     * The contract is identical to {@link AccessTokenContent#getGroups()}.
     *
     * @return an insertion-ordered Set of group strings, or an empty set if the groups claim is not present
     */
    public Set<String> getGroups() {
        return getClaimOption(ClaimName.GROUPS)
                .map(ClaimValue::getAsList)
                .<Set<String>>map(list -> new LinkedHashSet<>(list))
                .orElse(Set.of());
    }

}
