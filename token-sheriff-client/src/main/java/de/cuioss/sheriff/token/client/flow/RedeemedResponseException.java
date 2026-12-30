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
package de.cuioss.sheriff.token.client.flow;

import de.cuioss.sheriff.token.commons.error.TransportException;
import org.jspecify.annotations.Nullable;

import java.io.Serial;
import java.util.Optional;

/**
 * Signals that the authorization server answered the token request with a success status — so it
 * accepted the request, processed the grant, and <em>redeemed</em> whatever credential was presented
 * — but the response body could not be turned into a usable {@code TokenResponse}.
 * <p>
 * The distinction this type carries is security-relevant and cannot be recovered by the caller: a
 * failure raised <em>before</em> the {@code 2xx} — a connection failure, a DNS failure, an
 * SSRF-blocked target, or a non-success HTTP status — leaves the presented credential untouched at
 * the authorization server, while a failure raised <em>after</em> it means the server has already
 * consumed the grant. On the {@code refresh_token} grant specifically the presented refresh token may
 * by then have been rotated and burned server-side. Callers
 * that must fail closed therefore treat this exception as <strong>presumed redeemed</strong> — see
 * {@link RefreshFlow#classify(Throwable)}, which maps it to
 * {@link RefreshFailureClassification.Kind#REDEEMED}.
 * <p>
 * Two cases differ in what the client knows. A body that could not be read names no successor, so
 * whether the token was rotated is not computable from the client at all, and the classification
 * carries {@link RefreshRedemption#rotationUnknown()}. A body that was parsed and then refused — an
 * unsupported or missing {@code token_type}, a missing access token, or a token that is not bound to
 * the DPoP proof key — may name a refresh token. The exception then carries it, and the classification
 * carries {@link RefreshRedemption#rotated(String)}, so the caller can revoke the token the server
 * issued. The token is in no message, no cause and no {@link #toString()} of this exception, and it is
 * not serialized.
 * <p>
 * "Before the {@code 2xx}" is itself two situations, and only one of them leaves the credential alive:
 * a {@code 4xx} the server attributed to the credential (RFC 6749 §5.2 {@code invalid_grant}) is
 * carried by the sibling {@link CredentialRejectedException} and classified
 * {@link RefreshFailureClassification.Kind#CREDENTIAL_REJECTED} — nothing was redeemed, so there is no
 * successor, but the credential is dead. Everything else there is
 * {@link RefreshFailureClassification.Kind#PRE_REDEMPTION}.
 * <p>
 * It is a {@link TransportException}: a {@code catch (TransportException)} catches it and a documented
 * {@code @throws TransportException} covers it. A caller that needs the pre-/post-redemption
 * distinction catches this narrower type.
 *
 * @since 1.0
 * @author Oliver Wolff
 */
// java:S110 — the inheritance depth comes from the library's exception taxonomy (TransportException
// and its ancestors); this type adds exactly one level to it. The subtype relation is what makes the
// post-redemption signal a TransportException for every catch block, assertThrows and documented
// @throws that names that type; a flattened hierarchy would take it out of every consumer
// catch block for TransportException.
@SuppressWarnings("java:S110")
public class RedeemedResponseException extends TransportException {

    @Serial
    private static final long serialVersionUID = 1L;

    /** The refresh token the refused response named; a live credential, so it is never serialized. */
    private final transient @Nullable String issuedRefreshToken;

    /**
     * @param message the caller-safe detail message
     */
    public RedeemedResponseException(String message) {
        super(message);
        this.issuedRefreshToken = null;
    }

    /**
     * @param message the caller-safe detail message
     * @param cause   the underlying cause
     */
    public RedeemedResponseException(String message, Throwable cause) {
        super(message, cause);
        this.issuedRefreshToken = null;
    }

    private RedeemedResponseException(RedeemedResponseException refusal, String issuedRefreshToken) {
        super(refusal.getMessage(), refusal.getCause());
        setStackTrace(refusal.getStackTrace());
        this.issuedRefreshToken = issuedRefreshToken;
    }

    /**
     * Gives the refusal of a response that was parsed the refresh token that response named.
     *
     * @param refreshToken the {@code refresh_token} of the refused response, or {@code null} or blank
     *                     when it named none
     * @return an exception with the message, cause and stack trace of this one that carries
     *         {@code refreshToken}; this exception itself when {@code refreshToken} is {@code null} or
     *         blank
     */
    RedeemedResponseException carrying(@Nullable String refreshToken) {
        if (refreshToken == null || refreshToken.isBlank()) {
            return this;
        }
        return new RedeemedResponseException(this, refreshToken);
    }

    /**
     * @return the refresh token the refused response named, or empty when the body could not be read
     *         or named none
     */
    Optional<String> issuedRefreshToken() {
        return Optional.ofNullable(issuedRefreshToken);
    }
}
