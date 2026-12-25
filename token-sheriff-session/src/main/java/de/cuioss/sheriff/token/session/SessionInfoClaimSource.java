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
package de.cuioss.sheriff.token.session;

import de.cuioss.sheriff.token.client.token.IdTokenValidationBridge;
import de.cuioss.sheriff.token.validation.TokenValidator;
import de.cuioss.sheriff.token.validation.exception.TokenValidationException;

import java.util.Map;
import java.util.Objects;

/**
 * The native-JSON claim projection of the session-info view ({@code SESSION-10}; ADR-0029): the validated
 * claims of a session's ID token, each in the JSON type the token gives it.
 * <p>
 * The view hands the session's ID token to this seam and receives a claim map; it never reads a claim out of
 * raw token text itself. {@link #validated} is the projection the module ships. A test binds a fixed map.
 * <p>
 * <strong>Value contract.</strong> Each value is the claim's native JSON shape — a {@link Map} for an
 * object, a {@link java.util.List} for an array, a {@link Number}, a {@link Boolean} or a {@link String} —
 * so a {@code groups} claim is an array and {@code auth_time} a number, never the text of either. The map
 * and everything in it is unmodifiable.
 *
 * @since 1.0
 */
@FunctionalInterface
public interface SessionInfoClaimSource {

    /**
     * Returns the validated claims of a session's ID token, {@code iss} and {@code sub} among them: the view
     * discloses nothing of a map that does not name the session's own.
     *
     * @param idToken the raw ID token the session holds, never {@code null}
     * @return the token's claims by name, each in its native JSON type; never {@code null}
     * @throws TokenValidationException if the token does not validate now — it has expired, or its key is
     *                                  no longer published, for example; the view then discloses no claim
     *                                  of it
     */
    Map<String, Object> claims(String idToken);

    /**
     * The shipped projection: the ID token is validated through the client engine's bridge — signature,
     * {@code iss}, {@code aud}, {@code exp} and {@code iat}, without a {@code nonce}, which a token read
     * back from the session has no flow to compare against — and its claims are then read through
     * {@link TokenValidator#getRawClaims}, the validator's own bounded parser. No claim is cached: every
     * call for a token that can still validate validates and decodes again.
     * <p>
     * <strong>An expired token is validated once.</strong> A session outlives its ID token, and a page that
     * polls the view would otherwise have the validator report the same expired token — a warning and a
     * counted security event — on every poll. The projection therefore remembers the SHA-256 digest of a
     * token the validator refused as expired, for up to {@value ValidatedIdTokenClaims#REMEMBERED_EXPIRED_TOKENS} tokens, and
     * refuses such a token again without validating it. Expiry is final, so the answer cannot change; a
     * token refused for another reason is validated again each time. Calls that overlap the first refusal
     * of a token each validate it: no lock is held across a validation.
     *
     * @param tokenValidator          the validator whose native-claims view is read, never {@code null}
     * @param idTokenValidationBridge the client engine's ID-token bridge over that validator, never
     *                                {@code null}
     * @return the projection
     * @throws NullPointerException if an argument is {@code null}
     */
    static SessionInfoClaimSource validated(TokenValidator tokenValidator,
            IdTokenValidationBridge idTokenValidationBridge) {
        Objects.requireNonNull(tokenValidator, "tokenValidator must not be null");
        Objects.requireNonNull(idTokenValidationBridge, "idTokenValidationBridge must not be null");
        return new ValidatedIdTokenClaims(tokenValidator, idTokenValidationBridge);
    }
}
