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

import de.cuioss.sheriff.token.client.logout.LogoutSessionSelector;
import de.cuioss.sheriff.token.client.logout.LogoutSessionSelector.BySession;
import de.cuioss.sheriff.token.client.logout.LogoutSessionSelector.BySubject;
import de.cuioss.sheriff.token.session.SessionCapacityExceededException;
import de.cuioss.sheriff.token.session.SessionConfiguration;
import de.cuioss.sheriff.token.session.SessionEndCause;
import de.cuioss.sheriff.token.session.SessionHandle;
import de.cuioss.sheriff.token.session.SessionRecord;
import de.cuioss.tools.logging.CuiLogger;
import org.jspecify.annotations.Nullable;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

/**
 * The per-process session store ({@code SESSION-1}), bounded in total and per subject.
 * <p>
 * <strong>Maps.</strong> Sessions are keyed by their internal session id in a primary map. A handle map
 * resolves the digest of a session's current {@link SessionHandle} to that id, so the raw handle is never
 * a map key. Two secondary indexes resolve {@code (iss, sid)} and {@code (iss, sub)} to the ids they name —
 * the keys of the client engine's {@code LogoutSessionSelector.BySession} and {@code BySubject} — so a
 * back-channel logout finds its sessions without scanning the primary map, and a creation-order index
 * resolves a session's position in the creation order to its id. Every removal goes through one
 * internal seam that drops the handle, both secondary index entries and the creation-order entry with the
 * session, so a removed session never leaves a handle or an index entry behind; a replace or a re-issue
 * whose replacement record carries a different {@code sid} is re-indexed through the same seam, so a stale
 * key can no longer reach it.
 * <p>
 * <strong>Fixed identity.</strong> A session's {@code iss} and {@code sub} are fixed for its life: a replace
 * or a re-issue of a live session whose replacement record carries another {@code iss} or {@code sub} is
 * refused with {@link IllegalArgumentException} before anything is written or ended. Expiry is evaluated
 * first: a session expired at the caller's instant is evicted and reported as gone, and its identity is not
 * compared. Another subject gets a session through {@link #create} only, so no write that keeps a session
 * ends a session of another subject.
 * <p>
 * <strong>Bounds.</strong> A {@link #create} applies the per-subject bound first: when the subject already
 * holds its bound of sessions, it drops the subject's expired sessions, then ends the subject's oldest live
 * sessions — oldest by creation order, whatever their last access — until the new session fits. Below the
 * bound nothing of the subject is dropped. Only then does it apply the total bound: at the bound
 * it sweeps expired sessions once and re-tests, and only a store still full of live sessions refuses
 * with {@link SessionCapacityExceededException}. A subject at its own bound is therefore admitted at a full
 * store (its oldest session ends), while a subject below its bound at a full store of live sessions is
 * refused without anything being ended.
 * <p>
 * <strong>Deadlines.</strong> A session is expired at or after the earlier of its absolute deadline (its
 * creation plus the configured lifetime) and its idle deadline (its last access plus the idle timeout).
 * Both deadlines saturate at {@link Instant#MAX}: a sum that would pass the end of the time line yields
 * {@link Instant#MAX}, so no accepted configuration makes a creation or a later evaluation fail.
 * Expired sessions are evicted lazily by {@link #resolve}, {@link #recordAccess}, {@link #reissue} and
 * {@link #replaceIfCurrent}, by the two bound steps of {@link #create} and by {@link #sweep}, which the
 * caller schedules; the store starts no thread and no timer. Only {@link #recordAccess} moves the last
 * access, and only forward; no write moves the absolute deadline.
 * <p>
 * <strong>Writes that keep the session.</strong> Both are compare-and-sets against the caller's basis.
 * {@link #replaceIfCurrent} replaces a session's record only while the stored record still equals the
 * basis record; a re-issue that kept the record therefore does not supersede it. {@link #reissue} replaces
 * the record and the handle only while the stored record equals the basis record and the stored handle
 * generation equals the basis generation, so neither a basis a later write replaced nor a snapshot taken
 * under a handle a later re-issue retired can re-issue. Both treat a session expired at the caller's instant
 * as gone: they evict it and write nothing. Both keep the internal id, the creation order, the absolute
 * deadline and the last access, and neither creates a session.
 * <p>
 * <strong>Ended sessions are reported.</strong> Every way a session ends reports the entry it held and the
 * cause of the end to the {@link SessionEndListener} exactly once, after the store monitor has been left, on
 * the thread whose operation ended it, also when the operation then throws: {@link #end} reports the cause
 * its caller names, {@link #endAll} reports {@link SessionEndCause#BACK_CHANNEL}; the lazy eviction in
 * {@link #resolve}, {@link #recordAccess}, {@link #reissue} and {@link #replaceIfCurrent}, {@link #sweep},
 * the reclaiming sweep of {@link #create} at the total bound and the expired sessions its per-subject bound
 * step drops report {@link SessionEndCause#EXPIRY}; the live sessions that step ends report
 * {@link SessionEndCause#BOUND}. A replace or a re-issue ends at most its own session, when it finds it
 * expired. A successful replace, a successful re-issue and a recorded access report nothing for their own
 * session: it lives on.
 * <p>
 * <strong>Thread safety.</strong> One monitor — the store instance — guards the primary map, the handle
 * map and every index, so every bound check, sweep, insert, eviction, compare-and-set, re-issue, recorded
 * access and index update is a single critical section and no check-then-act window exists between them.
 * The listener never runs under the monitor.
 * <p>
 * This class is not API; the published seam of the session layer is the session binding.
 *
 * @since 1.0
 */
