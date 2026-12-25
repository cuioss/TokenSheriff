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
 * What a {@link SessionRefreshCoordinator#refreshIfDue(SessionHandle)} did with a session ({@code SESSION-5}).
 * A refused refresh is not an outcome: the refusal itself reaches the caller.
 *
 * @since 1.0
 */
public enum SessionRefreshOutcome {

    /**
     * The engine returned a bundle: the refreshed one or, when a newer grant was stored while the exchange
     * was in flight, that grant's bundle. The handle is unchanged. When the returned bundle carries an ID
     * token other than the one held before, the session's record was rebuilt from it and written while the
     * session still held that ID token; a rebuilt record equal to the held one is not written. When another
     * write replaced the record since the session was resolved, the token's {@code groups}, and its
     * {@code sid} when it carries one, were applied to the record that write left, up to a bounded number of
     * writes; when every one was superseded, or the session no longer holds the ID token, nothing of it was
     * written and the session keeps the record it holds.
     */
    REFRESHED,

    /** The session's access token is not inside the engine's proactive-refresh window; nothing was sent. */
    NOT_DUE,

    /** A refresh of the session was refused moments ago and its back-off has not passed; nothing was sent. */
    BACKING_OFF,

    /**
     * The session holds no tokens, no refresh token, or a sender-constrained (DPoP) bundle, which this module
     * does not refresh, or its {@code iss} is not the issuer of the coordinator's provider metadata; nothing
     * was sent. Also reported when the engine returned no bundle while the handle
     * still names the session — a bundle without a refresh token or a sender-constrained bundle was stored,
     * the token store dropped its entry, or another refresh stored its result, after the coordinator read it; in
     * the last case the session can still be refreshed when its new token is due. For a sender-constrained bundle
     * nothing was sent then either; otherwise a token request may have been sent.
     */
    NOT_REFRESHABLE,

    /**
     * The handle names no session any more, but its session lives: one of the session's last five re-issues — a
     * completed step-up, for one ({@code SESSION-8}) — retired the handle, and the session is reached through
     * the handle the latest one returned. It is reported when the handle was retired by the time the call
     * looked the session up or read its tokens, and nothing was sent then; and when the engine returned no
     * bundle and the handle was retired by then.
     * <p>
     * The caller MUST NOT clear the session cookie on this outcome. The browser may already hold the cookie
     * of the new handle, under the same name, and a clearing {@code Set-Cookie} would remove it and with it
     * the user's access to a session that lives. The request itself carried a cookie that names no session:
     * the caller answers it as it answers a request without a session, and leaves the cookie alone.
     */
    HANDLE_RETIRED,

    /**
     * The handle names no live session, and no live session remembers it as retired: it named none when
     * the call looked the session up, the session ended before its tokens were read or before its rebuilt
     * record was written, or the engine returned no bundle and the handle no longer resolves. A logged-out and an expired session are gone under
     * every handle they had. So is, for this call, a session re-issued more than five times since the handle was
     * current: only the handles of the last five re-issues are known as retired.
     */
    GONE
}
