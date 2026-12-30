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
package de.cuioss.sheriff.token.client.lifecycle;

import de.cuioss.sheriff.token.client.token.RefreshTokenFamilyRevokedException;
import de.cuioss.test.generator.Generators;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import de.cuioss.test.juli.LogAsserts;
import de.cuioss.test.juli.TestLogLevel;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Store / retrieve / atomic-remove and lifecycle-orchestration tests for
 * {@link InMemoryTokenStore}, {@link TokenLifecycleManager}, and {@link RefreshScheduler}
 * ({@code CLIENT-22} / {@code CLIENT-24}) — deliverable 9.
 */
@EnableTestLogger
@EnableGeneratorController
@DisplayName("TokenStore + lifecycle orchestration")
class TokenStoreTest {

    private static final long SIGNAL_WAIT_SECONDS = 30;

    /** The states of a thread that waits for a monitor or a lock, or has ended. */
    private static final Set<Thread.State> HELD_OR_DONE = EnumSet.of(Thread.State.BLOCKED, Thread.State.WAITING,
            Thread.State.TERMINATED);

    private static StoredToken bearerToken() {
        return new StoredToken(Generators.letterStrings(20, 40).next(), Generators.letterStrings(20, 40).next(),
                null, null, null, null);
    }

    @Test
    @DisplayName("Should store then retrieve a token bundle for a session")
    void shouldStoreAndRetrieve() {
        var store = new InMemoryTokenStore();
        String sessionId = Generators.letterStrings(10, 20).next();
        StoredToken token = bearerToken();

        store.store(sessionId, token);

        assertEquals(token, store.retrieve(sessionId).orElseThrow(), "the stored bundle is retrieved");
    }

    @Test
    @DisplayName("Should atomically remove and return the stored bundle, leaving nothing behind")
    void shouldRemoveAtomically() {
        var store = new InMemoryTokenStore();
        String sessionId = Generators.letterStrings(10, 20).next();
        StoredToken token = bearerToken();
        store.store(sessionId, token);

        var removed = store.remove(sessionId);

        assertAll("atomic remove",
                () -> assertEquals(token, removed.orElseThrow(), "remove returns the taken bundle"),
                () -> assertTrue(store.retrieve(sessionId).isEmpty(), "nothing remains after remove"),
                () -> assertTrue(store.remove(sessionId).isEmpty(), "a second remove returns empty"));
    }

    @Test
    @DisplayName("Should fail closed after logout — revokeAndClear leaves the session with no token")
    void shouldFailClosedAfterLogout() {
        var manager = new TokenLifecycleManager(new InMemoryTokenStore(), new RefreshScheduler());
        String sessionId = Generators.letterStrings(10, 20).next();
        StoredToken token = bearerToken();
        manager.store(sessionId, token);

        var cleared = manager.revokeAndClear(sessionId);

        assertAll("logout fail-closed",
                () -> assertEquals(token, cleared.orElseThrow(), "the cleared bundle is returned for AS revocation"),
                () -> assertTrue(manager.get(sessionId).isEmpty(),
                        "a stale token can no longer be read through the store after logout"),
                () -> assertTrue(manager.revokeAndClear(sessionId).isEmpty(),
                        "a repeated logout clears nothing"));
        LogAsserts.assertLogMessagePresentContaining(TestLogLevel.INFO, "Cleared held tokens for session");
    }

    @Test
    @DisplayName("Should propagate a throwing TokenStore.retrieve rather than report the session as empty")
    void shouldPropagateThrowingRetrieve() {
        // A store that cannot be read is never evidence that the session holds no token: the failure
        // reaches the caller instead of being folded into an empty result a caller would read as
        // "logged out" (or, for needsRefresh, as "nothing to refresh").
        var storeFailure = new IllegalStateException("token store unavailable");
        var store = new InMemoryTokenStore() {
            @Override
            public Optional<StoredToken> retrieve(String sessionId) {
                throw storeFailure;
            }
        };
        var manager = new TokenLifecycleManager(store, new RefreshScheduler());
        String sessionId = Generators.letterStrings(10, 20).next();
        Instant now = Instant.now();

        assertAll("throwing retrieve",
                () -> assertEquals(storeFailure, assertThrows(IllegalStateException.class,
                        () -> manager.get(sessionId)), "get propagates the store failure unchanged"),
                () -> assertEquals(storeFailure, assertThrows(IllegalStateException.class,
                        () -> manager.needsRefresh(sessionId, now)),
                        "needsRefresh propagates the store failure unchanged"));
    }