public final class InMemorySessionStore {

    private static final CuiLogger LOGGER = new CuiLogger(InMemorySessionStore.class);

    private static final String DIGEST_ALGORITHM = "SHA-256";
    private static final Base64.Encoder DIGEST_ENCODER = Base64.getEncoder().withoutPadding();

    private static final String INTERNAL_SESSION_ID_REQUIRED = "internalSessionId must not be null";
    private static final String NOW_REQUIRED = "now must not be null";
    private static final String BASIS_REQUIRED = "basis must not be null";
    private static final String REPLACEMENT_REQUIRED = "replacement must not be null";

    private final Duration lifetime;
    private final Duration idleTimeout;
    private final int maxSessions;
    private final int maxSessionsPerSubject;
    private final SessionEndListener sessionEndListener;

    private final Map<String, SessionEntry> byId = new HashMap<>();
    private final Map<String, String> idByHandleDigest = new HashMap<>();

    /**
     * The session each handle named until that session's latest re-issue: a key to end the session by, and
     * to tell that the session lives under another handle. It resolves no session for a read or a write.
     */
    private final Map<String, String> idByRetiredHandleDigest = new HashMap<>();
    private final Map<IndexKey, Set<String>> bySid = new HashMap<>();
    private final Map<IndexKey, Set<String>> bySub = new HashMap<>();
    private final Map<Long, String> idByCreationOrder = new HashMap<>();

    /** The creation order of the next new session; read and advanced under the store monitor. */
    private long nextCreationOrder;

    /**
     * The sessions the operation in progress has ended and not yet reported; filled and drained under the
     * store monitor, so it is empty whenever the monitor is free.
     */
    private final List<EndedSession> endedSessions = new ArrayList<>();

    /**
     * @param configuration      the limits the store enforces, never {@code null}
     * @param sessionEndListener told of every session the store ends and of the cause, after the store
     *                           monitor has been left; it may call back into the store, which then reports
     *                           the ends of that call within it, and must not throw, or the remaining ends
     *                           of the operation are not reported
     */
    public InMemorySessionStore(SessionConfiguration configuration, SessionEndListener sessionEndListener) {
        Objects.requireNonNull(configuration, "configuration must not be null");
        this.sessionEndListener = Objects.requireNonNull(sessionEndListener, "sessionEndListener must not be null");
        this.lifetime = configuration.getLifetime();
        this.idleTimeout = configuration.getIdleTimeout();
        this.maxSessions = configuration.getMaxSessions();
        this.maxSessionsPerSubject = configuration.getMaxSessionsPerSubject();
    }

