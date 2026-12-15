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

import de.cuioss.sheriff.token.client.lifecycle.StoredToken;
import de.cuioss.sheriff.token.client.lifecycle.TokenLifecycleManager;
import de.cuioss.sheriff.token.client.logout.LogoutSessionSelector;
import de.cuioss.sheriff.token.session.internal.InMemorySessionStore;
import de.cuioss.sheriff.token.session.internal.SessionEndListener;
import de.cuioss.sheriff.token.session.internal.SessionEntry;
import de.cuioss.sheriff.token.session.internal.SessionLogMessages;
import de.cuioss.tools.logging.CuiLogger;
import org.jspecify.annotations.Nullable;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.WeakHashMap;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;

/**
 * The server-mode {@link SessionBinding} ({@code SESSION-1} to {@code SESSION-3}): sessions are held in a
 * per-process {@link InMemorySessionStore}, their tokens in the client engine's
 * {@link TokenLifecycleManager}, and the browser carries only an opaque {@link SessionHandle}.
 * <p>
 * <strong>Identifiers.</strong> The binding mints both identifiers of a session from a per-instance
 * {@link SecureRandom}: the handle (256 bits) the browser presents, and the internal session id (256 bits)
 * that keys the session's tokens and never leaves the binding. A {@link #reissue} replaces the handle and
 * keeps the internal id.
 * <p>
 * <strong>Time.</strong> Every deadline is evaluated against the injected {@link Clock}. {@link #resolve}
 * renews nothing; only {@link #recordAccess} moves the idle deadline, forward only; nothing moves the
 * absolute deadline. Expired sessions are evicted lazily and by {@link #sweep}.
 * <p>
 * <strong>Token writes are ordered against session end.</strong> {@code TokenLifecycleManager.store}
 * writes unconditionally, so tokens for a session are written only through {@link #storeTokens}: it takes
 * the session's lock — one stripe of a fixed array, indexed by the internal id — checks inside it, against
 * a fresh instant of the clock, that the presented handle still resolves to that live session, and only
 * then calls {@code TokenLifecycleManager.store}. A session found expired there is evicted like any other
 * expired session. Every way a session ends removes it from the store first; the store then reports the
 * end after it has left its monitor, and the binding takes the same session lock around
 * {@code TokenLifecycleManager.revokeAndClear}, which clears the session's {@code TokenStore} entry and
 * rotation family. Either the end removed the session before the handle check, and nothing is written, or
 * the write completed before the clear, and the clear removes it. A late step-up after a logout therefore
 * leaves no tokens behind.
 * <p>
 * <strong>Handle changes are ordered too.</strong> {@link #reissue} swaps the handle under the same session
 * lock, and {@link #end} checks the presented handle and ends the session under it. A write or an end that
 * checked the previous handle therefore completes before the swap, and one that checks after the swap finds
 * the previous handle retired: it writes nothing, and ends nothing.
 * <p>
 * <strong>Lock order.</strong> Token writes, re-issues and ends by handle take the session lock and then
 * the store monitor (for the handle check and the store operation, released before any token call); every
 * end leaves the store monitor before its report takes the session lock. A thread holds at most one
 * session lock at a time: an end reported while it holds a session lock is cleared under that lock,
 * reentrantly, only when the ended session shares its stripe; any other ended session — the new subject's
 * oldest session a {@code sub}-changing {@link #reissue} ends — is cleared after the re-issuing thread has
 * released its own lock. No path takes the session lock while holding the store monitor, no path takes a
 * second session lock while holding one, and no {@code TokenLifecycleManager} call runs under the store
 * monitor, so no lock cycle exists.
 * <p>
 * <strong>Boot messages.</strong> Construction logs {@code TokenSheriffSession-1}: sessions are held in
 * this process only (ADR-0033 Q7). When the configured session totals of every binding constructed over
 * the same token lifecycle manager — this one included — together exceed the {@value #ROTATION_FAMILY_CAP}
 * rotation families that manager tracks, it also logs {@code TokenSheriffSession-100}: client-side
 * refresh-token reuse detection is lost for the families that manager evicts.
 * <p>
 * The binding is server mode only: it sets no cookie and holds no cookie codec. It is thread-safe.
 *
 * @since 1.0
 */
public final class ServerSessionBinding implements SessionBinding {

    private static final CuiLogger LOGGER = new CuiLogger(ServerSessionBinding.class);

    /**
     * The number of rotation families the {@link TokenLifecycleManager} public constructor tracks; a
     * session total above it costs client-side reuse detection for the families evicted beyond it.
     */
    static final int ROTATION_FAMILY_CAP = 10_000;

