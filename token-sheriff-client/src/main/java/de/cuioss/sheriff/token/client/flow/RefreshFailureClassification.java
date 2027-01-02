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

import org.jspecify.annotations.Nullable;

import java.util.Objects;

/**
 * What a refused refresh means for the presented refresh token, as
 * {@link RefreshFlow#classify(Throwable)} decides it.
 * <p>
 * The disposition a caller owes a refusal is not derivable from the exception type it caught, because
 * structurally different situations all surface as "the refresh failed". This type is the one place that
 * describes them; the types that raise or carry a refusal refer to it:
 * <ul>
 *   <li>{@link Kind#PRE_REDEMPTION} — the client has no evidence that the authorization server processed
 *       the grant: a connection failure, a DNS failure, an SSRF-blocked target, a {@code 5xx}, a refused
 *       client authentication, or any other {@code 4xx} the server attributed neither to the refresh
 *       token nor to the requested scope or resource. It keeps the
 *       presented token locally and the session must be left alone. Keeping it locally is not
 *       server-side validity: a token request is a non-idempotent {@code POST}, so after a connection
 *       failure or a {@code 5xx} the server may already have rotated the token while the client never
 *       saw the response, and the next refresh can then be refused. Quarantining here would still
 *       destroy a working session over a transient network fault in the common case.</li>
 *   <li>{@link Kind#SCOPE_REFUSED} — the authorization server judged the requested scope or resource and
 *       refused it (RFC 6749 §5.2 {@code invalid_scope} or RFC 8707 {@code invalid_target} on a client-error
 *       status). The server answered with an
 *       error, not a grant, so it issued no new token and the client has no evidence that the presented
 *       token was rotated; the client keeps it and the session is kept. The refusal says nothing about
 *       whether the presented token itself is still valid — the server judged the request, not
 *       necessarily the credential — so a later refresh can still be refused as
 *       {@link Kind#CREDENTIAL_REJECTED}. The answer depends on the request, not on network
 *       conditions, so no retry of the same request will change it. A refused RFC 8707 resource
 *       indicator ({@code invalid_target} on a client-error status) is classified here too: the server
 *       judged the request, not the credential, so it is the same situation and has no separate
 *       kind.</li>
 *   <li>{@link Kind#CREDENTIAL_REJECTED} — the authorization server looked at the presented refresh
 *       token and declared it invalid (RFC 6749 §5.2 {@code invalid_grant} on a client-error status).
 *       Nothing was redeemed and nothing was rotated, so there is no successor and nothing to revoke —
 *       but the credential is dead and no retry will revive it, so the session must be cleared.</li>
 *   <li>{@link Kind#REDEEMED} — the authorization server answered a success status, and therefore
 *       consumed the grant, before a client-side check refused the result: the response could not be
 *       read, was parsed and refused, or held a token that failed a check. The presented token may
 *       have been rotated and burned server-side; the carried {@link RefreshRedemption} says what is
 *       known about that, including the {@link RefreshRedemption#rotationUnknown()} state where it is
 *       not computable at all.</li>
 * </ul>
 * A refresh-token family's reuse or already-revoked refusal
 * ({@link de.cuioss.sheriff.token.client.token.RefreshTokenFamilyRevokedException}) is not a
 * situation of its own. It is mapped onto the two session-ending kinds by what the authorization server has
 * already done: {@link Kind#REDEEMED} when the family refused a rotation the server had already
 * performed, with the successor it issued as the revocation target, and {@link Kind#CREDENTIAL_REJECTED}
 * when the family refused outside any exchange, where nothing was redeemed. It never maps to
 * {@link Kind#PRE_REDEMPTION} or {@link Kind#SCOPE_REFUSED}.
 * <p>
 * The kinds are mutually exclusive and exhaustive. What each one owes the session is published in
 * {@link de.cuioss.sheriff.token.client.lifecycle.RefreshDisposition}. A caller dispatching on
 * {@link #kind()} itself should use a switch <em>expression</em>, which the compiler checks for
 * exhaustiveness: a switch statement over an enum is not checked, so without a failing default arm a
 * further state added later would fall through silently to the session-preserving default.
 *
 * @param kind       which of the situations produced the refusal; never {@code null}
 * @param redemption what the authorization server did to the presented refresh token, carried
 *                   <em>only</em> on {@link Kind#REDEEMED}. It is {@code null} on every other kind
 *                   because nothing was redeemed there — an absence that means "no redemption
 *                   happened", never "a redemption happened whose state was lost". The canonical
 *                   constructor rejects both disagreeing pairings, so no instance that contradicts its
 *                   own kind is constructible through any entry point
 * @since 1.0
 * @author Oliver Wolff
 * @see <a href="https://www.rfc-editor.org/rfc/rfc6749#section-5.2">RFC 6749 §5.2 - Error Response</a>
 */
public record RefreshFailureClassification(Kind kind, @Nullable RefreshRedemption redemption) {