    /**
     * Stores a new session. Its absolute deadline is {@code now} plus the lifetime, or {@link Instant#MAX}
     * when that sum would lie past it; {@code now} is its first access.
     * <p>
     * The per-subject bound is applied first, then the total bound (see the class documentation). A refused
     * creation ends nothing: the store never holds more than its total bound, so a creation that ended any
     * session has freed the slot the new one takes.
     *
     * @param internalSessionId the new session's internal id, never {@code null}
     * @param sessionRecord     the new session's record, never {@code null}
     * @param handle            the new session's handle, never {@code null}
     * @param now               the creation instant, never {@code null}
     * @return the stored entry
     * @throws SessionCapacityExceededException if the store still holds its total bound of live sessions
     *                                          after sweeping expired ones
     * @throws IllegalStateException            if the internal id is already held, or the handle already
     *                                          resolves to a session
     */
    public SessionEntry create(String internalSessionId, SessionRecord sessionRecord, SessionHandle handle,
            Instant now) {
        Objects.requireNonNull(internalSessionId, INTERNAL_SESSION_ID_REQUIRED);
        Objects.requireNonNull(sessionRecord, "sessionRecord must not be null");
        Objects.requireNonNull(now, NOW_REQUIRED);
        String handleDigest = digest(handle);
        Instant absoluteDeadline = saturatingPlus(now, lifetime);
        return announcingEnds(
                () -> createLocked(internalSessionId, sessionRecord, handleDigest, absoluteDeadline, now));
    }

    private SessionEntry createLocked(String internalSessionId, SessionRecord sessionRecord, String handleDigest,
            Instant absoluteDeadline, Instant now) {
        // Refused before anything is ended: internal ids and handles are 256 random bits, so neither
        // check is reachable by chance, and a refused creation must not cost another session.
        if (byId.containsKey(internalSessionId)) {
            throw new IllegalStateException("internal session id is already held");
        }
        if (idByHandleDigest.containsKey(handleDigest)) {
            throw new IllegalStateException("handle already resolves to another session");
        }
        // The subject's own bound first: a session of the same subject ended here frees the slot the
        // new one takes, so the total-bound test below cannot refuse a subject at its own bound.
        endOldestSessionsOf(IndexKey.subject(sessionRecord), now);
        if (byId.size() >= maxSessions) {
            // Expired sessions hold their slots until something reclaims them; reaching the bound is the
            // trigger. A store still at the bound after one sweep is full of live sessions, and refusing
            // is the fail-closed answer.
            sweepLocked(now);
            if (byId.size() >= maxSessions) {
                throw new SessionCapacityExceededException(maxSessions);
            }
        }
        SessionEntry entry = new SessionEntry(internalSessionId, sessionRecord, handleDigest, nextCreationOrder++,
                absoluteDeadline, now);
        store(entry);
        return entry;
    }

    /**
     * {@code instant} plus {@code duration}, or {@link Instant#MAX} when the sum would lie past it — the
     * same saturation {@link SessionEntry#idleDeadline(Duration)} applies to the idle deadline.
     */
    private static Instant saturatingPlus(Instant instant, Duration duration) {
        if (duration.compareTo(Duration.between(instant, Instant.MAX)) >= 0) {
            return Instant.MAX;
        }
        return instant.plus(duration);
    }