    @Test
    @DisplayName("Should atomically update a present session and skip an absent one")
    void shouldUpdatePresentSessionOnly() {
        var store = new InMemoryTokenStore();
        String presentSession = Generators.letterStrings(10, 20).next();
        String absentSession = Generators.letterStrings(10, 20).next();
        StoredToken original = bearerToken();
        store.store(presentSession, original);
        String rotatedAccess = Generators.letterStrings(20, 40).next();

        var updated = store.update(presentSession,
                current -> current.refreshed(rotatedAccess, null, null, null, null));
        var skipped = store.update(absentSession,
                current -> current.refreshed(rotatedAccess, null, null, null, null));

        assertAll("atomic update",
                () -> assertEquals(rotatedAccess, updated.orElseThrow().accessToken(),
                        "a present session is transformed and returned"),
                () -> assertEquals(rotatedAccess, store.retrieve(presentSession).orElseThrow().accessToken(),
                        "the updated bundle replaces the stored one"),
                () -> assertTrue(skipped.isEmpty(), "an absent session yields empty"),
                () -> assertTrue(store.retrieve(absentSession).isEmpty(),
                        "an absent-session update never creates an entry"),
                () -> assertThrows(NullPointerException.class,
                        () -> store.update(presentSession, null), "a null updater is rejected"));
    }

    @Test
    @DisplayName("Should make applyRefresh a no-op once the session has been revoked (no stale write)")
    void shouldNotResurrectRevokedSessionOnRefresh() {
        var manager = new TokenLifecycleManager(new InMemoryTokenStore(), new RefreshScheduler());
        String sessionId = Generators.letterStrings(10, 20).next();
        StoredToken held = bearerToken();
        manager.store(sessionId, held);
        manager.revokeAndClear(sessionId);

        var refreshed = manager.applyRefresh(sessionId, held.refreshToken(), Generators.letterStrings(20, 40).next(),
                null, null, null, null);

        assertAll("refresh after logout is a no-op",
                () -> assertTrue(refreshed.isEmpty(),
                        "applying a refresh to a revoked session writes nothing back"),
                () -> assertTrue(manager.get(sessionId).isEmpty(),
                        "the revoked session stays empty — no token is resurrected"));
    }

    @Test
    @DisplayName("Should report proactive-refresh need based on the access-token expiry window")
    void shouldReportRefreshNeed() {
        var scheduler = new RefreshScheduler(Duration.ofSeconds(30));
        var manager = new TokenLifecycleManager(new InMemoryTokenStore(), scheduler);
        Instant now = Instant.now();
        String freshSession = Generators.letterStrings(10, 20).next();
        String expiringSession = Generators.letterStrings(10, 20).next();
        String unknownExpirySession = Generators.letterStrings(10, 20).next();
        manager.store(freshSession, new StoredToken(Generators.letterStrings(20, 40).next(), null, null, null,
                now.plusSeconds(300), null));
        manager.store(expiringSession, new StoredToken(Generators.letterStrings(20, 40).next(), null, null, null,
                now.plusSeconds(10), null));
        manager.store(unknownExpirySession, new StoredToken(Generators.letterStrings(20, 40).next(), null, null, null,
                null, null));

        assertAll("refresh scheduling",
                () -> assertFalse(manager.needsRefresh(freshSession, now), "a token far from expiry is not refreshed"),
                () -> assertTrue(manager.needsRefresh(expiringSession, now),
                        "a token inside the refresh window is refreshed"),
                () -> assertTrue(manager.needsRefresh(unknownExpirySession, now),
                        "a token with unknown (null) expiry is treated as refresh-eligible"),
                () -> assertFalse(manager.needsRefresh(Generators.letterStrings(10, 20).next(), now),
                        "an absent session never needs refresh"));
    }

