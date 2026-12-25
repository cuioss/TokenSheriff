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

import de.cuioss.sheriff.token.client.auth.ClientAuthentication;
import de.cuioss.sheriff.token.client.discovery.ProviderMetadata;
import de.cuioss.sheriff.token.client.flow.RefreshFlow;
import de.cuioss.sheriff.token.client.lifecycle.RevocationClient;
import de.cuioss.sheriff.token.client.lifecycle.StoredToken;
import de.cuioss.sheriff.token.client.lifecycle.TokenLifecycleManager;
import de.cuioss.sheriff.token.client.logout.LogoutSessionSelector;
import de.cuioss.sheriff.token.client.token.IdTokenValidationBridge;
import de.cuioss.sheriff.token.session.internal.InMemorySessionStore;
import de.cuioss.sheriff.token.session.internal.SessionEndListener;
import de.cuioss.sheriff.token.session.internal.SessionEntry;
import de.cuioss.sheriff.token.session.internal.SessionLogMessages;
import de.cuioss.tools.logging.CuiLogger;
import org.jspecify.annotations.Nullable;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.WeakHashMap;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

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
 * absolute deadline. Expired sessions are evicted lazily, by the operations {@link SessionBinding} names
 * when they find one, and by {@link #sweep}.
 * <p>
 * <strong>Token writes are ordered against session end.</strong> Tokens for a session are written on two
 * paths. {@code TokenLifecycleManager.store} writes unconditionally, so a new grant is written only under
 * the session's lock — one stripe of a fixed array, indexed by the internal id — by one of two methods.
 * {@link #storeTokens} checks inside the lock, against a fresh instant of the clock, that the presented
 * handle still resolves to that live session, and only then calls {@code TokenLifecycleManager.store}; a
 * session found expired there is evicted like any other expired session.
 * {@link #reissue(ResolvedSession, SessionRecord, StoredToken)} writes the grant of a step-up in the step
 * that replaces the record and swaps the handle: the store's compare-and-set against the basis is its check
 * that the session is live, and a write that fails ends the session. Every way a session ends removes it from the store first; the
 * store then reports the end after it has left its monitor, and the binding takes the same session lock
 * around {@code TokenLifecycleManager.revokeAndClear}, which removes the session's {@code TokenStore} entry
 * and rotation family. Either the end removed the session before the handle check, and nothing is written,
 * or the write completed before the clear, and the clear removes it. A late step-up after a logout therefore
 * leaves no tokens behind.
 * <p>
 * The other path is a refresh through the {@link SessionRefreshCoordinator}: {@code TokenLifecycleManager.refreshBearer}
 * writes the refreshed bundle without the session lock, because the exchange is a network call. That write
 * is a compare-and-set of the engine inside the {@code TokenStore}'s atomic update: it writes only while the
 * store still holds the bundle whose refresh token the exchange presented. A clear that removed the entry
 * first leaves nothing to write to, and a clear that comes after removes the refreshed bundle, so a refresh
 * racing an end leaves no tokens behind either. What the coordinator does after the exchange — write the
 * refreshed claims into the record, or end the session — checks the token store and acts in one step under
 * the session lock, so a new grant, or a clear this binding makes, lands before that check or after the
 * action. The engine's own clear after a refused refresh, like its token write, takes no session lock and can
 * land in between.
 * <p>
 * <strong>Handle changes are ordered too.</strong> {@link #reissue} swaps the handle under the same session
 * lock, and {@link #end} checks the presented handle and ends the session under it. A write or an end that
 * checked the previous handle therefore completes before the swap, and one that checks after the swap finds
 * the previous handle retired: it writes nothing, and ends nothing.
 * <p>
 * <strong>Lock order.</strong> Token writes of a new grant, re-issues and ends by handle first look the
 * session up under the store monitor alone and release it; a token write or an end by handle that finds the
 * session expired there evicts it, and that end is cleared and published at once, as every end caused
 * outside a session lock.
 * They then take the session lock and then the store monitor, for the handle check and the store operation,
 * released before any token call. The coordinator's record write and its ends after a refresh take the
 * session lock, read the token store under it, and take the store monitor inside it for each store
 * operation. Every end leaves the store monitor before its report takes the session
 * lock. A session's {@code iss} and
 * {@code sub} are fixed for its life, so a write that keeps a session ends no other session: every end an
 * action under a session lock causes is that session's own, and its clear takes the same lock again,
 * reentrantly. No path takes the session lock while holding the store monitor, no path takes a second
 * session lock while holding one, and no {@code TokenLifecycleManager} call runs under the store monitor,
 * so no lock cycle exists.
 * <p>
 * <strong>A logout during a login.</strong> A back-channel logout is remembered for ten minutes. A login or step-up
 * that completes within that time for the provider session it named, or for a login its subject made before it,
 * creates and re-issues nothing: {@link #bind} then returns a handle that names no session, as if the logout had
 * come a moment after the login.
 * <p>
 * <strong>Session-ended events.</strong> After the tokens of an ended session were cleared — or clearing
 * them failed — the binding publishes one {@link SessionEndedEvent} for that session to every
 * {@link SessionEndedListener} it was constructed with, in order ({@code SESSION-7}). The event names the
 * {@link SessionEndCause} and the session's {@link ResolvedSession#sessionReference() reference}, its
 * position in the store's creation order. An end caused under a session lock is published only once the
 * ending thread has released that lock, and every end is published outside the store monitor, so a listener
 * that calls back into the binding takes no second session lock and no lock cycle opens. Each listener call
 * is isolated: whatever it throws is logged as {@code TokenSheriffSession-102}, the next listener is
 * still called, and the result of the ending operation is unaffected. {@link #end} ends with
 * {@link SessionEndCause#LOGOUT}, {@link #bindReplacing} with {@link SessionEndCause#REPLACED_BY_LOGIN},
 * {@link #endAll} with {@link SessionEndCause#BACK_CHANNEL}.
 * <p>
 * <strong>Boot messages.</strong> Construction logs {@code TokenSheriffSession-1}: sessions are held in
 * this process only (ADR-0033 Q7). When the configured session totals of the bindings in use over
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

    /**
     * For how long after a back-channel logout a login or step-up that would hold the ended provider session is
     * refused: longer than a callback takes from the redemption of its code to its session.
     */
    static final Duration LOGOUT_MEMORY = InMemorySessionStore.LOGOUT_MEMORY;

    /** The width of an internal session id: 256 bits, as wide as a handle. */
    private static final int INTERNAL_ID_BYTES = 32;

    private static final Base64.Encoder ID_ENCODER = Base64.getUrlEncoder().withoutPadding();

    /**
     * The message prefix of the {@link IllegalStateException} {@link #end} throws when the session ended but
     * clearing its tokens failed; the failure's class name follows, never its message.
     */
    static final String CLEAR_FAILED_MESSAGE = "The session has ended, but clearing its tokens failed: ";

    /**
     * The configured session total of every binding in use over a manager, keyed weakly by the manager and by
     * the binding's session store, which nothing but the binding references; guarded by its own monitor.
     */
    private static final Map<TokenLifecycleManager, Map<InMemorySessionStore, Long>> SESSION_TOTALS_BY_MANAGER =
            new WeakHashMap<>();

    /** Per instance, never static, so a native-image build cannot capture a seeded generator. */
    private final SecureRandom secureRandom = new SecureRandom();
    /**
     * The token every snapshot of this binding carries and no one else holds: a snapshot built through
     * {@link ResolvedSession#of} by another party carries another object and is refused.
     */
    private final Object snapshotOwner = new Object();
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
        this(configuration, tokenLifecycleManager, clock, List.of());
    }

    /**
     * Creates a binding on the given clock that tells the given listeners of every session it ends.
     *
     * @param configuration          the session limits, never {@code null}
     * @param tokenLifecycleManager  the client engine holding the sessions' tokens, never {@code null}
     * @param clock                  the clock every deadline is evaluated against, never {@code null}
     * @param sessionEndedListeners  the listeners told of every ended session, in this order; the list is
     *                               copied, never {@code null}, and holds no {@code null} element
     * @throws NullPointerException if an argument is {@code null} or a listener is {@code null}
     */
    public ServerSessionBinding(SessionConfiguration configuration, TokenLifecycleManager tokenLifecycleManager,
            Clock clock, List<SessionEndedListener> sessionEndedListeners) {
        Objects.requireNonNull(configuration, "configuration must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
        this.idleTimeout = configuration.getIdleTimeout();
        this.tokenCustody = new TokenCustody(
                Objects.requireNonNull(tokenLifecycleManager, "tokenLifecycleManager must not be null"),
                List.copyOf(Objects.requireNonNull(sessionEndedListeners, "sessionEndedListeners must not be null")));
        this.sessionStore = new InMemorySessionStore(configuration, tokenCustody);
        LOGGER.info(SessionLogMessages.INFO.SESSIONS_PROCESS_LOCAL);
        long sharedTotal = registerSessionTotal(tokenLifecycleManager, sessionStore, configuration.getMaxSessions());
        if (sharedTotal > ROTATION_FAMILY_CAP) {
            LOGGER.warn(SessionLogMessages.WARN.SESSION_TOTAL_EXCEEDS_ROTATION_FAMILIES,
                    sharedTotal, ROTATION_FAMILY_CAP);
        }
    }

    /**
     * Adds a binding's configured session total to the totals of the bindings in use over the
     * same manager. The manager caps its rotation families over every session it holds, so the warning
     * must compare that cap with the combined total, not with one binding's. The keys are weak, so a
     * manager or a binding that is no longer referenced is dropped once it has been collected, and they are
     * compared by identity because neither class overrides {@code equals}.
     *
     * @return the combined configured total of the bindings in use over {@code manager}
     */
    private static long registerSessionTotal(TokenLifecycleManager manager, InMemorySessionStore store,
            int maxSessions) {
        synchronized (SESSION_TOTALS_BY_MANAGER) {
            Map<InMemorySessionStore, Long> totals =
                    SESSION_TOTALS_BY_MANAGER.computeIfAbsent(manager, _ -> new WeakHashMap<>());
            totals.put(store, (long) maxSessions);
            return totals.values().stream().mapToLong(Long::longValue).sum();
        }
    }

    @Override
    public SessionHandle bind(SessionRecord sessionRecord) {
        Objects.requireNonNull(sessionRecord, "sessionRecord must not be null");
        SessionHandle handle = SessionHandle.generate(secureRandom);
        sessionStore.create(newInternalSessionId(), sessionRecord, handle, clock.instant());
        return handle;
    }

    /**
     * {@inheritDoc}
     * <p>
     * The presented session is ended through the same end-by-handle step as {@link #end}, with cause
     * {@link SessionEndCause#REPLACED_BY_LOGIN}, and its tokens are cleared locally; nothing is revoked. A
     * failed clear is logged as {@code TokenSheriffSession-101} by the clear itself and is not rethrown, so
     * the login completes. The new session is then bound as {@link #bind} binds it; the event of the replaced
     * session has been published by then.
     */
    @Override
    public SessionHandle bindReplacing(SessionHandle presented, SessionRecord sessionRecord) {
        Objects.requireNonNull(presented, "presented must not be null");
        Objects.requireNonNull(sessionRecord, "sessionRecord must not be null");
        ClearCapture capture = new ClearCapture();
        // The capture is read by no one: a failed clear was logged where it happened, and a login is not
        // refused because the session it replaces kept tokens under an id no handle reaches any more.
        tokenCustody.capturingClears(capture,
                () -> endByHandle(presented, capture, SessionEndCause.REPLACED_BY_LOGIN));
        return bind(sessionRecord);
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
        return reissueUnderSessionLock(basis, replacement, null).map(Reissued::handle);
    }

    /**
     * {@inheritDoc}
     * <p>
     * The record replace, the handle swap and the token write run under the session's lock, the lock a
     * refresh's record write takes: that write compares the ID token the session holds, so it lands either
     * before this step — and this compare-and-set then fails on the replaced record — or after it, when the
     * session holds the new grant's ID token and the refresh writes nothing. A session ended by the failed
     * token write is ended with the cause {@link SessionEndCause#LOGOUT}, as {@link #end} ends one.
     */
    @Override
    public Optional<Reissued> reissue(ResolvedSession basis, SessionRecord replacement, StoredToken tokens) {
        Objects.requireNonNull(tokens, "tokens must not be null");
        return reissueUnderSessionLock(basis, replacement, tokens);
    }

    private Optional<Reissued> reissueUnderSessionLock(ResolvedSession basis, SessionRecord replacement,
            @Nullable StoredToken tokens) {
        Objects.requireNonNull(replacement, "replacement must not be null");
        Optional<String> internalSessionId = internalSessionIdOf(basis);
        if (internalSessionId.isEmpty()) {
            return Optional.empty();
        }
        String sessionId = internalSessionId.get();
        SessionHandle newHandle = SessionHandle.generate(secureRandom);
        // The compare against the basis record and handle generation, the record replace and the handle
        // swap are one step in the store: a session ended since the lookup above, a basis a later write
        // replaced and a snapshot whose handle a later re-issue retired are neither written back nor
        // given a handle. The swap runs under the session lock, so a token write or an end that checked
        // the previous handle completes before the handle changes, and one that checks after it finds
        // the previous handle retired. A grant's tokens are written under the same lock: an end that
        // removed the session meanwhile clears them once it takes the lock.
        return tokenCustody.underSessionLock(sessionId, () -> {
            if (!sessionStore.reissue(sessionId, basis.sessionRecord(), basis.handleGeneration(), replacement,
                    newHandle, clock.instant())) {
                return Optional.empty();
            }
            Optional<StoredToken> replaced = tokens == null ? Optional.empty()
                    : storeOrEnd(sessionId, newHandle, tokens);
            return Optional.of(new Reissued(newHandle, replaced.orElse(null)));
        });
    }

    /**
     * Writes the tokens of a re-issue; a write that fails ends the session before the failure propagates.
     * Runs under the session lock, and so does the end, reentrantly: no other writer of the session runs
     * between the failed write and the end.
     *
     * @return the bundle of the grant this write replaced
     */
    private Optional<StoredToken> storeOrEnd(String sessionId, SessionHandle newHandle, StoredToken tokens) {
        boolean stored = false;
        try {
            Optional<StoredToken> replaced = tokenCustody.store(sessionId, tokens);
            stored = true;
            return replaced;
        } finally {
            if (!stored) {
                endUnreachable(newHandle);
            }
        }
    }

    /**
     * Ends the session a handle names that no caller has received: the session of a re-issue whose token
     * write failed. A handle that names no session — the re-issue was refused before anything was written —
     * ends nothing.
     */
    private void endUnreachable(SessionHandle handle) {
        try {
            end(handle);
        } catch (IllegalStateException _) {
            // The session has ended; the failed clear of its tokens is logged. The failure of the re-issue
            // is the one the caller is owed, and it is already on its way.
        }
    }

    /**
     * {@inheritDoc}
     * <p>
     * The clear capture is installed before the first lookup: a lookup that finds the session expired evicts
     * it and reports the end on this thread, and the capture hears that report as it hears the report of
     * the end itself. An expired session this call evicts — at the first lookup or at the handle check under
     * the session lock — reads as no live session: the call returns empty, also when its tokens were cleared,
     * and throws {@link IllegalStateException} when the clear failed. A handle one of the session's last
     * {@value SessionEntry#REMEMBERED_RETIRED_HANDLES} re-issues retired ends the session like its current
     * handle; a handle retired longer ago names no session and ends nothing. A session this call has found is ended whatever re-issues it since.
     */
    @Override
    public Optional<StoredToken> end(SessionHandle handle) {
        Objects.requireNonNull(handle, "handle must not be null");
        ClearCapture capture = new ClearCapture();
        boolean endedLive = tokenCustody.capturingClears(capture,
                () -> endByHandle(handle, capture, SessionEndCause.LOGOUT));
        return capture.cleared(endedLive);
    }

    /**
     * Ends the live session {@code handle} names with {@code cause}. Runs while {@code capture} is installed,
     * so every end this call causes — an eviction of an expired session included — reaches it.
     *
     * @return {@code true} if this call ended a live session; {@code false} when the handle names no session
     *         — unknown, or retired longer ago than the session remembers — or names an expired
     *         one, which this call has evicted
     */
    private boolean endByHandle(SessionHandle handle, ClearCapture capture, SessionEndCause cause) {
        Optional<SessionEntry> entry = resolveToEnd(handle);
        if (entry.isEmpty()) {
            return false;
        }
        String internalSessionId = entry.get().internalSessionId();
        SessionRecord identity = entry.get().sessionRecord();
        capture.bindTo(internalSessionId);
        // The lookup above has found the session to end, and no re-issue since saves it: the end under the
        // session lock goes by the session, not by the handle, so a logout in flight wins over every
        // step-up that completes beside it, however many. A session that expired since the lookup is
        // evicted as expired, and cleared under the same, reentrant, lock.
        return tokenCustody.underSessionLock(internalSessionId, () -> {
            Instant now = clock.instant();
            Optional<SessionEntry> held = heldEntry(internalSessionId, identity);
            if (held.isEmpty()) {
                return false;
            }
            if (held.get().isExpiredAt(now, idleTimeout)) {
                sessionStore.end(internalSessionId, SessionEndCause.EXPIRY);
                return false;
            }
            return sessionStore.end(internalSessionId, cause).isPresent();
        });
    }

    /**
     * The live session an end under {@code handle} ends: the session the handle names or, when it names
     * none, the session that remembers it as retired.
     */
    private Optional<SessionEntry> resolveToEnd(SessionHandle handle) {
        return sessionStore.resolve(handle, clock.instant())
                .or(() -> sessionStore.resolveRetired(handle, clock.instant()));
    }

    @Override
    public int endAll(LogoutSessionSelector selector) {
        FailedClears failedClears = new FailedClears();
        int ended = tokenCustody.capturingClears(failedClears,
                () -> sessionStore.endAll(selector, clock.instant()));
        return ended - failedClears.count();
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

    /**
     * {@inheritDoc}
     * <p>
     * The handle check and the read are one step under the session lock, the lock a re-issue writes the
     * record, the handle and the tokens under: a snapshot taken under a handle a re-issue has retired reads
     * nothing, so a request that carried the previous cookie never sees the grant of a step-up that
     * completed beside it. An expired session nothing has evicted yet reads as no session; the read evicts
     * nothing.
     */
    @Override
    public Optional<StoredToken> tokens(ResolvedSession session) {
        Optional<String> internalSessionId = internalSessionIdOf(session);
        if (internalSessionId.isEmpty()) {
            return Optional.empty();
        }
        String sessionId = internalSessionId.get();
        return tokenCustody.underSessionLock(sessionId, () -> {
            Instant now = clock.instant();
            return heldEntry(sessionId, session.sessionRecord())
                    .filter(entry -> entry.handleGeneration() == session.handleGeneration())
                    .filter(entry -> !entry.isExpiredAt(now, idleTimeout))
                    .flatMap(_ -> tokenCustody.held(sessionId));
        });
    }

    @Override
    public int sweep() {
        return sessionStore.sweep(clock.instant());
    }

    private ResolvedSession snapshot(SessionEntry entry) {
        return new ResolvedSession(entry.sessionRecord(), entry.absoluteDeadline(), entry.idleDeadline(idleTimeout),
                snapshotOwner, entry.creationOrder(), entry.handleGeneration());
    }

    // Package-private hooks of the SessionRefreshCoordinator (SESSION-5). They take and return the internal
    // session id, so it never leaves this package, and they run on this binding's own token lifecycle
    // manager and clock, so the coordinator cannot refresh through another manager or judge against
    // another clock. None of them holds a session lock or the store monitor while the engine refreshes;
    // the record write and the two ends after a refresh read the token store under the session lock,
    // never under the store monitor.

    /** The clock every deadline of this binding is evaluated against. */
    Clock clock() {
        return clock;
    }

    /**
     * The token bundle the session currently holds.
     *
     * @param internalSessionId the internal id of the session
     * @return the bundle, or empty when the session holds none
     */
    Optional<StoredToken> heldTokens(String internalSessionId) {
        return tokenCustody.held(internalSessionId);
    }

    /**
     * Whether the session's access token is inside the engine's proactive-refresh window now.
     *
     * @param internalSessionId the internal id of the session
     * @return {@code true} when the engine would refresh it, which includes a token whose expiry is
     *         unknown: the engine treats it as always due; {@code false} when it holds no token
     */
    boolean refreshDue(String internalSessionId) {
        return tokenCustody.needsRefresh(internalSessionId, clock.instant());
    }

    /**
     * Refreshes the session's tokens through {@link TokenLifecycleManager#refreshBearer}: the engine
     * declines a sender-constrained bundle on the read whose refresh token it would present, and its
     * single-flight and its {@code RefreshDisposition} table decide everything that follows a refusal. A grant
     * that replaced the one the caller read is declined on the same read, so it is never presented here.
     *
     * @param expectedRefreshToken the refresh token of the bundle the caller read
     * @return the refreshed bundle, or the bundle of a newer grant stored while the exchange was in flight;
     *         or empty when no refreshable bundle is held, when the held bundle is sender-constrained or
     *         carries another refresh token than the expected one, or when the session's tokens were removed
     *         while the exchange was in flight
     */
    Optional<StoredToken> refreshTokens(String internalSessionId, ProviderMetadata metadata,
            RefreshFlow refreshFlow, RevocationClient revocationClient,
            IdTokenValidationBridge idTokenValidationBridge, ClientAuthentication clientAuthentication,
            String expectedRefreshToken) {
        return tokenCustody.refresh(internalSessionId, metadata, refreshFlow, revocationClient,
                idTokenValidationBridge, clientAuthentication, expectedRefreshToken);
    }

    /**
     * Writes refreshed claims into the session's record, under the session's lock. In this order: a session
     * no longer held, or expired now, answers {@link RefreshedRecordWrite#GONE}; a session whose token
     * store no longer holds {@code refreshedIdToken} answers {@link RefreshedRecordWrite#NOT_HELD}; otherwise
     * the record becomes what {@code claims} makes of the one the session holds at that moment. That is one step
     * in the store, so another write that replaced the record before it is built upon and none is lost to it.
     * <p>
     * The session lock covers every token write of a new grant and every token clear this binding makes, so
     * neither lands between the check of the held ID token and the write. The engine takes no such lock when
     * a refresh writes its tokens, or when it clears them after a refused refresh.
     *
     * @param internalSessionId the internal id of the session
     * @param sameEndUser       a record of the session, to find it by its {@code iss} and {@code sub}
     * @param claims            applies the claims of the refreshed ID token to a record; it computes and does
     *                          nothing else
     * @param refreshedIdToken  the ID token the claims were read from
     * @return what was found and done
     * @throws RuntimeException the failure of the token store when it cannot be read; nothing is written then
     */
    RefreshedRecordWrite writeRefreshedRecord(String internalSessionId, SessionRecord sameEndUser,
            UnaryOperator<SessionRecord> claims, String refreshedIdToken) {
        return tokenCustody.underSessionLock(internalSessionId, () -> {
            Instant now = clock.instant();
            Optional<SessionEntry> entry = heldEntry(internalSessionId, sameEndUser);
            if (entry.isEmpty()) {
                return RefreshedRecordWrite.GONE;
            }
            if (!entry.get().isExpiredAt(now, idleTimeout) && !holdsIdToken(internalSessionId, refreshedIdToken)) {
                return RefreshedRecordWrite.NOT_HELD;
            }
            // An expired session is evicted here and nothing is written
            return sessionStore.update(internalSessionId, claims, now) ? RefreshedRecordWrite.WRITTEN
                    : RefreshedRecordWrite.GONE;
        });
    }

    /**
     * Ends the session with cause {@link SessionEndCause#REFRESH} after a refused refresh, but only while its
     * token store still holds no entry for it: the check and the end are one step under the session's lock,
     * which every token write of a new grant takes, so a grant stored after the refusal keeps the session. A
     * token store that cannot be read is no evidence that the tokens are gone: the session is kept, and the
     * read's failure is attached to {@code refusal} as suppressed. The event is published after the lock is
     * released.
     *
     * @param internalSessionId the internal id of the session
     * @param refusal           the refusal the caller rethrows
     * @return {@link RefusalEnd#ENDED} if this call ended the session, {@link RefusalEnd#ALREADY_ENDED} when
     *         the store held no entry and the session had ended already, {@link RefusalEnd#KEPT} when an entry
     *         is held or the store cannot be read
     */
    RefusalEnd endIfTokensRemoved(String internalSessionId, RuntimeException refusal) {
        return tokenCustody.underSessionLock(internalSessionId, () -> {
            boolean removed;
            try {
                removed = tokenCustody.held(internalSessionId).isEmpty();
            }
            // cui-rewrite:disable InvalidExceptionUsageRecipe
            catch (RuntimeException unobservable) {
                // Deliberate broad catch: a TokenStore is consumer code, and its failure must not replace the
                // refusal the caller is owed.
                attachSuppressed(refusal, unobservable);
                return RefusalEnd.KEPT;
            }
            if (!removed) {
                return RefusalEnd.KEPT;
            }
            return sessionStore.end(internalSessionId, SessionEndCause.REFRESH).isPresent()
                    ? RefusalEnd.ENDED : RefusalEnd.ALREADY_ENDED;
        });
    }

    /**
     * Ends the session with cause {@link SessionEndCause#REFRESH} after the claims of its refreshed ID token
     * could not be read or named another end-user, but only while nothing has changed since: the handle
     * generation is still the one {@code basis} was resolved under, and the token store still holds
     * {@code unreadableIdToken}. The check and the end are one step under the session's lock. A token store
     * that cannot be read is no evidence of a change: the session is ended when the handle generation is
     * unchanged, and the read's failure is attached to {@code failure} as suppressed. The event is published
     * after the lock is released.
     *
     * @param internalSessionId the internal id of the session
     * @param basis             the snapshot the refresh started from
     * @param unreadableIdToken the ID token whose claims were not taken
     * @param failure           the failure the caller rethrows
     * @return {@code true} if this call ended the session
     */
    boolean endIfClaimsUnchanged(String internalSessionId, ResolvedSession basis, String unreadableIdToken,
            RuntimeException failure) {
        return tokenCustody.underSessionLock(internalSessionId, () -> {
            Optional<SessionEntry> entry = heldEntry(internalSessionId, basis.sessionRecord());
            if (entry.isEmpty() || entry.get().handleGeneration() != basis.handleGeneration()) {
                return false;
            }
            boolean unchanged;
            try {
                unchanged = holdsIdToken(internalSessionId, unreadableIdToken);
            }
            // cui-rewrite:disable InvalidExceptionUsageRecipe
            catch (RuntimeException unobservable) {
                // Deliberate broad catch: a TokenStore is consumer code, and its failure must not replace the
                // failure the caller is owed.
                attachSuppressed(failure, unobservable);
                unchanged = true;
            }
            return unchanged && sessionStore.end(internalSessionId, SessionEndCause.REFRESH).isPresent();
        });
    }

    /** Whether the session's token store holds a bundle carrying {@code idToken}. */
    private boolean holdsIdToken(String internalSessionId, String idToken) {
        return tokenCustody.held(internalSessionId).map(StoredToken::idToken).filter(idToken::equals).isPresent();
    }

    /**
     * The session's current entry, whatever its handle generation. It is found through the subject index of
     * the session's own {@code iss} and {@code sub}, which are fixed for its life, so a handle re-issued
     * since {@code sameEndUser} was read does not hide it. An expired session nothing has evicted yet is
     * found too.
     */
    private Optional<SessionEntry> heldEntry(String internalSessionId, SessionRecord sameEndUser) {
        return sessionStore.findBySubject(sameEndUser.iss(), sameEndUser.sub()).stream()
                .filter(candidate -> candidate.internalSessionId().equals(internalSessionId))
                .findFirst();
    }

    private static void attachSuppressed(RuntimeException owed, RuntimeException unobservable) {
        if (unobservable != owed) {
            owed.addSuppressed(unobservable);
        }
    }

    /** What {@link #endIfTokensRemoved} found and did. */
    enum RefusalEnd {

        /** The token store held no entry and this call ended the session. */
        ENDED,

        /** The token store held no entry and the session had already ended. */
        ALREADY_ENDED,

        /** The token store holds an entry, or cannot be read; the session is kept. */
        KEPT
    }

    /** What {@link #writeRefreshedRecord} found and did. */
    enum RefreshedRecordWrite {

        /** The session's record states the refreshed claims now. */
        WRITTEN,

        /** The session is not held, or is expired; nothing was written. */
        GONE,

        /** The token store no longer holds the refreshed ID token; nothing was written. */
        NOT_HELD
    }

    /**
     * Finds the internal id of the session a snapshot of this binding names. Also a hook of the
     * {@link SessionRefreshCoordinator}.
     *
     * @return the internal id, or empty when the session is no longer held
     * @throws IllegalArgumentException if another binding resolved {@code basis}
     */
    Optional<String> internalSessionIdOf(ResolvedSession basis) {
        Objects.requireNonNull(basis, "basis must not be null");
        if (basis.resolvedBy() != snapshotOwner) {
            throw new IllegalArgumentException("basis was resolved by another session binding");
        }
        return sessionStore.internalSessionIdOf(basis.sessionReference());
    }

    /**
     * Whether one of the last {@value SessionEntry#REMEMBERED_RETIRED_HANDLES} re-issues of a live session
     * retired {@code handle}. Such a handle resolves no session for any read or write, but its session lives on
     * under a newer handle. An unknown handle, a handle retired longer ago, and the handle of a
     * session that has ended answer {@code false}; so does the retired handle of a session that is expired
     * now, which this lookup evicts. Also a hook of the {@link SessionRefreshCoordinator}.
     *
     * @param handle the handle a request presented, never {@code null}
     * @return {@code true} when a live session remembers {@code handle} as retired
     */
    boolean retiredByReissue(SessionHandle handle) {
        return sessionStore.resolveRetired(handle, clock.instant()).isPresent();
    }

    /**
     * Whether two sessions share one session lock; for tests that must contend for the lock of a session.
     *
     * @param internalSessionId      the internal id of one session, never {@code null}
     * @param otherInternalSessionId the internal id of the other session, never {@code null}
     * @return {@code true} when both ids map to the same lock stripe
     */
    boolean sharesSessionLock(String internalSessionId, String otherInternalSessionId) {
        return tokenCustody.lockFor(internalSessionId) == tokenCustody.lockFor(otherInternalSessionId);
    }

    private String newInternalSessionId() {
        byte[] entropy = new byte[INTERNAL_ID_BYTES];
        secureRandom.nextBytes(entropy);
        return ID_ENCODER.encodeToString(entropy);
    }

    /**
     * Owns the sessions' token writes and clears and the publication of their ends: the striped session
     * locks, the token write, and the {@link SessionEndListener} that clears the tokens of every ended
     * session under the same lock and then publishes its {@link SessionEndedEvent}. It holds no reference to
     * the binding or the store, so the store can be built with it before the binding is complete.
     */
    private static final class TokenCustody implements SessionEndListener {

        /** The number of session-lock stripes: a fixed bound, so the lock array never grows. */
        private static final int LOCK_STRIPES = 64;

        private final ReentrantLock[] sessionLocks = new ReentrantLock[LOCK_STRIPES];
        private final TokenLifecycleManager tokenLifecycleManager;
        private final List<SessionEndedListener> sessionEndedListeners;

        /**
         * The capture a {@link #capturingClears} on this thread fills. The store reports an end on the
         * thread whose operation ended the session, so a thread-confined slot reaches exactly the caller
         * that ended it.
         */
        private final ThreadLocal<@Nullable ClearObserver> pendingCapture = new ThreadLocal<>();

        /**
         * The events of the sessions ended on this thread while it runs an {@link #underSessionLock}, held
         * back until that lock is released; {@code null} while the thread holds no session lock taken there.
         */
        private final ThreadLocal<@Nullable List<SessionEndedEvent>> deferredEvents = new ThreadLocal<>();

        TokenCustody(TokenLifecycleManager tokenLifecycleManager, List<SessionEndedListener> sessionEndedListeners) {
            this.tokenLifecycleManager = tokenLifecycleManager;
            this.sessionEndedListeners = sessionEndedListeners;
            for (int stripe = 0;stripe < LOCK_STRIPES;stripe++) {
                sessionLocks[stripe] = new ReentrantLock();
            }
        }

        /**
         * Clears the ended session's tokens, offers the clear to the capture installed on this thread, and
         * publishes the session's event — at once when this thread holds no session lock, otherwise once
         * {@link #underSessionLock} has released it. The store calls this after it has left its monitor.
         */
        @Override
        public void sessionEnded(SessionEntry ended, SessionEndCause cause) {
            String internalSessionId = ended.internalSessionId();
            ClearOutcome cleared = clear(internalSessionId);
            ClearObserver capture = pendingCapture.get();
            if (capture != null) {
                capture.offer(internalSessionId, cause, cleared);
            }
            SessionEndedEvent event = new SessionEndedEvent(ended.sessionRecord(), ended.creationOrder(), cause);
            List<SessionEndedEvent> deferred = deferredEvents.get();
            if (deferred != null) {
                deferred.add(event);
            } else {
                publish(List.of(event));
            }
        }

        /**
         * Runs {@code ending} with {@code capture} installed on this thread, so the clear of every session
         * that operation ends is offered to it. {@code ending} may run one {@link #underSessionLock}; it is
         * installed before any lookup that can end the session, so an end reported by the lookup itself is
         * captured too. A capture installed by an outer call on this thread — a listener that ends another
         * session while an end is still in progress — is restored afterwards.
         */
        <T> T capturingClears(ClearObserver capture, Supplier<T> ending) {
            ClearObserver outer = pendingCapture.get();
            pendingCapture.set(capture);
            try {
                return ending.get();
            } finally {
                if (outer == null) {
                    pendingCapture.remove();
                } else {
                    pendingCapture.set(outer);
                }
            }
        }

        /**
         * Runs {@code action} under the session's lock — the lock every write of a new grant, every token clear
         * this binding makes, every handle re-issue, every end by handle, and the coordinator's record write and
         * ends after a refresh of that session take. The engine writes and clears the tokens of a refresh without
         * it. The only end such an action
         * causes is that session's own, so its clear takes the same lock again, reentrantly, on the same
         * thread. The events of the sessions the action ends are published after the lock is released, so a
         * listener that calls back into the binding takes no second session lock. Callers never nest this
         * method; a nested call would publish with the outermost one.
         */
        <T> T underSessionLock(String internalSessionId, Supplier<T> action) {
            if (deferredEvents.get() != null) {
                return locked(internalSessionId, action);
            }
            List<SessionEndedEvent> deferred = new ArrayList<>();
            deferredEvents.set(deferred);
            try {
                return locked(internalSessionId, action);
            } finally {
                deferredEvents.remove();
                publish(deferred);
            }
        }

        private <T> T locked(String internalSessionId, Supplier<T> action) {
            ReentrantLock lock = lockFor(internalSessionId);
            lock.lock();
            try {
                return action.get();
            } finally {
                lock.unlock();
            }
        }

        /**
         * Tells every listener, in order, of every event. Each call is isolated whatever the listener throws
         * — a runtime exception, an {@link Error} or a checked exception thrown undeclared: the failure is
         * logged with the listener's class name and the failure's class name — never the message, which may
         * carry the session's claims — and the next listener, and the next event, are still delivered.
         * <p>
         * Each delivery runs as a {@link FutureTask} on the calling thread, which records whatever the
         * listener throws as the task's failure instead of letting it leave this method.
         */
        private void publish(List<SessionEndedEvent> events) {
            for (SessionEndedEvent event : events) {
                for (SessionEndedListener listener : sessionEndedListeners) {
                    FutureTask<@Nullable Void> delivery =
                            new FutureTask<>(() -> listener.sessionEnded(event), null);
                    delivery.run();
                    if (delivery.state() == Future.State.FAILED) {
                        // A listener is consumer code, and its failure must neither stop the next delivery
                        // nor change the result of the operation that ended the session.
                        LOGGER.warn(SessionLogMessages.WARN.SESSION_ENDED_LISTENER_FAILED,
                                listener.getClass().getName(), delivery.exceptionNow().getClass().getName());
                    }
                }
            }
        }

        /**
         * Writes {@code token} for the session. Callers hold the session's lock and checked its handle.
         *
         * @return the bundle of the grant this write replaced
         */
        Optional<StoredToken> store(String internalSessionId, StoredToken token) {
            return tokenLifecycleManager.store(internalSessionId, token);
        }

        /** The bundle the session holds; no lock is taken, the token store's read is atomic. */
        Optional<StoredToken> held(String internalSessionId) {
            return tokenLifecycleManager.get(internalSessionId);
        }

        /** Whether the session's access token is inside the engine's proactive-refresh window at {@code now}. */
        boolean needsRefresh(String internalSessionId, Instant now) {
            return tokenLifecycleManager.needsRefresh(internalSessionId, now);
        }

        /**
         * Refreshes the session's tokens through the engine. No session lock is held: the exchange is a
         * network call, and the engine orders its write against a concurrent clear by its own compare-and-set.
         */
        Optional<StoredToken> refresh(String internalSessionId, ProviderMetadata metadata, RefreshFlow refreshFlow,
                RevocationClient revocationClient, IdTokenValidationBridge idTokenValidationBridge,
                ClientAuthentication clientAuthentication, String expectedRefreshToken) {
            return tokenLifecycleManager.refreshBearer(internalSessionId, metadata, refreshFlow, revocationClient,
                    idTokenValidationBridge, clientAuthentication, expectedRefreshToken);
        }

        /**
         * Clears the session's tokens and rotation family under the session's lock. The listener contract
         * forbids throwing — the store reports the remaining ends of the operation after this one — so a
         * failure of any kind — a runtime exception, an {@link Error} or a checked exception thrown undeclared
         * by a custom {@code TokenStore} — is logged with its class name only and returned as a failed
         * outcome, which the {@link ClearCapture} of an {@code end} turns into an
         * {@link IllegalStateException} for its caller. Nothing retries the clear.
         * <p>
         * The clear runs as a {@link FutureTask} on the calling thread, as {@link #publish} runs a listener,
         * which records whatever it throws as the task's failure instead of letting it leave this method.
         */
        private ClearOutcome clear(String internalSessionId) {
            ReentrantLock lock = lockFor(internalSessionId);
            lock.lock();
            try {
                FutureTask<Optional<StoredToken>> clearing =
                        new FutureTask<>(() -> tokenLifecycleManager.revokeAndClear(internalSessionId));
                clearing.run();
                if (clearing.state() != Future.State.FAILED) {
                    return new ClearOutcome(clearing.resultNow().orElse(null), null);
                }
                // A failed clear must not stop the store from reporting the other sessions the same operation
                // ended. Only the class name is logged: a custom store may put token material in the message.
                String failureClassName = clearing.exceptionNow().getClass().getName();
                LOGGER.warn(SessionLogMessages.WARN.SESSION_TOKEN_CLEAR_FAILED,
                        SessionLogMessages.mask(internalSessionId), failureClassName);
                return new ClearOutcome(null, failureClassName);
            } finally {
                lock.unlock();
            }
        }

        /** The lock of the session's stripe: one of the {@value #LOCK_STRIPES} fixed stripes. */
        private ReentrantLock lockFor(String internalSessionId) {
            return sessionLocks[Math.floorMod(internalSessionId.hashCode(), LOCK_STRIPES)];
        }
    }

    /**
     * What clearing one session's tokens produced: the bundle the session held, or {@code null} when it held
     * none; or, when the clear threw, the class name of the failure.
     */
    private record ClearOutcome(@Nullable StoredToken bundle, @Nullable String failureClassName) {
    }

    /** What {@link TokenCustody#capturingClears} tells of every session an operation on this thread ended. */
    @FunctionalInterface
    private interface ClearObserver {

        void offer(String endedSessionId, SessionEndCause cause, ClearOutcome clearOutcome);
    }

    /**
     * Counts the sessions a back-channel logout ended whose tokens could not be cleared. A listener that finds
     * an expired session meanwhile evicts it with another cause, which is not counted. Thread-confined.
     */
    private static final class FailedClears implements ClearObserver {

        private int count;

        @Override
        public void offer(String endedSessionId, SessionEndCause cause, ClearOutcome clearOutcome) {
            if (cause == SessionEndCause.BACK_CHANNEL && clearOutcome.failureClassName() != null) {
                count++;
            }
        }

        int count() {
            return count;
        }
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
    private static final class ClearCapture implements ClearObserver {

        private @Nullable String internalSessionId;
        private @Nullable ClearOutcome outcome;

        /** Fixes the session this capture reads: the live session the first lookup named. */
        void bindTo(String sessionId) {
            internalSessionId = sessionId;
        }

        @Override
        public void offer(String endedSessionId, SessionEndCause cause, ClearOutcome clearOutcome) {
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
