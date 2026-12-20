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

/**
 * Why a session ended ({@code SESSION-7}): the cause a {@link SessionEndedEvent} carries. Every way a
 * session ends reports exactly one of these causes, once.
 * <p>
 * A write that keeps the session — a {@link SessionBinding#persist(ResolvedSession, SessionRecord) persist},
 * a {@link SessionBinding#reissue(ResolvedSession, SessionRecord) reissue} or a
 * {@link SessionBinding#recordAccess(SessionHandle) recorded access} — is not an end and has no cause.
 *
 * @since 1.0
 */
public enum SessionEndCause {

    /** The session was ended by its handle through {@link SessionBinding#end(SessionHandle)}. */
    LOGOUT,

    /**
     * The session was ended by a back-channel logout: {@link SessionBinding#endAll} ended it because the
     * logout selector named its {@code sid} or its {@code sub}.
     */
    BACK_CHANNEL,

    /**
     * The session reached its absolute or its idle deadline and was evicted: lazily, by a lookup, an access
     * or a keeping write that found it expired; by {@link SessionBinding#sweep()}; by the sweep a new session
     * runs at the total bound; or by the per-subject bound step of a new session, which, when the subject
     * holds its bound, drops the subject's expired sessions first. {@link SessionBinding#endAll} and a
     * refresh that ends the session check no deadline: an expired session they end carries
     * {@link #BACK_CHANNEL} or {@link #REFRESH}.
     */
    EXPIRY,

    /**
     * The session was live and was ended to make room for a new session of the same subject, which held its
     * per-subject bound of live sessions; the oldest sessions by creation order end first.
     */
    BOUND,

    /** The session the browser presented was ended by a new login, which then bound a new session. */
    REPLACED_BY_LOGIN,

    /**
     * A token refresh ended the session: after a refused refresh the session's token store held no entry for
     * it, or the refresh succeeded and its new ID token was not taken — its claims could not be read, or it
     * lacked {@code iss} or {@code sub} or named another issuer or subject than the session — and the handle
     * had not been re-issued since, and the token store, when it could be read, still held that token.
     */
    REFRESH
}
