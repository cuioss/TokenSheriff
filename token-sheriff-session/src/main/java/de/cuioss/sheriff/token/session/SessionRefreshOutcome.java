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
     * token other than the one held before, the session's record was rebuilt from it; a rebuilt record equal
     * to the held one is not written, and any other is written through {@link SessionBinding#persist} —
     * unless another write replaced the record since the session was resolved: {@code persist} then reports
     * {@link PersistOutcome#SUPERSEDED}, nothing is written, and the session keeps that newer record, with
     * the claims it carries, until a later refresh brings another ID token.
     */
    REFRESHED,

    /** The session's access token is not inside the engine's proactive-refresh window; nothing was sent. */
    NOT_DUE,

    /** A refresh of the session was refused moments ago and its back-off has not passed; nothing was sent. */
    BACKING_OFF,

    /**
     * The session holds no tokens, no refresh token, or a sender-constrained (DPoP) bundle, which is
     * excluded from refresh (ADR-0033 Q9); nothing was sent. Also reported when the engine returned no
     * bundle while the handle still names the session — a bundle without a refresh token was stored, or the
     * token store dropped its entry, after the coordinator read it; a token request may then have been sent.
     */
    NOT_REFRESHABLE,

    /**
     * The handle names no live session: it named none when the call looked the session up, the session
     * ended before its rebuilt record was written, or the engine returned no bundle and the handle no longer
     * resolves.
     */
    GONE
}