    /**
     * The mutually exclusive situations a refused refresh can be in, ordered from the least to
     * the most that the authorization server did with the presented credential.
     * <p>
     * <strong>Mirrored in the disposition table and the specification.</strong> Each constant selects a
     * row of {@link de.cuioss.sheriff.token.client.lifecycle.RefreshDisposition}, and the constants and
     * their disposition are reproduced as the refusal-kind table in
     * {@code doc/client/specification/token-handling.adoc} and the rows of {@code CLIENT-38} in
     * {@code doc/client/requirements.adoc}. Both are hand-authored, not
     * generated: adding, removing or renaming a constant here requires updating
     * {@link de.cuioss.sheriff.token.client.lifecycle.RefreshDisposition} and both documents in the same
     * change, or the specification goes silently stale.
     *
     * @since 1.0
     */
    public enum Kind {

        /**
         * The client has no evidence that the authorization server processed the grant, so it keeps
         * the presented refresh token locally and leaves the session intact. After a connection
         * failure or a {@code 5xx} the server may nevertheless already have rotated the token, in
         * which case the next refresh is refused.
         */
        PRE_REDEMPTION,

        /**
         * The authorization server refused the requested scope ({@code invalid_scope}) or a requested
         * RFC 8707 resource indicator ({@code invalid_target}) with an error rather than a grant, so it
         * issued no new token and the client has no evidence that the presented refresh token was
         * rotated. The client keeps the token locally and the session is kept; the refusal does not
         * establish that the token is still valid server-side. Unlike {@link #PRE_REDEMPTION} the
         * refusal is not transient: repeating the same request will not change the answer, so no retry
         * is owed.
         */
        SCOPE_REFUSED,

        /**
         * The authorization server refused the presented refresh token as invalid without processing
         * the grant. Nothing was rotated, so there is no successor to revoke, but the credential is
         * dead and the session must be cleared. Also the kind of a revoked refresh-token family's
         * refusal raised outside any exchange, which likewise redeemed nothing.
         */
        CREDENTIAL_REJECTED,

        /**
         * The authorization server processed the grant — and therefore redeemed the presented refresh
         * token — before the refusal was raised. The carried {@link RefreshRedemption} says whether a
         * successor is known. Also the kind of a refresh-token family's reuse or already-revoked
         * refusal of a rotation the server had already performed.
         */
        REDEEMED
    }

    /**
     * Rejects the two pairings the type's own contract declares impossible.
     *
     * @throws NullPointerException     when {@code kind} is {@code null}
     * @throws IllegalArgumentException when {@code kind} is {@link Kind#REDEEMED} and no redemption is
     *                                  supplied — a redeemed classification with no state would read
     *                                  downstream as "nothing is known", which is the pre-redemption
     *                                  disposition and the exact inversion this type prevents
     * @throws IllegalArgumentException when a redemption is supplied on a kind other than
     *                                  {@link Kind#REDEEMED} — no redemption happened there, so the
     *                                  state would be fabricated
     */
    public RefreshFailureClassification {
        Objects.requireNonNull(kind, "kind must not be null");
        if (kind == Kind.REDEEMED && redemption == null) {
            throw new IllegalArgumentException("REDEEMED must carry the redemption it was raised under");
        }
        if (kind != Kind.REDEEMED && redemption != null) {
            throw new IllegalArgumentException(
                    "only REDEEMED carries a redemption; " + kind + " redeemed nothing");
        }
    }

    /**
     * @return the classification for a failure with no evidence that the authorization server
     *         processed the grant, keeping the presented refresh token locally (the server may still
     *         have rotated it after a connection failure or a {@code 5xx})
     */
    public static RefreshFailureClassification preRedemption() {
        return new RefreshFailureClassification(Kind.PRE_REDEMPTION, null);
    }

    /**
     * @return the classification for a refresh the authorization server refused over the requested
     *         scope or a requested resource indicator with an error rather than a grant, keeping the presented refresh token locally (the
     *         refusal does not establish that the token is still valid server-side)
     */
    public static RefreshFailureClassification scopeRefused() {
        return new RefreshFailureClassification(Kind.SCOPE_REFUSED, null);
    }

    /**
     * @return the classification for a refresh token the authorization server declared invalid without
     *         redeeming it
     */
    public static RefreshFailureClassification credentialRejected() {
        return new RefreshFailureClassification(Kind.CREDENTIAL_REJECTED, null);
    }

    /**
     * @param redemption what the authorization server did to the presented refresh token; must not be
     *                   {@code null}
     * @return the classification for a refusal raised after the authorization server redeemed the
     *         presented refresh token
     * @throws NullPointerException when {@code redemption} is {@code null}
     */
    public static RefreshFailureClassification redeemed(RefreshRedemption redemption) {
        Objects.requireNonNull(redemption, "redemption must not be null");
        return new RefreshFailureClassification(Kind.REDEEMED, redemption);
    }
}
