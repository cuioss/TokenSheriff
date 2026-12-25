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
package de.cuioss.sheriff.token.session.internal;

import de.cuioss.sheriff.token.session.SessionRecord;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * One session as the {@link InMemorySessionStore} holds it: the {@link SessionRecord} plus the
 * store-side state that is deliberately not a component of the record — the internal session id, the
 * digest of the current handle, the generation of that handle, the order in which the session was
 * created, its absolute deadline and its last access.
 * <p>
 * An entry is immutable. A write that keeps the session — a record replace, a handle re-issue or a
 * recorded access — stores a new entry derived from the previous one, which keeps the internal id, the
 * creation order and the absolute deadline. Only a handle re-issue advances the handle generation, so a
 * snapshot taken under a handle that a later re-issue retired can be told apart from one taken under the
 * current handle, even when the re-issue kept the record. An entry handed out by the store is therefore a
 * consistent snapshot of the session at the moment it was read.
 * <p>
 * {@link #toString()} names neither the internal id nor the handle digest nor any claim value.
 *
 * @since 1.0
 */
public final class SessionEntry {

    /** How many of the handles its re-issues retired a session remembers, the latest ones. */
    public static final int REMEMBERED_RETIRED_HANDLES = 5;

    private final String internalSessionId;
    private final SessionRecord sessionRecord;
    private final Handles handles;
    private final long creationOrder;
    private final Instant absoluteDeadline;
    private final Instant lastAccess;

    /**
     * Creates the entry of a new session: its first handle is generation {@code 0}.
     */
    SessionEntry(String internalSessionId, SessionRecord sessionRecord, String handleDigest, long creationOrder,
            Instant absoluteDeadline, Instant lastAccess) {
        this(internalSessionId, sessionRecord, new Handles(handleDigest, List.of(), 0L), creationOrder, absoluteDeadline,
                lastAccess);
    }

    private SessionEntry(String internalSessionId, SessionRecord sessionRecord, Handles handles, long creationOrder,
            Instant absoluteDeadline, Instant lastAccess) {
        this.internalSessionId = Objects.requireNonNull(internalSessionId, "internalSessionId must not be null");
        this.sessionRecord = Objects.requireNonNull(sessionRecord, "sessionRecord must not be null");
        this.handles = handles;
        this.creationOrder = creationOrder;
        this.absoluteDeadline = Objects.requireNonNull(absoluteDeadline, "absoluteDeadline must not be null");
        this.lastAccess = Objects.requireNonNull(lastAccess, "lastAccess must not be null");
    }

    /**
     * @return the internal session id: the key of the session's tokens in the client engine, never
     *         handed to the browser
     */
    public String internalSessionId() {
        return internalSessionId;
    }

    /**
     * @return the session's record
     */
    public SessionRecord sessionRecord() {
        return sessionRecord;
    }

    /**
     * @return the generation of the session's current handle: {@code 0} for the handle the session was
     *         created with, advanced by one on every handle re-issue and by nothing else
     */
    public long handleGeneration() {
        return handles.generation();
    }

    /**
     * @return the position of the session in the store's creation order; a smaller value was created
     *         earlier, and every write that keeps the session keeps it
     */
    public long creationOrder() {
        return creationOrder;
    }

    /**
     * @return the instant the session's lifetime ends, whatever its activity
     */
    public Instant absoluteDeadline() {
        return absoluteDeadline;
    }

    /**
     * @return the instant of the session's last recorded access; its creation instant until an access is
     *         recorded
     */
    public Instant lastAccess() {
        return lastAccess;
    }

    /**
     * The idle deadline saturates at {@link Instant#MAX}: a last access so late that adding the idle timeout
     * would pass the end of the time line yields {@link Instant#MAX} instead of failing, so a session that
     * was accepted at creation stays evaluable after any later access. The absolute deadline is checked
     * independently and is not affected.
     *
     * @param idleTimeout the idle timeout in force
     * @return the instant the session expires when no further access is recorded
     */
    public Instant idleDeadline(Duration idleTimeout) {
        if (idleTimeout.compareTo(Duration.between(lastAccess, Instant.MAX)) >= 0) {
            return Instant.MAX;
        }
        return lastAccess.plus(idleTimeout);
    }

    /**
     * Whether the session is expired at {@code now}: at or after the earlier of its absolute deadline and
     * its idle deadline. Both deadlines are inclusive of the boundary.
     *
     * @param now         the instant to evaluate at
     * @param idleTimeout the idle timeout in force
     * @return {@code true} if the session is expired
     */
    public boolean isExpiredAt(Instant now, Duration idleTimeout) {
        return !now.isBefore(absoluteDeadline) || !now.isBefore(idleDeadline(idleTimeout));
    }

    /**
     * @param idleTimeout the idle timeout in force
     * @return the instant from which on {@link #isExpiredAt} holds when no further access is recorded: the
     *         earlier of the two deadlines
     */
    Instant expiresAt(Duration idleTimeout) {
        Instant idleDeadline = idleDeadline(idleTimeout);
        return idleDeadline.isBefore(absoluteDeadline) ? idleDeadline : absoluteDeadline;
    }

    /** @return the digest of the session's current handle, the key of the store's handle map */
    String handleDigest() {
        return handles.current();
    }

    /**
     * @return the digests of the handles the session's last {@value #REMEMBERED_RETIRED_HANDLES} re-issues
     *         retired, oldest first; empty for a session that was never re-issued. They are remembered to end
     *         the session by and to tell that the session lives under another handle; they resolve the session
     *         for no read or write
     */
    List<String> retiredHandleDigests() {
        return handles.retired();
    }

    /**
     * @return a copy of this entry holding {@code replacement}, keeping the handle and its generation, the
     *         retired handles, the internal id, the creation order, the absolute deadline and the last access
     */
    SessionEntry replaced(SessionRecord replacement) {
        return new SessionEntry(internalSessionId, replacement, handles, creationOrder, absoluteDeadline, lastAccess);
    }

    /**
     * @return a copy of this entry holding {@code replacement} under {@code newHandleDigest} as the next
     *         handle generation, with the handle held so far among its retired handles, keeping the internal id,
     *         the creation order, the absolute deadline and the last access
     */
    SessionEntry reissued(SessionRecord replacement, String newHandleDigest) {
        return new SessionEntry(internalSessionId, replacement, handles.reissued(newHandleDigest), creationOrder,
                absoluteDeadline, lastAccess);
    }

    /**
     * The digests of the session's handles: the current one, those the last re-issues retired, and how
     * often the handle was re-issued.
     *
     * @param current    the digest of the handle that names the session
     * @param retired    the digests of the handles the last {@value #REMEMBERED_RETIRED_HANDLES} re-issues
     *                   retired, oldest first
     * @param generation {@code 0} for the handle the session was created with, advanced by one per re-issue
     */
    private record Handles(String current, List<String> retired, long generation) {

        Handles {
            Objects.requireNonNull(current, "handleDigest must not be null");
        }

        Handles reissued(String newHandleDigest) {
            List<String> remembered = new ArrayList<>(retired);
            if (remembered.size() == REMEMBERED_RETIRED_HANDLES) {
                remembered.removeFirst();
            }
            remembered.add(current);
            return new Handles(newHandleDigest, List.copyOf(remembered), generation + 1);
        }
    }

    /**
     * @return a copy of this entry whose last access is {@code access}, keeping everything else — the
     *         handle generation included
     */
    SessionEntry accessed(Instant access) {
        return new SessionEntry(internalSessionId, sessionRecord, handles, creationOrder, absoluteDeadline, access);
    }

    @Override
    public String toString() {
        return "SessionEntry[creationOrder=" + creationOrder + ", absoluteDeadline=" + absoluteDeadline
                + ", lastAccess=" + lastAccess + "]";
    }
}
