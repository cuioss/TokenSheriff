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

import de.cuioss.sheriff.token.client.dpop.ConstraintBinding;
import de.cuioss.sheriff.token.client.flow.CredentialRejectedException;
import de.cuioss.sheriff.token.client.lifecycle.RefreshScheduler;
import de.cuioss.sheriff.token.client.lifecycle.RevocationClient;
import de.cuioss.sheriff.token.client.lifecycle.StoredToken;
import de.cuioss.sheriff.token.client.lifecycle.TokenLifecycleManager;
import de.cuioss.sheriff.token.client.logout.LogoutSessionSelector.BySession;
import de.cuioss.sheriff.token.session.ServerSessionBindingTest.MutableClock;
import de.cuioss.sheriff.token.session.ServerSessionBindingTest.RecordingTokenStore;
import de.cuioss.sheriff.token.session.SessionRefreshDispositionTest.ScriptedIdTokenBridge;
import de.cuioss.sheriff.token.session.SessionRefreshDispositionTest.ScriptedRefreshFlow;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimName;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimValue;
import de.cuioss.test.generator.Generators;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import de.cuioss.test.juli.LogAsserts;
import de.cuioss.test.juli.TestLogLevel;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

import static de.cuioss.sheriff.token.session.SessionRefreshDispositionTest.CLIENT_CONFIGURATION;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Pins what the {@link SessionRefreshCoordinator} ({@code SESSION-5}) does when another call lands between
 * its own steps: a bundle that turns sender-constrained between the coordinator's read and the engine's
 * capture gets no token request; the claims of a refreshed ID token reach the record when another write
 * replaced it — {@code sid}, when the token carries one, and {@code groups}, the {@code sid} index included —
 * but not when the session no longer holds that token, and the re-application is bounded; and a session is
 * ended after a refresh only when what was observed is unchanged: after a refused refresh only while its
 * token store holds no entry, after unreadable claims only while its handle generation is unchanged and it
 * holds the unreadable token or its token store cannot be read.
 * <p>
 * Each interleaving is placed deterministically through a hook of the scheduler, the ID-token bridge or the
 * token store. The ID-token bridge is called twice per refresh that returns a new ID token: first by the
 * engine, then by the coordinator.
 */
@EnableTestLogger
@EnableGeneratorController
@DisplayName("SessionRefreshCoordinator: interleavings")
class SessionRefreshInterleavingTest {

    private static final Instant T0 = SessionRefreshDispositionTest.T0;
    private static final String ISS = SessionRefreshDispositionTest.ISS;
    private static final String ENDED_BY_REFRESH = SessionRefreshDispositionTest.ENDED_BY_REFRESH;
    private static final long AWAIT_SECONDS = 10;

    private final MutableClock clock = new MutableClock(T0);
    private final HookedTokenStore tokenStore = new HookedTokenStore();
    private final HookedScheduler scheduler = new HookedScheduler();
    private final List<SessionEndedEvent> events = Collections.synchronizedList(new ArrayList<>());
    private final ScriptedRefreshFlow refreshFlow = new ScriptedRefreshFlow();
    private final ScriptedIdTokenBridge idTokenBridge = new ScriptedIdTokenBridge();
    private final ServerSessionBinding binding = new ServerSessionBinding(SessionConfiguration.defaults(),
            new TokenLifecycleManager(tokenStore, scheduler), clock, List.<SessionEndedListener>of(events::add));
    private final SessionRefreshCoordinator coordinator = new SessionRefreshCoordinator(binding,
            SessionRefreshDispositionTest.metadataWithRevocationEndpoint(), refreshFlow,
            new RevocationClient(CLIENT_CONFIGURATION), idTokenBridge,
            SessionRefreshDispositionTest.clientAuthentication());

    private static String raw() {
        return Generators.letterStrings(20, 40).next();
    }

    private static SessionRecord loginRecord() {
        return SessionRecord.builder().iss(ISS).sub("sub1").sid("sid-login").acr("acr-login")
                .amr(List.of("pwd")).authTime(T0.minusSeconds(60)).groups(List.of("g-login")).build();
    }

