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
     * The session's tokens were refreshed; the handle is unchanged. When the refresh carried a new ID token,
     * the session's record was rebuilt from it and written through {@link SessionBinding#persist} — unless
     * another write replaced the record while the refresh was in flight: {@code persist} then reports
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
     * excluded from refresh (ADR-0033 Q9); nothing was sent.
     */
    NOT_REFRESHABLE,

    /** The handle names no live session, or the session ended while the refresh was in flight. */
    GONE
}
