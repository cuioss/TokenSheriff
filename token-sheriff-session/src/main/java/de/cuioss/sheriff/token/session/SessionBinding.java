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

import java.util.Objects;
import java.util.Optional;

/**
 * The session-binding seam of the session layer ({@code SESSION-2}, {@code SESSION-3}; ADR-0033 Q6): how
 * a {@link SessionRecord} is bound to the browser through a {@link SessionHandle}, read back, kept alive,
 * updated, and ended, and how the session's tokens are written while it lives.
 * <p>
 * <strong>One creating write.</strong> {@link #bind} is the only operation that creates a session;
 * {@link #bindReplacing} ends the presented session and then binds as {@link #bind} does.
 * {@link #persist} and {@link #reissue} update a session that already exists and never create one: when
 * the session ended since the caller resolved it, they write nothing and say so, so a refresh or a
 * step-up in flight during a logout cannot bring the session back.
 * <p>
 * <strong>Fixed identity.</strong> A session's {@code iss} and {@code sub} are fixed for its life.
 * {@link #persist} and {@link #reissue} refuse a replacement record that carries another {@code iss} or
 * {@code sub}; another subject gets a session through {@link #bind} only.
 * <p>
 * <strong>Two deadlines.</strong> A session expires at or after the earlier of its absolute deadline
 * (creation plus the configured lifetime) and its idle deadline (last recorded access plus the idle
 * timeout). {@link #resolve} enforces both and extends neither; only {@link #recordAccess} moves the idle
 * deadline, and nothing moves the absolute one. An expired session is evicted, with cause
 * {@link SessionEndCause#EXPIRY}, by these operations when they find it: {@link #resolve},
 * {@link #recordAccess}, {@link #persist}, {@link #reissue}, the lookup of {@link #end}, {@link #bindReplacing}
 * and {@link #storeTokens}, the bounds of {@link #bind} — at the subject's bound it drops the subject's
 * expired sessions, and at the total bound it sweeps once — and {@link #sweep}, which the caller schedules.
 * Its end is therefore announced on the thread of that operation, an ordinary request or write thread
 * included. {@link #endAll} and a refresh that ends the session check no deadline: an expired session still
 * held that they end carries {@link SessionEndCause#BACK_CHANNEL} or {@link SessionEndCause#REFRESH}.
 * <p>
 * <strong>Token custody.</strong> The session's tokens stay in the client engine's
 * {@code TokenLifecycleManager}, keyed by an internal session id that never leaves the binding (ADR-0033
 * Q5). A new grant is written through {@link #storeTokens}, which refuses a session that has ended; a
 * refresh through {@link SessionRefreshCoordinator} also writes the session's tokens, through the engine's
 * {@code TokenLifecycleManager.refreshBearer}, whose write is a compare-and-set against the bundle the refresh
 * started from, so it writes nothing once a clear has removed that bundle. Every
 * way a session ends — {@link #end}, {@link #endAll}, {@link #bindReplacing}, expiry, {@link #sweep}, the
 * per-subject bound of {@link #bind} and a refresh of {@link SessionRefreshCoordinator} that ends the
 * session — clears the session's tokens and rotation family. {@link #tokens} reads the bundle a live
 * session holds, for the server-side caller that acts for it.
 * <p>
 * <strong>The cookie-level seam.</strong> This seam names a session by its handle. A caller that holds the
 * request's {@code Cookie} header and emits {@code Set-Cookie} values works on {@link SessionCookieBinding}
 * ({@code SESSION-9}), whose server-mode implementation is layered over this one.
 * <p>
 * Implementations are framework-agnostic and safe for concurrent use.
 *
 * @since 1.0
 */
public interface SessionBinding {

    /**
     * Creates a session for {@code sessionRecord} and returns the handle the browser presents from now on.
     * <p>
     * When the subject already holds its per-subject bound of sessions, its expired sessions are dropped,
     * then its oldest live sessions by creation order end until it holds fewer than the bound. At the total
     * bound the binding sweeps the expired sessions of every subject once and refuses when the store is
     * still full; it never ends another subject's live session to make room.
     *
     * A binding that remembers the back-channel logouts of the last minutes creates nothing for a login one of
     * them has ended while it completed; the handle then names no session, and {@link #storeTokens} answers
     * {@code false} for it.
     *
     * @param sessionRecord the identity the login established, never {@code null}
     * @return the new session's handle
     * @throws SessionCapacityExceededException if this binding holds its total bound of live sessions
     */
    SessionHandle bind(SessionRecord sessionRecord);