    /**
     * Makes room for one more session of the subject. Does nothing while the subject holds fewer sessions
     * than the per-subject bound; otherwise drops the subject's expired sessions, then ends its oldest live
     * sessions by creation order until it holds fewer than the bound. Callers hold the store monitor.
     */
    private void endOldestSessionsOf(IndexKey subject, Instant now) {
        Set<String> internalIds = bySub.get(subject);
        if (internalIds == null || internalIds.size() < maxSessionsPerSubject) {
            return;
        }
        List<SessionEntry> live = new ArrayList<>();
        for (String internalSessionId : List.copyOf(internalIds)) {
            // Every indexed id is held: the index is maintained by the same seam as the primary map.
            SessionEntry entry = byId.get(internalSessionId);
            if (entry.isExpiredAt(now, idleTimeout)) {
                endInternal(internalSessionId, SessionEndCause.EXPIRY);
            } else {
                live.add(entry);
            }
        }
        live.sort(Comparator.comparingLong(SessionEntry::creationOrder));
        int surplus = live.size() - maxSessionsPerSubject + 1;
        for (int index = 0;index < surplus;index++) {
            String evicted = live.get(index).internalSessionId();
            endInternal(evicted, SessionEndCause.BOUND);
            LOGGER.info(SessionLogMessages.INFO.SESSION_ENDED_AT_SUBJECT_BOUND, SessionLogMessages.mask(evicted),
                    maxSessionsPerSubject);
        }
    }

    /**
     * Looks a session up by its handle, evicting it when it is expired at {@code now}.
     *
     * @param handle the presented handle, never {@code null}
     * @param now    the instant to evaluate the deadlines at, never {@code null}
     * @return the entry, or empty when the handle resolves to no live session
     */
    public Optional<SessionEntry> resolve(SessionHandle handle, Instant now) {
        return resolveIn(idByHandleDigest, handle, now);
    }

    /**
     * Looks up the session whose latest re-issue retired {@code handle}, evicting it when it is expired at
     * {@code now}. A retired handle resolves no session for any read or write; this lookup exists so that
     * the session can still be <em>ended</em> by the handle the browser held a moment ago — a logout sent
     * with the cookie a concurrent re-issue has just replaced must not leave the session alive — and so
     * that a refresh under that handle can be told that the session lives and is not gone. Only the
     * handle of the latest re-issue is known; an older one names nothing.
     *
     * @param handle the presented handle, never {@code null}
     * @param now    the instant to evaluate the deadlines at, never {@code null}
     * @return the entry, or empty when no live session's latest re-issue retired the handle
     */
    public Optional<SessionEntry> resolveRetired(SessionHandle handle, Instant now) {
        return resolveIn(idByRetiredHandleDigest, handle, now);
    }

    private Optional<SessionEntry> resolveIn(Map<String, String> idByDigest, SessionHandle handle, Instant now) {
        Objects.requireNonNull(now, NOW_REQUIRED);
        String handleDigest = digest(handle);
        return announcingEnds(() -> {
            String internalSessionId = idByDigest.get(handleDigest);
            if (internalSessionId == null) {
                return Optional.empty();
            }
            // Every registered handle names a held session: store() and removeInternal() change the maps together.
            SessionEntry entry = byId.get(internalSessionId);
            if (entry.isExpiredAt(now, idleTimeout)) {
                endInternal(entry.internalSessionId(), SessionEndCause.EXPIRY);
                return Optional.empty();
            }
            return Optional.of(entry);
        });
    }

    /**
     * Lists the sessions an issuer's {@code sid} names — the sessions a {@code BySession} logout ends.
     *
     * @param iss the issuer, never {@code null}
     * @param sid the issuer's session id, never {@code null}
     * @return the held entries in creation order, possibly empty
     */
    public synchronized List<SessionEntry> findBySession(String iss, String sid) {
        return entriesOf(bySid.get(new IndexKey(iss, sid)));
    }

    /**
     * Lists the sessions of an issuer's subject — the sessions a {@code BySubject} logout ends.
     *
     * @param iss the issuer, never {@code null}
     * @param sub the subject, never {@code null}
     * @return the held entries in creation order, possibly empty
     */
    public synchronized List<SessionEntry> findBySubject(String iss, String sub) {
        return entriesOf(bySub.get(new IndexKey(iss, sub)));
    }