    /** The record a concurrent write — another refresh or a step-up login — leaves. */
    private static SessionRecord otherRecord(String suffix) {
        return SessionRecord.builder().iss(ISS).sub("sub1").sid("sid-" + suffix).acr("acr-" + suffix)
                .amr(List.of("otp")).authTime(T0).groups(List.of("g-" + suffix)).build();
    }

    /** A bound session holding a plain-bearer bundle with an unknown expiry, which is always due. */
    private SessionHandle liveSession() {
        SessionHandle handle = binding.bind(loginRecord());
        assertTrue(binding.storeTokens(handle, new StoredToken(raw(), raw(), raw(), null, null, null)));
        return handle;
    }

    private String sessionId(SessionHandle handle) {
        return binding.internalSessionIdOf(binding.resolve(handle).orElseThrow()).orElseThrow();
    }

    private SessionRecord recordOf(SessionHandle handle) {
        return binding.resolve(handle).orElseThrow().sessionRecord();
    }

    private List<SessionEndCause> causes() {
        synchronized (events) {
            return events.stream().map(SessionEndedEvent::cause).toList();
        }
    }

    /**
     * Scripts a refreshed ID token of the session's end-user carrying {@code sid} (none for {@code null}) and
     * {@code groups}: its raw form is a compact JWS over the JSON body its claims are mapped from.
     */
    private String scriptedIdToken(@Nullable String sid, List<String> groups) {
        Map<String, ClaimValue> claims = new HashMap<>();
        claims.put(ClaimName.ISSUER.getName(), ClaimValue.forPlainString(ISS));
        claims.put(ClaimName.SUBJECT.getName(), ClaimValue.forPlainString("sub1"));
        String groupsJson = groups.stream().map(group -> "\"" + group + "\"").collect(Collectors.joining(",", "[", "]"));
        claims.put(ClaimName.GROUPS.getName(), ClaimValue.forList(groupsJson, groups));
        StringBuilder body = new StringBuilder("{\"iss\":\"" + ISS + "\",\"sub\":\"sub1\",\"groups\":" + groupsJson
                + ",\"nonce\":\"" + raw() + "\"");
        if (sid != null) {
            claims.put("sid", ClaimValue.forPlainString(sid));
            body.append(",\"sid\":\"").append(sid).append('"');
        }
        String idToken = jwt(body.append('}').toString());
        idTokenBridge.answer(idToken, claims);
        return idToken;
    }

    /** Scripts a refreshed ID token whose empty {@code sid} cannot be read. */
    private String unreadableIdToken() {
        Map<String, ClaimValue> claims = new HashMap<>();
        claims.put(ClaimName.ISSUER.getName(), ClaimValue.forPlainString(ISS));
        claims.put(ClaimName.SUBJECT.getName(), ClaimValue.forPlainString("sub1"));
        claims.put("sid", ClaimValue.forPlainString(""));
        String idToken = jwt("{\"iss\":\"" + ISS + "\",\"sub\":\"sub1\",\"sid\":\"\",\"nonce\":\"" + raw() + "\"}");
        idTokenBridge.answer(idToken, claims);
        return idToken;
    }

