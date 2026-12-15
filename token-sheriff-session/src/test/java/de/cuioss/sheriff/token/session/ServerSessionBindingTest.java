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

import de.cuioss.sheriff.token.client.lifecycle.InMemoryTokenStore;
import de.cuioss.sheriff.token.client.lifecycle.RefreshScheduler;
import de.cuioss.sheriff.token.client.lifecycle.StoredToken;
import de.cuioss.sheriff.token.client.lifecycle.TokenLifecycleManager;
import de.cuioss.sheriff.token.client.logout.LogoutSessionSelector.BySession;
import de.cuioss.sheriff.token.client.logout.LogoutSessionSelector.BySubject;
import de.cuioss.test.juli.LogAsserts;
import de.cuioss.test.juli.TestLogLevel;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.BrokenBarrierException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Pins the {@link ServerSessionBinding} ({@code SESSION-1}, {@code SESSION-3}): an opaque handle distinct
 * from the internal id that keys the tokens; the total bound refused, also under concurrent binds; the
 * {@code persist} outcomes WRITTEN, GONE and SUPERSEDED, of which a recorded access and a record-keeping
 * re-issue cause none; re-issue keeping the session's identity; every end path clearing the session's
 * {@code TokenStore} entry; a token write for an ended session refused; and the boot messages.
 * <p>
 * Re-authored behavioural pins of API Sheriff's binding test, without its cookie codec and scope fixtures.
 * Deadlines are pinned by {@link SessionDeadlineTest}; the clock here is fixed.
 */