    /**
     * Replaces a session's record and its handle in one step, but only while the stored record still
     * equals {@code basis} and the stored handle generation still equals {@code basisHandleGeneration} —
     * one compare-and-set under the store monitor. The re-issue keeps the internal id, the creation order,
     * the absolute deadline and the last access, advances the handle generation, and the previous handle
     * resolves nothing from here on. A basis whose record a later write replaced, and a snapshot taken under
     * a handle a later re-issue retired, write nothing, register no handle and report nothing. Nothing is
     * written when the session is not held, so a re-issue in flight while the session ended does not bring
     * it back; a session expired at {@code now} is evicted and counts as not held. A successful re-issue is
     * not an end of its own session and is not reported.
     *
     * @param internalSessionId     the session's internal id, never {@code null}
     * @param basis                 the record the caller resolved and derived {@code replacement} from,
     *                              never {@code null}
     * @param basisHandleGeneration the handle generation the caller resolved the session under
     * @param replacement           the record to hold from now on, never {@code null}
     * @param newHandle             the handle to resolve the session by from now on, never {@code null}
     * @param now                   the instant to evaluate the deadlines at, never {@code null}
     * @return {@code true} if the session was live, its record and handle generation equalled the basis,
     *         and it was re-issued
     * @throws IllegalArgumentException if {@code replacement} carries another {@code iss} or {@code sub}
     *                                  than the live session's record; nothing is written then
     * @throws IllegalStateException    if {@code newHandle} already resolves to another session
     */
    public boolean reissue(String internalSessionId, SessionRecord basis, long basisHandleGeneration,
            SessionRecord replacement, SessionHandle newHandle, Instant now) {
        Objects.requireNonNull(internalSessionId, INTERNAL_SESSION_ID_REQUIRED);
        Objects.requireNonNull(basis, BASIS_REQUIRED);
        Objects.requireNonNull(replacement, REPLACEMENT_REQUIRED);
        Objects.requireNonNull(now, NOW_REQUIRED);
        String newHandleDigest = digest(newHandle);
        return announcingEnds(() -> {
            SessionEntry entry = byId.get(internalSessionId);
            if (entry == null) {
                return false;
            }
            if (entry.isExpiredAt(now, idleTimeout)) {
                endInternal(internalSessionId, SessionEndCause.EXPIRY);
                return false;
            }
            requireSameIdentity(entry.sessionRecord(), replacement);
            if (!entry.sessionRecord().equals(basis) || entry.handleGeneration() != basisHandleGeneration) {
                return false;
            }
            String owner = idByHandleDigest.get(newHandleDigest);
            if (owner != null && !owner.equals(internalSessionId)) {
                throw new IllegalStateException("handle already resolves to another session");
            }
            store(entry.reissued(replacement, newHandleDigest));
            return true;
        });
    }

    /**
     * Records an access to the session a handle names: the access instant moves to {@code now} when
     * {@code now} lies after it, and is left as it is otherwise, so a late or reordered call never moves
     * the idle deadline back. The record, the handle and the absolute deadline are not touched. A session
     * expired at {@code now} is evicted instead.
     *
     * @param handle the presented handle, never {@code null}
     * @param now    the access instant, never {@code null}
     * @return {@code true} if the handle names a live session; {@code false} for an unknown handle or an
     *         expired session
     */
    public boolean recordAccess(SessionHandle handle, Instant now) {
        Objects.requireNonNull(now, NOW_REQUIRED);
        String handleDigest = digest(handle);
        return announcingEnds(() -> {
            String internalSessionId = idByHandleDigest.get(handleDigest);
            if (internalSessionId == null) {
                return false;
            }
            SessionEntry entry = byId.get(internalSessionId);
            if (entry.isExpiredAt(now, idleTimeout)) {
                endInternal(internalSessionId, SessionEndCause.EXPIRY);
                return false;
            }
            if (now.isAfter(entry.lastAccess())) {
                // Same id, handle, handle generation and record, so neither the handle map nor an index
                // changes.
                byId.put(internalSessionId, entry.accessed(now));
            }
            return true;
        });
    }

