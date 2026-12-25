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

import de.cuioss.sheriff.token.client.lifecycle.StoredToken;
import de.cuioss.sheriff.token.client.logout.LogoutSessionSelector;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * The cookie-level session-binding seam ({@code SESSION-9}; ADR-0033 Q6): the raw request {@code Cookie}
 * header in, {@code Set-Cookie} header values out, and no handle, no store and no HTTP type in between.
 * <p>
 * <strong>Why a second seam.</strong> {@link SessionBinding} names a session by its {@link SessionHandle},
 * which presupposes a server-side store the handle resolves in. A binding that seals the session into the
 * cookie itself has no handle to offer. This seam describes only what every mode can do — bind a session to
 * the browser, read it back from a request, update it, and end it — so the step-up
 * ({@link SessionStepUp}, {@code SESSION-8}) and the session-info view ({@link SessionInfoView},
 * {@code SESSION-10}) are written once above it. The module ships the server-mode implementation,
 * {@link ServerSessionCookieBinding}, layered over a {@link SessionBinding}; a sealed-cookie binding stays
 * with the consumer that needs it and implements this interface, building its snapshots through
 * {@link ResolvedSession#of}. A binding that keeps no store attaches what it unsealed from the cookie as
 * the snapshot's binding state and reads it back through {@link ResolvedSession#bindingState} when the
 * snapshot returns as the basis of {@link #persist}, {@link #reissue} or {@link #tokens}.
 * <p>
 * <strong>One creating write.</strong> {@link #bind} is the only operation that creates a session.
 * {@link #persist} and {@link #reissue} update a session that already exists and never create one: an
 * implementation that can observe that the session ended since the caller resolved it writes nothing and
 * says so, so a refresh or a step-up in flight during a logout cannot bring the session back. Whether an
 * implementation can observe it is a property of its mode and is stated on the implementation.
 * <p>
 * <strong>Token material.</strong> A login and a step-up each bring a new grant, so {@link #bind} and
 * {@link #reissue} take the grant's token bundle with the record and bind both in one call. No token ever
 * appears in a {@code Set-Cookie} value of the server-mode binding; a sealed-cookie binding emits an
 * authenticated-encrypted value.
 * <p>
 * <strong>Ending on behalf of the identity provider.</strong> {@link #endAll} serves a back-channel logout.
 * A binding without a server-side index cannot reach another browser's cookie; it reports
 * {@link IdpTermination#UNSUPPORTED} from {@link #idpTermination()}, so a back-channel endpoint answers
 * {@code 404} instead of reporting an end that never happened.
 * <p>
 * Implementations are framework-agnostic and safe for concurrent use.
 *
 * @since 1.0
 */
public interface SessionCookieBinding {

    /**
     * Creates a session for a login and binds it to the browser — the login's write. A live session the
     * request's cookie names is ended first, so the browser never keeps a session across a login
     * ({@code SESSION-4}).
     *
     * @param cookieHeader  the raw {@code Cookie} header of the request that completes the login, may be
     *                      absent
     * @param sessionRecord the identity the login established, never {@code null}
     * @param tokens        the token bundle of the login's grant, never {@code null}
     * @return the session as bound and the {@code Set-Cookie} values that carry it; empty when the session
     *         ended again before its tokens were held, or when a back-channel logout ended the login while it
     *         completed, in which case nothing is bound
     * @throws SessionCapacityExceededException if the binding holds its bound of live sessions
     */
    Optional<BoundSession> bind(@Nullable String cookieHeader, SessionRecord sessionRecord, StoredToken tokens);

    /**
     * Resolves the live session a request carries. Resolving extends no deadline: a caller that only reads
     * the session — the session-info view, for one — does not keep it alive.
     *
     * @param cookieHeader the raw request {@code Cookie} header, may be absent
     * @return the live session; empty when the request carries none, or it is unreadable or expired
     */
    Optional<ResolvedSession> resolve(@Nullable String cookieHeader);

    /**
     * Records an access to the session a request carries — the one event that moves its idle deadline.
     *
     * @param cookieHeader the raw {@code Cookie} header of a request the caller let through, may be absent
     * @return the {@code Set-Cookie} values the binding needs emitted so the access is remembered, possibly
     *         none; never a value carrying token material in the clear
     */
    List<String> recordAccess(@Nullable String cookieHeader);

    /**
     * Replaces the session's record without re-issuing what the browser holds — the write of a refresh. It
     * never creates a session.
     *
     * @param basis       the session as the caller resolved it from this binding, never {@code null}
     * @param replacement the record to hold from now on, never {@code null}
     * @return the outcome, and the {@code Set-Cookie} values a written replacement needs emitted, possibly
     *         none
     * @throws IllegalArgumentException if {@code basis} was resolved by another binding, or if
     *                                  {@code replacement} carries another {@code iss} or {@code sub} than
     *                                  the session; nothing is written then
     */
    PersistResult persist(ResolvedSession basis, SessionRecord replacement);

    /**
     * Replaces the session's record and its token bundle and re-issues what the browser holds — the write
     * of a step-up. It never creates a session, and the session keeps its identity: only the browser-facing
     * value changes, and the value the browser held before names no session from then on where the mode can
     * enforce that.
     *
     * @param basis       the session as the caller resolved it from this binding, never {@code null}
     * @param replacement the record to hold from now on, never {@code null}
     * @param tokens      the token bundle of the step-up's grant, never {@code null}
     * @return the session as re-issued, the {@code Set-Cookie} values that carry it and the bundle of the
     *         grant this call replaced, which the caller can revoke; empty when the
     *         implementation observed that the session has ended, or that it is no longer the session the
     *         caller resolved — nothing is written then. A session that ends after the write does not make the
     *         answer empty: the caller is still owed the grant the write replaced
     * @throws IllegalArgumentException if {@code basis} was resolved by another binding, or if
     *                                  {@code replacement} carries another {@code iss} or {@code sub} than
     *                                  the session; nothing is written then
     */
    Optional<BoundSession> reissue(ResolvedSession basis, SessionRecord replacement, StoredToken tokens);

    /**
     * Reads the token bundle a live session holds, for the server-side caller that acts for the session.
     * The bundle never goes to the browser.
     * <p>
     * A binding that can tell that the cookie {@code session} was resolved from has been replaced by a
     * {@link #reissue} since answers empty, so a request sent with the previous cookie does not read the
     * grant of a step-up that completed beside it; the server-mode binding does.
     *
     * @param session the session as the caller resolved it from this binding, never {@code null}
     * @return the bundle the session holds now; empty when the session has ended or expired, when the
     *         binding observed that its cookie was replaced, or when it holds none
     * @throws IllegalArgumentException if {@code session} was resolved by another binding
     */
    Optional<StoredToken> tokens(ResolvedSession session);

    /**
     * Ends the session a request carries. The caller emits {@link #clearingSetCookieHeaders()} with its
     * answer whatever this returns, so a stale cookie is cleared too.
     * <p>
     * A binding that can tell which session a cookie named until a {@link #reissue} replaced it ends that
     * session for the replaced cookie too, so that a logout sent beside a step-up is not lost; the
     * server-mode binding does, for the cookies the last five re-issues replaced. A binding without server-side
     * state cannot, and ends nothing but what the browser then drops.
     *
     * @param cookieHeader the raw request {@code Cookie} header, may be absent
     * @return the token bundle the live session held when it ended, for the caller to revoke at the
     *         authorization server; empty when the request carried no live session or the session held no
     *         tokens
     * @throws IllegalStateException if the session ended but clearing its tokens failed
     */
    Optional<StoredToken> end(@Nullable String cookieHeader);

    /**
     * Ends every session a back-channel logout selector names: the sessions of the issuer's {@code sid}, or
     * the sessions of the issuer's {@code sub}. Nothing is revoked at the authorization server.
     *
     * @param selector the logout selector, never {@code null}
     * @return the number of sessions ended and cleared of their tokens; always {@code 0} when {@link #idpTermination()} reports
     *         {@link IdpTermination#UNSUPPORTED}
     */
    int endAll(LogoutSessionSelector selector);

    /**
     * @return whether this binding can end a session on behalf of the identity provider, never {@code null}
     */
    IdpTermination idpTermination();

    /**
     * Builds every {@code Set-Cookie} value that clears a cookie this binding sets. A logout emits them even
     * when no live session resolved.
     *
     * @return the clearing {@code Set-Cookie} values, never empty
     */
    List<String> clearingSetCookieHeaders();

    /**
     * Whether a binding can end a session the identity provider names in a back-channel logout.
     *
     * @since 1.0
     */
    enum IdpTermination {

        /** The binding holds a server-side index and ends the sessions a selector names. */
        SUPPORTED,

        /**
         * The binding holds no server-side index and cannot reach another browser's cookie; a back-channel
         * logout endpoint over it answers {@code 404}.
         */
        UNSUPPORTED
    }

    /**
     * A session as bound or re-issued, and the {@code Set-Cookie} values the caller emits so the browser
     * carries it.
     *
     * @param session          the session as bound, never {@code null}
     * @param setCookieHeaders the {@code Set-Cookie} values to emit, never {@code null}; copied
     * @param replacedTokens   the bundle of the grant a {@link #reissue} replaced; {@code null} when the
     *                         session held none, or held the same grant, and for a {@link #bind}
     * @since 1.0
     */
    record BoundSession(ResolvedSession session, List<String> setCookieHeaders,
    @Nullable StoredToken replacedTokens) {

        /**
         * A bound session that replaced no grant.
         *
         * @param session          the session as bound, never {@code null}
         * @param setCookieHeaders the {@code Set-Cookie} values to emit, never {@code null}; copied
         */
        public BoundSession(ResolvedSession session, List<String> setCookieHeaders) {
            this(session, setCookieHeaders, null);
        }

        /**
         * Rejects absent components and copies the list.
         *
         * @throws NullPointerException if a component is {@code null} or the list holds a {@code null}
         */
        public BoundSession {
            Objects.requireNonNull(session, "session must not be null");
            setCookieHeaders = List.copyOf(Objects.requireNonNull(setCookieHeaders,
                    "setCookieHeaders must not be null"));
        }

        /**
         * Names the number of cookies only: a {@code Set-Cookie} value is the session's credential and must
         * not reach a log line.
         *
         * @return a representation that carries no cookie value
         */
        @Override
        public String toString() {
            return "BoundSession[session=" + session + ", setCookieHeaders=" + setCookieHeaders.size() + "]";
        }
    }

    /**
     * The answer of {@link #persist}: its outcome and the {@code Set-Cookie} values a written replacement
     * needs emitted.
     *
     * @param outcome          what the write found, never {@code null}
     * @param setCookieHeaders the {@code Set-Cookie} values to emit, never {@code null}; empty unless the
     *                         outcome is {@link PersistOutcome#WRITTEN}, and empty then too for a binding
     *                         whose update the browser does not see; copied
     * @since 1.0
     */
    record PersistResult(PersistOutcome outcome, List<String> setCookieHeaders) {

        /**
         * Rejects absent components and copies the list.
         *
         * @throws NullPointerException if a component is {@code null} or the list holds a {@code null}
         */
        public PersistResult {
            Objects.requireNonNull(outcome, "outcome must not be null");
            setCookieHeaders = List.copyOf(Objects.requireNonNull(setCookieHeaders,
                    "setCookieHeaders must not be null"));
        }

        /**
         * Names the number of cookies only, as {@link BoundSession#toString()} does.
         *
         * @return a representation that carries no cookie value
         */
        @Override
        public String toString() {
            return "PersistResult[outcome=" + outcome + ", setCookieHeaders=" + setCookieHeaders.size() + "]";
        }
    }
}
