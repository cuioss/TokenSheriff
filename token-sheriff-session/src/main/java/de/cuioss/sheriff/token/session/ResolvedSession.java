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

import java.time.Instant;
import java.util.Objects;

/**
 * An immutable snapshot of a live session, as {@link SessionBinding#resolve(SessionHandle)} found it
 * ({@code SESSION-2}, {@code SESSION-3}).
 * <p>
 * The snapshot carries the session's {@link SessionRecord} — the basis a later
 * {@link SessionBinding#persist(ResolvedSession, SessionRecord) persist} compares the stored record
 * against — and both deadlines as they stood at resolve time. It carries no token, no handle and no
 * internal session id: the binding that resolved it finds the session again through its
 * {@link #sessionReference() reference}, which is meaningful to that binding only, so a snapshot handed to
 * another binding is refused rather than applied to an unrelated session. A binding recognises its own
 * snapshots by a token only it holds, so a snapshot built through {@link #of} by another party is refused
 * the same way.
 * <p>
 * A snapshot is also tied to the handle the session was resolved under: once a
 * {@link SessionBinding#reissue(ResolvedSession, SessionRecord) reissue} has retired that handle, the
 * snapshot can no longer re-issue, even when the re-issue kept the record. It can still
 * {@link SessionBinding#persist(ResolvedSession, SessionRecord) persist}, which compares the record only.
 * <p>
 * The deadlines do not move with the session: a {@link SessionBinding#recordAccess(SessionHandle)
 * recorded access} after the resolve moves the stored idle deadline, not the one in this snapshot.
 * <p>
 * {@link #toString()} names no claim value. Instances are immutable and thread-safe.
 *
 * @since 1.0
 */
public final class ResolvedSession {

    private final SessionRecord sessionRecord;
    private final Instant absoluteDeadline;
    private final Instant idleDeadline;
    private final Object resolvedBy;
    private final long sessionReference;
    private final long handleGeneration;

    ResolvedSession(SessionRecord sessionRecord, Instant absoluteDeadline, Instant idleDeadline, Object resolvedBy,
            long sessionReference, long handleGeneration) {
        this.sessionRecord = Objects.requireNonNull(sessionRecord, "sessionRecord must not be null");
        this.absoluteDeadline = Objects.requireNonNull(absoluteDeadline, "absoluteDeadline must not be null");
        this.idleDeadline = Objects.requireNonNull(idleDeadline, "idleDeadline must not be null");
        this.resolvedBy = Objects.requireNonNull(resolvedBy, "resolvedBy must not be null");
        this.sessionReference = sessionReference;
        this.handleGeneration = handleGeneration;
    }

    /**
     * Creates the snapshot of a session a binding outside this module resolved — the sealed-cookie binding a
     * consumer keeps behind {@link SessionCookieBinding} ({@code SESSION-9}), which holds no store of this
     * module to take a snapshot from.
     * <p>
     * {@code resolvedBy} is the token the creating binding recognises its own snapshots by: it compares it
     * by identity and refuses every snapshot that carries another one. A binding therefore passes an object
     * only it holds — never itself, which its callers hold too — so that no caller can build a snapshot the
     * binding would take for its own.
     *
     * @param sessionRecord    the session's record at resolve time, never {@code null}
     * @param absoluteDeadline the instant the session's lifetime ends, never {@code null}
     * @param idleDeadline     the instant the session expires without a further access, never {@code null}
     * @param resolvedBy       the token of the binding that resolved the session, never {@code null}
     * @param sessionReference the stable, non-secret reference of the session within that binding
     * @return the snapshot
     * @throws NullPointerException if a reference argument is {@code null}
     */
    public static ResolvedSession of(SessionRecord sessionRecord, Instant absoluteDeadline, Instant idleDeadline,
            Object resolvedBy, long sessionReference) {
        return new ResolvedSession(sessionRecord, absoluteDeadline, idleDeadline, resolvedBy, sessionReference, 0L);
    }

    /**
     * @return the session's record at resolve time — the basis a persist compares against
     */
    public SessionRecord sessionRecord() {
        return sessionRecord;
    }

    /**
     * @return the instant the session's lifetime ends, whatever its activity; no write moves it
     */
    public Instant absoluteDeadline() {
        return absoluteDeadline;
    }

    /**
     * @return the instant the session would have expired at resolve time had no further access been
     *         recorded: its last access plus the idle timeout
     */
    public Instant idleDeadline() {
        return idleDeadline;
    }

    /**
     * @return the token of the binding that resolved this snapshot, which that binding compares by identity
     */
    Object resolvedBy() {
        return resolvedBy;
    }

    /**
     * Tells a binding whether this snapshot is one of its own. A binding hands its snapshots a token only it
     * holds — {@link #of} takes it — and refuses a snapshot that does not carry that token, so a snapshot of
     * one binding is never applied to the sessions of another.
     *
     * @param bindingToken the token the asking binding hands to its own snapshots, never {@code null}
     * @return {@code true} if this snapshot carries that very object
     */
    public boolean isResolvedBy(Object bindingToken) {
        return resolvedBy == Objects.requireNonNull(bindingToken, "bindingToken must not be null");
    }

    /**
     * The stable, non-secret reference of the session: the same value the {@link SessionEndedEvent}
     * published when the session ends carries, so a caller can match that event to what it attached to this
     * snapshot. It stays the same for the session's life — a
     * {@link SessionBinding#reissue(ResolvedSession, SessionRecord) reissue} does not change it — and two
     * sessions of one binding have different references even when their records are equal. The reference is
     * unique within the binding that resolved the snapshot only: each binding numbers its sessions from 0, so
     * two sessions resolved by two bindings can carry the same reference, and a caller holding snapshots of
     * several bindings must not key what it attaches by the reference alone. It is neither the session's
     * handle nor its internal session id, and knowing it grants no access to the session.
     *
     * @return the session's reference; the resolving binding also finds the session again by it
     */
    public long sessionReference() {
        return sessionReference;
    }

    /**
     * @return the generation of the handle the session was resolved under, the basis a re-issue compares,
     *         and the end of a session whose refreshed ID token cannot be taken
     */
    long handleGeneration() {
        return handleGeneration;
    }

    @Override
    public String toString() {
        return "ResolvedSession[absoluteDeadline=" + absoluteDeadline + ", idleDeadline=" + idleDeadline + "]";
    }
}