    /**
     * Replaces a session's record, but only while the stored record still equals {@code basis} — one
     * compare-and-set under the store monitor. The handle and its generation, the creation order, the
     * absolute deadline and the last access stay, so a re-issue that kept the record does not supersede the
     * basis. A replacement that carries a different {@code sid} is re-indexed. Nothing is written when the
     * session is not held, so a replace never creates a session; a session expired at {@code now} is
     * evicted and counts as not held.
     *
     * @param internalSessionId the session's internal id, never {@code null}
     * @param basis             the record the caller resolved and derived {@code replacement} from, never
     *                          {@code null}
     * @param replacement       the record to hold from now on, never {@code null}
     * @param now               the instant to evaluate the deadlines at, never {@code null}
     * @return {@link ReplaceOutcome#REPLACED} when written, {@link ReplaceOutcome#ABSENT} when the session
     *         is not held or expired, {@link ReplaceOutcome#SUPERSEDED} when it holds another record
     * @throws IllegalArgumentException if {@code replacement} carries another {@code iss} or {@code sub}
     *                                  than the live session's record; nothing is written then
     */
    public ReplaceOutcome replaceIfCurrent(String internalSessionId, SessionRecord basis,
            SessionRecord replacement, Instant now) {
        Objects.requireNonNull(internalSessionId, INTERNAL_SESSION_ID_REQUIRED);
        Objects.requireNonNull(basis, BASIS_REQUIRED);
        Objects.requireNonNull(replacement, REPLACEMENT_REQUIRED);
        Objects.requireNonNull(now, NOW_REQUIRED);
        return announcingEnds(() -> {
            SessionEntry entry = byId.get(internalSessionId);
            if (entry == null) {
                return ReplaceOutcome.ABSENT;
            }
            if (entry.isExpiredAt(now, idleTimeout)) {
                endInternal(internalSessionId, SessionEndCause.EXPIRY);
                return ReplaceOutcome.ABSENT;
            }
            requireSameIdentity(entry.sessionRecord(), replacement);
            if (!entry.sessionRecord().equals(basis)) {
                return ReplaceOutcome.SUPERSEDED;
            }
            store(entry.replaced(replacement));
            return ReplaceOutcome.REPLACED;
        });
    }

    /**
     * Refuses a replacement that would move a session to another issuer or subject: {@code iss} and
     * {@code sub} are fixed for a session's life. Callers hold the store monitor and call this before
     * anything is written.
     *
     * @throws IllegalArgumentException if {@code replacement} carries another {@code iss} or {@code sub}
     *                                  than {@code stored}
     */
    private static void requireSameIdentity(SessionRecord stored, SessionRecord replacement) {
        if (!stored.iss().equals(replacement.iss()) || !stored.sub().equals(replacement.sub())) {
            throw new IllegalArgumentException("replacement must keep the session's iss and sub");
        }
    }

    /**
     * Finds the internal id of the session created at the given position of the creation order. A
     * position names at most one session for the life of the store, since every write that keeps a
     * session keeps its position and positions are never handed out twice.
     *
     * @param creationOrder the session's position in the creation order
     * @return the internal id, or empty when that session is no longer held
     */
    public synchronized Optional<String> internalSessionIdOf(long creationOrder) {
        return Optional.ofNullable(idByCreationOrder.get(creationOrder));
    }

