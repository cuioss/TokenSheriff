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
package de.cuioss.sheriff.token.bff.quarkus;

import de.cuioss.sheriff.token.session.SessionEndedEvent;
import de.cuioss.sheriff.token.session.SessionEndedListener;
import org.jspecify.annotations.Nullable;

import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * What the extension keeps per session beside the session module's record, in this process: the values the
 * application's {@link SessionAugmentor}s added at login ({@code BFF-6}), and the instant the session's
 * tokens were last refreshed or their refresh was last refused, which bounds how often a token request is sent
 * for it ({@code BFF-10}). Both are keyed by the
 * session's reference, which is unique within the one session binding the extension has.
 *
 * <h2>Where an entry goes</h2>
 * <ul>
 *   <li><strong>Session end.</strong> The table is a {@link SessionEndedListener} of the binding: whatever
 *       ends a session — logout, back-channel logout, expiry, a bound, a new login, a refused refresh —
 *       drops both entries.</li>
 *   <li><strong>A session that ended while its login completed.</strong> The values are stored after the
 *       session is bound, so an end in between would be announced before there is anything to drop. The
 *       caller checks that the session still lives after storing and {@linkplain #forget(long) drops} the
 *       values when it does not.</li>
 *   <li><strong>Refresh instants above the bound.</strong> As many are kept as the session store holds
 *       sessions, so none of a live session is dropped; the bound holds when an end was not announced, and
 *       the oldest is then dropped for a new one.</li>
 *   <li><strong>Restart.</strong> Nothing is kept across one. {@link SessionGate} does not admit a session
 *       whose values are missing when the application has an augmentor.</li>
 * </ul>
 * The class is thread-safe.
 *
 * @since 1.0
 */
final class SessionSideTable implements SessionEndedListener {

    /** The time after a refresh, or a refused one, in which no token request is sent for the session. */
    static final Duration MIN_REFRESH_INTERVAL = Duration.ofSeconds(30);

    private final InstantSource clock;

    /** The most refresh instants kept: the most sessions the session store holds. */
    private final int maxRefreshEntries;

    /** Guarded by {@code this}. */
    private final Map<Long, Map<String, Object>> values = new LinkedHashMap<>();

    /** Insertion-ordered, oldest first; guarded by {@code this}. */
    private final Map<Long, Instant> refreshedAt = new LinkedHashMap<>();

    /**
     * @param clock             the clock the refresh interval is measured on
     * @param maxRefreshEntries the most refresh instants kept: the bound of the session store and the
     *                          requests that can record an instant at the same time, so that no instant
     *                          of a live session is dropped
     */
    SessionSideTable(InstantSource clock, int maxRefreshEntries) {
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
        this.maxRefreshEntries = maxRefreshEntries;
    }

    /**
     * Stores the values of a session's login, replacing none: a reference names one session only.
     *
     * @param sessionReference the session's reference
     * @param augmented        the values; copied
     */
    synchronized void remember(long sessionReference, Map<String, Object> augmented) {
        values.put(sessionReference, Map.copyOf(augmented));
    }

    /**
     * @param sessionReference the session's reference
     * @return the values stored at the session's login; {@code null} when none are held
     */
    synchronized @Nullable Map<String, Object> valuesOf(long sessionReference) {
        return values.get(sessionReference);
    }

    /**
     * @param sessionReference the session's reference
     * @return whether a token request may be sent for the session now: none was sent within
     *         {@link #MIN_REFRESH_INTERVAL}
     */
    synchronized boolean mayRefresh(long sessionReference) {
        Instant last = refreshedAt.get(sessionReference);
        return last == null || !clock.instant().isBefore(last.plus(MIN_REFRESH_INTERVAL));
    }

    /**
     * Records that a token request was sent for the session now, answered or refused.
     *
     * @param sessionReference the session's reference
     */
    synchronized void refreshed(long sessionReference) {
        // Removed first, so that the entry moves to the young end.
        refreshedAt.remove(sessionReference);
        if (refreshedAt.size() >= maxRefreshEntries) {
            refreshedAt.remove(refreshedAt.keySet().iterator().next());
        }
        refreshedAt.put(sessionReference, clock.instant());
    }

    /**
     * Drops the instant recorded for a session, and nothing else of it: for a cookie that names no session
     * any more after its refresh, whether the session ended or a step-up retired the handle.
     *
     * @param sessionReference the session's reference
     */
    synchronized void notRefreshed(long sessionReference) {
        refreshedAt.remove(sessionReference);
    }

    /**
     * Drops what is kept for a session.
     *
     * @param sessionReference the session's reference
     */
    synchronized void forget(long sessionReference) {
        values.remove(sessionReference);
        refreshedAt.remove(sessionReference);
    }

    @Override
    public void sessionEnded(SessionEndedEvent event) {
        forget(event.sessionReference());
    }

    /** @return the number of sessions values are held for */
    synchronized int valueEntries() {
        return values.size();
    }

    /** @return the number of refresh instants held */
    synchronized int refreshEntries() {
        return refreshedAt.size();
    }
}
