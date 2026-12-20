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
 * The answer of {@link SessionBinding#persist(ResolvedSession, SessionRecord)} ({@code SESSION-3}): the
 * replacement was written, the session was gone, or its record had been replaced since the caller
 * resolved it. Only {@link #WRITTEN} wrote anything; a persist never creates a session.
 *
 * @since 1.0
 */
public enum PersistOutcome {

    /** The session still held the resolved record; the replacement has been written. */
    WRITTEN,

    /**
     * The session no longer exists — it was ended, ended by a logout selector, evicted on expiry, swept,
     * or ended under the per-subject bound after the caller resolved it. Nothing was written, and the
     * caller treats the session as ended.
     */
    GONE,

    /**
     * The session lives on, but another write — a {@link SessionBinding#persist(ResolvedSession, SessionRecord)
     * persist}, a {@link SessionBinding#reissue(ResolvedSession, SessionRecord) reissue} or a refresh by
     * {@link SessionRefreshCoordinator} — replaced its record since the caller resolved it. Nothing was
     * written, the later record stays, and the caller must not end the session.
     */
    SUPERSEDED
}