    /**
     * Ends one session and reports it with {@code cause}.
     *
     * @param internalSessionId the session's internal id, never {@code null}
     * @param cause             why the session ends, never {@code null}
     * @return the entry that was held, or empty when the session was not held
     */
    public Optional<SessionEntry> end(String internalSessionId, SessionEndCause cause) {
        Objects.requireNonNull(internalSessionId, INTERNAL_SESSION_ID_REQUIRED);
        Objects.requireNonNull(cause, "cause must not be null");
        return announcingEnds(() -> {
            SessionEntry entry = byId.get(internalSessionId);
            if (entry == null) {
                return Optional.empty();
            }
            endInternal(internalSessionId, cause);
            return Optional.of(entry);
        });
    }

    /**
     * Ends every session a back-channel logout selector names: the sessions of the issuer's {@code sid}
     * for {@code BySession}, the sessions of the issuer's {@code sub} for {@code BySubject}. Each is
     * reported with {@link SessionEndCause#BACK_CHANNEL}.
     *
     * @param selector the selector, never {@code null}
     * @return the number of sessions ended
     */
    public int endAll(LogoutSessionSelector selector) {
        Objects.requireNonNull(selector, "selector must not be null");
        return announcingEnds(() -> {
            Set<String> internalIds = switch (selector) {
                case BySession(String issuer, String sessionId) -> bySid.get(new IndexKey(issuer, sessionId));
                case BySubject(String issuer, String subject) -> bySub.get(new IndexKey(issuer, subject));
            };
            if (internalIds == null) {
                return 0;
            }
            List<String> snapshot = List.copyOf(internalIds);
            snapshot.forEach(internalSessionId -> endInternal(internalSessionId, SessionEndCause.BACK_CHANNEL));
            return snapshot.size();
        });
    }

    /**
     * Ends every session expired at {@code now}; each is reported with {@link SessionEndCause#EXPIRY}.
     *
     * @param now the instant to evaluate the deadlines at, never {@code null}
     * @return the number of sessions ended
     */
    public int sweep(Instant now) {
        Objects.requireNonNull(now, NOW_REQUIRED);
        return announcingEnds(() -> sweepLocked(now));
    }

    private int sweepLocked(Instant now) {
        // Collected first: ending a session removes it from the map this reads.
        List<String> expired = byId.values().stream()
                .filter(entry -> entry.isExpiredAt(now, idleTimeout))
                .map(SessionEntry::internalSessionId)
                .toList();
        expired.forEach(internalSessionId -> endInternal(internalSessionId, SessionEndCause.EXPIRY));
        return expired.size();
    }

    /**
     * Whether the store holds the session at this moment. An expired session nothing has evicted yet is
     * still held.
     *
     * @param internalSessionId the session's internal id, never {@code null}
     * @return {@code true} while the session is held
     */
    public synchronized boolean isHeld(String internalSessionId) {
        Objects.requireNonNull(internalSessionId, INTERNAL_SESSION_ID_REQUIRED);
        return byId.containsKey(internalSessionId);
    }

    /**
     * @return the number of sessions held, expired ones nothing has evicted yet included
     */
    public synchronized int size() {
        return byId.size();
    }

    /**
     * Runs {@code underMonitor} under the store monitor and, after the monitor has been left, reports
     * every session that operation ended, with its cause, to the listener — also when the operation throws.
     */
    private <T> T announcingEnds(Supplier<T> underMonitor) {
        List<EndedSession> ended = new ArrayList<>();
        try {
            synchronized (this) {
                try {
                    return underMonitor.get();
                } finally {
                    ended.addAll(endedSessions);
                    endedSessions.clear();
                }
            }
        } finally {
            ended.forEach(endedSession -> sessionEndListener.sessionEnded(endedSession.entry(), endedSession.cause()));
        }
    }