    @Test
    @DisplayName("Should reject a null token, blank session id, and negative refresh lead")
    void shouldRejectInvalidInputs() {
        var store = new InMemoryTokenStore();
        var sessionId = Generators.letterStrings(10, 20).next();
        var token = bearerToken();
        var negativeLead = Duration.ofSeconds(-1);

        assertAll("input guards",
                () -> assertThrows(NullPointerException.class,
                        () -> store.store(sessionId, null)),
                () -> assertThrows(IllegalArgumentException.class, () -> store.store("  ", token)),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> new RefreshScheduler(negativeLead)));
    }

    @Test
    @DisplayName("Should treat the exact refresh-window edge as eligible and one instant earlier as not (injected clock)")
    void shouldRefreshExactlyAtWindowEdge() {
        var refreshLead = Duration.ofSeconds(30);
        var scheduler = new RefreshScheduler(refreshLead);
        // Injected clock: every reference instant is derived from a fixed base, so the boundary is
        // exercised deterministically without any wall-clock sleep.
        Instant expiresAt = Instant.now().plusSeconds(300);
        Instant windowOpensAt = expiresAt.minus(refreshLead);
        StoredToken token = new StoredToken(Generators.letterStrings(20, 40).next(), null, null, null, expiresAt,
                null);

        assertAll("refresh-window edge (injected clock)",
                () -> assertFalse(scheduler.needsRefresh(token, windowOpensAt.minusNanos(1)),
                        "one instant before the window opens is not yet refresh-eligible"),
                () -> assertTrue(scheduler.needsRefresh(token, windowOpensAt),
                        "exactly at the window edge the token is refresh-eligible"),
                () -> assertTrue(scheduler.needsRefresh(token, windowOpensAt.plusNanos(1)),
                        "just inside the window the token is refresh-eligible"),
                () -> assertTrue(scheduler.needsRefresh(token, expiresAt),
                        "at expiry the token is refresh-eligible"));
    }

    @Test
    @DisplayName("Should keep logout fail-closed under a concurrent refresh — a revoked session is never resurrected")
    void shouldNotResurrectSessionUnderConcurrentRefreshAndLogout() {
        var manager = new TokenLifecycleManager(new InMemoryTokenStore(), new RefreshScheduler());
        // computeIfPresent makes retrieve-transform-store atomic, so whichever thread runs first, the
        // final state after a concurrent logout is always empty: a refresh can never resurrect a
        // revoked session. A CyclicBarrier releases both threads simultaneously each iteration, so the
        // two start together without a timing assumption (no flake). Whether they meet inside the update is
        // left to chance here; shouldNotResurrectSessionWhenLogoutArrivesInsideUpdate makes it certain.
        int iterations = 500;
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            for (int i = 0; i < iterations; i++) {
                String sessionId = Generators.letterStrings(10, 20).next();
                StoredToken held = bearerToken();
                manager.store(sessionId, held);
                String rotatedAccess = Generators.letterStrings(20, 40).next();
                var barrier = new CyclicBarrier(2);

                Callable<Void> refreshTask = () -> {
                    barrier.await();
                    manager.applyRefresh(sessionId, held.refreshToken(), rotatedAccess, null, null, null, null);
                    return null;
                };
                Callable<Void> logoutTask = () -> {
                    barrier.await();
                    manager.revokeAndClear(sessionId);
                    return null;
                };
                var refreshResult = pool.submit(refreshTask);
                var logoutResult = pool.submit(logoutTask);

                assertDoesNotThrow(() -> {
                    refreshResult.get();
                    logoutResult.get();
                }, "neither concurrent operation fails");
                assertTrue(manager.get(sessionId).isEmpty(),
                        "after a concurrent logout the session holds no token — refresh cannot resurrect it");
            }
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("Should end with no token when the logout arrives while update runs its function")
    void shouldNotResurrectSessionWhenLogoutArrivesInsideUpdate() throws Exception {
        // The certain form of the loop above: the update function itself starts the logout and returns
        // only once that thread is held by the store or has finished, so the logout always falls between
        // the read and the write of the update. An update that reads first and writes later lets the
        // logout finish in between and then writes the session back.
        var store = new InMemoryTokenStore();
        String sessionId = Generators.letterStrings(10, 20).next();
        store.store(sessionId, bearerToken());
        String rotatedAccess = Generators.letterStrings(20, 40).next();
        FutureTask<Optional<StoredToken>> logout = new FutureTask<>(() -> store.remove(sessionId));
        var logoutThread = new Thread(logout, "logout-inside-update");

        store.update(sessionId, current -> {
            logoutThread.start();
            awaitHeldOrDone(logoutThread);
            return current.refreshed(rotatedAccess, null, null, null, null);
        });
        Optional<StoredToken> taken = logout.get(SIGNAL_WAIT_SECONDS, TimeUnit.SECONDS);

        assertAll("a logout that arrives inside update",
                () -> assertTrue(store.retrieve(sessionId).isEmpty(),
                        "the logout is final: the update does not write the session back"),
                () -> assertEquals(Optional.of(rotatedAccess), taken.map(StoredToken::accessToken),
                        "the logout waited for the update and took the bundle it wrote, the one to revoke"));
    }

    @Test
    @DisplayName("Should keep bundle and rotation family together when a login arrives inside a logout")
    void shouldKeepBundleAndFamilyTogetherWhenLoginArrivesInsideLogout() throws Exception {
        // The store starts the login after it removed the bundle of the logout, which is before
        // revokeAndClear removes the rotation family, and returns only once the login is held by the grant
        // lock or has finished.
        var loginThread = new AtomicReference<Thread>();
        var store = new InMemoryTokenStore() {
            @Override
            public Optional<StoredToken> remove(String sessionId) {
                Optional<StoredToken> removed = super.remove(sessionId);
                Thread pending = loginThread.getAndSet(null);
                if (pending != null) {
                    pending.start();
                    awaitHeldOrDone(pending);
                }
                return removed;
            }
        };
        var manager = new TokenLifecycleManager(store, new RefreshScheduler());
        String sessionId = Generators.letterStrings(10, 20).next();
        StoredToken loggedOut = bearerToken();
        StoredToken login = bearerToken();
        StoredToken laterLogin = bearerToken();
        manager.store(sessionId, loggedOut);
        FutureTask<Optional<StoredToken>> loginTask = new FutureTask<>(() -> manager.store(sessionId, login));
        loginThread.set(new Thread(loginTask, "login-inside-logout"));

        Optional<StoredToken> cleared = manager.revokeAndClear(sessionId);
        loginTask.get(SIGNAL_WAIT_SECONDS, TimeUnit.SECONDS);

        assertAll("the logout and the login each ran as one step",
                () -> assertEquals(Optional.of(loggedOut), cleared, "the logout hands back the bundle it cleared"),
                () -> assertEquals(Optional.of(login), manager.get(sessionId), "the login's bundle is stored"));
        // The family is not readable from outside. A family that tracks the login's refresh token remembers
        // it as superseded once a later login replaces it, and then refuses its replay as reuse; a session
        // whose family was removed after the login has nothing to remember it with.
        manager.store(sessionId, laterLogin);
        manager.store(sessionId, login);
        String replayedAccess = Generators.letterStrings(20, 40).next();
        String replayedRefresh = Generators.letterStrings(20, 40).next();
        String supersededRefresh = login.refreshToken();
        assertThrows(RefreshTokenFamilyRevokedException.class,
                () -> manager.applyRefresh(sessionId, supersededRefresh, replayedAccess, replayedRefresh, null,
                        null, null),
                "the login's rotation family was stored with its bundle and outlived the logout");
    }

    /**
     * Waits until {@code thread} is held by a lock another thread owns, or has finished. A thread that
     * does neither within the bound fails the test.
     */
    private static void awaitHeldOrDone(Thread thread) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(SIGNAL_WAIT_SECONDS);
        while (!HELD_OR_DONE.contains(thread.getState())) {
            assertTrue(System.nanoTime() < deadline, "the started thread is neither held nor done: " + thread);
            Thread.onSpinWait();
        }
    }
}
