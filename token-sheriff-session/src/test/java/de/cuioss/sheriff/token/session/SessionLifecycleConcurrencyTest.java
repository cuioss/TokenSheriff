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

import de.cuioss.sheriff.token.client.discovery.ProviderMetadata;
import de.cuioss.sheriff.token.client.lifecycle.RefreshScheduler;
import de.cuioss.sheriff.token.client.lifecycle.StoredToken;
import de.cuioss.sheriff.token.client.lifecycle.TokenLifecycleManager;
import de.cuioss.sheriff.token.client.logout.EndSessionFlow;
import de.cuioss.sheriff.token.client.logout.LogoutSessionSelector.BySession;
import de.cuioss.sheriff.token.client.logout.LogoutStep;
import de.cuioss.sheriff.token.client.logout.PostLogoutRedirectValidator;
import de.cuioss.sheriff.token.session.ServerSessionBindingTest.MutableClock;
import de.cuioss.sheriff.token.session.ServerSessionBindingTest.RecordingTokenStore;
import de.cuioss.sheriff.token.session.SessionRefreshDispositionTest.RecordingRevocationClient;
import de.cuioss.sheriff.token.session.SessionRefreshDispositionTest.ScriptedIdTokenBridge;
import de.cuioss.sheriff.token.session.SessionRefreshDispositionTest.ScriptedRefreshFlow;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimName;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimValue;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static de.cuioss.sheriff.token.session.ServerSessionBindingTest.sessionRecord;
import static de.cuioss.sheriff.token.session.SessionRefreshDispositionTest.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Pins the session lifecycle across threads ({@code SESSION-5} to {@code SESSION-7}): an RP-initiated
 * logout that lands while a refresh of the same session is held inside its token exchange wins — the
 * refresh returns {@code GONE}, the session does not come back, no {@code TokenStore} entry remains and
 * exactly one {@link SessionEndCause#LOGOUT} event is published; concurrent refreshes of one session make
 * one token request, every caller sees the session refreshed and each later caller applies its groups to
 * the record the caller before it wrote; and a listener that calls back into the binding from another thread — taking the very session
 * lock the end holds — does not deadlock it.
 * <p>
 * Every interleaving is forced with latches — the exchange is held until the other side has acted, and the
 * single-flight join is observed through the engine's own join hook — so no case depends on timing. The
 * latch waits carry a deadline only so that a regression fails instead of hanging the build.
 */
@EnableTestLogger
@EnableGeneratorController
@DisplayName("Session lifecycle under concurrency")
class SessionLifecycleConcurrencyTest {

    private static final long DEADLINE_SECONDS = 10;
    private static final int CALLERS = 8;
    /**
     * Far more binds than it takes, on average, to meet a session of one given lock stripe, and far fewer
     * than the default session bound, so no bind evicts a session and publishes an event.
     */
    private static final int MAX_LOCK_MATE_CANDIDATES = 2_000;
    private static final String REGISTERED_REDIRECT = "https://rp.example.com/postlogout";

    private final MutableClock clock = new MutableClock(T0);
    private final RecordingTokenStore tokenStore = new RecordingTokenStore();
    private final List<SessionEndedEvent> events = Collections.synchronizedList(new ArrayList<>());
    private final ScriptedRefreshFlow refreshFlow = new ScriptedRefreshFlow();
    private final ScriptedIdTokenBridge idTokenBridge = new ScriptedIdTokenBridge();
    private final RecordingRevocationClient revocationClient = new RecordingRevocationClient();
    private final ProviderMetadata metadata = metadataWithRevocationEndpoint();
    private final ExecutorService executor = Executors.newFixedThreadPool(CALLERS);

    @AfterEach
    void stopExecutor() {
        executor.shutdownNow();
    }

    private ServerSessionBinding binding(TokenLifecycleManager manager, List<SessionEndedListener> listeners) {
        return new ServerSessionBinding(SessionConfiguration.defaults(), manager, clock, listeners);
    }

    private ServerSessionBinding binding() {
        return binding(new TokenLifecycleManager(tokenStore, new RefreshScheduler()),
                List.<SessionEndedListener>of(events::add));
    }

    private SessionRefreshCoordinator coordinator(ServerSessionBinding binding) {
        return new SessionRefreshCoordinator(binding, metadata, refreshFlow, revocationClient, idTokenBridge,
                clientAuthentication());
    }

    private static SessionHandle liveSession(ServerSessionBinding binding) {
        SessionHandle handle = binding.bind(sessionRecord("sub1", "sid1"));
        assertTrue(binding.storeTokens(handle, new StoredToken(raw(), raw(), null, null, null, null)));
        return handle;
    }

    private List<SessionEndCause> causes() {
        synchronized (events) {
            return events.stream().map(SessionEndedEvent::cause).toList();
        }
    }

    private static void await(CountDownLatch latch, String what) {
        try {
            assertTrue(latch.await(DEADLINE_SECONDS, TimeUnit.SECONDS), what);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            fail("interrupted while waiting: " + what);
        }
    }

    private static <T> T result(Future<T> future) throws Exception {
        return future.get(DEADLINE_SECONDS, TimeUnit.SECONDS);
    }

    @Test
    @DisplayName("Should let a logout win over a refresh held inside its token exchange")
    void shouldLetLogoutBeatInFlightRefresh() throws Exception {
        ServerSessionBinding binding = binding();
        SessionRefreshCoordinator coordinator = coordinator(binding);
        SessionLogout sessionLogout = new SessionLogout(binding, new LogoutStep(revocationClient,
                new EndSessionFlow(new PostLogoutRedirectValidator(Set.of(REGISTERED_REDIRECT)))));
        SessionHandle handle = liveSession(binding);
        CountDownLatch inExchange = new CountDownLatch(1);
        CountDownLatch logoutDone = new CountDownLatch(1);
        refreshFlow.respondRotatingTo(raw());
        refreshFlow.duringExchange(() -> {
            inExchange.countDown();
            await(logoutDone, "the logout completes while the exchange is held");
        });

        Future<SessionRefreshOutcome> refresh = executor.submit(() -> coordinator.refreshIfDue(handle));
        await(inExchange, "the refresh reaches the token exchange");
        sessionLogout.logout(handle, metadata, clientAuthentication(), null, null);
        logoutDone.countDown();
        SessionRefreshOutcome outcome = result(refresh);

        assertAll("logout wins",
                () -> assertEquals(SessionRefreshOutcome.GONE, outcome, "the refresh reports the session gone"),
                () -> assertTrue(binding.resolve(handle).isEmpty(), "the session does not come back"),
                () -> assertEquals(0, tokenStore.heldCount(), "no TokenStore entry remains"),
                () -> assertEquals(List.of(SessionEndCause.LOGOUT), causes(), "exactly one event, by logout"),
                () -> assertEquals(1, refreshFlow.exchanges(), "one exchange was made"));
    }

    @Test
    @DisplayName("Should make one token request for concurrent refreshes, each caller writing onto the last record")
    void shouldSingleFlightConcurrentRefreshes() throws Exception {
        CountDownLatch joined = new CountDownLatch(CALLERS - 1);
        TokenLifecycleManager manager = new TokenLifecycleManager(tokenStore, new RefreshScheduler()) {
            @Override
            protected void onSingleFlightJoin(String sessionId) {
                joined.countDown();
            }
        };
        ServerSessionBinding binding = binding(manager, List.<SessionEndedListener>of(events::add));
        SessionRefreshCoordinator coordinator = coordinator(binding);
        SessionHandle handle = liveSession(binding);
        ResolvedSession before = binding.resolve(handle).orElseThrow();
        String newIdToken = raw();
        Map<String, ClaimValue> claims = new HashMap<>();
        claims.put(ClaimName.ISSUER.getName(), ClaimValue.forPlainString(ISS));
        claims.put(ClaimName.SUBJECT.getName(), ClaimValue.forPlainString("sub1"));
        claims.put(ClaimName.GROUPS.getName(), ClaimValue.forList("[\"refreshed\"]", List.of("refreshed")));
        idTokenBridge.answer(newIdToken, claims);
        refreshFlow.respondRotatingTo(raw());
        refreshFlow.carryIdToken(newIdToken);
        refreshFlow.duringExchange(() -> await(joined, "every other caller joins the one exchange"));
        // Bridge call 1 is the engine's check of the refreshed ID token; calls 2 to CALLERS + 1 are the
        // callers' reads of its claims, one before each caller's record write. Each later read waits until
        // the callers before it have returned and then scripts groups of its own, so the record shows which
        // caller wrote last: a later caller finds the record the earlier one wrote, not the one it resolved,
        // and applies only its groups to it.
        List<CountDownLatch> returned = new ArrayList<>();
        for (int caller = 0; caller < CALLERS; caller++) {
            returned.add(new CountDownLatch(1));
        }
        AtomicInteger returnedCount = new AtomicInteger();
        idTokenBridge.onEveryCall(call -> {
            int callerIndex = call - 2;
            if (callerIndex >= 1) {
                await(returned.get(callerIndex - 1), "the callers before this one have returned");
                Map<String, ClaimValue> late = new HashMap<>(claims);
                late.put(ClaimName.GROUPS.getName(), ClaimValue.forList("[\"late\"]", List.of("late-" + call)));
                idTokenBridge.answer(newIdToken, late);
            }
        });

        List<Future<SessionRefreshOutcome>> calls = new ArrayList<>();
        for (int caller = 0; caller < CALLERS; caller++) {
            calls.add(executor.submit(() -> {
                try {
                    return coordinator.refreshIfDue(handle);
                } finally {
                    returned.get(returnedCount.getAndIncrement()).countDown();
                }
            }));
        }
        List<SessionRefreshOutcome> outcomes = new ArrayList<>();
        for (Future<SessionRefreshOutcome> call : calls) {
            outcomes.add(result(call));
        }

        ResolvedSession after = binding.resolve(handle).orElseThrow();
        assertAll("single flight",
                () -> assertEquals(1, refreshFlow.exchanges(), "the token endpoint was called once"),
                () -> assertEquals(Collections.nCopies(CALLERS, SessionRefreshOutcome.REFRESHED), outcomes,
                        "every caller sees the session refreshed"),
                () -> assertEquals(List.of("late-" + (CALLERS + 1)), after.sessionRecord().groups(),
                        "each later caller applied the groups it read to the record the caller before it wrote"),
                () -> assertEquals(CALLERS + 1, idTokenBridge.calls(),
                        "every caller read the claims once and wrote the record"),
                () -> assertEquals(before.sessionRecord().sid(), after.sessionRecord().sid(), "sid kept"),
                () -> assertEquals(before.handleGeneration(), after.handleGeneration(), "none re-issued"),
                () -> assertEquals(newIdToken, binding.heldTokens(binding.internalSessionIdOf(after).orElseThrow())
                        .orElseThrow().idToken(), "the one refreshed bundle is held"),
                () -> assertEquals(List.of(), causes(), "no event"));
    }

    /**
     * Binds sessions until one shares the session lock of {@code session}, so a token write for it from
     * another thread must take the very lock an end of {@code session} holds.
     */
    private static SessionHandle sessionSharingLockWith(ServerSessionBinding binding, SessionHandle session) {
        String internalSessionId = internalSessionIdOf(binding, session);
        for (int candidate = 0; candidate < MAX_LOCK_MATE_CANDIDATES; candidate++) {
            SessionHandle mate = binding.bind(sessionRecord("sub-mate-" + candidate, null));
            if (binding.sharesSessionLock(internalSessionId, internalSessionIdOf(binding, mate))) {
                return mate;
            }
        }
        return fail("no session sharing the lock was bound within " + MAX_LOCK_MATE_CANDIDATES + " candidates");
    }

    private static String internalSessionIdOf(ServerSessionBinding binding, SessionHandle handle) {
        return binding.internalSessionIdOf(binding.resolve(handle).orElseThrow()).orElseThrow();
    }

    @Test
    @DisplayName("Should not deadlock a listener that calls back into the binding from another thread")
    void shouldNotDeadlockListenerCallingBack() throws Exception {
        AtomicReference<ServerSessionBinding> bindingRef = new AtomicReference<>();
        AtomicReference<SessionHandle> endedRef = new AtomicReference<>();
        AtomicReference<SessionHandle> otherRef = new AtomicReference<>();
        AtomicReference<SessionHandle> lockMateRef = new AtomicReference<>();
        List<Boolean> callbackResults = Collections.synchronizedList(new ArrayList<>());
        ExecutorService callbackThread = Executors.newSingleThreadExecutor();
        SessionEndedListener callingBack = event -> {
            if (event.cause() != SessionEndCause.LOGOUT) {
                return;
            }
            Future<List<Boolean>> callback = callbackThread.submit(() -> {
                ServerSessionBinding sessions = bindingRef.get();
                StoredToken token = new StoredToken(raw(), raw(), null, null, null, null);
                return List.of(
                        sessions.resolve(endedRef.get()).isEmpty(),
                        !sessions.storeTokens(endedRef.get(), token),
                        // Takes the lock of the ended session's stripe: blocks while the ending thread holds it
                        sessions.storeTokens(lockMateRef.get(), token),
                        sessions.resolve(sessions.bind(sessionRecord("sub3", "sid3"))).isPresent(),
                        sessions.endAll(new BySession(ISS, "sid2")) == 1);
            });
            try {
                callbackResults.addAll(callback.get(DEADLINE_SECONDS, TimeUnit.SECONDS));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                callbackResults.add(false);
            } catch (ExecutionException | TimeoutException e) {
                // A timeout here is the deadlock this test exists to catch; it fails the assertion below.
                callbackResults.add(false);
            }
        };
        try {
            ServerSessionBinding binding = binding(new TokenLifecycleManager(tokenStore, new RefreshScheduler()),
                    List.<SessionEndedListener>of(callingBack, events::add));
            bindingRef.set(binding);
            endedRef.set(liveSession(binding));
            otherRef.set(binding.bind(sessionRecord("sub2", "sid2")));
            lockMateRef.set(sessionSharingLockWith(binding, endedRef.get()));

            Future<Optional<StoredToken>> end = executor.submit(() -> binding.end(endedRef.get()));
            Optional<StoredToken> cleared = result(end);

            assertAll("callback completed",
                    () -> assertTrue(cleared.isPresent(), "the end completed and handed back the cleared tokens"),
                    () -> assertEquals(List.of(true, true, true, true, true), callbackResults,
                            "every call back into the binding, made from another thread, completed as expected"),
                    () -> assertEquals(2, causes().size(), "one event per ended session"),
                    () -> assertEquals(Set.of(SessionEndCause.LOGOUT, SessionEndCause.BACK_CHANNEL),
                            Set.copyOf(causes()), "the logout and the end the listener caused were both published"),
                    () -> assertTrue(binding.resolve(otherRef.get()).isEmpty(),
                            "the session the listener ended has ended"));
        } finally {
            callbackThread.shutdownNow();
        }
    }
}