    /**
     * Stores {@code entry}, replacing any entry held under its internal id together with that entry's
     * handle and index entries, and indexes it. Callers hold the store monitor.
     */
    private void store(SessionEntry entry) {
        String internalSessionId = entry.internalSessionId();
        // The previous entry may carry a different sid or handle; it leaves through the same seam as every
        // removal, so its stale keys and its handle no longer reach the session.
        removeInternal(internalSessionId);
        byId.put(internalSessionId, entry);
        idByHandleDigest.put(entry.handleDigest(), internalSessionId);
        entry.retiredHandleDigest().ifPresent(retired -> idByRetiredHandleDigest.put(retired, internalSessionId));
        idByCreationOrder.put(entry.creationOrder(), internalSessionId);
        SessionRecord sessionRecord = entry.sessionRecord();
        index(bySub, IndexKey.subject(sessionRecord), internalSessionId);
        String sid = sessionRecord.sid();
        if (sid != null) {
            index(bySid, new IndexKey(sessionRecord.iss(), sid), internalSessionId);
        }
    }

    /**
     * Removes a session that has ended and notes it, with its cause, for the listener. Callers hold the
     * store monitor.
     */
    private void endInternal(String internalSessionId, SessionEndCause cause) {
        SessionEntry entry = byId.get(internalSessionId);
        if (entry != null) {
            removeInternal(internalSessionId);
            endedSessions.add(new EndedSession(entry, cause));
        }
    }

    /**
     * Removes a session's entry, handle and index entries without noting an end. Callers hold the store
     * monitor.
     */
    private void removeInternal(String internalSessionId) {
        SessionEntry entry = byId.remove(internalSessionId);
        if (entry == null) {
            return;
        }
        idByHandleDigest.remove(entry.handleDigest());
        entry.retiredHandleDigest().ifPresent(idByRetiredHandleDigest::remove);
        idByCreationOrder.remove(entry.creationOrder());
        SessionRecord sessionRecord = entry.sessionRecord();
        deindex(bySub, IndexKey.subject(sessionRecord), internalSessionId);
        String sid = sessionRecord.sid();
        if (sid != null) {
            deindex(bySid, new IndexKey(sessionRecord.iss(), sid), internalSessionId);
        }
    }

    private List<SessionEntry> entriesOf(@Nullable Set<String> internalIds) {
        if (internalIds == null) {
            return List.of();
        }
        return internalIds.stream()
                .map(byId::get)
                .sorted(Comparator.comparingLong(SessionEntry::creationOrder))
                .toList();
    }

    private static void index(Map<IndexKey, Set<String>> index, IndexKey key, String internalSessionId) {
        index.computeIfAbsent(key, unused -> new LinkedHashSet<>()).add(internalSessionId);
    }

    private static void deindex(Map<IndexKey, Set<String>> index, IndexKey key, String internalSessionId) {
        Set<String> internalIds = index.get(key);
        if (internalIds == null) {
            return;
        }
        internalIds.remove(internalSessionId);
        if (internalIds.isEmpty()) {
            index.remove(key);
        }
    }

    /**
     * The SHA-256 digest of the handle's value, the key of the handle map: equal handles have equal
     * values, so they share a digest, and the raw handle is never held as a key.
     */
    private static String digest(SessionHandle handle) {
        Objects.requireNonNull(handle, "handle must not be null");
        try {
            MessageDigest sha256 = MessageDigest.getInstance(DIGEST_ALGORITHM);
            return DIGEST_ENCODER.encodeToString(sha256.digest(handle.value().getBytes(StandardCharsets.US_ASCII)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }

    /**
     * The answer of {@link #replaceIfCurrent}: only {@link #REPLACED} wrote anything.
     */
    public enum ReplaceOutcome {

        /** The stored record equalled the basis and has been replaced. */
        REPLACED,

        /** The session is not held; nothing was written. */
        ABSENT,

        /** The session holds a record other than the basis; nothing was written. */
        SUPERSEDED
    }

    /** A session the operation in progress has ended: the entry it held and the cause of its end. */
    private record EndedSession(SessionEntry entry, SessionEndCause cause) {
    }

    /** An index key: an issuer and a {@code sid} or a {@code sub} of that issuer. */
    private record IndexKey(String iss, String value) {

        private static IndexKey subject(SessionRecord sessionRecord) {
            return new IndexKey(sessionRecord.iss(), sessionRecord.sub());
        }
    }
}