    /** The width of an internal session id: 256 bits, as wide as a handle. */
    private static final int INTERNAL_ID_BYTES = 32;

    private static final Base64.Encoder ID_ENCODER = Base64.getUrlEncoder().withoutPadding();

    /**
     * The message prefix of the {@link IllegalStateException} {@link #end} throws when the session ended but
     * clearing its tokens failed; the failure's class name follows, never its message.
     */
    static final String CLEAR_FAILED_MESSAGE = "The session has ended, but clearing its tokens failed: ";

    /**
     * The combined configured session total of every binding constructed over a manager, keyed weakly by
     * the manager; guarded by its own monitor.
     */
    private static final Map<TokenLifecycleManager, Long> SESSION_TOTALS_BY_MANAGER = new WeakHashMap<>();

    /** Per instance, never static, so a native-image build cannot capture a seeded generator. */
    private final SecureRandom secureRandom = new SecureRandom();
    private final Clock clock;
    private final Duration idleTimeout;
    private final TokenCustody tokenCustody;
    private final InMemorySessionStore sessionStore;

    /**
     * Creates a binding on the UTC system clock.
     *
     * @param configuration         the session limits, never {@code null}
     * @param tokenLifecycleManager the client engine holding the sessions' tokens, never {@code null}
     */
    public ServerSessionBinding(SessionConfiguration configuration, TokenLifecycleManager tokenLifecycleManager) {
        this(configuration, tokenLifecycleManager, Clock.systemUTC());
    }