    /**
     * Creates a session for a login made by a browser that still presented a handle ({@code SESSION-4}):
     * first ends the live session {@code presented} names, with cause {@link SessionEndCause#REPLACED_BY_LOGIN},
     * then creates the new session exactly as {@link #bind} does and returns its handle. The browser never
     * keeps a session across a login, so a session fixed on it before the login is gone after it.
     * <p>
     * A handle one of a session's last {@link #reissue re-issues} retired names that session for this end, as for
     * {@link #end}. A presented handle that names no live session — unknown, retired longer ago than the
     * session remembers, or already ended — ends nothing; an expired session it names is evicted as any lookup evicts it, with cause
     * {@link SessionEndCause#EXPIRY}. The replaced session's tokens and rotation family are cleared locally
     * and not revoked at the authorization server. A failed clear of the replaced session is logged and does
     * not fail the login: the replaced session has ended all the same.
     *
     * @param presented     the handle the browser presented with the login, never {@code null}
     * @param sessionRecord the identity the login established, never {@code null}
     * @return the new session's handle
     * @throws SessionCapacityExceededException if this binding holds its total bound of live sessions; the
     *                                          replaced session has ended then all the same
     */
    SessionHandle bindReplacing(SessionHandle presented, SessionRecord sessionRecord);

    /**
     * Resolves the live session a handle names, evicting it when it is expired. Resolving extends
     * neither deadline.
     *
     * @param handle the presented handle, never {@code null}
     * @return the live session, or empty when the handle names none or the session is expired
     */
    Optional<ResolvedSession> resolve(SessionHandle handle);

    /**
     * Records an access to the session — the one event that moves its idle deadline. The recorded instant
     * only moves forward: an instant at or before the last recorded access is ignored. The absolute
     * deadline and the session's record are left as they are.
     *
     * @param handle the handle the request presented, never {@code null}
     * @return {@code true} if the handle named a live session; {@code false} for an unknown or expired
     *         session, which is evicted
     */
    boolean recordAccess(SessionHandle handle);

    /**
     * Replaces the session's record, but only while the stored record still equals the one the caller
     * resolved — a write that keeps the handle. The handle, the last access, both deadlines and the
     * creation order stay; a persist never creates a session.
     * <p>
     * A {@link #recordAccess recorded access} or a {@link #reissue} that kept the record does not
     * supersede the basis: neither changes the record.
     *
     * @param basis       the session as the caller resolved it from this binding, never {@code null}
     * @param replacement the record to hold from now on, never {@code null}
     * @return {@link PersistOutcome#WRITTEN} when the replacement was written, {@link PersistOutcome#GONE}
     *         when the session has ended, {@link PersistOutcome#SUPERSEDED} when its record was replaced
     *         since the resolve
     * @throws IllegalArgumentException if {@code basis} was resolved by another binding, or if
     *                                  {@code replacement} carries another {@code iss} or {@code sub} than
     *                                  the live session; nothing is written then
     */
    PersistOutcome persist(ResolvedSession basis, SessionRecord replacement);

    /**
     * Replaces the session's record and hands out a new handle in one step — the write of a step-up. The
     * write is a compare-and-set: it happens only while the stored record still equals the one the caller
     * resolved and the session still carries the handle the caller resolved it under. A basis whose record
     * a {@link #persist}, a refresh or another re-issue replaced since the resolve, and a snapshot taken under a handle
     * a later re-issue retired — also when that re-issue kept the record — re-issue nothing. The session
     * keeps its identity, its internal id, its deadlines and its last access, and the previous handle
     * resolves nothing from then on.
     *
     * @param basis       the session as the caller resolved it from this binding, never {@code null}
     * @param replacement the record to hold from now on, never {@code null}
     * @return the new handle; empty when the session has ended, when its record was replaced since the
     *         resolve, or when the handle {@code basis} was resolved under was retired — no handle is
     *         registered then
     * @throws IllegalArgumentException if {@code basis} was resolved by another binding, or if
     *                                  {@code replacement} carries another {@code iss} or {@code sub} than
     *                                  the live session; nothing is written then
     */
    Optional<SessionHandle> reissue(ResolvedSession basis, SessionRecord replacement);

    /**
     * Replaces the session's record, hands out a new handle and stores the token bundle of a new grant, all
     * in one step — the write of a step-up that brings its own grant. The compare-and-set is that of
     * {@link #reissue(ResolvedSession, SessionRecord)}. The bundle is written in the same step as the
     * record and the handle, so no record write of a refresh that started on the previous bundle lands
     * between them: such a refresh finds the session holding another ID token and writes nothing.
     * <p>
     * When the token write fails, the session — which holds the new record and whose new handle no caller
     * has received — is ended as {@link #end} ends one, and the failure propagates: no session is left that
     * holds the record of a grant without its tokens.
     *
     * @param basis       the session as the caller resolved it from this binding, never {@code null}
     * @param replacement the record to hold from now on, never {@code null}
     * @param tokens      the token bundle of the new grant, never {@code null}
     * @return the new handle, the session as this call left it, which may have ended since, and the bundle of
     *         the grant this call replaced, which the caller can revoke;
     *         empty when the session has ended, when its record was replaced since the resolve, or when the
     *         handle {@code basis} was resolved under was retired — nothing is written and no handle is
     *         registered then
     * @throws IllegalArgumentException if {@code basis} was resolved by another binding, or if
     *                                  {@code replacement} carries another {@code iss} or {@code sub} than
     *                                  the live session; nothing is written then
     */
    Optional<Reissued> reissue(ResolvedSession basis, SessionRecord replacement, StoredToken tokens);