@EnableTestLogger
@DisplayName("ServerSessionBinding")
class ServerSessionBindingTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-07-23T10:00:00Z"), ZoneOffset.UTC);
    private static final String ISS = "https://issuer.example.com";
    private static final String OTHER_ISS = "https://other-issuer.example.com";

    private final RecordingTokenStore tokenStore = new RecordingTokenStore();
    private final TokenLifecycleManager tokenLifecycleManager =
            new TokenLifecycleManager(tokenStore, new RefreshScheduler());

    private ServerSessionBinding binding(int maxSessions, int maxSessionsPerSubject) {
        return new ServerSessionBinding(SessionConfiguration.builder()
                        .maxSessions(maxSessions).maxSessionsPerSubject(maxSessionsPerSubject).build(),
                tokenLifecycleManager, CLOCK);
    }

    private ServerSessionBinding binding() {
        return binding(100, 10);
    }

    static SessionRecord sessionRecord(String iss, String sub, @Nullable String sid) {
        return SessionRecord.builder().iss(iss).sub(sub).sid(sid).amr(List.of("pwd")).groups(List.of()).build();
    }

    static SessionRecord sessionRecord(String sub, @Nullable String sid) {
        return sessionRecord(ISS, sub, sid);
    }

    static StoredToken token(String accessToken) {
        return new StoredToken(accessToken, "refresh-" + accessToken, null, null, null, null);
    }

    /** An in-memory token store that remembers every session id a bundle was ever stored under. */
    static class RecordingTokenStore extends InMemoryTokenStore {

        final Set<String> storedIds = ConcurrentHashMap.newKeySet();

        @Override
        public void store(String sessionId, StoredToken token) {
            storedIds.add(sessionId);
            super.store(sessionId, token);
        }

        long heldCount() {
            return storedIds.stream().filter(id -> retrieve(id).isPresent()).count();
        }
    }

    /** A UTC clock a test moves forward by hand. */
    static final class MutableClock extends Clock {

        private Instant now;

        MutableClock(Instant start) {
            this.now = start;
        }

        void advance(Duration by) {
            now = now.plus(by);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            throw new UnsupportedOperationException("fixed to UTC");
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    /**
     * A fixed UTC clock that runs an armed action once, at the start of a chosen read after arming — so a
     * test can place another binding call deterministically between two reads inside one binding call.
     * The action runs on the calling thread; its own reads do not count and do not re-trigger it.
     */
    static final class HookClock extends Clock {

        private final Instant now;
        private int readsUntilHook;
        private @Nullable Runnable hook;

        HookClock(Instant now) {
            this.now = now;
        }

        /** Runs {@code action} at the start of the {@code read}-th read from now on, counting from 1. */
        void armAt(int read, Runnable action) {
            readsUntilHook = read;
            hook = action;
        }

        boolean fired() {
            return hook == null;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            throw new UnsupportedOperationException("fixed to UTC");
        }

        @Override
        public Instant instant() {
            Runnable armed = hook;
            if (armed != null && --readsUntilHook == 0) {
                hook = null;
                armed.run();
            }
            return now;
        }
    }

    /**
     * A UTC clock that answers the given instants in order, one per call, and repeats the last one once
     * they are used up — so a test can place an instant between two reads inside one binding call.
     */
    static final class SequencedClock extends Clock {

        private final Deque<Instant> instants;
        private Instant last;

        SequencedClock(Instant... instants) {
            this.instants = new ArrayDeque<>(List.of(instants));
            this.last = instants[0];
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            throw new UnsupportedOperationException("fixed to UTC");
        }

        @Override
        public synchronized Instant instant() {
            Instant next = instants.poll();
            if (next != null) {
                last = next;
            }
            return last;
        }
    }

    /**
     * A fixed UTC clock whose reads wait at a barrier while one is armed — so a test can hold two threads
     * at the same point inside two binding calls and release them together.
     */
    static final class BarrierClock extends Clock {

        private final Instant now;
        private volatile @Nullable CyclicBarrier barrier;

        BarrierClock(Instant now) {
            this.now = now;
        }

        void arm(CyclicBarrier armed) {
            barrier = armed;
        }

        void disarm() {
            barrier = null;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            throw new UnsupportedOperationException("fixed to UTC");
        }

        @Override
        public Instant instant() {
            CyclicBarrier armed = barrier;
            if (armed != null) {
                try {
                    armed.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("interrupted at the clock barrier", e);
                } catch (BrokenBarrierException | TimeoutException e) {
                    throw new IllegalStateException("the clock barrier did not trip", e);
                }
            }
            return now;
        }
    }

    /** A bound session with the subject it was bound for and the internal id its tokens are keyed by. */
    record BoundSession(SessionHandle handle, String sub, String internalSessionId) {
    }

    @Nested
    @DisplayName("Bind")
    class Bind {

        @Test
        @DisplayName("Should hand out an opaque handle that is not the internal id keying the tokens")
        void shouldHandOutOpaqueHandle() {
            ServerSessionBinding binding = binding();
            SessionRecord bound = sessionRecord("sub1", "sid1");

            SessionHandle handle = binding.bind(bound);
            assertTrue(binding.storeTokens(handle, token("at1")));

            String internalSessionId = tokenStore.storedIds.iterator().next();
            ResolvedSession resolved = binding.resolve(handle).orElseThrow();
            assertAll("bound session",
                    () -> assertNotEquals(handle.value(), internalSessionId),
                    () -> assertEquals(bound, resolved.sessionRecord()),
                    () -> assertFalse(resolved.toString().contains("sub1"), "the snapshot names no claim"));
        }

        @Test
        @DisplayName("Should refuse a bind at the total bound and keep the sessions it holds")
        void shouldRefuseAtTotalBound() {
            ServerSessionBinding binding = binding(1, 10);
            SessionHandle first = binding.bind(sessionRecord("sub1", null));

            SessionRecord refused = sessionRecord("sub2", null);
            assertThrows(SessionCapacityExceededException.class, () -> binding.bind(refused));
            assertTrue(binding.resolve(first).isPresent(), "another subject's session is never ended");
        }

        @Test
        @DisplayName("Should never exceed the total bound under concurrent binds")
        void shouldNeverExceedBoundUnderConcurrentBinds() throws Exception {
            int bound = 5;
            int threads = 16;
            ServerSessionBinding binding = binding(bound, 10);
            CyclicBarrier start = new CyclicBarrier(threads);
            ExecutorService executor = Executors.newFixedThreadPool(threads);
            List<Future<Optional<SessionHandle>>> results = new ArrayList<>();
            try {
                for (int index = 0; index < threads; index++) {
                    SessionRecord sessionRecord = sessionRecord("sub" + index, null);
                    results.add(executor.submit(() -> {
                        start.await(10, TimeUnit.SECONDS);
                        try {
                            return Optional.of(binding.bind(sessionRecord));
                        } catch (SessionCapacityExceededException refused) {
                            return Optional.<SessionHandle>empty();
                        }
                    }));
                }
                List<SessionHandle> admitted = new ArrayList<>();
                for (Future<Optional<SessionHandle>> result : results) {
                    result.get(10, TimeUnit.SECONDS).ifPresent(admitted::add);
                }

                assertEquals(bound, admitted.size(), "exactly the bound is admitted");
                assertTrue(admitted.stream().allMatch(handle -> binding.resolve(handle).isPresent()));
            } finally {
                executor.shutdownNow();
            }
        }

        @Test
        @DisplayName("Should end the subject's oldest session at its bound, clear its tokens and log INFO-2")
        void shouldEndOldestSessionOfSubjectAtItsBound() {
            ServerSessionBinding binding = binding(100, 1);
            SessionHandle oldest = binding.bind(sessionRecord("sub1", null));
            binding.storeTokens(oldest, token("at1"));

            SessionHandle newest = binding.bind(sessionRecord("sub1", null));

            assertAll("per-subject bound",
                    () -> assertTrue(binding.resolve(oldest).isEmpty()),
                    () -> assertTrue(binding.resolve(newest).isPresent()),
                    () -> assertEquals(0, tokenStore.heldCount(), "the ended session's tokens are cleared"));
            LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.INFO, "TokenSheriffSession-2");
        }
    }

    @Nested
    @DisplayName("Persist")
    class Persist {

        @Test
        @DisplayName("Should write the replacement while the record is the resolved one, keeping the handle")
        void shouldWriteWhileCurrent() {
            ServerSessionBinding binding = binding();
            SessionHandle handle = binding.bind(sessionRecord("sub1", "sid1"));
            ResolvedSession basis = binding.resolve(handle).orElseThrow();
            SessionRecord replacement = sessionRecord("sub1", "sid2");

            assertEquals(PersistOutcome.WRITTEN, binding.persist(basis, replacement));
            assertEquals(replacement, binding.resolve(handle).orElseThrow().sessionRecord());
            assertAll("re-indexed under the replacement's sid",
                    () -> assertEquals(0, binding.endAll(new BySession(ISS, "sid1"))),
                    () -> assertEquals(1, binding.endAll(new BySession(ISS, "sid2"))));
        }

        @Test
        @DisplayName("Should report GONE after end and create nothing")
        void shouldReportGoneAfterEnd() {
            ServerSessionBinding binding = binding();
            SessionHandle handle = binding.bind(sessionRecord("sub1", "sid1"));
            ResolvedSession basis = binding.resolve(handle).orElseThrow();
            binding.end(handle);

            assertEquals(PersistOutcome.GONE, binding.persist(basis, sessionRecord("sub1", "sid1")));
            assertTrue(binding.resolve(handle).isEmpty());
        }

        @Test
        @DisplayName("Should report GONE after endAll by sid and by sub")
        void shouldReportGoneAfterEndAll() {
            ServerSessionBinding binding = binding();
            SessionHandle bySid = binding.bind(sessionRecord("sub1", "sid1"));
            SessionHandle bySub = binding.bind(sessionRecord("sub2", null));
            ResolvedSession sidBasis = binding.resolve(bySid).orElseThrow();
            ResolvedSession subBasis = binding.resolve(bySub).orElseThrow();

            binding.endAll(new BySession(ISS, "sid1"));
            binding.endAll(new BySubject(ISS, "sub2"));

            assertAll("persist after a back-channel logout",
                    () -> assertEquals(PersistOutcome.GONE, binding.persist(sidBasis, sessionRecord("sub1", "sid1"))),
                    () -> assertEquals(PersistOutcome.GONE, binding.persist(subBasis, sessionRecord("sub2", null))),
                    () -> assertTrue(binding.resolve(bySid).isEmpty()),
                    () -> assertTrue(binding.resolve(bySub).isEmpty()));
        }

        @Test
        @DisplayName("Should report SUPERSEDED after a reissue changed the record, keeping the reissued record")
        void shouldReportSupersededAfterReissue() {
            ServerSessionBinding binding = binding();
            SessionHandle handle = binding.bind(sessionRecord("sub1", "sid1"));
            ResolvedSession basis = binding.resolve(handle).orElseThrow();
            SessionRecord steppedUp = SessionRecord.builder().iss(ISS).sub("sub1").sid("sid1").acr("gold")
                    .amr(List.of("pwd", "otp")).groups(List.of()).build();
            SessionHandle reissued = binding.reissue(basis, steppedUp).orElseThrow();

            assertEquals(PersistOutcome.SUPERSEDED, binding.persist(basis, sessionRecord("sub1", "sid1")));
            assertEquals(steppedUp, binding.resolve(reissued).orElseThrow().sessionRecord());
        }

        @Test
        @DisplayName("Should not be superseded by a reissue that kept the record or by a recorded access")
        void shouldNotBeSupersededByRecordKeepingWrites() {
            MutableClock clock = new MutableClock(CLOCK.instant());
            ServerSessionBinding binding = new ServerSessionBinding(SessionConfiguration.defaults(),
                    tokenLifecycleManager, clock);
            SessionRecord original = sessionRecord("sub1", "sid1");
            SessionHandle handle = binding.bind(original);
            ResolvedSession basis = binding.resolve(handle).orElseThrow();
            SessionHandle reissued = binding.reissue(basis, original).orElseThrow();
            clock.advance(Duration.ofMinutes(1));
            assertTrue(binding.recordAccess(reissued));

            ResolvedSession accessed = binding.resolve(reissued).orElseThrow();
            assertTrue(accessed.idleDeadline().isAfter(basis.idleDeadline()),
                    "precondition: the recorded access moved the idle deadline");
            assertEquals(PersistOutcome.WRITTEN, binding.persist(basis, sessionRecord("sub1", "sid2")));
        }

        @Test
        @DisplayName("Should refuse a basis another binding resolved")
        void shouldRefuseForeignBasis() {
            ServerSessionBinding other = binding();
            ResolvedSession foreign = other.resolve(other.bind(sessionRecord("sub1", null))).orElseThrow();
            ServerSessionBinding binding = binding();
            SessionRecord replacement = sessionRecord("sub1", null);

            assertThrows(IllegalArgumentException.class, () -> binding.persist(foreign, replacement));
            assertThrows(IllegalArgumentException.class, () -> binding.reissue(foreign, replacement));
        }
    }

    @Nested
    @DisplayName("Reissue")
    class Reissue {

        @Test
        @DisplayName("Should hand out a new handle, retire the old one and keep the session's identity")
        void shouldReissueKeepingIdentity() {
            ServerSessionBinding binding = binding();
            SessionHandle handle = binding.bind(sessionRecord("sub1", "sid1"));
            binding.storeTokens(handle, token("at1"));
            ResolvedSession basis = binding.resolve(handle).orElseThrow();

            SessionHandle reissued = binding.reissue(basis, sessionRecord("sub1", "sid1")).orElseThrow();

            ResolvedSession after = binding.resolve(reissued).orElseThrow();
            assertAll("reissued session",
                    () -> assertNotEquals(handle, reissued),
                    () -> assertTrue(binding.resolve(handle).isEmpty(), "the previous handle resolves nothing"),
                    () -> assertEquals(basis.absoluteDeadline(), after.absoluteDeadline()),
                    () -> assertEquals("at1", binding.end(reissued).orElseThrow().accessToken(),
                            "the tokens stay keyed by the same internal id"));
        }

        @Test
        @DisplayName("Should return empty for a session that has ended")
        void shouldReturnEmptyForGoneSession() {
            ServerSessionBinding binding = binding();
            SessionHandle handle = binding.bind(sessionRecord("sub1", null));
            ResolvedSession basis = binding.resolve(handle).orElseThrow();
            binding.end(handle);

            assertTrue(binding.reissue(basis, sessionRecord("sub1", null)).isEmpty());
            assertTrue(binding.resolve(handle).isEmpty());
        }

        @Test
        @DisplayName("Should complete two sub-changing re-issues that each end a session on the other's stripe")
        void shouldNotDeadlockOnCrossStripeSubChangingReissues() throws Exception {
            BarrierClock clock = new BarrierClock(CLOCK.instant());
            ServerSessionBinding binding = new ServerSessionBinding(SessionConfiguration.builder()
                    .maxSessions(1_000).maxSessionsPerSubject(1).build(), tokenLifecycleManager, clock);
            // Sessions are placed on stripes by their random internal ids; bind until two stripes hold two
            // sessions each. Every subject holds one session, at its bound of one.
            Map<Integer, List<BoundSession>> byStripe = new HashMap<>();
            List<List<BoundSession>> shared = new ArrayList<>();
            for (int index = 0; shared.size() < 2 && index < 1_000; index++) {
                BoundSession bound = bindWithTokens(binding, "sub" + index);
                List<BoundSession> onStripe = byStripe.computeIfAbsent(
                        ServerSessionBinding.lockStripeOf(bound.internalSessionId()), unused -> new ArrayList<>());
                onStripe.add(bound);
                if (onStripe.size() == 2) {
                    shared.add(onStripe);
                }
            }
            assertEquals(2, shared.size(), "precondition: two stripes hold two sessions each");
            // Stripe A holds the first re-issued session and the session the second re-issue ends; stripe B
            // holds the second re-issued session and the session the first re-issue ends.
            BoundSession first = shared.getFirst().getFirst();
            BoundSession endedBySecond = shared.getFirst().get(1);
            BoundSession second = shared.get(1).getFirst();
            BoundSession endedByFirst = shared.get(1).get(1);
            ResolvedSession firstBasis = binding.resolve(first.handle()).orElseThrow();
            ResolvedSession secondBasis = binding.resolve(second.handle()).orElseThrow();
            SessionRecord firstReplacement = sessionRecord(endedByFirst.sub(), null);
            SessionRecord secondReplacement = sessionRecord(endedBySecond.sub(), null);
            // Each re-issue reads the clock once, under its own session lock: both threads hold their own
            // stripe when the barrier releases them, and each then ends a session on the other's stripe.
            clock.arm(new CyclicBarrier(2));
            ExecutorService executor = Executors.newFixedThreadPool(2);
            try {
                Future<Optional<SessionHandle>> firstReissue =
                        executor.submit(() -> binding.reissue(firstBasis, firstReplacement));
                Future<Optional<SessionHandle>> secondReissue =
                        executor.submit(() -> binding.reissue(secondBasis, secondReplacement));
                SessionHandle firstHandle = firstReissue.get(10, TimeUnit.SECONDS).orElseThrow();
                SessionHandle secondHandle = secondReissue.get(10, TimeUnit.SECONDS).orElseThrow();
                clock.disarm();

                assertAll("both re-issues completed",
                        () -> assertEquals(endedByFirst.sub(),
                                binding.resolve(firstHandle).orElseThrow().sessionRecord().sub()),
                        () -> assertEquals(endedBySecond.sub(),
                                binding.resolve(secondHandle).orElseThrow().sessionRecord().sub()),
                        () -> assertTrue(binding.resolve(endedByFirst.handle()).isEmpty()),
                        () -> assertTrue(binding.resolve(endedBySecond.handle()).isEmpty()),
                        () -> assertTrue(tokenStore.retrieve(endedByFirst.internalSessionId()).isEmpty(),
                                "the ended session's tokens are cleared"),
                        () -> assertTrue(tokenStore.retrieve(endedBySecond.internalSessionId()).isEmpty(),
                                "the ended session's tokens are cleared"),
                        () -> assertTrue(tokenStore.retrieve(first.internalSessionId()).isPresent(),
                                "the re-issued session keeps its tokens"),
                        () -> assertTrue(tokenStore.retrieve(second.internalSessionId()).isPresent(),
                                "the re-issued session keeps its tokens"));
            } finally {
                executor.shutdownNow();
            }
        }

        private BoundSession bindWithTokens(ServerSessionBinding binding, String sub) {
            Set<String> before = Set.copyOf(tokenStore.storedIds);
            SessionHandle handle = binding.bind(sessionRecord(sub, null));
            assertTrue(binding.storeTokens(handle, token("at-" + sub)));
            String internalSessionId = tokenStore.storedIds.stream()
                    .filter(id -> !before.contains(id))
                    .findFirst()
                    .orElseThrow();
            return new BoundSession(handle, sub, internalSessionId);
        }
    }

    @Nested
    @DisplayName("End and token custody")
    class EndAndTokens {

        @Test
        @DisplayName("Should end a session, hand back its cleared tokens once and clear the TokenStore entry")
        void shouldEndAndClearTokens() {
            ServerSessionBinding binding = binding();
            SessionHandle handle = binding.bind(sessionRecord("sub1", null));
            binding.storeTokens(handle, token("at1"));

            Optional<StoredToken> cleared = binding.end(handle);

            assertAll("ended session",
                    () -> assertEquals("at1", cleared.orElseThrow().accessToken()),
                    () -> assertEquals(0, tokenStore.heldCount()),
                    () -> assertTrue(binding.resolve(handle).isEmpty()),
                    () -> assertTrue(binding.end(handle).isEmpty(), "a second end finds nothing"));
        }

        @Test
        @DisplayName("Should end a session that held no tokens and hand back nothing")
        void shouldEndSessionWithoutTokens() {
            ServerSessionBinding binding = binding();
            SessionHandle handle = binding.bind(sessionRecord("sub1", null));

            assertTrue(binding.end(handle).isEmpty());
            assertTrue(binding.resolve(handle).isEmpty());
        }

        @Test
        @DisplayName("Should refuse a token write for an ended session and write nothing")
        void shouldRefuseTokenWriteAfterEnd() {
            ServerSessionBinding binding = binding();
            SessionHandle handle = binding.bind(sessionRecord("sub1", null));
            binding.end(handle);

            StoredToken late = token("late");
            assertFalse(binding.storeTokens(handle, late));
            assertTrue(tokenStore.storedIds.isEmpty(), "no TokenStore entry is written");
        }

        @Test
        @DisplayName("Should refuse a token write for a session that expired after its lookup, and end it")
        void shouldRecheckDeadlineInsideTheSessionLock() {
            Instant bound = CLOCK.instant();
            Duration idleTimeout = SessionConfiguration.defaults().getIdleTimeout();
            // The bind and the lookup in storeTokens see a live session; the re-check under the session lock
            // reads the clock again and finds the idle deadline passed.
            SequencedClock clock = new SequencedClock(bound, bound, bound.plus(idleTimeout));
            ServerSessionBinding binding = new ServerSessionBinding(SessionConfiguration.defaults(),
                    tokenLifecycleManager, clock);
            SessionHandle handle = binding.bind(sessionRecord("sub1", null));

            boolean stored = binding.storeTokens(handle, token("late"));

            assertAll("expired between lookup and write",
                    () -> assertFalse(stored),
                    () -> assertTrue(tokenStore.storedIds.isEmpty(), "no TokenStore entry is written"),
                    () -> assertTrue(binding.resolve(handle).isEmpty(), "the expired session was evicted"));
        }

        @Test
        @DisplayName("Should refuse a token write whose handle a re-issue retired after its lookup")
        void shouldRefuseWriteUnderRetiredHandle() {
            HookClock clock = new HookClock(CLOCK.instant());
            ServerSessionBinding binding = new ServerSessionBinding(SessionConfiguration.defaults(),
                    tokenLifecycleManager, clock);
            SessionHandle original = binding.bind(sessionRecord("sub1", null));
            ResolvedSession basis = binding.resolve(original).orElseThrow();
            List<SessionHandle> reissued = new ArrayList<>();
            // storeTokens reads the clock for its lookup (1) and again under the session lock (2); the
            // re-issue lands between the two.
            clock.armAt(2, () -> reissued.add(binding.reissue(basis, sessionRecord("sub1", null)).orElseThrow()));

            boolean stored = binding.storeTokens(original, token("late"));

            assertAll("write under a retired handle",
                    () -> assertTrue(clock.fired(), "precondition: the re-issue ran between lookup and check"),
                    () -> assertFalse(stored),
                    () -> assertTrue(tokenStore.storedIds.isEmpty(), "no TokenStore entry is written"),
                    () -> assertTrue(binding.resolve(reissued.getFirst()).isPresent(),
                            "the session lives on under its new handle"));
        }

        @Test
        @DisplayName("Should end nothing when a re-issue retired the presented handle after its lookup")
        void shouldNotEndUnderRetiredHandle() {
            HookClock clock = new HookClock(CLOCK.instant());
            ServerSessionBinding binding = new ServerSessionBinding(SessionConfiguration.defaults(),
                    tokenLifecycleManager, clock);
            SessionHandle original = binding.bind(sessionRecord("sub1", null));
            ResolvedSession basis = binding.resolve(original).orElseThrow();
            assertTrue(binding.storeTokens(original, token("at1")), "precondition: the session holds tokens");
            List<SessionHandle> reissued = new ArrayList<>();
            // end reads the clock for its lookup (1) and again under the session lock (2); the re-issue
            // lands between the two.
            clock.armAt(2, () -> reissued.add(binding.reissue(basis, sessionRecord("sub1", null)).orElseThrow()));

            Optional<StoredToken> ended = binding.end(original);

            SessionHandle current = reissued.getFirst();
            assertAll("end under a retired handle",
                    () -> assertTrue(clock.fired(), "precondition: the re-issue ran between lookup and check"),
                    () -> assertTrue(ended.isEmpty(), "nothing was ended"),
                    () -> assertTrue(binding.resolve(current).isPresent(), "the session lives on"),
                    () -> assertEquals("at1", binding.end(current).orElseThrow().accessToken(),
                            "its tokens were kept for the new handle"));
        }

        @Test
        @DisplayName("Should write tokens for a session still live at the re-check")
        void shouldWriteWhileLiveAtRecheck() {
            Instant bound = CLOCK.instant();
            Duration idleTimeout = SessionConfiguration.defaults().getIdleTimeout();
            SequencedClock clock = new SequencedClock(bound, bound, bound.plus(idleTimeout).minusNanos(1));
            ServerSessionBinding binding = new ServerSessionBinding(SessionConfiguration.defaults(),
                    tokenLifecycleManager, clock);
            SessionHandle handle = binding.bind(sessionRecord("sub1", null));

            assertTrue(binding.storeTokens(handle, token("at1")));
            assertEquals(1, tokenStore.heldCount());
        }

        @Test
        @DisplayName("Should end by sid only the issuer's named session, by sub every session of the subject")
        void shouldEndAllBySelector() {
            ServerSessionBinding binding = binding();
            SessionHandle sid1 = binding.bind(sessionRecord("sub1", "sid1"));
            SessionHandle sid2 = binding.bind(sessionRecord("sub1", "sid2"));
            SessionHandle otherIssuer = binding.bind(sessionRecord(OTHER_ISS, "sub1", "sid1"));
            binding.storeTokens(sid1, token("at1"));
            binding.storeTokens(sid2, token("at2"));
            binding.storeTokens(otherIssuer, token("at3"));

            assertEquals(1, binding.endAll(new BySession(ISS, "sid1")));
            assertTrue(binding.resolve(sid2).isPresent());
            assertEquals(1, binding.endAll(new BySubject(ISS, "sub1")));

            assertAll("after both logouts",
                    () -> assertTrue(binding.resolve(sid1).isEmpty()),
                    () -> assertTrue(binding.resolve(sid2).isEmpty()),
                    () -> assertTrue(binding.resolve(otherIssuer).isPresent()),
                    () -> assertEquals(1, tokenStore.heldCount(), "only the other issuer's tokens remain"));
        }

        @Test
        @DisplayName("Should end the session once, surface a failed clear and log WARN-101 without its message")
        void shouldSurfaceFailedClear() {
            InMemoryTokenStore failingStore = new InMemoryTokenStore() {
                @Override
                public Optional<StoredToken> remove(String sessionId) {
                    throw new IllegalStateException("store message carrying at-secret");
                }
            };
            ServerSessionBinding binding = new ServerSessionBinding(SessionConfiguration.defaults(),
                    new TokenLifecycleManager(failingStore, new RefreshScheduler()), CLOCK);
            SessionHandle handle = binding.bind(sessionRecord("sub1", null));
            binding.storeTokens(handle, token("at1"));

            IllegalStateException failure = assertThrows(IllegalStateException.class, () -> binding.end(handle));

            assertAll("failed clear on end",
                    () -> assertEquals(IllegalStateException.class, failure.getClass(),
                            "the JDK type itself, no module-specific subtype"),
                    () -> assertEquals(ServerSessionBinding.CLEAR_FAILED_MESSAGE
                            + IllegalStateException.class.getName(), failure.getMessage(),
                            "the failure class is named, after the session-ended prefix"),
                    () -> assertFalse(failure.getMessage().contains("at-secret"), "the failure message is not"),
                    () -> assertNull(failure.getCause(), "the failure is not attached"),
                    () -> assertTrue(binding.resolve(handle).isEmpty(), "the session has ended"),
                    () -> assertTrue(binding.end(handle).isEmpty(), "ended once: a second end finds nothing"));
            LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN, "TokenSheriffSession-101");
            LogAsserts.assertNoLogMessagePresent(TestLogLevel.WARN, "at-secret");
        }

        @Test
        @DisplayName("Should log WARN-101 only, not throw, when a clear fails on an end path other than end")
        void shouldLogFailedClearOnOtherEndPaths() {
            InMemoryTokenStore failingStore = new InMemoryTokenStore() {
                @Override
                public Optional<StoredToken> remove(String sessionId) {
                    throw new IllegalStateException("store failure");
                }
            };
            ServerSessionBinding binding = new ServerSessionBinding(SessionConfiguration.defaults(),
                    new TokenLifecycleManager(failingStore, new RefreshScheduler()), CLOCK);
            SessionHandle handle = binding.bind(sessionRecord("sub1", "sid1"));

            assertEquals(1, binding.endAll(new BySession(ISS, "sid1")));
            assertTrue(binding.resolve(handle).isEmpty());
            LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN, "TokenSheriffSession-101");
        }
    }

    @Nested
    @DisplayName("End of an expired session")
    class EndOfExpiredSession {

        private final Duration idleTimeout = SessionConfiguration.defaults().getIdleTimeout();

        /** A binding over a token store whose every clear fails. */
        private ServerSessionBinding failingClearBinding(Clock clock) {
            InMemoryTokenStore failingStore = new InMemoryTokenStore() {
                @Override
                public Optional<StoredToken> remove(String sessionId) {
                    throw new IllegalStateException("store message carrying at-secret");
                }
            };
            return new ServerSessionBinding(SessionConfiguration.defaults(),
                    new TokenLifecycleManager(failingStore, new RefreshScheduler()), clock);
        }

        private ServerSessionBinding bindingOn(Clock clock) {
            return new ServerSessionBinding(SessionConfiguration.defaults(), tokenLifecycleManager, clock);
        }

        @Test
        @DisplayName("Should throw when the first lookup evicts an expired session and the clear fails")
        void shouldSurfaceFailedClearOfSessionExpiredAtLookup() {
            MutableClock clock = new MutableClock(CLOCK.instant());
            ServerSessionBinding binding = failingClearBinding(clock);
            SessionHandle handle = binding.bind(sessionRecord("sub1", null));
            clock.advance(idleTimeout);

            IllegalStateException failure = assertThrows(IllegalStateException.class, () -> binding.end(handle));

            assertAll("failed clear of an evicted session",
                    () -> assertEquals(ServerSessionBinding.CLEAR_FAILED_MESSAGE
                            + IllegalStateException.class.getName(), failure.getMessage()),
                    () -> assertNull(failure.getCause(), "the failure is not attached"),
                    () -> assertTrue(binding.resolve(handle).isEmpty(), "the session has ended"),
                    () -> assertTrue(binding.end(handle).isEmpty(), "ended once: a second end finds nothing"));
            LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN, "TokenSheriffSession-101");
            LogAsserts.assertNoLogMessagePresent(TestLogLevel.WARN, "at-secret");
        }

        @Test
        @DisplayName("Should throw when the session expires at the handle check and the clear fails")
        void shouldSurfaceFailedClearOfSessionExpiredAtHandleCheck() {
            Instant bound = CLOCK.instant();
            // The bind (1) and the lookup in end (2) see a live session; the handle check under the session
            // lock (3) reads the clock again and finds the idle deadline passed.
            SequencedClock clock = new SequencedClock(bound, bound, bound.plus(idleTimeout));
            ServerSessionBinding binding = failingClearBinding(clock);
            SessionHandle handle = binding.bind(sessionRecord("sub1", null));

            IllegalStateException failure = assertThrows(IllegalStateException.class, () -> binding.end(handle));

            assertAll("failed clear of a session that expired during the call",
                    () -> assertEquals(ServerSessionBinding.CLEAR_FAILED_MESSAGE
                            + IllegalStateException.class.getName(), failure.getMessage()),
                    () -> assertTrue(binding.resolve(handle).isEmpty(), "the session has ended"),
                    () -> assertTrue(binding.end(handle).isEmpty(), "ended once: a second end finds nothing"));
            LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN, "TokenSheriffSession-101");
        }

        @Test
        @DisplayName("Should return empty and clear the tokens when the first lookup evicts an expired session")
        void shouldReturnEmptyForSessionExpiredAtLookup() {
            MutableClock clock = new MutableClock(CLOCK.instant());
            ServerSessionBinding binding = bindingOn(clock);
            SessionHandle handle = binding.bind(sessionRecord("sub1", null));
            assertTrue(binding.storeTokens(handle, token("at1")), "precondition: the session holds tokens");
            clock.advance(idleTimeout);

            Optional<StoredToken> ended = binding.end(handle);

            assertAll("expired session evicted by end",
                    () -> assertTrue(ended.isEmpty(), "an expired session hands out no bundle"),
                    () -> assertEquals(0, tokenStore.heldCount(), "its tokens are cleared"),
                    () -> assertTrue(binding.resolve(handle).isEmpty()));
            LogAsserts.assertNoLogMessagePresent(TestLogLevel.WARN, "TokenSheriffSession-101");
        }

        @Test
        @DisplayName("Should return empty and clear the tokens when the session expires at the handle check")
        void shouldReturnEmptyForSessionExpiredAtHandleCheck() {
            Instant bound = CLOCK.instant();
            // bind (1), the lookup in storeTokens (2) and its check (3), the lookup in end (4) see a live
            // session; the handle check in end (5) finds the idle deadline passed.
            SequencedClock clock = new SequencedClock(bound, bound, bound, bound, bound.plus(idleTimeout));
            ServerSessionBinding binding = bindingOn(clock);
            SessionHandle handle = binding.bind(sessionRecord("sub1", null));
            assertTrue(binding.storeTokens(handle, token("at1")), "precondition: the session holds tokens");

            Optional<StoredToken> ended = binding.end(handle);

            assertAll("session expired during end",
                    () -> assertTrue(ended.isEmpty(), "an expired session hands out no bundle"),
                    () -> assertEquals(0, tokenStore.heldCount(), "its tokens are cleared"),
                    () -> assertTrue(binding.resolve(handle).isEmpty()));
        }

        @Test
        @DisplayName("Should still hand a live session's bundle back")
        void shouldReturnBundleOfLiveSession() {
            MutableClock clock = new MutableClock(CLOCK.instant());
            ServerSessionBinding binding = bindingOn(clock);
            SessionHandle handle = binding.bind(sessionRecord("sub1", null));
            binding.storeTokens(handle, token("at1"));
            clock.advance(idleTimeout.minusNanos(1));

            assertEquals("at1", binding.end(handle).orElseThrow().accessToken());
            assertEquals(0, tokenStore.heldCount());
        }

        @Test
        @DisplayName("Should end nothing for a handle a re-issue retired")
        void shouldEndNothingForRetiredHandle() {
            ServerSessionBinding binding = bindingOn(CLOCK);
            SessionHandle original = binding.bind(sessionRecord("sub1", null));
            binding.storeTokens(original, token("at1"));
            ResolvedSession basis = binding.resolve(original).orElseThrow();
            SessionHandle current = binding.reissue(basis, sessionRecord("sub1", null)).orElseThrow();

            assertAll("end under a retired handle",
                    () -> assertTrue(binding.end(original).isEmpty(), "nothing was ended"),
                    () -> assertTrue(binding.resolve(current).isPresent(), "the session lives on"),
                    () -> assertEquals(1, tokenStore.heldCount(), "its tokens are kept"));
        }
    }

    @Nested
    @DisplayName("Boot messages")
    class BootMessages {

        @Test
        @DisplayName("Should log INFO-1 and no WARN-100 for a total at the rotation-family cap")
        void shouldLogProcessLocalSessions() {
            binding(ServerSessionBinding.ROTATION_FAMILY_CAP, 10);

            LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.INFO,
                    "Sessions are held in this process only and are not shared across instances");
            LogAsserts.assertNoLogMessagePresent(TestLogLevel.WARN, "TokenSheriffSession-100");
        }

        @Test
        @DisplayName("Should log WARN-100 naming the total and the cap for a total above the cap")
        void shouldWarnAboveRotationFamilyCap() {
            binding(ServerSessionBinding.ROTATION_FAMILY_CAP + 1, 10);

            LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN,
                    "Configured session total 10001 across the session bindings sharing one token lifecycle "
                            + "manager exceeds the 10000 rotation families");
        }

        @Test
        @DisplayName("Should log WARN-100 once bindings sharing one manager together exceed the cap")
        void shouldWarnForCombinedTotalOfSharedManager() {
            int half = ServerSessionBinding.ROTATION_FAMILY_CAP / 2;
            binding(half, 10);
            LogAsserts.assertNoLogMessagePresent(TestLogLevel.WARN, "TokenSheriffSession-100");

            binding(half + 1, 10);

            LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN,
                    "Configured session total 10001 across the session bindings sharing one token lifecycle "
                            + "manager exceeds the 10000 rotation families");
        }

        @Test
        @DisplayName("Should not add up the totals of bindings over different managers")
        void shouldNotCombineTotalsOfSeparateManagers() {
            int half = ServerSessionBinding.ROTATION_FAMILY_CAP / 2;
            SessionConfiguration configuration = SessionConfiguration.builder().maxSessions(half + 1).build();

            new ServerSessionBinding(configuration, new TokenLifecycleManager(new InMemoryTokenStore(),
                    new RefreshScheduler()), CLOCK);
            new ServerSessionBinding(configuration, new TokenLifecycleManager(new InMemoryTokenStore(),
                    new RefreshScheduler()), CLOCK);

            LogAsserts.assertNoLogMessagePresent(TestLogLevel.WARN, "TokenSheriffSession-100");
        }
    }
}