    /**
     * Creates a binding on the given clock.
     *
     * @param configuration         the session limits, never {@code null}
     * @param tokenLifecycleManager the client engine holding the sessions' tokens, never {@code null}
     * @param clock                 the clock every deadline is evaluated against, never {@code null}
     */
    public ServerSessionBinding(SessionConfiguration configuration, TokenLifecycleManager tokenLifecycleManager,
            Clock clock) {
        Objects.requireNonNull(configuration, "configuration must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
        this.idleTimeout = configuration.getIdleTimeout();
        this.tokenCustody = new TokenCustody(
                Objects.requireNonNull(tokenLifecycleManager, "tokenLifecycleManager must not be null"));
        this.sessionStore = new InMemorySessionStore(configuration, tokenCustody);
        LOGGER.info(SessionLogMessages.INFO.SESSIONS_PROCESS_LOCAL);
        long sharedTotal = registerSessionTotal(tokenLifecycleManager, configuration.getMaxSessions());
        if (sharedTotal > ROTATION_FAMILY_CAP) {
            LOGGER.warn(SessionLogMessages.WARN.SESSION_TOTAL_EXCEEDS_ROTATION_FAMILIES,
                    sharedTotal, ROTATION_FAMILY_CAP);
        }
    }

    /**
     * Adds a binding's configured session total to the totals of the bindings already constructed over the
     * same manager. The manager caps its rotation families over every session it holds, so the warning
     * must compare that cap with the combined total, not with one binding's. The keys are weak, so a
     * manager that is no longer referenced is dropped, and they are compared by identity because
     * {@link TokenLifecycleManager} does not override {@code equals}.
     *
     * @return the combined configured total of every binding constructed over {@code manager}
     */
    private static long registerSessionTotal(TokenLifecycleManager manager, int maxSessions) {
        synchronized (SESSION_TOTALS_BY_MANAGER) {
            return SESSION_TOTALS_BY_MANAGER.merge(manager, (long) maxSessions, Long::sum);
        }
    }

    @Override
    public SessionHandle bind(SessionRecord sessionRecord) {
        Objects.requireNonNull(sessionRecord, "sessionRecord must not be null");
        SessionHandle handle = SessionHandle.generate(secureRandom);
        sessionStore.create(newInternalSessionId(), sessionRecord, handle, clock.instant());
        return handle;
    }

    @Override
    public Optional<ResolvedSession> resolve(SessionHandle handle) {
        return sessionStore.resolve(handle, clock.instant()).map(this::snapshot);
    }

    @Override
    public boolean recordAccess(SessionHandle handle) {
        return sessionStore.recordAccess(handle, clock.instant());
    }

    @Override
    public PersistOutcome persist(ResolvedSession basis, SessionRecord replacement) {
        Objects.requireNonNull(replacement, "replacement must not be null");
        Optional<String> internalSessionId = internalSessionIdOf(basis);
        if (internalSessionId.isEmpty()) {
            return PersistOutcome.GONE;
        }
        // The compare against the basis and the write are one step under the store monitor, so an end, an
        // eviction or a reissue that lands after the lookup above turns into GONE or SUPERSEDED here.
        return switch (sessionStore.replaceIfCurrent(internalSessionId.get(), basis.sessionRecord(), replacement,
                clock.instant())) {
            case REPLACED -> PersistOutcome.WRITTEN;
            case ABSENT -> PersistOutcome.GONE;
            case SUPERSEDED -> PersistOutcome.SUPERSEDED;
        };
    }

    @Override
    public Optional<SessionHandle> reissue(ResolvedSession basis, SessionRecord replacement) {
        Objects.requireNonNull(replacement, "replacement must not be null");
        Optional<String> internalSessionId = internalSessionIdOf(basis);
        if (internalSessionId.isEmpty()) {
            return Optional.empty();
        }
        String sessionId = internalSessionId.get();
        SessionHandle newHandle = SessionHandle.generate(secureRandom);
        // Presence check, record replace and handle swap are one step in the store: a session ended since
        // the lookup above is neither written back nor given a handle. The swap runs under the session lock,
        // so a token write or an end that checked the previous handle completes before the handle changes,
        // and one that checks after it finds the previous handle retired. Sessions a sub-changing re-issue
        // ends on other stripes are cleared after this lock has been released.
        boolean reissued = tokenCustody.underSessionLock(sessionId,
                () -> sessionStore.reissue(sessionId, replacement, newHandle, clock.instant()));
        return reissued ? Optional.of(newHandle) : Optional.empty();
    }

    /**
     * {@inheritDoc}
     * <p>
     * The clear capture is installed before the first lookup: a lookup that finds the session expired evicts
     * it and reports the end on this thread, and the capture hears that report as it hears the report of
     * the end itself. An expired session this call evicts — at the first lookup or at the handle check under
     * the session lock — reads as no live session: the call returns empty, also when its tokens were cleared,
     * and throws {@link IllegalStateException} when the clear failed. A handle a re-issue retired ends
     * nothing.
     */
    @Override
    public Optional<StoredToken> end(SessionHandle handle) {
        Objects.requireNonNull(handle, "handle must not be null");
        ClearCapture capture = new ClearCapture();
        boolean endedLive = tokenCustody.capturingClears(capture, () -> endByHandle(handle, capture));
        return capture.cleared(endedLive);
    }

    /**
     * Ends the live session {@code handle} names. Runs while {@code capture} is installed, so every end this
     * call causes — an eviction of an expired session included — reaches it.
     *
     * @return {@code true} if this call ended a live session; {@code false} when the handle names no session,
     *         names an expired one (which this call may have evicted), or a re-issue retired it
     */
    private boolean endByHandle(SessionHandle handle, ClearCapture capture) {
        Optional<SessionEntry> entry = sessionStore.resolve(handle, clock.instant());
        if (entry.isEmpty()) {
            return false;
        }
        String internalSessionId = entry.get().internalSessionId();
        capture.bindTo(internalSessionId);
        // The handle check and the end are one step under the session lock: a re-issue that retired this
        // handle since the lookup above leaves the session to its new handle, and nothing is ended. A session
        // that expired since the lookup is evicted by the check and cleared under the same, reentrant, lock.
        return tokenCustody.underSessionLock(internalSessionId,
                () -> stillNames(handle, internalSessionId) && sessionStore.end(internalSessionId).isPresent());
    }

    @Override
    public int endAll(LogoutSessionSelector selector) {
        return sessionStore.endAll(selector);
    }

    @Override
    public boolean storeTokens(SessionHandle handle, StoredToken token) {
        Objects.requireNonNull(token, "token must not be null");
        Optional<SessionEntry> entry = sessionStore.resolve(handle, clock.instant());
        if (entry.isEmpty()) {
            return false;
        }
        String internalSessionId = entry.get().internalSessionId();
        // The handle check and the write are one step under the session lock, against a fresh instant: a
        // session that ended or expired since the lookup above, or whose handle a re-issue retired, gets no
        // tokens. An expiry found here is evicted and reported after the store monitor has been left; the
        // report clears under the same, reentrant, session lock.
        return tokenCustody.underSessionLock(internalSessionId, () -> {
            if (!stillNames(handle, internalSessionId)) {
                return false;
            }
            tokenCustody.store(internalSessionId, token);
            return true;
        });
    }

    /**
     * Whether {@code handle} still resolves to the live session {@code internalSessionId}, evaluated at a
     * fresh instant. Callers hold that session's lock.
     */
    private boolean stillNames(SessionHandle handle, String internalSessionId) {
        return sessionStore.resolve(handle, clock.instant())
                .map(SessionEntry::internalSessionId)
                .filter(internalSessionId::equals)
                .isPresent();
    }

    @Override
    public int sweep() {
        return sessionStore.sweep(clock.instant());
    }

    private ResolvedSession snapshot(SessionEntry entry) {
        return new ResolvedSession(entry.sessionRecord(), entry.absoluteDeadline(), entry.idleDeadline(idleTimeout),
                this, entry.creationOrder());
    }

    /**
     * Finds the internal id of the session a snapshot of this binding names.
     *
     * @return the internal id, or empty when the session is no longer held
     * @throws IllegalArgumentException if another binding resolved {@code basis}
     */
    private Optional<String> internalSessionIdOf(ResolvedSession basis) {
        Objects.requireNonNull(basis, "basis must not be null");
        if (basis.resolvedBy() != this) {
            throw new IllegalArgumentException("basis was resolved by another session binding");
        }
        return sessionStore.internalSessionIdOf(basis.sessionReference());
    }

    private String newInternalSessionId() {
        byte[] entropy = new byte[INTERNAL_ID_BYTES];
        secureRandom.nextBytes(entropy);
        return ID_ENCODER.encodeToString(entropy);
    }

    /**
     * Owns the sessions' token writes and clears: the striped session locks, the token write,
     * and the {@link SessionEndListener} that clears the tokens of every ended session under the same lock.
     * It holds no reference to the binding or the store, so the store can be built with it before the
     * binding is complete.
     */
    private static final class TokenCustody implements SessionEndListener {

        /** The number of session-lock stripes: a fixed bound, so the lock array never grows. */
        private static final int LOCK_STRIPES = 64;

        private final ReentrantLock[] sessionLocks = new ReentrantLock[LOCK_STRIPES];
        private final TokenLifecycleManager tokenLifecycleManager;

        /**
         * The capture a {@link #capturingClears} on this thread fills. The store reports an end on the
         * thread whose operation ended the session, so a thread-confined slot reaches exactly the caller
         * that ended it.
         */
        private final ThreadLocal<@Nullable ClearCapture> pendingCapture = new ThreadLocal<>();

        TokenCustody(TokenLifecycleManager tokenLifecycleManager) {
            this.tokenLifecycleManager = tokenLifecycleManager;
            for (int stripe = 0; stripe < LOCK_STRIPES; stripe++) {
                sessionLocks[stripe] = new ReentrantLock();
            }
        }

        /**
         * The ends reported while this thread runs an {@link #underSessionLock} action, for sessions whose
         * stripe this thread does not hold; {@code null} outside such an action. They are cleared after
         * the action's lock has been released, so a thread never takes a second stripe lock while it
         * holds one.
         */
        private final ThreadLocal<@Nullable List<String>> deferredClears = new ThreadLocal<>();

        @Override
        public void sessionEnded(String internalSessionId) {
            List<String> deferred = deferredClears.get();
            if (deferred != null && !lockFor(internalSessionId).isHeldByCurrentThread()) {
                // Another session's stripe: a sub-changing re-issue ended the new subject's oldest session.
                // Taking that stripe here, inside our own, could cycle with a re-issue on the other stripe.
                deferred.add(internalSessionId);
                return;
            }
            clearAndOffer(internalSessionId);
        }

        private void clearAndOffer(String internalSessionId) {
            ClearOutcome cleared = clear(internalSessionId);
            ClearCapture capture = pendingCapture.get();
            if (capture != null) {
                capture.offer(internalSessionId, cleared);
            }
        }

        /**
         * Runs {@code ending} with {@code capture} installed on this thread, so the clear of every session
         * that operation ends — the deferred clears of {@link #underSessionLock} included — is offered to
         * it. {@code ending} may run one {@link #underSessionLock}; it is installed before any lookup that
         * can end the session, so an end reported by the lookup itself is captured too.
         */
        <T> T capturingClears(ClearCapture capture, Supplier<T> ending) {
            pendingCapture.set(capture);
            try {
                return ending.get();
            } finally {
                pendingCapture.remove();
            }
        }

        /**
         * Runs {@code action} under the session's lock — the lock every token write, every token clear,
         * every handle re-issue and every end by handle of that session takes. The lock is reentrant, so
         * an end the action causes on the same stripe clears under it on the same thread. An end the
         * action causes on another stripe is cleared after the lock has been released, also when the
         * action throws: the store removed that session before reporting it, so a token write for it
         * either checked its handle first and is cleared now, or finds it gone and writes nothing.
         * Callers never nest this method.
         */
        <T> T underSessionLock(String internalSessionId, Supplier<T> action) {
            ReentrantLock lock = lockFor(internalSessionId);
            List<String> deferred = new ArrayList<>();
            deferredClears.set(deferred);
            lock.lock();
            try {
                return action.get();
            } finally {
                lock.unlock();
                deferredClears.remove();
                deferred.forEach(this::clearAndOffer);
            }
        }

        /** Writes {@code token} for the session. Callers hold the session's lock and checked its handle. */
        void store(String internalSessionId, StoredToken token) {
            tokenLifecycleManager.store(internalSessionId, token);
        }

        /**
         * Clears the session's tokens and rotation family under the session's lock. The listener contract
         * forbids throwing — the store reports the remaining ends of the operation after this one — so a
         * failure is logged with its class name only and returned as a failed outcome, which the
         * {@link ClearCapture} of an {@code end} turns into an {@link IllegalStateException} for its caller.
         * Nothing retries the clear.
         */
        private ClearOutcome clear(String internalSessionId) {
            ReentrantLock lock = lockFor(internalSessionId);
            lock.lock();
            try {
                return new ClearOutcome(tokenLifecycleManager.revokeAndClear(internalSessionId).orElse(null), null);
            }
            // cui-rewrite:disable InvalidExceptionUsageRecipe
            catch (RuntimeException failure) {
                // Deliberate broad catch: TokenStore is an SPI whose remove declares no throws, so any
                // unchecked failure is possible here, and propagating it would stop the store from reporting
                // the other sessions the same operation ended. Only the class name is logged: a custom store
                // may put token material in the message.
                String failureClassName = failure.getClass().getName();
                LOGGER.warn(SessionLogMessages.WARN.SESSION_TOKEN_CLEAR_FAILED,
                        SessionLogMessages.mask(internalSessionId), failureClassName);
                return new ClearOutcome(null, failureClassName);
            } finally {
                lock.unlock();
            }
        }

        private ReentrantLock lockFor(String internalSessionId) {
            return sessionLocks[lockStripeOf(internalSessionId)];
        }
    }

    /**
     * The session-lock stripe of an internal session id: one of the 64 fixed stripes. Package-visible so a
     * test can place sessions on chosen stripes.
     */
    static int lockStripeOf(String internalSessionId) {
        return Math.floorMod(internalSessionId.hashCode(), TokenCustody.LOCK_STRIPES);
    }

    /**
     * What clearing one session's tokens produced: the bundle the session held, or {@code null} when it held
     * none; or, when the clear threw, the class name of the failure.
     */
    private record ClearOutcome(@Nullable StoredToken bundle, @Nullable String failureClassName) {
    }

    /**
     * The slot an {@code end} reads the clear of its session from, installed through
     * {@link TokenCustody#capturingClears}. It starts unbound, because the session's internal id is not
     * known before the first lookup, and that lookup can already end the session: an unbound capture takes
     * the first offered session as its own. The only end a lookup by handle can cause is the eviction of the
     * session that handle names, so the first offer is that session. Once the lookup has named a live
     * session, {@link #bindTo} fixes the id, and only that session's clear is taken from then on.
     * Thread-confined.
     */
    private static final class ClearCapture {

        private @Nullable String internalSessionId;
        private @Nullable ClearOutcome outcome;

        /** Fixes the session this capture reads: the live session the first lookup named. */
        void bindTo(String sessionId) {
            internalSessionId = sessionId;
        }

        void offer(String endedSessionId, ClearOutcome clearOutcome) {
            String own = internalSessionId;
            if (own == null) {
                internalSessionId = endedSessionId;
                own = endedSessionId;
            }
            if (own.equals(endedSessionId)) {
                outcome = clearOutcome;
            }
        }

        /**
         * @param endedLive whether the {@code end} ended a live session; an expired session it evicted is
         *                  no live session, and its bundle is not handed out
         * @return the bundle cleared for the live session the {@code end} ended; empty when it ended none,
         *         evicted an expired one, or the session held no tokens
         * @throws IllegalStateException if this thread ended or evicted the session and the clear failed;
         *                               its message names the failure's class only, and the failure is not
         *                               attached
         */
        Optional<StoredToken> cleared(boolean endedLive) {
            ClearOutcome captured = outcome;
            if (captured == null) {
                return Optional.empty();
            }
            String failureClassName = captured.failureClassName();
            if (failureClassName != null) {
                throw new IllegalStateException(CLEAR_FAILED_MESSAGE + failureClassName);
            }
            return endedLive ? Optional.ofNullable(captured.bundle()) : Optional.empty();
        }
    }
}