    private static String jwt(String jsonBody) {
        Base64.Encoder encoder = Base64.getUrlEncoder().withoutPadding();
        return encoder.encodeToString("{\"alg\":\"RS256\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8))
                + "." + encoder.encodeToString(jsonBody.getBytes(StandardCharsets.UTF_8))
                + "." + encoder.encodeToString("signature".getBytes(StandardCharsets.UTF_8));
    }

    @Nested
    @DisplayName("A bundle that turns sender-constrained")
    class SenderConstraint {

        @Test
        @DisplayName("Should send nothing for a DPoP bundle stored between the coordinator's read and the capture")
        void shouldSendNothingForBundleTurnedDpop() {
            SessionHandle handle = liveSession();
            StoredToken dpop = new StoredToken(raw(), raw(), raw(), ConstraintBinding.dpop(raw()), null, null);
            // The coordinator has read the bearer bundle and asks whether it is due: the DPoP grant lands now
            scheduler.onNextCheck(() -> assertTrue(binding.storeTokens(handle, dpop)));
            refreshFlow.respondWith(null);

            SessionRefreshOutcome outcome = coordinator.refreshIfDue(handle);

            assertAll("declined in the engine's capture",
                    () -> assertEquals(SessionRefreshOutcome.NOT_REFRESHABLE, outcome),
                    () -> assertEquals(0, refreshFlow.exchanges(), "no token request was sent"),
                    () -> assertEquals(Optional.of(dpop), binding.heldTokens(sessionId(handle)),
                            "the DPoP bundle is held as it was stored"),
                    () -> assertEquals(List.of(), causes(), "no session ended"));
        }
    }

    @Nested
    @DisplayName("Refreshed claims and a record another write replaced")
    class SupersededRecordWrite {

        @Test
        @DisplayName("Should apply sid and groups to the record another write left, re-indexing the sid")
        void shouldReapplySidAndGroups() {
            SessionHandle handle = liveSession();
            refreshFlow.respondWith(scriptedIdToken("sid-refreshed", List.of("g-refreshed")));
            idTokenBridge.onCall(2, () -> assertEquals(PersistOutcome.WRITTEN,
                    binding.persist(binding.resolve(handle).orElseThrow(), otherRecord("other"))));

            SessionRefreshOutcome outcome = coordinator.refreshIfDue(handle);

            SessionRecord after = recordOf(handle);
            assertAll("sid and groups follow the held ID token, the rest of the other write is kept",
                    () -> assertEquals(SessionRefreshOutcome.REFRESHED, outcome),
                    () -> assertEquals("sid-refreshed", after.sid()),
                    () -> assertEquals(List.of("g-refreshed"), after.groups()),
                    () -> assertEquals("acr-other", after.acr(), "acr of the current record kept"),
                    () -> assertEquals(List.of("otp"), after.amr(), "amr of the current record kept"),
                    () -> assertEquals(T0, after.authTime(), "auth_time of the current record kept"),
                    () -> assertEquals(0, binding.endAll(new BySession(ISS, "sid-other")),
                            "the superseded sid no longer reaches the session"),
                    () -> assertEquals(1, binding.endAll(new BySession(ISS, "sid-refreshed")),
                            "a back-channel logout for the held token's sid reaches it"));
        }

        @Test
        @DisplayName("Should evict a session that expired during the exchange, clearing and announcing it")
        void shouldEvictSessionExpiredDuringExchange() {
            SessionHandle handle = liveSession();
            String id = sessionId(handle);
            refreshFlow.respondWith(scriptedIdToken("sid-refreshed", List.of("g-refreshed")));
            idTokenBridge.onCall(2, () -> clock.advance(Duration.ofDays(2)));

            SessionRefreshOutcome outcome = coordinator.refreshIfDue(handle);

            assertAll("expired between the exchange and the record write",
                    () -> assertEquals(SessionRefreshOutcome.GONE, outcome),
                    () -> assertEquals(List.of(SessionEndCause.EXPIRY), causes()),
                    () -> assertEquals(Optional.empty(), binding.heldTokens(id), "the tokens are cleared"));
        }

        @Test
        @DisplayName("Should keep the current sid when the refreshed token carries none")
        void shouldTakeSidOnlyWhenCarried() {
            SessionHandle handle = liveSession();
            refreshFlow.respondWith(scriptedIdToken(null, List.of("g-refreshed")));
            idTokenBridge.onCall(2, () -> assertEquals(PersistOutcome.WRITTEN,
                    binding.persist(binding.resolve(handle).orElseThrow(), otherRecord("other"))));

            assertEquals(SessionRefreshOutcome.REFRESHED, coordinator.refreshIfDue(handle));

            assertAll("groups taken, sid kept",
                    () -> assertEquals("sid-other", recordOf(handle).sid()),
                    () -> assertEquals(List.of("g-refreshed"), recordOf(handle).groups()));
        }

        @Test
        @DisplayName("Should apply sid and groups to a record re-issued meanwhile, under the new handle")
        void shouldReapplyToReissuedRecord() {
            SessionHandle handle = liveSession();
            AtomicReference<SessionHandle> reissued = new AtomicReference<>();
            refreshFlow.respondWith(scriptedIdToken("sid-refreshed", List.of("g-refreshed")));
            // A step-up that re-issues before it stores its tokens: the accepted residual
            idTokenBridge.onCall(2, () -> reissued.set(
                    binding.reissue(binding.resolve(handle).orElseThrow(), otherRecord("step-up")).orElseThrow()));

            SessionRefreshOutcome outcome = coordinator.refreshIfDue(handle);

            SessionRecord after = recordOf(reissued.get());
            assertAll("the current record is found through the re-issued handle",
                    () -> assertEquals(SessionRefreshOutcome.REFRESHED, outcome),
                    () -> assertEquals("sid-refreshed", after.sid()),
                    () -> assertEquals(List.of("g-refreshed"), after.groups()),
                    () -> assertEquals("acr-step-up", after.acr(), "the step-up's acr is kept"),
                    () -> assertTrue(binding.resolve(handle).isEmpty(), "the retired handle resolves nothing"));
        }

        @Test
        @DisplayName("Should write no claims of a refresh whose ID token the session no longer holds")
        void shouldWriteNothingForTokenNoLongerHeld() {
            SessionHandle handle = liveSession();
            StoredToken stepUp = new StoredToken(raw(), raw(), raw(), null, null, null);
            refreshFlow.respondWith(scriptedIdToken("sid-refreshed", List.of("g-refreshed")));
            idTokenBridge.onCall(2, () -> assertTrue(binding.storeTokens(handle, stepUp)));

            SessionRefreshOutcome outcome = coordinator.refreshIfDue(handle);

            assertAll("the record is left to the token the session holds",
                    () -> assertEquals(SessionRefreshOutcome.REFRESHED, outcome),
                    () -> assertEquals(loginRecord(), recordOf(handle)),
                    () -> assertEquals(Optional.of(stepUp), binding.heldTokens(sessionId(handle))),
                    () -> assertEquals(1, binding.endAll(new BySession(ISS, "sid-login"))));
        }

        @Test
        @Timeout(value = 10, unit = TimeUnit.SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
        @DisplayName("Should give up after the bounded writes when every one is superseded")
        void shouldBoundReapplication() {
            SessionHandle handle = liveSession();
            AtomicInteger writes = new AtomicInteger();
            refreshFlow.respondWith(scriptedIdToken("sid-refreshed", List.of("g-refreshed")));
            // From the coordinator's claim read on, every read of the token store — the check before each
            // record write — lets another write replace the record first
            idTokenBridge.onCall(2, () -> tokenStore.onEveryRetrieve(() -> assertEquals(PersistOutcome.WRITTEN,
                    binding.persist(binding.resolve(handle).orElseThrow(),
                            otherRecord("other-" + writes.incrementAndGet())))));

            SessionRefreshOutcome outcome = coordinator.refreshIfDue(handle);
            tokenStore.onEveryRetrieve(null);

            assertAll("bounded",
                    () -> assertEquals(SessionRefreshOutcome.REFRESHED, outcome),
                    () -> assertEquals(SessionRefreshCoordinator.RECORD_WRITE_ATTEMPTS, writes.get(),
                            "one check, and one superseding write, per attempt"),
                    () -> assertEquals(otherRecord("other-" + writes.get()), recordOf(handle),
                            "the record keeps the last write that superseded it"));
        }
    }

    @Nested
    @DisplayName("Ending a session only when what was observed is unchanged")
    class EndOnlyIfUnchanged {

        @Test
        @Timeout(value = 20, unit = TimeUnit.SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
        @DisplayName("Should never destroy a grant stored while a refused refresh decides to end the session")
        void shouldNotDestroyGrantStoredAfterRefusal() throws Exception {
            SessionHandle handle = liveSession();
            StoredToken grant = new StoredToken(raw(), raw(), raw(), null, null, null);
            refreshFlow.refuseWith(new CredentialRejectedException("refresh token rejected"));
            ExecutorService pool = Executors.newSingleThreadExecutor();
            AtomicReference<Future<Boolean>> stored = new AtomicReference<>();
            boolean grantAccepted;
            try {
                // The engine's fail-closed clear removes the entry; at the coordinator's next read of the token
                // store — its check for the entry — a step-up stores a new grant on another thread, and the read
                // returns once that write has completed or waits for the session lock
                tokenStore.afterNextRemove(() -> tokenStore.afterNextRetrieve(() -> {
                    AtomicReference<@Nullable Thread> writer = new AtomicReference<>();
                    stored.set(pool.submit(() -> {
                        writer.set(Thread.currentThread());
                        return binding.storeTokens(handle, grant);
                    }));
                    awaitCompletedOrWaiting(stored.get(), writer);
                }));

                assertThrows(CredentialRejectedException.class, () -> coordinator.refreshIfDue(handle));
                grantAccepted = stored.get().get(AWAIT_SECONDS, TimeUnit.SECONDS);
            } finally {
                pool.shutdownNow();
            }

            if (grantAccepted) {
                assertAll("an accepted grant keeps the session",
                        () -> assertTrue(binding.resolve(handle).isPresent()),
                        () -> assertEquals(Optional.of(grant), binding.heldTokens(sessionId(handle))),
                        () -> assertEquals(List.of(), causes()));
            } else {
                assertAll("a refused grant left the session ended and nothing held",
                        () -> assertTrue(binding.resolve(handle).isEmpty()),
                        () -> assertEquals(0, tokenStore.heldCount()),
                        () -> assertEquals(List.of(SessionEndCause.REFRESH), causes()));
            }
        }

        @Test
        @DisplayName("Should keep a session that holds another ID token after unreadable claims, and rethrow")
        void shouldKeepSessionHoldingAnotherIdToken() {
            SessionHandle handle = liveSession();
            StoredToken stepUp = new StoredToken(raw(), raw(), raw(), null, null, null);
            refreshFlow.respondWith(unreadableIdToken());
            idTokenBridge.onCall(2, () -> assertTrue(binding.storeTokens(handle, stepUp)));

            assertThrows(IllegalStateException.class, () -> coordinator.refreshIfDue(handle),
                    "the failure to read the claims reaches the caller");

            assertAll("kept for the newer grant",
                    () -> assertTrue(binding.resolve(handle).isPresent()),
                    () -> assertEquals(Optional.of(stepUp), binding.heldTokens(sessionId(handle))),
                    () -> assertEquals(loginRecord(), recordOf(handle)),
                    () -> assertEquals(List.of(), causes()));
            LogAsserts.assertNoLogMessagePresent(TestLogLevel.INFO, ENDED_BY_REFRESH);
        }

        @Test
        @DisplayName("Should keep a session re-issued meanwhile after unreadable claims, and rethrow")
        void shouldKeepReissuedSession() {
            SessionHandle handle = liveSession();
            AtomicReference<SessionHandle> reissued = new AtomicReference<>();
            refreshFlow.respondWith(unreadableIdToken());
            idTokenBridge.onCall(2, () -> reissued.set(
                    binding.reissue(binding.resolve(handle).orElseThrow(), otherRecord("step-up")).orElseThrow()));

            assertThrows(IllegalStateException.class, () -> coordinator.refreshIfDue(handle));

            assertAll("kept under the re-issued handle",
                    () -> assertTrue(binding.resolve(reissued.get()).isPresent()),
                    () -> assertEquals(otherRecord("step-up"), recordOf(reissued.get())),
                    () -> assertEquals(List.of(), causes()));
            LogAsserts.assertNoLogMessagePresent(TestLogLevel.INFO, ENDED_BY_REFRESH);
        }

        @Test
        @DisplayName("Should end an unchanged session when the token store cannot be read, carrying the failed read")
        void shouldEndWhenTokenStoreUnreadableAfterUnreadableClaims() {
            SessionHandle handle = liveSession();
            IllegalStateException storeFailure = new IllegalStateException("token store unreachable");
            refreshFlow.respondWith(unreadableIdToken());
            idTokenBridge.onCall(2, () -> tokenStore.failNextRetrieveWith(storeFailure));

            IllegalStateException failure = assertThrows(IllegalStateException.class,
                    () -> coordinator.refreshIfDue(handle));

            assertAll("an unreadable store is no evidence of a change",
                    () -> assertNotSame(storeFailure, failure, "the claim failure, not the store's, is rethrown"),
                    () -> assertArrayEquals(new Throwable[]{storeFailure}, failure.getSuppressed(),
                            "the failed read is attached"),
                    () -> assertTrue(binding.resolve(handle).isEmpty(), "the session ended"),
                    () -> assertEquals(List.of(SessionEndCause.REFRESH), causes(), "exactly one event"));
            LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.INFO, ENDED_BY_REFRESH);
        }
    }

    /**
     * Returns once the writer has completed, or once it waits or blocks — on the session lock — so a write that
     * cannot happen before the coordinator's step has started is not waited for.
     */
    private static void awaitCompletedOrWaiting(Future<Boolean> write, AtomicReference<@Nullable Thread> writer) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(AWAIT_SECONDS);
        while (System.nanoTime() < deadline) {
            Thread thread = writer.get();
            Thread.State state = thread == null ? null : thread.getState();
            if (write.isDone() || state == Thread.State.WAITING || state == Thread.State.BLOCKED) {
                return;
            }
            Thread.onSpinWait();
        }
        fail("the concurrent token write neither completed nor waited");
    }

    @Nested
    @DisplayName("A record write the token store could not serve")
    class FailedRecordWrite {

        private SessionHandle sessionWithMissedWrite() {
            SessionHandle handle = liveSession();
            IllegalStateException unreadable = new IllegalStateException("token store unreadable");
            refreshFlow.respondWith(scriptedIdToken("sid-refreshed", List.of("g-refreshed")));
            idTokenBridge.onCall(2, () -> tokenStore.failNextRetrieveWith(unreadable));
            assertSame(unreadable,
                    assertThrows(IllegalStateException.class, () -> coordinator.refreshIfDue(handle)));
            assertEquals(List.of("g-login"), recordOf(handle).groups(), "nothing was written");
            // The next refresh returns no new ID token, so the bundle keeps the one that was not written
            refreshFlow.respondWith(null);
            return handle;
        }

        @Test
        @DisplayName("Should write the missed claims on the next refresh")
        void shouldWriteMissedClaims() {
            SessionHandle handle = sessionWithMissedWrite();

            SessionRefreshOutcome outcome = coordinator.refreshIfDue(handle);

            SessionRecord after = recordOf(handle);
            assertAll("the claims reach the record late",
                    () -> assertEquals(SessionRefreshOutcome.REFRESHED, outcome),
                    () -> assertEquals("sid-refreshed", after.sid()),
                    () -> assertEquals(List.of("g-refreshed"), after.groups()),
                    () -> assertEquals("acr-login", after.acr()),
                    () -> assertEquals(List.of(), causes(), "no session ended"));
        }

        @Test
        @DisplayName("Should apply only sid and groups when the record was replaced since")
        void shouldKeepLaterRecordWrite() {
            SessionHandle handle = sessionWithMissedWrite();
            assertEquals(PersistOutcome.WRITTEN,
                    binding.persist(binding.resolve(handle).orElseThrow(), otherRecord("other")));

            coordinator.refreshIfDue(handle);

            SessionRecord after = recordOf(handle);
            assertAll("the later write's other claims are kept",
                    () -> assertEquals("sid-refreshed", after.sid()),
                    () -> assertEquals(List.of("g-refreshed"), after.groups()),
                    () -> assertEquals("acr-other", after.acr()));
        }

        @Test
        @DisplayName("Should keep the claims of a newer ID token when the failed write of an older one finishes last")
        void shouldKeepNewerClaimsWhenOlderFailureFinishesLast() {
            SessionHandle handle = liveSession();
            IllegalStateException olderFailure = new IllegalStateException("older write unreadable");
            IllegalStateException newerFailure = new IllegalStateException("newer write unreadable");
            String older = scriptedIdToken("sid-older", List.of("g-older"));
            String newer = scriptedIdToken("sid-newer", List.of("g-newer"));
            refreshFlow.respondWith(older);
            // Calls 1 and 2 of the bridge are the older refresh's. The newer refresh runs to its failed write
            // inside call 2, as calls 3 and 4, so the older refresh's own failed write comes last
            idTokenBridge.onEveryCall(call -> {
                if (call == 2) {
                    refreshFlow.respondWith(newer);
                    assertSame(newerFailure,
                            assertThrows(IllegalStateException.class, () -> coordinator.refreshIfDue(handle)));
                    tokenStore.failNextRetrieveWith(olderFailure);
                } else if (call == 4) {
                    tokenStore.failNextRetrieveWith(newerFailure);
                }
            });
            assertSame(olderFailure,
                    assertThrows(IllegalStateException.class, () -> coordinator.refreshIfDue(handle)));
            assertEquals(List.of("g-login"), recordOf(handle).groups(), "nothing was written");
            // The bundle now holds the newer ID token; the next refresh returns none
            refreshFlow.respondWith(null);

            SessionRefreshOutcome outcome = coordinator.refreshIfDue(handle);

            SessionRecord after = recordOf(handle);
            assertAll("the newer claims reach the record",
                    () -> assertEquals(SessionRefreshOutcome.REFRESHED, outcome),
                    () -> assertEquals("sid-newer", after.sid()),
                    () -> assertEquals(List.of("g-newer"), after.groups()),
                    () -> assertEquals(List.of(), causes(), "no session ended"));
        }
    }

    /** A scheduler that runs an armed action once, at the start of its next due check. */
    private static final class HookedScheduler extends RefreshScheduler {

        private final AtomicReference<@Nullable Runnable> nextCheck = new AtomicReference<>();

        void onNextCheck(Runnable action) {
            nextCheck.set(action);
        }

        @Override
        public boolean needsRefresh(StoredToken token, Instant now) {
            Runnable action = nextCheck.getAndSet(null);
            if (action != null) {
                action.run();
            }
            return super.needsRefresh(token, now);
        }
    }

    /**
     * A recording token store with one-shot hooks after a removal and after a read, a hook before every
     * read, and a one-shot read failure.
     */
    private static final class HookedTokenStore extends RecordingTokenStore {

        private final AtomicReference<@Nullable Runnable> afterNextRemove = new AtomicReference<>();
        private final AtomicReference<@Nullable Runnable> afterNextRetrieve = new AtomicReference<>();
        private final AtomicReference<@Nullable Runnable> beforeEveryRetrieve = new AtomicReference<>();
        private final AtomicReference<@Nullable RuntimeException> nextRetrieveFailure = new AtomicReference<>();

        void afterNextRemove(Runnable action) {
            afterNextRemove.set(action);
        }

        void afterNextRetrieve(Runnable action) {
            afterNextRetrieve.set(action);
        }

        void onEveryRetrieve(@Nullable Runnable action) {
            beforeEveryRetrieve.set(action);
        }

        void failNextRetrieveWith(RuntimeException failure) {
            nextRetrieveFailure.set(failure);
        }

        @Override
        public Optional<StoredToken> retrieve(String sessionId) {
            RuntimeException failure = nextRetrieveFailure.getAndSet(null);
            if (failure != null) {
                throw failure;
            }
            Runnable before = beforeEveryRetrieve.get();
            if (before != null) {
                before.run();
            }
            Optional<StoredToken> read = super.retrieve(sessionId);
            Runnable after = afterNextRetrieve.getAndSet(null);
            if (after != null) {
                after.run();
            }
            return read;
        }

        @Override
        public Optional<StoredToken> remove(String sessionId) {
            Optional<StoredToken> removed = super.remove(sessionId);
            Runnable after = afterNextRemove.getAndSet(null);
            if (after != null) {
                after.run();
            }
            return removed;
        }
    }
}
