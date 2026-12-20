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
     * or the token store dropped its entry, after the coordinator read it. For a sender-constrained bundle
     * nothing was sent then either; otherwise a token request may have been sent.
     */
    NOT_REFRESHABLE,

    /**
     * The handle names no live session: it named none when the call looked the session up, the session
     * ended before its rebuilt record was written, or the engine returned no bundle and the handle no longer
     * resolves.
     */
    GONE
}