    /**
     * Ends the session a handle names, with cause {@link SessionEndCause#LOGOUT}, and clears its tokens and
     * rotation family.
     * <p>
     * The session ends exactly once, whatever the clear does. A clear that fails is not reported as an
     * empty result — that would read as a session that held no tokens — but as an
     * {@link IllegalStateException}, thrown after the session has ended: no handle resolves the session
     * any more, while its tokens may still be held in the token store under an id no handle reaches. The
     * exception's message names the class of the failure only, never its message, which a custom token
     * store may fill with token material; for the same reason the failure is not attached as its cause.
     * Nothing retries the clear: a second {@code end} finds no session.
     * <p>
     * A session found expired during the call — at its first lookup or at any later check — is no live
     * session: the call evicts it, clears its tokens like any other end, and returns empty, also when the
     * clear succeeded; the bundle is not handed out. A failed clear of such a session is not swallowed
     * either: the call throws the same {@link IllegalStateException}, after the session has ended.
     * <p>
     * A handle one of a session's last {@link #reissue re-issues} retired still ends that session, and only ends
     * it: a logout sent with the handle the browser held when a step-up re-issued it must not leave the
     * stepped-up session alive. How many retired handles a session remembers is the binding's; the server-mode
     * binding remembers five. A handle retired longer ago names no session and ends nothing.
     *
     * @param handle the presented handle, never {@code null}
     * @return the token bundle the live session held when it ended, for the caller to revoke at the
     *         authorization server; empty when the handle named no live session — an expired session this
     *         call evicted included — or the session held no tokens
     * @throws IllegalStateException if the session ended — or, found expired, was evicted by this call — but
     *                               clearing its tokens failed, so they may still be held in the token store
     */
    Optional<StoredToken> end(SessionHandle handle);

    /**
     * Ends every session a back-channel logout selector names — the sessions of the issuer's {@code sid}
     * for {@code BySession}, the sessions of the issuer's {@code sub} for {@code BySubject} — and clears
     * their tokens and rotation families. Each ended session ends with cause
     * {@link SessionEndCause#BACK_CHANNEL}.
     * <p>
     * Nothing is revoked: the authorization server has already ended the session it told the binding about,
     * so the tokens are cleared locally only. When no session holds the {@code sid} and the selector names a
     * subject, that subject's sessions without a {@code sid} are ended.
     *
     * @param selector the logout selector, never {@code null}
     * @return the number of sessions ended and cleared of their tokens; a session whose tokens could not be
     *         cleared has ended too, but is not counted
     */
    int endAll(LogoutSessionSelector selector);

    /**
     * Writes a token bundle for the session a handle names, but only while the session is live. The write
     * is ordered against every way the session ends: a session that ended before the write finds nothing,
     * and a session that ends after it clears what the write stored.
     *
     * @param handle the presented handle, never {@code null}
     * @param token  the token bundle to hold for the session, never {@code null}
     * @return {@code true} if the bundle was written; {@code false} when the handle names no live session
     */
    boolean storeTokens(SessionHandle handle, StoredToken token);

    /**
     * Reads the token bundle a live session holds, for the server-side caller that acts for the session: the
     * relay of its access token, or the validated claims of its ID token ({@code SESSION-10}). The bundle
     * never goes to the browser.
     * <p>
     * The session is judged at a fresh instant: a session that ended or expired since it was resolved holds
     * no tokens for this call, whatever the token store still holds. A snapshot taken under a handle a
     * {@link #reissue} has retired since reads nothing: the grant a step-up installed is read only by a
     * caller that resolved the re-issued handle. The read moves no deadline.
     *
     *
     * @param session the session as the caller resolved it from this binding, never {@code null}
     * @return the bundle the session holds now; empty when the session has ended or expired, when a re-issue
     *         has retired the handle it was resolved under, or when it holds none
     * @throws IllegalArgumentException if {@code session} was resolved by another binding
     */
    Optional<StoredToken> tokens(ResolvedSession session);

    /**
     * Ends every expired session and clears its tokens and rotation family. The binding starts no thread
     * and no timer; the caller schedules the sweep.
     *
     * @return the number of sessions ended
     */
    int sweep();

    /**
     * A session re-issued with the tokens of a new grant.
     *
     * @param handle         the handle the browser presents from now on, never {@code null}
     * @param session        the session as this write left it, never {@code null}. It may have ended since: the
     *                       write took place all the same, and the replaced grant is still to be revoked
     * @param replacedTokens the bundle of the grant the session held until then; {@code null} when it held
     *                       none, or held the same grant. It is still valid at the authorization server, and
     *                       nothing holds it any more
     * @since 1.0
     */
    record Reissued(SessionHandle handle, ResolvedSession session, @Nullable StoredToken replacedTokens) {

        /**
         * @throws NullPointerException if {@code handle} or {@code session} is {@code null}
         */
        public Reissued {
            Objects.requireNonNull(handle, "handle must not be null");
            Objects.requireNonNull(session, "session must not be null");
        }
    }
}
